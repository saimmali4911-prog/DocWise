package pk.docwise.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.Text
import kotlinx.serialization.json.JsonElement

@Composable
fun BrandHeader(subtitle: String? = null) {
    Column(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(68.dp).clip(RoundedCornerShape(22.dp)).background(C.primary), contentAlignment = Alignment.Center) {
            Text("🩺", fontSize = 32.sp)
        }
        Spacer(Modifier.height(14.dp))
        Text("DocWise", color = C.text, fontSize = 28.sp, fontWeight = FontWeight.Black)
        Text("HEALTHCARE NAVIGATION", color = C.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.5.sp)
        if (subtitle != null) T(subtitle, muted = true, align = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
    }
}

@Composable
fun Onboarding() {
    val nav = LocalNav.current
    var lang by remember { mutableStateOf(Session.lang) }
    Screen {
        BrandHeader(t("tagline"))
        Panel {
            T("Select Language / زبان منتخب کریں", bold = true, modifier = Modifier.padding(bottom = 12.dp))
            Chips { listOf("en" to "English", "ur" to "اردو").forEach { (k, l) -> Chip(l, lang == k) { lang = k; Session.setLang(k) } } }
        }
        Btn("Continue in ${if (lang == "ur") "اردو" else "English"} →") {
            Session.setLang(lang); nav.navigate("login") { popUpTo("onboarding") { inclusive = true } }
        }
        Disclaimer()
    }
}

@Composable
fun Login() {
    val nav = LocalNav.current; val scope = rememberCoroutineScope()
    var email by remember { mutableStateOf("") }; var pw by remember { mutableStateOf("") }
    var tried by remember { mutableStateOf(false) }; val busy = remember { mutableStateOf(false) }
    val required = t("fieldRequired")
    Screen {
        BrandHeader(t("loginSubtitle"))
        Panel {
            Field(t("email"), email, { email = it }, keyboard = KeyboardType.Email, placeholder = "name@example.com", error = if (tried && email.isBlank()) required else null)
            Field(t("password"), pw, { pw = it }, password = true, placeholder = "••••••••", error = if (tried && pw.isEmpty()) required else null)
            Box(Modifier.fillMaxWidth().padding(bottom = 12.dp), contentAlignment = Alignment.CenterEnd) {
                T(t("forgot"), color = C.primary, bold = true, size = 13, modifier = Modifier.clickable { nav.navigate("forgot") })
            }
            Btn(t("login"), loading = busy.value) {
                tried = true
                if (email.isNotBlank() && pw.isNotEmpty()) scope.go(busy) {
                    val r = Api.post("/auth/login", mapOf("email" to email.trim(), "password" to pw))
                    Session.setAuth(r["token"].s, r["user"])
                }
            }
        }
        Btn("${t("createPatientAccount")} · ${t("register")}", kind = "ghost") { nav.navigate("register") }
        Btn("🩺 ${t("doctorPortal")}", kind = "ghost") { nav.navigate("doctorRegister") }
        Disclaimer()
    }
}

@Composable
fun Register() {
    val nav = LocalNav.current; val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }; var email by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }; var pw by remember { mutableStateOf("") }
    var tried by remember { mutableStateOf(false) }; val busy = remember { mutableStateOf(false) }
    val required = t("fieldRequired")
    val nameErr = when { name.isBlank() -> required; !Regex("^[\\p{L}\\s]+$").matches(name) -> "Letters and spaces only (no numbers or special symbols)"; else -> null }
    val emailErr = if (email.isBlank()) required else null
    val phoneErr = if (phone.isNotEmpty() && !Regex("^\\d{1,11}$").matches(phone)) "Numbers only (maximum 11 digits)" else null
    val pwErr = when { pw.isEmpty() -> required; pw.length < 8 -> "Password must be at least 8 characters"; else -> null }
    Screen {
        H(t("createAccount"), TextAlign.Center)
        T(t("registerSubtitle"), muted = true, align = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(bottom = 20.dp))
        Panel {
            Field(t("name"), name, { name = it }, placeholder = "e.g. Ali Khan", error = if (tried) nameErr else null)
            Field(t("email"), email, { email = it }, keyboard = KeyboardType.Email, placeholder = "name@example.com", error = if (tried) emailErr else null)
            Field("${t("phone")} (Optional)", phone, { phone = it }, keyboard = KeyboardType.Phone, maxLen = 11, placeholder = "03001234567", error = if (tried) phoneErr else null)
            Field("${t("password")} (8+ chars)", pw, { pw = it }, password = true, placeholder = "••••••••", error = if (tried) pwErr else null)
            Btn(t("register"), loading = busy.value) {
                tried = true
                if (listOf(nameErr, emailErr, phoneErr, pwErr).all { it == null }) scope.go(busy) {
                    val r = Api.post("/auth/register", o("name" to name.trim(), "email" to email.trim(), "phone" to phone.ifEmpty { null }, "password" to pw, "language" to Session.lang))
                    Session.setAuth(r["token"].s, r["user"])
                }
            }
        }
        Btn(t("alreadyHaveAccount"), kind = "ghost") { nav.navigate("login") { popUpTo("login") { inclusive = true } } }
        Disclaimer()
    }
}

@Composable
fun Forgot() {
    val nav = LocalNav.current; val scope = rememberCoroutineScope()
    var step by remember { mutableIntStateOf(1) }
    var email by remember { mutableStateOf("") }; var code by remember { mutableStateOf("") }; var pw by remember { mutableStateOf("") }
    val busy = remember { mutableStateOf(false) }
    Screen {
        H(t("resetPassword"), TextAlign.Center)
        T(t("forgotSubtitle"), muted = true, align = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(bottom = 20.dp))
        Panel {
            when (step) {
                1 -> {
                    Field(t("registeredEmail"), email, { email = it }, keyboard = KeyboardType.Email, placeholder = "name@example.com")
                    Btn(t("sendCode"), loading = busy.value) { scope.go(busy) { Api.post("/auth/forgot-password", mapOf("email" to email.trim())); step = 2 } }
                }
                2 -> {
                    Field(t("otpCode"), code, { code = it }, keyboard = KeyboardType.NumberPassword, maxLen = 6, placeholder = "123456")
                    Btn(t("verifyCode"), loading = busy.value) { scope.go(busy) { Api.post("/auth/verify-otp", mapOf("email" to email.trim(), "code" to code)); step = 3 } }
                }
                else -> {
                    Field(t("newPassword"), pw, { pw = it }, password = true, placeholder = "••••••••")
                    Btn(t("updatePassword"), loading = busy.value) {
                        scope.go(busy) {
                            Api.post("/auth/reset-password", mapOf("email" to email.trim(), "code" to code, "newPassword" to pw))
                            Ui.toast("Password updated successfully"); nav.popBackStack()
                        }
                    }
                }
            }
        }
        Btn(t("backToLogin"), kind = "ghost") { nav.popBackStack() }
    }
}

@Composable
fun DoctorRegister() {
    val nav = LocalNav.current; val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }; var email by remember { mutableStateOf("") }; var pw by remember { mutableStateOf("") }
    var pmdc by remember { mutableStateOf("") }; var quals by remember { mutableStateOf("") }; var exp by remember { mutableStateOf("0") }
    var fee by remember { mutableStateOf("") }; var addr by remember { mutableStateOf("") }
    var specs by remember { mutableStateOf<List<JsonElement>>(emptyList()) }; var sid by remember { mutableStateOf("") }
    var gender by remember { mutableStateOf("male") }; val langs = remember { mutableStateListOf("Urdu") }
    var loc by remember { mutableStateOf(31.5204 to 74.3587) } // Lahore centre
    var tried by remember { mutableStateOf(false) }; val busy = remember { mutableStateOf(false) }
    val required = t("fieldRequired")
    val locate = rememberLocator { la, ln -> loc = la to ln; Ui.toast("Clinic GPS location captured.") }
    LaunchedEffect(Unit) { quiet { specs = Api.get("/doctors/specialties").list } }
    val nameErr = when { name.isBlank() -> required; !Regex("^[\\p{L}\\s.]+$").matches(name) -> "Letters and spaces only (no numbers or symbols)"; else -> null }
    val pwErr = when { pw.isEmpty() -> required; pw.length < 8 -> "Password must be at least 8 characters"; else -> null }
    Screen {
        H(t("doctorRegistration"), TextAlign.Center)
        T(t("doctorRegSubtitle"), muted = true, align = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(bottom = 20.dp))
        Panel {
            Field(t("drFullName"), name, { name = it }, placeholder = "Dr. Sara Khan", error = if (tried) nameErr else null)
            Field(t("officialEmail"), email, { email = it }, keyboard = KeyboardType.Email, placeholder = "dr.sara@example.com", error = if (tried && email.isBlank()) required else null)
            Field("${t("password")} (8+ chars)", pw, { pw = it }, password = true, placeholder = "••••••••", error = if (tried) pwErr else null)
            Field(t("pmdcNum"), pmdc, { pmdc = it }, placeholder = "12345-P", error = if (tried && pmdc.isBlank()) required else null)
            Field(t("qualifications"), quals, { quals = it }, placeholder = "MBBS, FCPS", error = if (tried && quals.isBlank()) required else null)
            Field(t("expYears"), exp, { exp = it }, keyboard = KeyboardType.Number, placeholder = "5")
            Field(t("feePkr"), fee, { fee = it }, keyboard = KeyboardType.Number, placeholder = "2000", error = if (tried && fee.isBlank()) required else null)
            Field(t("clinicAddress"), addr, { addr = it }, placeholder = "Gulberg, Lahore", error = if (tried && addr.isBlank()) required else null)
            Label(t("primarySpecialty"))
            Chips { specs.forEach { s -> Chip(s["name"].s, sid == s["id"].s) { sid = s["id"].s } } }
            Label(t("gender"))
            Chips { listOf("male" to t("male"), "female" to t("female")).forEach { (g, gl) -> Chip(gl, gender == g) { gender = g } } }
            Label(t("consultationLanguages"))
            Chips { listOf("Urdu", "English", "Punjabi").forEach { l -> Chip(l, l in langs) { if (l in langs) langs.remove(l) else langs.add(l) } } }
            Btn(t("setLocationPin"), kind = "ghost") { locate() }
            Btn(t("submitPmdc"), loading = busy.value) {
                tried = true
                if (sid.isEmpty()) { Ui.toast("Please select your primary specialty."); return@Btn }
                if (nameErr != null || pwErr != null || listOf(email, pmdc, quals, fee, addr).any { it.isBlank() }) return@Btn
                scope.go(busy) {
                    Api.post("/doctors/register", mapOf(
                        "name" to name.trim(), "email" to email.trim(), "password" to pw, "pmdcNumber" to pmdc.trim(),
                        "qualifications" to quals.trim(), "experienceYears" to (exp.toIntOrNull() ?: 0), "fee" to (fee.toIntOrNull() ?: 0),
                        "clinicAddress" to addr.trim(), "specialtyId" to sid, "gender" to gender, "languages" to langs.toList(),
                        "lat" to loc.first, "lng" to loc.second,
                    ))
                    Ui.toast("Application submitted. An administrator will verify your credentials before your profile is public.")
                    nav.navigate("login") { popUpTo("login") { inclusive = true } }
                }
            }
        }
        Btn(t("alreadyRegisteredLogin"), kind = "ghost") { nav.navigate("login") { popUpTo("login") { inclusive = true } } }
        Disclaimer()
    }
}
