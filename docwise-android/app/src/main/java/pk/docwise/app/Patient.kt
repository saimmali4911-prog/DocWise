@file:OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@file:Suppress("DEPRECATION")

package pk.docwise.app

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.view.ViewGroup
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import java.io.File

// ───────────── Home ─────────────
@Composable
fun Home() {
    val nav = LocalNav.current
    var unread by remember { mutableIntStateOf(0) }; var ann by remember { mutableStateOf("") }
    OnResume {
        quiet { unread = Api.get("/notifications").list.count { !it["read"].b } }
        quiet { ann = Api.get("/settings/public")["announcement"].s }
    }
    Screen {
        H("${t("hello")}, ${Session.user?.name ?: ""}")
        if (ann.isNotEmpty()) Panel(border = C.primary) { T("📢 $ann") }
        Panel {
            T(t("tagline"), modifier = Modifier.padding(bottom = 8.dp))
            Btn("💬 " + t("describe")) { nav.navigate("aichat") }
        }
        Btn("🔎 " + t("find"), kind = "ghost") { nav.navigate("doctors") }
        Btn("📄 " + t("reports"), kind = "ghost") { Args.tab = 2 }
        Btn("💊 Prescriptions", kind = "ghost") { nav.navigate("prescriptions") }
        Btn("👪 " + t("family"), kind = "ghost") { nav.navigate("family") }
        Btn("🔔 ${t("notif")}${if (unread > 0) " ($unread)" else ""}", kind = "ghost") { nav.navigate("notifications") }
        Disclaimer()
    }
}

// ───────────── AI symptom chat (text + voice) ─────────────
@Composable
fun AIChat() {
    val nav = LocalNav.current; val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    val msgs = remember { mutableStateListOf<Pair<String, String>>() }
    var input by remember { mutableStateOf("") }; var sid by remember { mutableStateOf<String?>(null) }
    val busy = remember { mutableStateOf(false) }
    var emergency by remember { mutableStateOf(false) }; var eType by remember { mutableStateOf("") }
    var resources by remember { mutableStateOf<List<JsonElement>>(emptyList()) }
    var spec by remember { mutableStateOf<JsonElement?>(null) }; var reason by remember { mutableStateOf("") }
    var recorder by remember { mutableStateOf<MediaRecorder?>(null) }
    val recFile = remember { File(ctx.cacheDir, "voice.m4a") }

    fun send() {
        val m = input.trim(); if (m.isEmpty() || busy.value) return
        input = ""; msgs.add("user" to m)
        scope.go(busy) {
            val r = Api.post("/ai/symptom-chat", o("sessionId" to sid, "message" to m))
            sid = r["sessionId"].s; msgs.add("ai" to r["reply"].s)
            if (r["emergency"].b) { emergency = true; eType = r["emergencyType"].s; resources = r["resources"].list }
            if (r["done"].b && r["specialty"].has) { spec = r["specialty"]; reason = r["reason"].s }
        }
    }
    fun startRec() {
        runCatching {
            val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(ctx) else MediaRecorder()
            r.setAudioSource(MediaRecorder.AudioSource.MIC); r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC); r.setOutputFile(recFile.absolutePath)
            r.prepare(); r.start(); recorder = r
        }.onFailure { Ui.toast("Could not start recording") }
    }
    fun stopRec() {
        val r = recorder ?: return; recorder = null
        runCatching { r.stop() }; r.release()
        scope.go(busy) { input = Api.upload("/ai/transcribe", ctx, "audio", Uri.fromFile(recFile), "v.m4a", "audio/mp4")["text"].s }
    }
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) startRec() }
    fun mic() {
        if (recorder != null) stopRec()
        else if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) startRec()
        else perm.launch(Manifest.permission.RECORD_AUDIO)
    }

    Column(Modifier.fillMaxSize().background(C.bg).imePadding()) {
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { Panel { T("Tell me what's bothering you in Urdu or English — e.g. \"I have had a severe headache since yesterday\". You can also type in Urdu.", muted = true) } }
            items(msgs.size) { i ->
                val (role, text) = msgs[i]; val me = role == "user"; val shape = RoundedCornerShape(14.dp)
                Box(Modifier.fillMaxWidth(), contentAlignment = if (me) Alignment.CenterEnd else Alignment.CenterStart) {
                    Box(Modifier.widthIn(max = 300.dp).clip(shape).background(if (me) C.primary else C.card).border(1.dp, C.line, shape).padding(12.dp)) {
                        T(text, color = if (me) Color.White else C.text)
                    }
                }
            }
            item {
                if (busy.value) Spinner(Modifier.fillMaxWidth().padding(8.dp))
                if (emergency) {
                    if (eType == "self_harm" && resources.isNotEmpty()) Panel(border = C.danger, bg = C.dangerBg) {
                        T("💛 Support is available right now", color = C.danger, bold = true, modifier = Modifier.padding(bottom = 6.dp))
                        resources.forEach { res ->
                            Column(Modifier.padding(top = 8.dp)) {
                                T("${res["name"].s} (${res["phone"].s})", bold = true)
                                T(res["description"].s, muted = true, size = 12)
                                Btn("📞 Call ${res["phone"].s}", kind = "ghost") { dial(ctx, res["phone"].s) }
                            }
                        }
                    } else Panel(border = C.danger, bg = C.dangerBg) { T("🚨 Call 1122 or go to the nearest emergency room now.", color = C.danger, bold = true) }
                }
                val sp = spec
                if (sp != null && !emergency) Panel {
                    T("Suggested specialist: ${sp["name"].s}", bold = true)
                    if (reason.isNotEmpty()) T(reason, muted = true)
                    T("This is a suggestion for professional evaluation, not a diagnosis.", muted = true, size = 12, modifier = Modifier.padding(vertical = 6.dp))
                    Btn("Find ${sp["name"].s} doctors") { nav.navigate("doctors?sid=${sp["id"].s}") }
                }
                Disclaimer()
            }
        }
        if (!emergency) Row(Modifier.fillMaxWidth().background(C.card).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                input, { input = it }, Modifier.weight(1f), maxLines = 4, placeholder = { Text("...") },
                colors = OutlinedTextFieldDefaults.colors(focusedTextColor = C.text, unfocusedTextColor = C.text, unfocusedBorderColor = C.line),
            )
            TextButton(onClick = { mic() }) { Text(if (recorder != null) "⏹️" else "🎤", fontSize = 24.sp) }
            TextButton(onClick = { send() }) { Text(t("send"), color = C.primary, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold) }
        }
    }
}

// ───────────── Doctor search ─────────────
@Composable
fun Doctors(initialSpec: String?) {
    val nav = LocalNav.current
    var specs by remember { mutableStateOf<List<JsonElement>>(emptyList()) }
    var sid by remember { mutableStateOf(initialSpec) }; var gender by remember { mutableStateOf<String?>(null) }
    var lang by remember { mutableStateOf<String?>(null) }; var pos by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    var q by remember { mutableStateOf("") }; var dq by remember { mutableStateOf("") }; var maxFee by remember { mutableStateOf<Int?>(null) }
    var docs by remember { mutableStateOf<List<JsonElement>>(emptyList()) }; var loading by remember { mutableStateOf(true) }
    val cmp = remember { mutableStateListOf<JsonElement>() }; var show by remember { mutableStateOf(false) }
    val locate = rememberLocator { la, ln -> pos = la to ln }

    LaunchedEffect(Unit) { quiet { specs = Api.get("/doctors/specialties").list }; locate() }
    LaunchedEffect(q) { delay(400); dq = q.trim() }
    LaunchedEffect(sid, gender, lang, pos, maxFee, dq) {
        loading = true
        try {
            docs = Api.get("/doctors", mapOf("specialtyId" to sid, "gender" to gender, "language" to lang, "maxFee" to maxFee, "q" to dq.ifEmpty { null }, "lat" to pos?.first, "lng" to pos?.second))["data"].list
        } catch (e: ApiError) { Ui.toast(e.message) }
        loading = false
    }
    fun toggle(d: JsonElement) {
        val ex = cmp.firstOrNull { it["id"].s == d["id"].s }
        if (ex != null) cmp.remove(ex) else if (cmp.size < 2) cmp.add(d)
    }

    LazyColumn(Modifier.fillMaxSize().background(C.bg), contentPadding = PaddingValues(12.dp)) {
        item {
            Field("Search by doctor name", q, { q = it })
            T("Maximum fee", muted = true)
            Chips { listOf<Pair<Int?, String>>(null to "Any", 1000 to "Up to Rs 1,000", 2000 to "Up to 2,000", 3000 to "Up to 3,000").forEach { (k, l) -> Chip(l, maxFee == k) { maxFee = k } } }
            Chips {
                Chip("All", sid == null) { sid = null }
                specs.forEach { s -> Chip(s["name"].s, sid == s["id"].s) { sid = s["id"].s } }
            }
            Chips {
                listOf("male", "female").forEach { g -> Chip(g, gender == g) { gender = if (gender == g) null else g } }
                listOf("Urdu", "English", "Punjabi").forEach { l -> Chip(l, lang == l) { lang = if (lang == l) null else l } }
            }
            Btn("🗺️ Show these doctors on a map", kind = "ghost") { Args.mapDoctors = docs; Args.mapPos = pos; nav.navigate("map") }
            if (cmp.size == 2) Btn("Compare selected doctors") { show = true }
        }
        if (loading) item { Spinner() }
        else if (docs.isEmpty()) item { T("No verified doctors found for these filters yet.", muted = true, align = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(30.dp)) }
        else items(docs, key = { it["id"].s }) { d ->
            Panel {
                Row(Modifier.padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Avatar(d)
                    Column(Modifier.weight(1f).padding(start = 10.dp)) {
                        T(d["user"]["name"].s, bold = true, size = 17)
                        val extra = d["extraSpecialties"].list.joinToString("") { ", " + it["specialty"]["name"].s }
                        T("${d["specialty"]["name"].s}$extra · ${d["experienceYears"].i} yrs", muted = true)
                        T(d["qualifications"].s, muted = true)
                    }
                }
                T("✔ PMDC verified${if (d["isSponsored"].b) "   ·   Sponsored listing" else ""}", color = C.ok, bold = true)
                if (d["rating"]["count"].i > 0) T("⭐ ${"%.1f".format(d["rating"]["average"].d ?: 0.0)} (${d["rating"]["count"].i} reviews)")
                T("Rs ${d["fee"].s} · ${d["clinicAddress"].s}${d["distanceKm"].d?.let { " · ${d["distanceKm"].s} km" } ?: ""}")
                T(d["languages"].list.joinToString(", ") { it.s }, muted = true)
                T(if (d["slots"][0].has) "Next: " + fmt(d["slots"][0]["startsAt"].s) else "No upcoming slots", muted = true)
                Row {
                    Box(Modifier.weight(1f)) { Btn("View & book") { nav.navigate("doctor/${d["id"].s}") } }
                    Spacer(Modifier.width(8.dp))
                    Box(Modifier.weight(1f)) { Btn(if (cmp.any { it["id"].s == d["id"].s }) "✓ Compare" else "Compare", kind = "ghost") { toggle(d) } }
                }
            }
        }
    }
    if (show && cmp.size == 2) AlertDialog(
        onDismissRequest = { show = false },
        confirmButton = { TextButton(onClick = { show = false }) { Text("Close") } },
        title = { Text("Comparison") },
        text = {
            Column {
                val rows: List<Pair<String, (JsonElement) -> String>> = listOf(
                    "Name" to { d: JsonElement -> d["user"]["name"].s }, "Specialty" to { d: JsonElement -> d["specialty"]["name"].s },
                    "Rating" to { d: JsonElement -> if (d["rating"]["count"].i > 0) "${"%.1f".format(d["rating"]["average"].d ?: 0.0)} (${d["rating"]["count"].i})" else "-" },
                    "Fee" to { d: JsonElement -> "Rs " + d["fee"].s }, "Experience" to { d: JsonElement -> d["experienceYears"].s + " yrs" },
                    "Distance" to { d: JsonElement -> if (d["distanceKm"].has) d["distanceKm"].s + " km" else "-" },
                    "Languages" to { d: JsonElement -> d["languages"].list.joinToString(", ") { it.s } },
                    "Next slot" to { d: JsonElement -> if (d["slots"][0].has) fmt(d["slots"][0]["startsAt"].s) else "-" },
                )
                rows.forEach { (k, f) ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                        T(k, muted = true, size = 13, modifier = Modifier.width(72.dp))
                        cmp.forEach { d -> T(f(d), size = 13, modifier = Modifier.weight(1f)) }
                    }
                }
            }
        },
    )
}

// ───────────── Doctor profile + booking ─────────────
@Composable
fun DoctorProfile(id: String) {
    val nav = LocalNav.current; val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    var d by remember { mutableStateOf<JsonElement?>(null) }; var rv by remember { mutableStateOf<JsonElement?>(null) }
    var fam by remember { mutableStateOf<List<JsonElement>>(emptyList()) }; var who by remember { mutableStateOf<String?>(null) }
    var slot by remember { mutableStateOf<String?>(null) }; var watching by remember { mutableStateOf(false) }
    var mode by remember { mutableStateOf("CLINIC") }; val busy = remember { mutableStateOf(false) }; var done by remember { mutableStateOf<JsonElement?>(null) }
    LaunchedEffect(Unit) {
        quiet { fam = Api.get("/family").list }
        quiet { watching = Api.get("/doctors/$id/watch")["watching"].b }
        quiet { rv = Api.get("/doctors/$id/reviews") }
        try { d = Api.get("/doctors/$id") } catch (e: ApiError) { Ui.toast(e.message) }
    }
    val doc = d ?: return Spinner()
    val booked = done
    if (booked != null) {
        Screen {
            H(if (booked["status"].s == "PENDING") "⏳ Request sent" else "✅ Appointment confirmed")
            Panel {
                T(doc["user"]["name"].s, bold = true); T(fmt(booked["startsAt"].s))
                if (booked["status"].s == "PENDING") T("The doctor will accept or decline shortly. You will be notified.", muted = true)
                T(if (booked["mode"].s == "ONLINE") "Online consultation — join from Appointments 15 minutes before." else "In-clinic: " + doc["clinicAddress"].s, muted = true)
            }
            Btn("View appointments") { Args.tab = 1; nav.popBackStack("main", false) }
        }
        return
    }
    fun book() = scope.go(busy) {
        try { done = Api.post("/appointments", o("doctorId" to doc["id"].s, "startsAt" to slot, "mode" to mode, "familyProfileId" to who)) }
        catch (e: ApiError) { Ui.toast(e.message); d = Api.get("/doctors/$id"); slot = null }
    }
    Screen {
        Row(verticalAlignment = Alignment.CenterVertically) { Avatar(doc, 72); Column(Modifier.padding(start = 12.dp)) { H(doc["user"]["name"].s) } }
        val extra = doc["extraSpecialties"].list.joinToString("") { ", " + it["specialty"]["name"].s }
        T("${doc["specialty"]["name"].s}$extra · ${doc["qualifications"].s}", muted = true)
        if (doc["bio"].s.isNotEmpty()) T(doc["bio"].s, modifier = Modifier.padding(top = 6.dp))
        T("✔ PMDC verified", color = C.ok, bold = true, modifier = Modifier.padding(vertical = 4.dp))
        T("Rs ${doc["fee"].s} · ${doc["experienceYears"].s} yrs · ${doc["languages"].list.joinToString(", ") { it.s }}")
        T(doc["clinicAddress"].s, muted = true)
        Btn("📍 Directions in Google Maps", kind = "ghost") { openUrl(ctx, "https://www.google.com/maps/dir/?api=1&destination=${doc["lat"].s},${doc["lng"].s}") }
        rv?.let { T("⭐ ${it["average"].d?.let { a -> "%.1f".format(a) } ?: "No ratings yet"} (${it["count"].i} reviews)", modifier = Modifier.padding(vertical = 6.dp)) }
        Btn(if (watching) "🔔 You will be told about new slots (tap to stop)" else "🔔 Notify me when new slots open", kind = "ghost") {
            scope.go { val v = !watching; Api.put("/doctors/$id/watch", mapOf("watching" to v)); watching = v }
        }
        H("Book")
        if (fam.isNotEmpty()) {
            T("Booking for", muted = true)
            Chips { Chip("Myself", who == null) { who = null }; fam.forEach { f -> Chip(f["name"].s, who == f["id"].s) { who = f["id"].s } } }
        }
        Chips { listOf("CLINIC", "ONLINE").forEach { m -> Chip(if (m == "CLINIC") "In-clinic" else "Online", mode == m) { mode = m } } }
        Chips {
            val slots = doc["slots"].list
            if (slots.isEmpty()) T("No available slots.", muted = true)
            slots.forEach { s -> Chip(fmt(s["startsAt"].s), slot == s["startsAt"].s) { slot = s["startsAt"].s } }
        }
        slot?.let { sl ->
            Panel { T("Review: ${who?.let { w -> "For ${fam.firstOrNull { it["id"].s == w }?.get("name")?.s} · " } ?: ""}${fmt(sl)} · ${if (mode == "CLINIC") "In-clinic" else "Online"} · Rs ${doc["fee"].s}") }
        }
        Btn("Confirm appointment", enabled = slot != null, loading = busy.value) { book() }
        val items = rv?.get("items")?.list ?: emptyList()
        if (items.isNotEmpty()) {
            H("Patient feedback")
            items.forEach { i -> Panel { T("⭐".repeat(i["rating"].i)); if (i["comment"].s.isNotEmpty()) T(i["comment"].s, muted = true) } }
        }
    }
}

// ───────────── Appointments ─────────────
@Composable
fun Appointments() {
    val nav = LocalNav.current; val scope = rememberCoroutineScope(); val role = Session.user?.role
    var list by remember { mutableStateOf<List<JsonElement>>(emptyList()) }; var loading by remember { mutableStateOf(true) }
    val load: suspend () -> Unit = { try { list = Api.get("/appointments").list } catch (e: ApiError) { Ui.toast(e.message) }; loading = false }
    OnResume(load)
    fun setStatus(id: String, status: String) = scope.go { Api.put("/appointments/$id/status", mapOf("status" to status)); load() }
    if (loading) { Spinner(); return }
    LazyColumn(Modifier.fillMaxSize().background(C.bg), contentPadding = PaddingValues(12.dp)) {
        if (list.isEmpty()) item { T("No appointments yet.", muted = true, align = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(30.dp)) }
        items(list, key = { it["id"].s }) { a ->
            val st = a["status"].s; val online = a["mode"].s == "ONLINE"
            Panel {
                T(if (role == "DOCTOR") a["patient"]["name"].s else a["doctor"]["user"]["name"].s, bold = true)
                T("${fmt(a["startsAt"].s)} · ${if (online) "Online" else "In-clinic"}")
                if (a["familyProfile"].has) T("For: ${a["familyProfile"]["name"].s} (${a["familyProfile"]["relation"].s})", muted = true)
                T(st, color = if (st == "CANCELLED") C.danger else C.ok, bold = true)
                val sum = a["consultation"]["doctorSummary"].s
                if (sum.isNotEmpty()) Panel(bg = C.chip, modifier = Modifier.padding(top = 6.dp)) { T("Doctor's visit summary", muted = true, size = 12); T(sum) }
                if (st == "CONFIRMED" && online) Btn("🎥 Join consultation") { nav.navigate("consult/${a["id"].s}") }
                if (role == "DOCTOR" && st == "PENDING") {
                    Btn("Accept request") { setStatus(a["id"].s, "CONFIRMED") }
                    Btn("Decline", kind = "danger") { setStatus(a["id"].s, "CANCELLED") }
                }
                if (role == "DOCTOR" && st == "CONFIRMED") Btn("Mark completed") { setStatus(a["id"].s, "COMPLETED") }
                if (role == "DOCTOR") Btn("Patient info & shared reports", kind = "ghost") { nav.navigate("sharedReports/${a["patient"]["id"].s}") }
                if (role == "DOCTOR" && (st == "CONFIRMED" || st == "COMPLETED")) {
                    Btn(if (sum.isNotEmpty()) "Edit visit summary" else "Write visit summary", kind = "ghost") { Args.summary = sum; nav.navigate("visitSummary/${a["id"].s}") }
                }
                if (role == "PATIENT" && st == "COMPLETED") Btn("⭐ Rate this visit", kind = "ghost") { nav.navigate("review/${a["id"].s}") }
                if (st == "CONFIRMED" || (st == "PENDING" && role == "PATIENT"))
                    Btn("Cancel", kind = "danger") { confirm("Cancel appointment?", yes = "Yes") { setStatus(a["id"].s, "CANCELLED") } }
            }
        }
    }
}

// ───────────── Video consultation (Jitsi in a WebView) ─────────────
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun Consult(id: String) {
    var url by remember { mutableStateOf<String?>(null) }; var audio by remember { mutableStateOf(false) }; var asked by remember { mutableStateOf(false) }
    val perms = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { asked = true }
    LaunchedEffect(Unit) {
        perms.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
        try { url = Api.get("/appointments/$id/room")["url"].s } catch (e: ApiError) { Ui.toast(e.message) }
    }
    val u = url
    if (u == null || !asked) { Spinner(); return }
    Column(Modifier.fillMaxSize()) {
        Btn(if (audio) "Switch to video" else "Audio only (poor connection)", kind = "ghost") { audio = !audio }
        key(audio) {
            AndroidView(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                factory = { c ->
                    WebView(c).apply {
                        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                        settings.javaScriptEnabled = true; settings.domStorageEnabled = true; settings.mediaPlaybackRequiresUserGesture = false
                        webViewClient = WebViewClient()
                        webChromeClient = object : WebChromeClient() { override fun onPermissionRequest(request: PermissionRequest) { request.grant(request.resources) } }
                        loadUrl(u + if (audio) "#config.startWithVideoMuted=true&config.startAudioOnly=true" else "")
                    }
                },
            )
        }
    }
}

@Composable
fun Review(appointmentId: String) {
    val nav = LocalNav.current; val scope = rememberCoroutineScope()
    var rating by remember { mutableIntStateOf(5) }; var a by remember { mutableStateOf(true) }; var b by remember { mutableStateOf(true) }; var c by remember { mutableStateOf(true) }
    var comment by remember { mutableStateOf("") }; val busy = remember { mutableStateOf(false) }
    Screen {
        H("Rate your visit")
        Row(Modifier.padding(bottom = 8.dp)) { (1..5).forEach { n -> Text(if (n <= rating) "⭐" else "☆", fontSize = 34.sp, modifier = Modifier.clickable { rating = n }) } }
        SwitchRow("Was your problem addressed?", checked = a) { a = it }
        SwitchRow("Did the doctor explain things clearly?", checked = b) { b = it }
        SwitchRow("Would you recommend this doctor?", checked = c) { c = it }
        Spacer(Modifier.height(10.dp))
        Field("Comments (optional)", comment, { comment = it }, multiline = true)
        Btn("Submit", loading = busy.value) {
            scope.go(busy) {
                Api.post("/reviews", o("appointmentId" to appointmentId, "rating" to rating, "problemAddressed" to a, "clearExplanation" to b, "recommend" to c, "comment" to comment.ifEmpty { null }))
                Ui.toast("Thank you for your feedback"); nav.popBackStack()
            }
        }
    }
}

// ───────────── Reports ─────────────
@Composable
fun Reports() {
    val nav = LocalNav.current; val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    var list by remember { mutableStateOf<List<JsonElement>>(emptyList()) }; var sl by remember { mutableStateOf(Session.lang) }
    var fam by remember { mutableStateOf<List<JsonElement>>(emptyList()) }; var who by remember { mutableStateOf<String?>(null) }
    var share by remember { mutableStateOf(false) }; val busy = remember { mutableStateOf(false) }
    val load: suspend () -> Unit = { list = Api.get("/reports").list }
    OnResume(load)
    LaunchedEffect(Unit) { quiet { fam = Api.get("/family").list } }
    LaunchedEffect(list) { if (list.any { it["summaryStatus"].s == "PENDING" }) { delay(5000); quiet(load) } }

    fun up(uri: Uri, name: String, mime: String) = scope.go(busy) {
        val f = buildMap { put("language", sl); put("share", share.toString()); who?.let { put("familyProfileId", it) } }
        Api.upload("/reports/upload", ctx, "file", uri, name, mime, f); load()
    }
    val docPick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> u?.let { up(it, nameOf(ctx, it), ctx.contentResolver.getType(it) ?: "application/pdf") } }
    val imgPick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { u -> u?.let { up(it, "report.jpg", ctx.contentResolver.getType(it) ?: "image/jpeg") } }
    val camUri = remember { FileProvider.getUriForFile(ctx, ctx.packageName + ".files", File(ctx.cacheDir, "cam.jpg")) }
    val cam = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> if (ok) up(camUri, "report.jpg", "image/jpeg") }
    val camPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) cam.launch(camUri) }

    Screen {
        Panel {
            T("Upload a report or prescription", bold = true)
            T("AI explains it in simple language. It never changes prescriptions.", muted = true)
            Spacer(Modifier.height(8.dp))
            Chips { listOf("en" to "English", "ur" to "اردو").forEach { (k, l) -> Chip(l, sl == k) { sl = k } } }
            if (fam.isNotEmpty()) {
                T("Report is for", muted = true)
                Chips { Chip("Myself", who == null) { who = null }; fam.forEach { f -> Chip(f["name"].s, who == f["id"].s) { who = f["id"].s } } }
            }
            SwitchRow("Share with my doctors", checked = share) { share = it }
            Btn("PDF / file", loading = busy.value) { docPick.launch(arrayOf("application/pdf", "image/*")) }
            Btn("Gallery photo", kind = "ghost") { imgPick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
            Btn("Camera", kind = "ghost") {
                if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) cam.launch(camUri)
                else camPerm.launch(Manifest.permission.CAMERA)
            }
        }
        list.forEach { r ->
            val rid = r["id"].s
            Panel {
                T(r["fileName"].s, bold = true); T(fmt(r["createdAt"].s), muted = true)
                if (r["familyProfile"].has) T("For: ${r["familyProfile"]["name"].s} (${r["familyProfile"]["relation"].s})", muted = true)
                T(if (r["summaryStatus"].s == "PENDING") "⏳ Summarizing… we will notify you when it is ready." else r["summary"].s.ifEmpty { "Summary unavailable." }, modifier = Modifier.padding(vertical = 6.dp))
                if (r["summaryStatus"].s == "FAILED") Btn("Retry summary", kind = "ghost") { scope.go { Api.post("/reports/$rid/summarize"); load() } }
                T("Summarize again in:", muted = true, size = 12)
                Chips {
                    listOf("en" to "English", "ur" to "اردو").forEach { (k, l) ->
                        Chip(l, r["summaryLang"].s == k) {
                            if (!(r["summaryLang"].s == k && r["summaryStatus"].s != "FAILED")) scope.go { Api.post("/ai/report-summary", mapOf("reportId" to rid, "language" to k)); load() }
                        }
                    }
                }
                SwitchRow("Shared with doctors", checked = r["sharedWithDoctors"].b) { v -> scope.go { Api.put("/reports/$rid/share", mapOf("share" to v)); load() } }
                if (fam.isNotEmpty()) {
                    T("Report is for:", muted = true, size = 12)
                    Chips {
                        Chip("Myself", !r["familyProfileId"].has) { scope.go { Api.put("/reports/$rid", mapOf("familyProfileId" to null)); load() } }
                        fam.forEach { f -> Chip(f["name"].s, r["familyProfileId"].s == f["id"].s) { scope.go { Api.put("/reports/$rid", mapOf("familyProfileId" to f["id"].s)); load() } } }
                    }
                }
                Btn("👁 View original file", kind = "ghost") { Args.file = Triple("/reports/$rid/file", r["fileName"].s, r["mimeType"].s); nav.navigate("file") }
                Btn("Delete", kind = "danger") { confirm("Delete report?", yes = "Delete", danger = true) { scope.go { Api.delete("/reports/$rid"); load() } } }
            }
        }
        Disclaimer()
    }
}

@Composable
fun SharedReports(patientId: String) {
    val nav = LocalNav.current
    var list by remember { mutableStateOf<List<JsonElement>>(emptyList()) }; var hp by remember { mutableStateOf<JsonElement?>(null) }
    LaunchedEffect(Unit) {
        try { list = Api.get("/reports/shared/$patientId").list } catch (e: ApiError) { Ui.toast(e.message) }
        quiet { hp = Api.get("/patients/$patientId/health-profile") }
    }
    Screen {
        H("Patient information")
        val h = hp
        if (h != null && h["shared"].b) {
            val age = inst(h["dateOfBirth"].s)?.let { java.time.Duration.between(it, java.time.Instant.now()).toDays() / 365 }
            Panel {
                T(listOfNotNull(age?.let { "Age $it" }, h["gender"].s.ifEmpty { null }, h["bloodGroup"].s.ifEmpty { null }?.let { "Blood group $it" }, h["city"].s.ifEmpty { null }).joinToString(" · ").ifEmpty { "No basic details" })
                if (h["allergies"].s.isNotEmpty()) T("Allergies: ${h["allergies"].s}", modifier = Modifier.padding(top = 6.dp))
                if (h["conditions"].s.isNotEmpty()) T("Conditions: ${h["conditions"].s}", modifier = Modifier.padding(top = 4.dp))
            }
        } else T("The patient has not shared their health profile.", muted = true, modifier = Modifier.padding(bottom = 8.dp))
        H("Shared reports")
        if (list.isEmpty()) T("No reports shared by this patient.", muted = true)
        list.forEach { r ->
            Panel {
                T(r["fileName"].s, bold = true)
                if (r["familyProfile"].has) T("For: ${r["familyProfile"]["name"].s} (${r["familyProfile"]["relation"].s})", muted = true)
                T(r["summary"].s.ifEmpty { "Summary not available yet." })
                Btn("👁 View original file", kind = "ghost") { Args.file = Triple("/reports/${r["id"].s}/file", r["fileName"].s, r["mimeType"].s); nav.navigate("file") }
            }
        }
    }
}

@Composable
fun HealthProfile() {
    val scope = rememberCoroutineScope(); val busy = remember { mutableStateOf(false) }
    val f = remember { mutableStateMapOf<String, String>() }; var share by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        try {
            val r = Api.get("/patients/health-profile")
            listOf("gender", "bloodGroup", "city", "allergies", "conditions", "emergencyContactName", "emergencyContactPhone").forEach { f[it] = r[it].s }
            f["dateOfBirth"] = r["dateOfBirth"].s.take(10); share = r["shareWithDoctors"].b
        } catch (e: ApiError) { Ui.toast(e.message) }
    }
    fun v(k: String) = f[k] ?: ""
    Screen {
        Field("Date of birth (YYYY-MM-DD)", v("dateOfBirth"), { f["dateOfBirth"] = it }, placeholder = "1990-05-20")
        Label("Gender"); Chips { listOf("male", "female", "other").forEach { g -> Chip(g, v("gender") == g) { f["gender"] = g } } }
        Label("Blood group"); Chips { listOf("A+", "A-", "B+", "B-", "AB+", "AB-", "O+", "O-").forEach { g -> Chip(g, v("bloodGroup") == g) { f["bloodGroup"] = g } } }
        Field("City", v("city"), { f["city"] = it })
        Field("Allergies", v("allergies"), { f["allergies"] = it }, multiline = true)
        Field("Long-term conditions", v("conditions"), { f["conditions"] = it }, multiline = true)
        Field("Emergency contact name", v("emergencyContactName"), { f["emergencyContactName"] = it })
        Field("Emergency contact phone", v("emergencyContactPhone"), { f["emergencyContactPhone"] = it }, keyboard = KeyboardType.Phone)
        Panel { SwitchRow("Share with my doctors", "Doctors you have an appointment with can see age, gender, blood group, city, allergies and conditions. Never your emergency contact.", share) { share = it } }
        Btn("Save", loading = busy.value) {
            scope.go(busy) {
                val body = o(
                    "gender" to v("gender").ifEmpty { null }, "bloodGroup" to v("bloodGroup").ifEmpty { null }, "city" to v("city"), "allergies" to v("allergies"),
                    "conditions" to v("conditions"), "emergencyContactName" to v("emergencyContactName"), "emergencyContactPhone" to v("emergencyContactPhone"),
                    "shareWithDoctors" to share, "dateOfBirth" to v("dateOfBirth").ifEmpty { null },
                )
                Api.put("/patients/health-profile", body); Ui.toast("Saved")
            }
        }
    }
}

// ───────────── Notifications ─────────────
private val CAT_NAMES = mapOf("appointments" to "Appointments", "medicine" to "Medicine", "reports" to "Reports", "followups" to "Follow-ups", "availability" to "Availability", "account" to "Account")

@Composable
fun Notifications() {
    val nav = LocalNav.current
    var list by remember { mutableStateOf<List<JsonElement>>(emptyList()) }; var cat by remember { mutableStateOf<String?>(null) }
    OnResume { list = Api.get("/notifications").list; quiet { Api.put("/notifications/read-all") } }
    val shown = if (cat == null) list else list.filter { it["category"].s == cat }
    Screen {
        Chips { Chip("All", cat == null) { cat = null }; CAT_NAMES.keys.filter { k -> list.any { it["category"].s == k } }.forEach { k -> Chip(CAT_NAMES[k]!!, cat == k) { cat = k } } }
        Btn("⚙️ Notification settings", kind = "ghost") { nav.navigate("notifSettings") }
        if (shown.isEmpty()) T("Nothing yet.", muted = true)
        shown.forEach { n ->
            Panel(border = if (n["read"].b) null else C.primary) {
                T((CAT_NAMES[n["category"].s] ?: "").uppercase(), muted = true, size = 11)
                T(n["title"].s, bold = true); T(n["body"].s); T(fmt(n["createdAt"].s), muted = true, size = 12)
            }
        }
    }
}

@Composable
fun NotificationSettings() {
    val scope = rememberCoroutineScope(); val role = Session.user?.role
    var loaded by remember { mutableStateOf(false) }; var push by remember { mutableStateOf(true) }; val cats = remember { mutableStateMapOf<String, Boolean>() }
    LaunchedEffect(Unit) {
        try {
            val p = Api.get("/notifications/preferences"); push = p["pushEnabled"].b
            listOf("appointments", "medicine", "reports", "followups", "availability").forEach { cats[it] = p["categories"][it].let { x -> if (x.has) x.b else true } }
            loaded = true
        } catch (e: ApiError) { Ui.toast(e.message) }
    }
    if (!loaded) { Spinner(); return }
    val labels = mapOf(
        "appointments" to ("Appointments" to "Bookings, requests, changes and reminders"), "medicine" to ("Medicine reminders" to "Dose reminders from your prescriptions"),
        "reports" to ("Reports" to "When a report summary is ready"), "followups" to ("Follow-ups" to "Rating prompts and check-ins after visits"),
        "availability" to ("Doctor availability" to "New slots from doctors you are watching"),
    )
    val shown = when (role) { "PATIENT" -> labels.keys.toList(); "DOCTOR" -> listOf("appointments"); else -> emptyList() }
    fun save(b: Map<String, Any?>) = scope.go { Api.put("/notifications/preferences", b) }
    Screen {
        Panel { SwitchRow("Push notifications", "Master switch for notifications on this phone.", push) { push = it; save(mapOf("pushEnabled" to it)) } }
        shown.forEach { k ->
            Panel {
                SwitchRow(labels[k]!!.first, labels[k]!!.second, cats[k] ?: true, enabled = push) { cats[k] = it; save(mapOf("categories" to mapOf(k to it))) }
            }
        }
        T("Turning a type off only stops phone alerts. Messages still appear in your Notifications screen. Important account messages (such as doctor verification) are always sent.", muted = true, size = 12)
    }
}

// ───────────── Family, profile, prescriptions, account ─────────────
@Composable
fun Family() {
    val scope = rememberCoroutineScope()
    var list by remember { mutableStateOf<List<JsonElement>>(emptyList()) }; var name by remember { mutableStateOf("") }; var rel by remember { mutableStateOf("") }
    val load: suspend () -> Unit = { list = Api.get("/family").list }
    OnResume(load)
    Screen {
        Panel {
            Field("Name", name, { name = it }); Field("Relation (e.g. Mother)", rel, { rel = it })
            Btn("Add family member") { scope.go { Api.post("/family", mapOf("name" to name, "relation" to rel)); name = ""; rel = ""; load() } }
        }
        list.forEach { f -> Panel { T(f["name"].s, bold = true); T(f["relation"].s, muted = true); Btn("Remove", kind = "danger") { scope.go { Api.delete("/family/${f["id"].s}"); load() } } } }
    }
}

@Composable
fun Profile() {
    val nav = LocalNav.current; val ctx = LocalContext.current; val scope = rememberCoroutineScope(); val user = Session.user
    var p by remember { mutableStateOf<JsonElement>(JsonNull) }; var name by remember { mutableStateOf("") }; var push by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) { quiet { p = Api.get("/patients/profile"); name = p["name"].s; push = if (p["pushEnabled"].has) p["pushEnabled"].b else true } }
    fun save(b: Map<String, Any?>) = scope.go { Api.put("/patients/profile", b) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { u ->
        u?.let { scope.go { val r = Api.upload("/patients/photo", ctx, "photo", it, "me.jpg", "image/jpeg"); p = jv(mapOf("name" to p["name"].s, "email" to p["email"].s, "photoPath" to r["photoPath"].s)) } }
    }
    Screen {
        H(t("profile"))
        if (user?.role == "PATIENT") Row(Modifier.padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (p["photoPath"].s.isNotEmpty()) AuthImage("${Api.base}/api/patients/photo?v=${java.net.URLEncoder.encode(p["photoPath"].s, "UTF-8")}", Modifier.size(80.dp).clip(CircleShape))
            else Box(Modifier.size(80.dp).clip(CircleShape).background(C.chip), contentAlignment = Alignment.Center) { T((p["name"].s.ifEmpty { "?" }).take(1), size = 30, bold = true, color = C.primary) }
            Box(Modifier.weight(1f).padding(start = 12.dp)) { Btn("Change photo", kind = "ghost") { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) } }
        }
        Panel { T("${p["email"].s} · ${user?.role ?: ""}", muted = true); Field(t("name"), name, { name = it }); Btn("Save") { save(mapOf("name" to name)) } }
        Panel {
            T("Language", bold = true, modifier = Modifier.padding(bottom = 8.dp))
            Chips { listOf("en" to "English", "ur" to "اردو").forEach { (k, l) -> Chip(l, Session.lang == k) { Session.setLang(k); save(mapOf("language" to k)) } } }
        }
        Panel {
            T("Appearance", bold = true, modifier = Modifier.padding(bottom = 8.dp))
            Chips { listOf("light" to "Light", "dark" to "Dark").forEach { (k, l) -> Chip(l, Session.theme == k) { Session.setTheme(k) } } }
        }
        Panel {
            SwitchRow("Push notifications", checked = push) { push = it; save(mapOf("pushEnabled" to it)) }
            T("Privacy: your reports are private and shared with doctors only when you switch sharing on, per report.", muted = true, size = 12)
        }
        Btn("🔔 Notification settings", kind = "ghost") { nav.navigate("notifSettings") }
        if (user?.role == "PATIENT") Btn("🩺 My health profile", kind = "ghost") { nav.navigate("healthProfile") }
        Btn("🔒 Password & account", kind = "ghost") { nav.navigate("security") }
        Btn(t("logout"), kind = "danger") { Session.logout() }
    }
}

@Composable
fun Prescriptions() {
    val nav = LocalNav.current; val scope = rememberCoroutineScope()
    var list by remember { mutableStateOf<List<JsonElement>>(emptyList()) }
    val load: suspend () -> Unit = { list = Api.get("/prescriptions").list }
    OnResume(load)
    Screen {
        Btn("＋ Add prescription") { Args.rx = null; nav.navigate("prescriptionForm") }
        if (list.isEmpty()) T("No prescriptions saved yet.", muted = true, align = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(20.dp))
        list.forEach { p ->
            val pid = p["id"].s; val meds = p["medicines"].list
            Panel {
                T(p["title"].s, bold = true, size = 16)
                T(listOfNotNull(p["doctorName"].s.ifEmpty { null }, p["issuedOn"].s.ifEmpty { null }?.let { fmtDate(it) }).joinToString(" · "), muted = true)
                if (p["familyProfile"].has) T("For: ${p["familyProfile"]["name"].s} (${p["familyProfile"]["relation"].s})", muted = true)
                meds.forEach { m ->
                    val times = m["times"].list.map { it.s }
                    T("💊 " + m["name"].s + (if (m["dosage"].s.isNotEmpty()) " · ${m["dosage"].s}" else "") + (if (m["frequency"].s.isNotEmpty()) " · ${m["frequency"].s}" else "") +
                        (if (m["days"].has) " · ${m["days"].s} days" else "") + (if (times.isNotEmpty()) " · ⏰ ${times.joinToString(", ")}" else ""), modifier = Modifier.padding(top = 4.dp))
                }
                if (p["notes"].s.isNotEmpty()) T(p["notes"].s, muted = true, modifier = Modifier.padding(top = 4.dp))
                if (p["report"].has) {
                    T("📄 ${p["report"]["fileName"].s}", muted = true, modifier = Modifier.padding(top = 8.dp))
                    val sm = p["report"]["summary"].s; if (sm.isNotEmpty()) T(if (sm.length > 400) sm.take(400) + "…" else sm)
                }
                Btn("✏️ Edit (medicines, reminder times, who it is for)", kind = "ghost") { Args.rx = p; nav.navigate("prescriptionForm") }
                if (meds.any { it["times"].list.isNotEmpty() }) SwitchRow("Medicine reminders", checked = p["remindersOn"].b) { v -> scope.go { Api.put("/prescriptions/$pid/reminders", mapOf("remindersOn" to v)); load() } }
                Btn("Delete", kind = "danger") { confirm("Delete prescription?", yes = "Delete", danger = true) { scope.go { Api.delete("/prescriptions/$pid"); load() } } }
            }
        }
        T("Saved for your reference only. Always follow your doctor's instructions. DocWise never changes prescriptions or advises on medicines.", muted = true, size = 12, modifier = Modifier.padding(top = 8.dp))
    }
}

private class Med(name: String = "", dosage: String = "", frequency: String = "", days: String = "", times: List<String> = emptyList(), custom: String = "") {
    var name by mutableStateOf(name); var dosage by mutableStateOf(dosage); var frequency by mutableStateOf(frequency)
    var days by mutableStateOf(days); var custom by mutableStateOf(custom); val times = mutableStateListOf<String>().apply { addAll(times) }
}

@Composable
fun PrescriptionForm() {
    val nav = LocalNav.current; val scope = rememberCoroutineScope(); val ed = Args.rx
    val preset = listOf("08:00", "13:00", "18:00", "21:00")
    var title by remember { mutableStateOf(ed?.get("title")?.s ?: "") }; var doctor by remember { mutableStateOf(ed?.get("doctorName")?.s ?: "") }
    var date by remember { mutableStateOf(ed?.get("issuedOn")?.s?.take(10) ?: "") }; var notes by remember { mutableStateOf(ed?.get("notes")?.s ?: "") }
    val meds = remember {
        mutableStateListOf<Med>().apply {
            if (ed != null) ed["medicines"].list.forEach { m ->
                val ts = m["times"].list.map { it.s }
                add(Med(m["name"].s, m["dosage"].s, m["frequency"].s, if (m["days"].has) m["days"].s else "", ts.filter { it in preset }, ts.filter { it !in preset }.joinToString(", ")))
            } else add(Med())
        }
    }
    var reports by remember { mutableStateOf<List<JsonElement>>(emptyList()) }; var rid by remember { mutableStateOf(ed?.get("reportId")?.s?.ifEmpty { null }) }
    var fam by remember { mutableStateOf<List<JsonElement>>(emptyList()) }; var who by remember { mutableStateOf(ed?.get("familyProfileId")?.s?.ifEmpty { null }) }
    val busy = remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { quiet { reports = Api.get("/reports").list }; quiet { fam = Api.get("/family").list } }

    fun save() = scope.go(busy) {
        val medList = meds.filter { it.name.isNotBlank() }.map { m ->
            val customTimes = m.custom.split(",").map { it.trim() }.filter { Regex("^\\d{1,2}:\\d{2}$").matches(it) }.map { it.padStart(5, '0') }
            o("name" to m.name.trim(), "dosage" to m.dosage.ifEmpty { null }, "frequency" to m.frequency.ifEmpty { null }, "days" to m.days.toIntOrNull()?.takeIf { it > 0 }, "times" to (m.times + customTimes).distinct())
        }
        val remind = meds.any { it.name.isNotBlank() && (it.times.isNotEmpty() || it.custom.isNotBlank()) }
        val common = o("title" to title, "doctorName" to doctor.ifEmpty { null }, "notes" to notes.ifEmpty { null }, "medicines" to medList, "remindersOn" to remind)
        if (ed != null) Api.put("/prescriptions/${ed["id"].s}", common + mapOf("issuedOn" to date.ifEmpty { null }, "reportId" to rid, "familyProfileId" to who))
        else Api.post("/prescriptions", common + o("issuedOn" to date.ifEmpty { null }, "reportId" to rid, "familyProfileId" to who))
        nav.popBackStack()
    }
    Screen {
        Field("Title (e.g. Fever visit)", title, { title = it }); Field("Doctor name (optional)", doctor, { doctor = it })
        Field("Date (YYYY-MM-DD, optional)", date, { date = it }, placeholder = "2026-11-20")
        if (fam.isNotEmpty()) { T("For", muted = true); Chips { Chip("Myself", who == null) { who = null }; fam.forEach { f -> Chip(f["name"].s, who == f["id"].s) { who = f["id"].s } } } }
        T("Medicines (as written on the prescription)", bold = true, modifier = Modifier.padding(top = 8.dp))
        T("Reminders are a convenience sent as notifications. Always follow your doctor's instructions.", muted = true, size = 12, modifier = Modifier.padding(bottom = 6.dp))
        meds.forEachIndexed { i, m ->
            Panel {
                Field("Medicine name", m.name, { m.name = it }); Field("Dosage (e.g. 500mg)", m.dosage, { m.dosage = it })
                Field("How often (e.g. twice daily)", m.frequency, { m.frequency = it }); Field("For how many days", m.days, { m.days = it }, keyboard = KeyboardType.Number)
                T("Remind me at", muted = true)
                Chips { listOf("08:00" to "Morning", "13:00" to "Noon", "18:00" to "Evening", "21:00" to "Night").forEach { (tm, l) -> Chip("$l $tm", tm in m.times) { if (tm in m.times) m.times.remove(tm) else m.times.add(tm) } } }
                Field("Custom times (HH:MM, comma separated)", m.custom, { m.custom = it }, placeholder = "07:30, 22:00")
                if (meds.size > 1) Btn("Remove", kind = "ghost") { meds.removeAt(i) }
            }
        }
        Btn("＋ Add another medicine", kind = "ghost") { meds.add(Med()) }
        Field("Notes (optional)", notes, { notes = it }, multiline = true)
        if (reports.isNotEmpty()) {
            T("Attach an uploaded report or prescription photo", muted = true)
            Chips { reports.forEach { r -> Chip(r["fileName"].s.take(22), rid == r["id"].s) { rid = if (rid == r["id"].s) null else r["id"].s } } }
        }
        Btn("Save prescription", enabled = title.isNotBlank(), loading = busy.value) { save() }
    }
}

@Composable
fun AccountSecurity() {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    var cur by remember { mutableStateOf("") }; var nw by remember { mutableStateOf("") }; var pw by remember { mutableStateOf("") }; val busy = remember { mutableStateOf(false) }
    Screen {
        Panel {
            T("Change password", bold = true, modifier = Modifier.padding(bottom = 8.dp))
            Field("Current password", cur, { cur = it }, password = true); Field("New password (8+ characters)", nw, { nw = it }, password = true)
            Btn("Change password", enabled = cur.isNotEmpty() && nw.length >= 8, loading = busy.value) {
                scope.go(busy) {
                    val r = Api.post("/auth/change-password", mapOf("currentPassword" to cur, "newPassword" to nw))
                    Session.updateToken(r["token"].s); cur = ""; nw = ""; Ui.toast(r["message"].s.ifEmpty { "Password changed" })
                }
            }
            T("Your other devices will be logged out.", muted = true, size = 12)
        }
        Panel {
            T("Download my data", bold = true)
            T("Get a copy of the information DocWise holds about you (profile, appointments, prescriptions, report summaries, chats, reviews).", muted = true)
            Btn("Export my data", kind = "ghost") {
                scope.go {
                    val data = Api.get("/account/export")
                    val f = File(ctx.cacheDir, "docwise-my-data.json").also { it.writeText(data.toString()) }
                    val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
                    ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply { type = "application/json"; putExtra(Intent.EXTRA_STREAM, uri); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) }, "My DocWise data"))
                }
            }
        }
        Panel(border = C.danger) {
            T("Delete account", color = C.danger, bold = true)
            T("Your personal data is erased and your name removed. Appointment dates and visit summaries doctors need for their records are kept without your name.", muted = true)
            Spacer(Modifier.height(8.dp))
            Field("Enter your password to confirm", pw, { pw = it }, password = true)
            Btn("Delete my account", kind = "danger", enabled = pw.isNotEmpty()) {
                confirm("Delete your account?", "This permanently erases your reports, prescriptions, health profile, chats and family profiles, cancels upcoming appointments and logs you out everywhere. This cannot be undone.", "Delete forever", true) {
                    scope.go { Api.post("/account/delete", mapOf("password" to pw)); Session.logout() }
                }
            }
        }
    }
}

/** Images show in the app; PDFs are downloaded and handed to whatever viewer the phone has. */
@Composable
fun FileViewer() {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope(); val busy = remember { mutableStateOf(false) }
    val (path, fileName, mime) = Args.file ?: run { T("No file"); return }
    val isImg = mime.startsWith("image/")
    Screen {
        T(fileName, bold = true, modifier = Modifier.padding(bottom = 8.dp))
        if (isImg) AuthImage(Api.url(path), Modifier.fillMaxWidth().height(520.dp), ContentScale.Fit)
        Btn(if (isImg) "Share or save" else "Open file", loading = busy.value) {
            scope.go(busy) {
                val dest = File(ctx.cacheDir, fileName.replace(Regex("[^A-Za-z0-9._-]"), "_"))
                Api.download(path, dest)
                val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", dest)
                val view = Intent(Intent.ACTION_VIEW).apply { setDataAndType(uri, mime); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                try { ctx.startActivity(Intent.createChooser(view, fileName)) } catch (e: Exception) { Ui.toast("This device cannot open files") }
            }
        }
    }
}
