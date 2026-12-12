@file:OptIn(ExperimentalLayoutApi::class)

package pk.docwise.app

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Text
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonElement
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

// ───────────── Doctor home ─────────────
@Composable
fun DoctorHome() {
    val nav = LocalNav.current; val scope = rememberCoroutineScope()
    var d by remember { mutableStateOf<JsonElement?>(null) }
    val load: suspend () -> Unit = { d = Api.get("/doctors/me") }
    OnResume(load)
    fun add(days: Int) = scope.go {
        val today = LocalDate.now(PKT)
        val slots = (1..days).flatMap { n -> listOf(10, 11, 12, 13, 14).map { h -> isoMs(today.plusDays(n.toLong()).atTime(h, 0).atZone(PKT).toInstant()) } }
        val r = Api.post("/doctors/availability", mapOf("slots" to slots)); Ui.toast("${r["created"].i} slots added"); load()
    }
    val doc = d ?: return Spinner()
    Screen {
        H("My practice")
        Panel {
            T(doc["specialty"]["name"].s, bold = true); T("Fee Rs ${doc["fee"].s} · PMDC ${doc["pmdcNumber"].s}")
            T("Verification: ${doc["verification"].s}", bold = true, color = if (doc["verification"].s == "APPROVED") C.ok else C.danger)
            if (doc["verification"].s != "APPROVED") T("Your profile is hidden from patients until an admin approves your PMDC details.", muted = true)
        }
        Btn("⭐ My reviews", kind = "ghost") { nav.navigate("doctorReviews") }
        Btn("🔔 Notifications & settings", kind = "ghost") { nav.navigate("notifications") }
        Btn("Edit profile & photo") { nav.navigate("doctorEdit") }
        Btn("Credentials (PMDC certificate)", kind = "ghost") { nav.navigate("doctorCreds") }
        Panel {
            T("Availability (${doc["slots"].list.size} upcoming)", bold = true); T("Adds hourly slots 10:00–14:00.", muted = true)
            Btn("📅 Manage slots (add, move, delete)", kind = "ghost") { nav.navigate("doctorSchedule") }
            Btn("Add slots: next 3 days") { add(3) }
            Btn("Add slots: next 7 days", kind = "ghost") { add(7) }
            doc["slots"].list.take(6).forEach { T(fmt(it["startsAt"].s), muted = true) }
        }
    }
}

@Composable
fun DoctorEdit() {
    val nav = LocalNav.current; val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    var d by remember { mutableStateOf<JsonElement?>(null) }; var specs by remember { mutableStateOf<List<JsonElement>>(emptyList()) }
    var fee by remember { mutableStateOf("") }; var quals by remember { mutableStateOf("") }; var exp by remember { mutableStateOf("") }
    var addr by remember { mutableStateOf("") }; var bio by remember { mutableStateOf("") }
    var primary by remember { mutableStateOf("") }; val extra = remember { mutableStateListOf<String>() }; val langs = remember { mutableStateListOf<String>() }
    var auto by remember { mutableStateOf(true) }; val busy = remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        quiet { specs = Api.get("/doctors/specialties").list }
        try {
            val x = Api.get("/doctors/me"); d = x
            fee = x["fee"].s; quals = x["qualifications"].s; exp = x["experienceYears"].s; addr = x["clinicAddress"].s; bio = x["bio"].s
            primary = x["specialtyId"].s; extra.addAll(x["extraSpecialties"].list.map { it["specialtyId"].s }); langs.addAll(x["languages"].list.map { it.s }); auto = x["autoConfirm"].b
        } catch (e: ApiError) { Ui.toast(e.message) }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { u ->
        u?.let { scope.go { val r = Api.upload("/doctors/photo", ctx, "photo", it, "photo.jpg", "image/jpeg"); d = jv(mapOf("id" to d!!["id"].s, "photoPath" to r["photoPath"].s)) } }
    }
    val doc = d ?: return Spinner()
    fun toggle(list: MutableList<String>, v: String) { if (v in list) list.remove(v) else list.add(v) }
    Screen {
        Row(Modifier.padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(doc, 80, "Dr")
            Box(Modifier.weight(1f).padding(start = 12.dp)) { Btn("Change photo", kind = "ghost") { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) } }
        }
        Field("Qualifications", quals, { quals = it }); Field("Experience (years)", exp, { exp = it }, keyboard = KeyboardType.Number)
        Field("Consultation fee (Rs)", fee, { fee = it }, keyboard = KeyboardType.Number); Field("Clinic address", addr, { addr = it })
        Field("About you (max 600 chars)", bio, { bio = it }, multiline = true, maxLen = 600)
        T("Primary specialty", muted = true); Chips { specs.forEach { s -> Chip(s["name"].s, primary == s["id"].s) { primary = s["id"].s } } }
        T("Additional specialties (up to 4)", muted = true); Chips { specs.filter { it["id"].s != primary }.forEach { s -> Chip(s["name"].s, s["id"].s in extra) { toggle(extra, s["id"].s) } } }
        T("Languages", muted = true); Chips { listOf("Urdu", "English", "Punjabi").forEach { l -> Chip(l, l in langs) { toggle(langs, l) } } }
        Panel { SwitchRow("Auto-confirm bookings", if (auto) "Patients are confirmed instantly." else "You will accept or decline each request.", auto) { auto = it } }
        T("Changing your primary specialty or qualifications requires admin re-verification.", muted = true, size = 12)
        Btn("Save changes", loading = busy.value) {
            scope.go(busy) {
                val r = Api.put("/doctors/profile", mapOf(
                    "fee" to (fee.toIntOrNull() ?: 0), "qualifications" to quals, "experienceYears" to (exp.toIntOrNull() ?: 0), "clinicAddress" to addr, "bio" to bio,
                    "languages" to langs.toList(), "autoConfirm" to auto, "specialtyId" to primary, "extraSpecialtyIds" to extra.filter { it != primary },
                ))
                Ui.toast(if (r["reverificationRequired"].b) "You changed your specialty or qualifications, so your profile is hidden until an admin re-verifies it." else "Saved")
                nav.popBackStack()
            }
        }
    }
}

@Composable
fun DoctorCredentials() {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    var list by remember { mutableStateOf<List<JsonElement>>(emptyList()) }; var type by remember { mutableStateOf("PMDC_CERT") }; val busy = remember { mutableStateOf(false) }
    val load: suspend () -> Unit = { list = Api.get("/doctors/credentials").list }
    OnResume(load)
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        u?.let { scope.go(busy) { Api.upload("/doctors/credentials", ctx, "file", it, nameOf(ctx, it), ctx.contentResolver.getType(it) ?: "application/pdf", mapOf("type" to type)); load() } }
    }
    Screen {
        Panel {
            T("Upload verification documents", bold = true)
            T("Admins use these to verify your PMDC registration. Only you and admins can see them.", muted = true)
            Spacer(Modifier.height(8.dp))
            Chips { listOf("PMDC_CERT" to "PMDC certificate", "DEGREE" to "Degree", "OTHER" to "Other").forEach { (k, l) -> Chip(l, type == k) { type = k } } }
            Btn("Choose file (PDF or image)", loading = busy.value) { pick.launch(arrayOf("application/pdf", "image/*")) }
        }
        list.forEach { c ->
            Panel {
                T(c["type"].s, bold = true); T("${c["fileName"].s} · ${fmt(c["createdAt"].s)}", muted = true)
                Btn("Delete", kind = "danger") { confirm("Delete document?", yes = "Delete", danger = true) { scope.go { Api.delete("/doctors/credentials/${c["id"].s}"); load() } } }
            }
        }
    }
}

// ───────────── Slot manager (Pakistan time) ─────────────
private val WD = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)
private fun dayLabel(d: LocalDate) = d.format(WD)
private fun pktDay(iso: String): LocalDate = (inst(iso) ?: java.time.Instant.now()).atZone(PKT).toLocalDate()
private fun pktTime(iso: String): String = (inst(iso) ?: java.time.Instant.now()).atZone(PKT).format(DateTimeFormatter.ofPattern("HH:mm"))
private val TIMES = (0 until 26).map { i -> "%02d:%s".format(8 + i / 2, if (i % 2 == 1) "30" else "00") }

@Composable
fun DoctorSchedule() {
    val scope = rememberCoroutineScope()
    var free by remember { mutableStateOf<List<JsonElement>>(emptyList()) }; var booked by remember { mutableStateOf<List<JsonElement>>(emptyList()) }
    val days = remember { (0 until 14).map { LocalDate.now(PKT).plusDays(it.toLong()) } }
    var day by remember { mutableStateOf(LocalDate.now(PKT).plusDays(1)) }
    val times = remember { mutableStateListOf<String>() }; var moving by remember { mutableStateOf<JsonElement?>(null) }; val busy = remember { mutableStateOf(false) }
    val load: suspend () -> Unit = { val r = Api.get("/doctors/availability"); free = r["free"].list; booked = r["booked"].list }
    OnResume(load)
    fun iso(d: LocalDate, t: String) = isoMs(LocalDateTime.of(d, LocalTime.parse(t)).atZone(PKT).toInstant())
    fun pickTime(t: String) { if (moving != null) { times.clear(); times.add(t) } else if (t in times) times.remove(t) else times.add(t) }
    fun submit() = scope.go(busy) {
        try {
            val mv = moving
            if (mv != null) { Api.put("/doctors/availability/${mv["id"].s}", mapOf("startsAt" to iso(day, times[0]))); moving = null }
            else {
                val r = Api.post("/doctors/availability", mapOf("slots" to times.map { iso(day, it) }))
                if (r["skipped"].i > 0) Ui.toast("${r["created"].i} added, ${r["skipped"].i} skipped (already added, in the past, or overlapping an appointment).")
            }
            times.clear()
        } finally { load() }
    }
    val rows = (free.map { it to "free" } + booked.map { it to "booked" }).sortedBy { it.first["startsAt"].s }
    val groups = rows.groupBy { pktDay(it.first["startsAt"].s) }
    Screen {
        Panel {
            val mv = moving
            T(if (mv != null) "Move the ${dayLabel(pktDay(mv["startsAt"].s))} ${pktTime(mv["startsAt"].s)} slot to…" else "Add slots at custom times", bold = true)
            Label("Day"); Chips { days.forEach { d -> Chip(dayLabel(d), day == d) { day = d } } }
            T(if (mv != null) "New time" else "Times (tap several)", muted = true, modifier = Modifier.padding(bottom = 6.dp))
            Chips { TIMES.forEach { tm -> Chip(tm, tm in times) { pickTime(tm) } } }
            Btn(if (mv != null) "Move slot here" else "Add ${times.size} slot${if (times.size == 1) "" else "s"}", enabled = times.isNotEmpty(), loading = busy.value) { submit() }
            if (mv != null) Btn("Cancel move", kind = "ghost") { moving = null; times.clear() }
        }
        T("Times are Pakistan time. A 🔒 row is a patient booking and can't be edited here. To change it, cancel it from Appointments and the patient is notified.", muted = true, size = 12, modifier = Modifier.padding(bottom = 8.dp))
        if (groups.isEmpty()) T("No upcoming slots yet.", muted = true)
        groups.toSortedMap().forEach { (d, rs) ->
            Panel {
                SpaceRow {
                    T(dayLabel(d), bold = true)
                    if (rs.any { it.second == "free" }) T("Clear free slots", color = C.danger, modifier = Modifier.clickable {
                        confirm("Remove all free slots on ${dayLabel(d)}?", "Booked appointments are not affected.", "Remove", true) {
                            scope.go { try { Api.post("/doctors/availability/clear", mapOf("date" to d.toString())) } finally { load() } }
                        }
                    })
                }
                rs.forEach { (r, kind) ->
                    if (kind == "booked") T("🔒 ${pktTime(r["startsAt"].s)} · ${r["patient"]["name"].s}${if (r["familyProfile"].has) " (for ${r["familyProfile"]["name"].s})" else ""} · ${r["status"].s}", modifier = Modifier.padding(vertical = 6.dp))
                    else SpaceRow {
                        T(pktTime(r["startsAt"].s), bold = true)
                        Row {
                            T("Move", color = C.primary, modifier = Modifier.padding(end = 16.dp, top = 8.dp, bottom = 8.dp).clickable { moving = r; day = pktDay(r["startsAt"].s); times.clear(); times.add(pktTime(r["startsAt"].s)) })
                            T("Delete", color = C.danger, modifier = Modifier.padding(vertical = 8.dp).clickable {
                                confirm("Delete the ${pktTime(r["startsAt"].s)} slot?", yes = "Delete", danger = true) { scope.go { try { Api.delete("/doctors/availability/${r["id"].s}") } finally { load() } } }
                            })
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun VisitSummary(id: String) {
    val nav = LocalNav.current; val scope = rememberCoroutineScope(); var text by remember { mutableStateOf(Args.summary) }; val busy = remember { mutableStateOf(false) }
    Screen {
        T("This summary is visible to the patient. Do not include information about other patients.", muted = true, modifier = Modifier.padding(bottom = 8.dp))
        Field("Visit summary", text, { text = it }, multiline = true, maxLen = 2000)
        Btn("Save summary", enabled = text.trim().length >= 3, loading = busy.value) {
            scope.go(busy) { Api.put("/appointments/$id/summary", mapOf("summary" to text.trim())); nav.popBackStack() }
        }
    }
}

@Composable
private fun Tile(label: String, value: String) {
    val shape = RoundedCornerShape(20.dp)
    Column(Modifier.width(158.dp).padding(bottom = 4.dp).clip(shape).background(C.card).border(1.dp, C.line, shape).padding(16.dp)) {
        T(value, size = 24, bold = true); T(label, muted = true, size = 12)
    }
}

@Composable
fun DoctorReviews() {
    var d by remember { mutableStateOf<JsonElement?>(null) }
    OnResume { d = Api.get("/doctors/${Api.get("/doctors/me")["id"].s}/reviews") }
    val r = d ?: return Spinner()
    fun pct(e: JsonElement) = if (e.has) e.s + "%" else "–"
    Screen {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Tile("Average rating (${r["count"].i} reviews)", r["average"].d?.let { "%.1f".format(it) } ?: "–")
            Tile("Would recommend you", pct(r["recommendPct"])); Tile("Problem addressed", pct(r["problemAddressedPct"])); Tile("Explained clearly", pct(r["clearExplanationPct"]))
        }
        T("Your average counts toward your search ranking. Suspicious reviews can be reported; admins decide whether to hide them.", muted = true, size = 12, modifier = Modifier.padding(bottom = 8.dp))
        if (r["items"].list.isEmpty()) T("No reviews yet. They appear after patients complete visits.", muted = true)
        r["items"].list.forEach { i ->
            Panel { T("⭐".repeat(i["rating"].i) + "  " + fmtDate(i["createdAt"].s)); if (i["comment"].s.isNotEmpty()) T(i["comment"].s, modifier = Modifier.padding(top = 4.dp)) }
        }
    }
}

// ───────────── Admin ─────────────
@Composable
fun Admin() {
    val nav = LocalNav.current; val scope = rememberCoroutineScope()
    var dash by remember { mutableStateOf<JsonElement?>(null) }; var pend by remember { mutableStateOf<List<JsonElement>>(emptyList()) }; var rv by remember { mutableStateOf<List<JsonElement>>(emptyList()) }
    val load: suspend () -> Unit = { dash = Api.get("/admin/dashboard"); pend = Api.get("/admin/doctors/pending").list; rv = Api.get("/admin/reviews/flagged").list }
    OnResume(load)
    Screen {
        H("Admin")
        dash?.let { T("Users ${it["users"].s} · Doctors ${it["doctors"].s} · Pending ${it["pendingDoctors"].s} · Appointments ${it["appointments"].s}", modifier = Modifier.padding(bottom = 12.dp)) }
        listOf("👥 Users" to "adminUsers", "📅 All appointments" to "adminAppts", "🩺 Specialties" to "adminSpecs", "👨‍⚕️ Doctors & sponsored labels" to "adminDoctors",
            "📊 Analytics" to "adminAnalytics", "🚨 Emergency alerts" to "adminEmergency", "🛡️ AI safety log" to "adminAi", "⚙️ Platform settings" to "adminSettings")
            .forEach { (l, r) -> Btn(l, kind = "ghost") { nav.navigate(r) } }
        H("Pending doctors")
        if (pend.isEmpty()) T("None.", muted = true)
        pend.forEach { d ->
            Panel {
                T(d["user"]["name"].s, bold = true); T(d["user"]["email"].s, muted = true); T("${d["specialty"]["name"].s} · ${d["qualifications"].s}"); T("PMDC: ${d["pmdcNumber"].s}")
                if (d["credentials"].list.isEmpty()) T("No documents uploaded yet.", color = C.danger)
                d["credentials"].list.forEach { c ->
                    Column(Modifier.padding(vertical = 4.dp)) {
                        T("${c["type"].s}: ${c["fileName"].s}", muted = true)
                        if (c["mimeType"].s.startsWith("image/")) AuthImage(Api.url("/admin/credentials/${c["id"].s}/file"), Modifier.fillMaxWidth().height(220.dp), ContentScale.Fit)
                        else Btn("Open PDF", kind = "ghost") { Args.file = Triple("/admin/credentials/${c["id"].s}/file", c["fileName"].s, c["mimeType"].s); nav.navigate("file") }
                    }
                }
                T("Check this number against the official PMDC register before approving.", muted = true, size = 12)
                Btn("Approve") { scope.go { Api.put("/admin/doctors/${d["id"].s}/verification", mapOf("status" to "APPROVED")); load() } }
                Btn("Reject", kind = "danger") { scope.go { Api.put("/admin/doctors/${d["id"].s}/verification", mapOf("status" to "REJECTED")); load() } }
            }
        }
        H("Flagged reviews")
        if (rv.isEmpty()) T("None.", muted = true)
        rv.forEach { r ->
            Panel {
                T("${"⭐".repeat(r["rating"].i)} · ${r["flagReason"].s}${if (r["hidden"].b) " · HIDDEN" else ""}"); T(r["comment"].s, muted = true)
                T("A low rating alone is not grounds for removal.", muted = true, size = 12)
                Btn("Keep (dismiss flag)", kind = "ghost") { scope.go { Api.put("/admin/reviews/${r["id"].s}", mapOf("flagged" to false, "hidden" to false)); load() } }
                Btn("Hide review", kind = "danger") { scope.go { Api.put("/admin/reviews/${r["id"].s}", mapOf("hidden" to true)); load() } }
            }
        }
    }
}

@Composable
fun AdminUsers() {
    val scope = rememberCoroutineScope()
    var role by remember { mutableStateOf<String?>(null) }; var q by remember { mutableStateOf("") }; var reason by remember { mutableStateOf("") }
    var list by remember { mutableStateOf<List<JsonElement>>(emptyList()) }; var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(role, q, tick) { delay(300); quiet { list = Api.get("/admin/users", mapOf("role" to role, "q" to q.ifEmpty { null })).list } }
    Screen {
        Field("Search name or email", q, { q = it }); Field("Reason for suspension (optional, used when suspending)", reason, { reason = it })
        Chips { listOf<Pair<String?, String>>(null to "All", "PATIENT" to "Patients", "DOCTOR" to "Doctors", "ADMIN" to "Admins").forEach { (k, l) -> Chip(l, role == k) { role = k } } }
        T("${list.size} shown (latest 100)", muted = true, modifier = Modifier.padding(bottom = 8.dp))
        list.forEach { u ->
            val susp = u["suspended"].b
            Panel {
                T(u["name"].s, bold = true); T(u["email"].s, muted = true)
                T("${u["role"].s}${if (u["doctor"].has) " · " + u["doctor"]["verification"].s else ""} · joined ${fmtDate(u["createdAt"].s)}")
                if (susp) T("SUSPENDED", color = C.danger, bold = true)
                if (u["role"].s != "ADMIN") Btn(if (susp) "Reinstate" else "Suspend", kind = if (susp) "ghost" else "danger") {
                    confirm(if (susp) "Reinstate ${u["name"].s}?" else "Suspend ${u["name"].s}?",
                        if (susp) "" else "They are logged out and cannot sign in. A doctor's upcoming appointments are cancelled and patients are notified.") {
                        scope.go { Api.put("/admin/users/${u["id"].s}/suspension", o("suspended" to !susp, "reason" to reason.ifEmpty { null })); tick++ }
                    }
                }
            }
        }
    }
}

@Composable
fun AdminAppointments() {
    var status by remember { mutableStateOf<String?>(null) }; var list by remember { mutableStateOf<List<JsonElement>>(emptyList()) }
    LaunchedEffect(status) { quiet { list = Api.get("/admin/appointments", mapOf("status" to status)).list } }
    Screen {
        Chips { listOf<Pair<String?, String>>(null to "All", "PENDING" to "Pending", "CONFIRMED" to "Confirmed", "COMPLETED" to "Completed", "CANCELLED" to "Cancelled").forEach { (k, l) -> Chip(l, status == k) { status = k } } }
        T("${list.size} shown (latest 100 by date)", muted = true, modifier = Modifier.padding(bottom = 8.dp))
        list.forEach { a ->
            Panel {
                T("${a["patient"]["name"].s} → ${a["doctor"]["user"]["name"].s}", bold = true)
                if (a["familyProfile"].has) T("For: ${a["familyProfile"]["name"].s} (${a["familyProfile"]["relation"].s})", muted = true)
                T("${fmt(a["startsAt"].s)} · ${if (a["mode"].s == "ONLINE") "Online" else "In-clinic"}")
                T(a["status"].s, bold = true, color = if (a["status"].s == "CANCELLED") C.danger else C.ok)
            }
        }
    }
}

@Composable
fun AdminSpecialties() {
    val scope = rememberCoroutineScope()
    var list by remember { mutableStateOf<List<JsonElement>>(emptyList()) }; var name by remember { mutableStateOf("") }; var editing by remember { mutableStateOf<String?>(null) }
    val load: suspend () -> Unit = { list = Api.get("/admin/specialties").list }
    OnResume(load)
    Screen {
        Panel {
            Field(if (editing != null) "Rename specialty" else "New specialty", name, { name = it })
            Btn(if (editing != null) "Save name" else "Add specialty", enabled = name.trim().length >= 2) {
                scope.go { val e = editing; if (e != null) Api.put("/admin/specialties/$e", mapOf("name" to name)) else Api.post("/admin/specialties", mapOf("name" to name)); name = ""; editing = null; load() }
            }
            if (editing != null) Btn("Cancel", kind = "ghost") { editing = null; name = "" }
        }
        T("New specialties are available to the AI assistant automatically. \"General Physician\" is protected because the AI uses it as its fallback.", muted = true, size = 12, modifier = Modifier.padding(bottom = 6.dp))
        list.forEach { s ->
            Panel {
                T(s["name"].s, bold = true); T("${s["doctors"].s} doctor(s)${if (s["protected"].b) " · protected" else ""}", muted = true)
                if (!s["protected"].b) Row {
                    Box(Modifier.weight(1f)) { Btn("Rename", kind = "ghost") { editing = s["id"].s; name = s["name"].s } }
                    Spacer(Modifier.width(8.dp))
                    Box(Modifier.weight(1f)) { Btn("Delete", kind = "danger") { confirm("Delete ${s["name"].s}?", yes = "Delete", danger = true) { scope.go { Api.delete("/admin/specialties/${s["id"].s}"); load() } } } }
                }
            }
        }
    }
}

@Composable
private fun Spark(data: List<Int>, color: androidx.compose.ui.graphics.Color) {
    val max = maxOf(1, data.maxOrNull() ?: 1)
    Row(Modifier.fillMaxWidth().height(60.dp), verticalAlignment = Alignment.Bottom) {
        data.forEach { v -> Box(Modifier.weight(1f).padding(horizontal = 0.5.dp).height(maxOf(2f, v.toFloat() / max * 60f).dp).background(color.copy(alpha = if (v > 0) 1f else 0.25f))) }
    }
}

@Composable
private fun Bars(rows: List<Pair<String, Int>>) {
    if (rows.isEmpty()) T("No data yet.", muted = true)
    val max = maxOf(1, rows.maxOfOrNull { it.second } ?: 1)
    rows.forEach { (n, c) ->
        Column(Modifier.padding(bottom = 8.dp)) {
            SpaceRow { T(n); T(c.toString(), muted = true) }
            Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(C.chip)) {
                Box(Modifier.fillMaxWidth(c.toFloat() / max).height(8.dp).clip(RoundedCornerShape(4.dp)).background(C.primary))
            }
        }
    }
}

@Composable
fun AdminAnalytics() {
    var days by remember { mutableIntStateOf(30) }; var d by remember { mutableStateOf<JsonElement?>(null) }
    LaunchedEffect(days) { d = null; try { d = Api.get("/admin/analytics", mapOf("days" to days)) } catch (e: ApiError) { Ui.toast(e.message) } }
    Screen {
        Chips { listOf(7, 30, 90).forEach { n -> Chip("$n days", days == n) { days = n } } }
        val x = d
        if (x == null) T("Loading…", muted = true) else {
            val tot = x["totals"]; val total = tot["appointments"].i
            fun pct(n: Int) = if (total > 0) "${Math.round(n * 100.0 / total)}%" else "–"
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Tile("Appointments booked", tot["appointments"].s); Tile("New patients", tot["newPatients"].s); Tile("New doctors", tot["newDoctors"].s)
                Tile("Completed", pct(x["status"]["COMPLETED"].i)); Tile("Cancelled", pct(x["status"]["CANCELLED"].i)); Tile("Avg rating", tot["avgRating"].d?.let { "%.1f".format(it) } ?: "–")
                Tile("AI chats", tot["aiSessions"].s); Tile("Emergency alerts", tot["aiEmergency"].s)
            }
            Panel { T("Appointments booked per day", bold = true, modifier = Modifier.padding(bottom = 6.dp)); Spark(x["appointmentsDaily"].list.map { it.i }, C.primary) }
            Panel { T("New patients per day", bold = true, modifier = Modifier.padding(bottom = 6.dp)); Spark(x["newPatientsDaily"].list.map { it.i }, C.accent) }
            Panel {
                T("Status", bold = true, modifier = Modifier.padding(bottom = 6.dp))
                Bars((x["status"] as? kotlinx.serialization.json.JsonObject)?.map { it.key to it.value.i } ?: emptyList())
                T("Type", bold = true, modifier = Modifier.padding(vertical = 6.dp))
                Bars(listOf("In-clinic" to x["mode"]["CLINIC"].i, "Online" to x["mode"]["ONLINE"].i))
            }
            Panel { T("Top specialties", bold = true, modifier = Modifier.padding(bottom = 6.dp)); Bars(x["topSpecialties"].list.map { it["name"].s to it["c"].i }) }
            Panel { T("Most completed visits", bold = true, modifier = Modifier.padding(bottom = 6.dp)); Bars(x["topDoctors"].list.map { it["name"].s to it["c"].i }) }
            Panel { T("Reviews in period: ${tot["reviews"].s} · Flagged awaiting review: ${tot["flaggedReviews"].s}") }
        }
    }
}

@Composable
fun AdminSettings() {
    val scope = rememberCoroutineScope(); val busy = remember { mutableStateOf(false) }
    var loaded by remember { mutableStateOf(false) }; var bookings by remember { mutableStateOf(true) }; var ai by remember { mutableStateOf(true) }
    var reg by remember { mutableStateOf(true) }; var ann by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        try { val s = Api.get("/admin/settings"); bookings = s["bookingsEnabled"].b; ai = s["aiAssistantEnabled"].b; reg = s["doctorRegistrationOpen"].b; ann = s["announcement"].s; loaded = true }
        catch (e: ApiError) { Ui.toast(e.message) }
    }
    if (!loaded) { Spinner(); return }
    Screen {
        Panel { SwitchRow("Bookings enabled", "Turn off to pause all new bookings.", bookings) { bookings = it } }
        Panel { SwitchRow("AI assistant enabled", "Emergency warnings still work when off.", ai) { ai = it } }
        Panel { SwitchRow("Doctor registration open", "Turn off to stop new doctor sign-ups.", reg) { reg = it } }
        Panel { Field("Announcement shown on patient home (max 280 chars, empty = none)", ann, { ann = it }, multiline = true, maxLen = 280) }
        Btn("Save settings", loading = busy.value) {
            scope.go(busy) {
                Api.put("/admin/settings", mapOf("bookingsEnabled" to bookings, "aiAssistantEnabled" to ai, "doctorRegistrationOpen" to reg, "announcement" to ann)); Ui.toast("Settings saved")
            }
        }
        T("Changes can take up to 30 seconds to apply everywhere.", muted = true, size = 12)
    }
}

@Composable
fun AdminDoctors() {
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<String?>("APPROVED") }; var q by remember { mutableStateOf("") }
    var list by remember { mutableStateOf<List<JsonElement>>(emptyList()) }; var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(status, q, tick) { delay(300); quiet { list = Api.get("/admin/doctors", mapOf("status" to status, "q" to q.ifEmpty { null })).list } }
    Screen {
        Field("Search name or email", q, { q = it })
        Chips { listOf<Pair<String?, String>>(null to "All", "APPROVED" to "Verified", "PENDING" to "Pending", "REJECTED" to "Rejected").forEach { (k, l) -> Chip(l, status == k) { status = k } } }
        T("\"Sponsored\" is a visible label only. It never affects verification or search ranking, and only verified doctors can have it.", muted = true, size = 12, modifier = Modifier.padding(bottom = 8.dp))
        list.forEach { d ->
            Panel {
                T(d["user"]["name"].s + if (d["user"]["suspended"].b) "  (suspended)" else "", bold = true); T(d["user"]["email"].s, muted = true)
                T("${d["specialty"]["name"].s} · PMDC ${d["pmdcNumber"].s}"); T(d["verification"].s, bold = true)
                if (d["verification"].s == "APPROVED") SwitchRow("Sponsored label", checked = d["isSponsored"].b) { v ->
                    scope.go { Api.put("/admin/doctors/${d["id"].s}/sponsored", mapOf("isSponsored" to v)); tick++ }
                }
            }
        }
    }
}

@Composable
fun AdminEmergency() {
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<String?>("OPEN") }; var list by remember { mutableStateOf<List<JsonElement>>(emptyList()) }
    val load: suspend () -> Unit = { list = Api.get("/admin/emergency-alerts", mapOf("status" to status)).list }
    OnResume(load)
    LaunchedEffect(status) { quiet(load) }
    Screen {
        T("Messages that triggered the emergency warning. Share these with your clinical reviewer to improve the keyword list. Treat them as sensitive health data.", muted = true, size = 12, modifier = Modifier.padding(bottom = 8.dp))
        Chips { listOf<Pair<String?, String>>("OPEN" to "Open", "REVIEWED" to "Reviewed", null to "All").forEach { (k, l) -> Chip(l, status == k) { status = k } } }
        if (list.isEmpty()) T("None.", muted = true)
        list.forEach { a ->
            Panel {
                T("${a["user"]["name"].s} · ${if (a["source"].s == "chat") "AI chat" else "Quick recommendation"}", bold = true)
                T("${fmt(a["createdAt"].s)} · ${a["status"].s}", muted = true); T("\"${a["message"].s}\"", modifier = Modifier.padding(top = 4.dp))
                if (a["status"].s == "OPEN") Btn("Mark reviewed") { scope.go { Api.put("/admin/emergency-alerts/${a["id"].s}/review"); load() } }
            }
        }
    }
}

@Composable
fun AdminAiGuard() {
    var source by remember { mutableStateOf<String?>(null) }; var list by remember { mutableStateOf<List<JsonElement>>(emptyList()) }
    LaunchedEffect(source) { quiet { list = Api.get("/admin/ai-guard-events", mapOf("source" to source)).list } }
    Screen {
        T("Each row is an AI answer the safety check stopped before a patient saw it. RETRIED = the AI was asked again and the second answer was used. REPLACED = a fixed safe message was shown instead. Share frequent categories with your clinical reviewer to tune the rules.", muted = true, size = 12, modifier = Modifier.padding(bottom = 8.dp))
        Chips { listOf<Pair<String?, String>>(null to "All", "chat" to "Chat", "recommendation" to "Quick recommendation", "summary" to "Report summary").forEach { (k, l) -> Chip(l, source == k) { source = k } } }
        if (list.isEmpty()) T("Nothing blocked yet.", muted = true)
        list.forEach { e ->
            Panel {
                T("${e["action"].s} · ${e["source"].s}", bold = true)
                T("${fmt(e["createdAt"].s)} · ${e["categories"].list.joinToString(", ") { it.s }}", muted = true); T("\"${e["snippet"].s}\"", modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}
