package pk.docwise.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

// ───────────── JSON helpers (the API returns loosely-typed JSON, same as the old `any` usage) ─────────────
operator fun JsonElement.get(k: String): JsonElement = (this as? JsonObject)?.get(k) ?: JsonNull
operator fun JsonElement.get(i: Int): JsonElement = (this as? JsonArray)?.getOrNull(i) ?: JsonNull
val JsonElement.s: String get() = if (this is JsonPrimitive && this !is JsonNull) content else ""
val JsonElement.i: Int get() = (this as? JsonPrimitive)?.intOrNull ?: 0
val JsonElement.d: Double? get() = (this as? JsonPrimitive)?.doubleOrNull
val JsonElement.b: Boolean get() = (this as? JsonPrimitive)?.booleanOrNull ?: false
val JsonElement.list: List<JsonElement> get() = (this as? JsonArray) ?: emptyList()
val JsonElement.has: Boolean get() = this !is JsonNull

fun jv(x: Any?): JsonElement = when (x) {
    null -> JsonNull
    is JsonElement -> x
    is String -> JsonPrimitive(x)
    is Number -> JsonPrimitive(x)
    is Boolean -> JsonPrimitive(x)
    is Map<*, *> -> JsonObject(x.entries.associate { it.key.toString() to jv(it.value) })
    is Iterable<*> -> JsonArray(x.map { jv(it) })
    else -> JsonPrimitive(x.toString())
}

/** Build a request body, leaving out null values (the backend treats "missing" and null differently). */
fun o(vararg p: Pair<String, Any?>): Map<String, Any?> = p.filter { it.second != null }.toMap()

// ───────────── API client ─────────────
class ApiError(val status: Int, override val message: String) : Exception(message)

object Api {
    val base: String = BuildConfig.API_URL.trimEnd('/')
    val json = Json { ignoreUnknownKeys = true }
    private val http = OkHttpClient.Builder().callTimeout(45, TimeUnit.SECONDS).build()
    private val JSON_T = "application/json".toMediaType()

    fun photoUrl(id: String, v: String) = "$base/api/doctors/$id/photo?v=" + java.net.URLEncoder.encode(v, "UTF-8")
    fun url(path: String) = "$base/api$path"

    private fun req(path: String, query: Map<String, Any?> = emptyMap()): Request.Builder {
        val u = url(path).toHttpUrl().newBuilder().apply {
            query.forEach { (k, v) -> if (v != null) addQueryParameter(k, v.toString()) }
        }.build()
        return Request.Builder().url(u).apply { Session.token?.let { header("Authorization", "Bearer $it") } }
    }

    private suspend fun run(b: Request.Builder): JsonElement = withContext(Dispatchers.IO) {
        try {
            http.newCall(b.build()).execute().use { r ->
                val text = r.body?.string().orEmpty()
                val el = if (text.isBlank()) JsonNull else runCatching { json.parseToJsonElement(text) }.getOrDefault(JsonNull)
                if (!r.isSuccessful) {
                    if (r.code == 401 && Session.user != null) Session.logout()
                    val m = el["error"].s
                    throw ApiError(r.code, m.ifEmpty { "Please check your input" })
                }
                el
            }
        } catch (e: IOException) {
            throw ApiError(0, "Cannot reach server")
        }
    }

    private fun body(b: Any?) = jv(b ?: emptyMap<String, Any?>()).toString().toRequestBody(JSON_T)

    suspend fun get(path: String, query: Map<String, Any?> = emptyMap()) = run(req(path, query).get())
    suspend fun post(path: String, b: Any? = null) = run(req(path).post(body(b)))
    suspend fun put(path: String, b: Any? = null) = run(req(path).put(body(b)))
    suspend fun delete(path: String) = run(req(path).delete())

    suspend fun upload(path: String, ctx: Context, field: String, uri: Uri, name: String, mime: String, fields: Map<String, String> = emptyMap()): JsonElement {
        val bytes = withContext(Dispatchers.IO) { ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes() } }
        val mb = MultipartBody.Builder().setType(MultipartBody.FORM)
        fields.forEach { (k, v) -> mb.addFormDataPart(k, v) }
        mb.addFormDataPart(field, name, bytes.toRequestBody(mime.toMediaType()))
        return run(req(path).post(mb.build()))
    }

    suspend fun download(path: String, dest: File) = withContext(Dispatchers.IO) {
        try {
            http.newCall(req(path).get().build()).execute().use { r ->
                if (!r.isSuccessful) throw ApiError(r.code, "Download failed")
                dest.outputStream().use { out -> r.body!!.byteStream().copyTo(out) }
            }
        } catch (e: IOException) {
            throw ApiError(0, "Cannot reach server")
        }
    }
}

/** Run a call and return null on any failure (except cancellation). */
suspend fun <T> quiet(block: suspend () -> T): T? = try { block() } catch (e: CancellationException) { throw e } catch (e: Exception) { null }

// ───────────── Session / settings ─────────────
data class User(val id: String, val name: String, val role: String)

object Session {
    lateinit var app: Application
    private lateinit var sp: SharedPreferences
    var token by mutableStateOf<String?>(null); private set
    var user by mutableStateOf<User?>(null); private set
    var lang by mutableStateOf("en"); private set
    var langChosen by mutableStateOf(false); private set
    var theme by mutableStateOf("light"); private set

    fun init(a: Application) {
        app = a
        sp = runCatching {
            EncryptedSharedPreferences.create(
                a, "docwise_secure",
                MasterKey.Builder(a).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        }.getOrElse { a.getSharedPreferences("docwise_plain", Context.MODE_PRIVATE) }
        token = sp.getString("token", null)
        user = if (token == null) null else sp.getString("user", null)?.let {
            runCatching { Api.json.parseToJsonElement(it).let { j -> User(j["id"].s, j["name"].s, j["role"].s) } }.getOrNull()
        }
        sp.getString("lang", null)?.let { lang = it; langChosen = true }
        theme = sp.getString("theme", "light") ?: "light"
    }

    fun setAuth(t: String, u: JsonElement) {
        val usr = User(u["id"].s, u["name"].s, u["role"].s)
        val stored = jv(mapOf("id" to usr.id, "name" to usr.name, "role" to usr.role)).toString()
        sp.edit().putString("token", t).putString("user", stored).apply()
        token = t; user = usr; Args.tab = 0
    }
    fun updateToken(t: String) { sp.edit().putString("token", t).apply(); token = t }
    fun logout() { sp.edit().remove("token").remove("user").apply(); token = null; user = null; Notifier.cancel(app) }
    @JvmName("saveLang") fun setLang(l: String) { sp.edit().putString("lang", l).apply(); lang = l; langChosen = true }
    @JvmName("saveTheme") fun setTheme(m: String) { sp.edit().putString("theme", m).apply(); theme = m }
}

/** Values handed from one screen to the next (too big or too structured for a navigation route). */
object Args {
    var tab by mutableIntStateOf(0)
    var mapDoctors: List<JsonElement> = emptyList()
    var mapPos: Pair<Double, Double>? = null
    var file: Triple<String, String, String>? = null // path, fileName, mimeType
    var rx: JsonElement? = null
    var summary: String = ""
}

// ───────────── Translations (English / Urdu) ─────────────
private val D = mapOf(
    "hello" to ("Hello" to "السلام علیکم"),
    "tagline" to ("Find the right doctor, guided by your symptoms." to "اپنی علامات کے مطابق صحیح ڈاکٹر تلاش کریں۔"),
    "start" to ("Get started" to "شروع کریں"),
    "login" to ("Log in" to "لاگ ان"),
    "register" to ("Create account" to "اکاؤنٹ بنائیں"),
    "email" to ("Email" to "ای میل"),
    "password" to ("Password" to "پاسورڈ"),
    "name" to ("Full name" to "پورا نام"),
    "phone" to ("Phone" to "فون"),
    "forgot" to ("Forgot password?" to "پاسورڈ بھول گئے؟"),
    "describe" to ("Describe your problem" to "اپنا مسئلہ بتائیں"),
    "find" to ("Find doctors" to "ڈاکٹر تلاش کریں"),
    "appts" to ("Appointments" to "اپائنٹمنٹس"),
    "reports" to ("Reports" to "رپورٹس"),
    "family" to ("Family profiles" to "خاندانی پروفائل"),
    "notif" to ("Notifications" to "اطلاعات"),
    "profile" to ("Profile" to "پروفائل"),
    "logout" to ("Log out" to "لاگ آؤٹ"),
    "send" to ("Send" to "بھیجیں"),
    "home" to ("Home" to "ہوم"),
    "loginSubtitle" to ("Sign in to consult verified doctors and check symptoms safely." to "مصدقہ ڈاکٹروں سے مشورہ کرنے اور محفوظ طریقے سے علامات کی جانچ کے لیے لاگ ان کریں۔"),
    "createPatientAccount" to ("Create Patient Account" to "مریض کا اکاؤنٹ بنائیں"),
    "doctorPortal" to ("Doctor Portal / Registration" to "ڈاکٹر پورٹل / رجسٹریشن"),
    "createAccount" to ("Create Account" to "اکاؤنٹ بنائیں"),
    "registerSubtitle" to ("Join DocWise for telemedicine, reports, and specialist guidance." to "ٹیلی میডিসن، رپورٹس اور ماہرانہ رہنمائی کے لیے ڈاکس وائز میں شامل ہوں۔"),
    "alreadyHaveAccount" to ("Already have an account? Log In" to "پہلے سے اکاؤنٹ ہے؟ لاگ ان کریں"),
    "resetPassword" to ("Reset Password" to "پاسورڈ ری سیٹ کریں"),
    "forgotSubtitle" to ("We'll send an OTP verification code to your email." to "ہم آپ کے ای میل پر او ٹی پی تصدیقی کوڈ بھیجیں گے۔"),
    "registeredEmail" to ("Your Registered Email" to "آپ کا رجسٹرڈ ای میل"),
    "sendCode" to ("Send Verification Code" to "تصدیقی کوڈ بھیجیں"),
    "otpCode" to ("6-Digit Verification Code" to "6 ہندسوں کا تصدیقی کوڈ"),
    "verifyCode" to ("Verify Code" to "کوڈ کی تصدیق کریں"),
    "newPassword" to ("New Password (8+ characters)" to "نیا پاسورڈ (8+ حروف)"),
    "updatePassword" to ("Update Password" to "پاسورڈ اپ ڈیٹ کریں"),
    "backToLogin" to ("Back to Login" to "لاگ ان کی طرف واپس"),
    "doctorRegistration" to ("Doctor Registration" to "ڈاکٹر رجسٹریشن"),
    "doctorRegSubtitle" to ("Join the DocWise PMDC-verified clinical network." to "ڈاکس وائز پی ایم ڈی سی سے تصدیق شدہ کلینیکل نیٹ ورک میں شامل ہوں۔"),
    "drFullName" to ("Full Name (with Dr. prefix)" to "پورا نام (ڈاکٹر کے ساتھ)"),
    "officialEmail" to ("Official Email" to "آفیشل ای میل"),
    "pmdcNum" to ("PMDC Registration #" to "پی ایم ڈی سی رجسٹریشن نمبر"),
    "qualifications" to ("Qualifications" to "تعلیمی قابلیت"),
    "expYears" to ("Years of Experience" to "تجربے کے سال"),
    "feePkr" to ("Consultation Fee (PKR)" to "معائنہ فیس (روپے)"),
    "clinicAddress" to ("Clinic / Hospital Address" to "کلینک / اسپتال کا پتہ"),
    "primarySpecialty" to ("PRIMARY SPECIALTY" to "بنیادی اسپیشلٹی"),
    "gender" to ("GENDER" to "جینڈر"),
    "consultationLanguages" to ("CONSULTATION LANGUAGES" to "مشورے کی زبانیں"),
    "setLocationPin" to ("📍 Set Current Location as Clinic Pin" to "موجودہ مقام کو کلینک پن کے طور پر سیٹ کریں"),
    "submitPmdc" to ("Submit for PMDC Verification" to "پی ایم ڈی سی تصدیق کے لیے جمع کروائیں"),
    "alreadyRegisteredLogin" to ("Already Registered? Log In" to "پہلے سے رجسٹرڈ ہیں؟ لاگ ان کریں"),
    "fieldRequired" to ("This field is required" to "یہ خانہ ضروری ہے"),
    "male" to ("Male" to "مرد"),
    "female" to ("Female" to "عورت"),
    "disclaimer" to (
        "DocWise helps you choose a type of doctor. It does not diagnose or prescribe. In an emergency call 1122." to
            "ڈاکس وائز صرف ڈاکٹر کی قسم چننے میں مدد کرتا ہے۔ یہ تشخیص یا دوا تجویز نہیں کرتا۔ ایمرجنسی میں 1122 پر کال کریں۔"
        ),
)

fun t(k: String): String = D[k]?.let { if (Session.lang == "ur") it.second else it.first } ?: k

// ───────────── Dates (Pakistan time for schedules) ─────────────
val PKT: ZoneId = ZoneId.of("Asia/Karachi")
private val LOC = Locale.forLanguageTag("en-PK")
private val F_DT = DateTimeFormatter.ofPattern("EEE, d MMM, HH:mm", LOC)
private val F_D = DateTimeFormatter.ofPattern("d MMM yyyy", LOC)
private val F_ISO = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC)
fun inst(s: String): Instant? = runCatching { Instant.parse(s) }.getOrNull()
fun fmt(s: String): String = inst(s)?.atZone(ZoneId.systemDefault())?.format(F_DT) ?: s
fun fmtDate(s: String): String = inst(s)?.atZone(ZoneId.systemDefault())?.format(F_D) ?: s
fun isoMs(i: Instant): String = F_ISO.format(i)

// ───────────── UI plumbing: toasts, confirm dialogs, async helpers ─────────────
class ConfirmReq(val title: String, val msg: String, val yes: String, val danger: Boolean, val onYes: () -> Unit)

object Ui {
    var confirm by mutableStateOf<ConfirmReq?>(null)
    fun toast(msg: String) = Toast.makeText(Session.app, msg, Toast.LENGTH_LONG).show()
}

fun confirm(title: String, msg: String = "", yes: String = "Yes", danger: Boolean = false, onYes: () -> Unit) {
    Ui.confirm = ConfirmReq(title, msg, yes, danger, onYes)
}

/** Launch a call; API errors become a toast, and [busy] is switched on/off around it. */
fun CoroutineScope.go(busy: MutableState<Boolean>? = null, block: suspend () -> Unit): Job = launch {
    busy?.value = true
    try { block() }
    catch (e: CancellationException) { throw e }
    catch (e: ApiError) { Ui.toast(e.message) }
    catch (e: Exception) { Ui.toast("Something went wrong") }
    finally { busy?.value = false }
}

/** Runs [block] every time the screen comes back to the foreground (the old useFocusEffect). */
@Composable
fun OnResume(block: suspend () -> Unit) {
    val scope = rememberCoroutineScope()
    val cur = rememberUpdatedState(block)
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { scope.go { cur.value() } }
}

// ───────────── Device helpers ─────────────
fun dial(ctx: Context, phone: String) =
    ctx.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + phone.filter { it.isDigit() || it == '+' })))

fun openUrl(ctx: Context, url: String) =
    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }.onFailure { Ui.toast("No app can open this") }

fun nameOf(ctx: Context, u: Uri): String =
    ctx.contentResolver.query(u, null, null, null, null)?.use { c ->
        val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        if (i >= 0 && c.moveToFirst()) c.getString(i) else null
    } ?: "file"

@SuppressLint("MissingPermission")
suspend fun currentLoc(ctx: Context): Pair<Double, Double>? = suspendCancellableCoroutine { c ->
    LocationServices.getFusedLocationProviderClient(ctx)
        .getCurrentLocation(Priority.PRIORITY_BALANCED_POWER_ACCURACY, null)
        .addOnSuccessListener { l -> c.resume(l?.let { it.latitude to it.longitude }) }
        .addOnFailureListener { c.resume(null) }
}

/** Returns a function that asks for location permission (if needed) and then reports the position. */
@Composable
fun rememberLocator(onLoc: (Double, Double) -> Unit): () -> Unit {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val cb = rememberUpdatedState(onLoc)
    val fetch: () -> Unit = { scope.launch { currentLoc(ctx)?.let { cb.value(it.first, it.second) } } }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) fetch() }
    return {
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) fetch()
        else ask.launch(Manifest.permission.ACCESS_FINE_LOCATION)
    }
}
