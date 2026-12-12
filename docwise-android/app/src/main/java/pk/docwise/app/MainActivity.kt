@file:OptIn(ExperimentalMaterial3Api::class)

package pk.docwise.app

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument

class DocWiseApp : Application() {
    override fun onCreate() { super.onCreate(); Session.init(this) }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { DocTheme { Root() } }
    }
}

private val AUTH = setOf("onboarding", "login", "register", "forgot", "doctorRegister")

@Composable
private fun Plain(content: @Composable () -> Unit) = Box(Modifier.fillMaxSize().background(C.bg).systemBarsPadding()) { content() }

private fun arg(e: androidx.navigation.NavBackStackEntry, k: String) = e.arguments?.getString(k) ?: ""

@Composable
fun Root() {
    val nav = rememberNavController(); val ctx = LocalContext.current
    val start = remember { if (Session.user != null) "main" else if (Session.langChosen) "login" else "onboarding" }
    val notifPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}

    CompositionLocalProvider(LocalNav provides nav) {
        NavHost(nav, startDestination = start) {
            composable("onboarding") { Plain { Onboarding() } }
            composable("login") { Plain { Login() } }
            composable("register") { Page("Create account") { Register() } }
            composable("forgot") { Page("Reset password") { Forgot() } }
            composable("doctorRegister") { Page("Doctor registration") { DoctorRegister() } }
            composable("main") { Main() }

            composable("aichat") { Page("AI Symptom Assistant") { AIChat() } }
            composable("doctors?sid={sid}", arguments = listOf(navArgument("sid") { type = NavType.StringType; nullable = true; defaultValue = null })) { e ->
                Page("Doctors") { Doctors(e.arguments?.getString("sid")) }
            }
            composable("doctor/{id}") { e -> Page("Doctor") { DoctorProfile(arg(e, "id")) } }
            composable("consult/{id}") { e -> Page("Consultation") { Consult(arg(e, "id")) } }
            composable("review/{id}") { e -> Page("Rate your visit") { Review(arg(e, "id")) } }
            composable("sharedReports/{id}") { e -> Page("Shared reports") { SharedReports(arg(e, "id")) } }
            composable("healthProfile") { Page("Health profile") { HealthProfile() } }
            composable("notifications") { Page("Notifications") { Notifications() } }
            composable("notifSettings") { Page("Notification settings") { NotificationSettings() } }
            composable("family") { Page("Family profiles") { Family() } }
            composable("prescriptions") { Page("Prescriptions") { Prescriptions() } }
            composable("prescriptionForm") { Page(if (Args.rx == null) "Add prescription" else "Edit prescription") { PrescriptionForm() } }
            composable("security") { Page("Password & account") { AccountSecurity() } }
            composable("file") { Page("File") { FileViewer() } }
            composable("map") { Page("Doctors on map") { DoctorsMap() } }

            composable("doctorEdit") { Page("Edit profile") { DoctorEdit() } }
            composable("doctorCreds") { Page("Credentials") { DoctorCredentials() } }
            composable("doctorSchedule") { Page("Manage slots") { DoctorSchedule() } }
            composable("visitSummary/{id}") { e -> Page("Visit summary") { VisitSummary(arg(e, "id")) } }
            composable("doctorReviews") { Page("My reviews") { DoctorReviews() } }

            composable("adminUsers") { Page("Users") { AdminUsers() } }
            composable("adminAppts") { Page("Appointments") { AdminAppointments() } }
            composable("adminSpecs") { Page("Specialties") { AdminSpecialties() } }
            composable("adminDoctors") { Page("Doctors") { AdminDoctors() } }
            composable("adminAnalytics") { Page("Analytics") { AdminAnalytics() } }
            composable("adminEmergency") { Page("Emergency alerts") { AdminEmergency() } }
            composable("adminAi") { Page("AI safety log") { AdminAiGuard() } }
            composable("adminSettings") { Page("Platform settings") { AdminSettings() } }
        }
        ConfirmHost()
    }

    // Signing in / out switches between the auth screens and the main app.
    val uid = Session.user?.id
    LaunchedEffect(uid) {
        val r = nav.currentDestination?.route
        if (uid != null) {
            if (r in AUTH) nav.navigate("main") { popUpTo(nav.graph.id) { inclusive = true } }
            Notifier.start(ctx)
            if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else if (r != null && r !in AUTH) {
            nav.navigate("login") { popUpTo(nav.graph.id) { inclusive = true } }
        }
    }
}

private class Tab(val icon: String, val label: String)

@Composable
fun Main() {
    val role = Session.user?.role
    val tabs = when (role) {
        "DOCTOR" -> listOf(Tab("🏥", "Practice"), Tab("📅", t("appts")), Tab("👤", t("profile")))
        "ADMIN" -> listOf(Tab("🛠️", "Admin"), Tab("👤", t("profile")))
        else -> listOf(Tab("🏠", t("home")), Tab("📅", t("appts")), Tab("📄", t("reports")), Tab("👤", t("profile")))
    }
    val idx = Args.tab.coerceIn(0, tabs.lastIndex)
    Scaffold(
        containerColor = C.bg,
        topBar = { TopAppBar(title = { Text(tabs[idx].label, color = C.text) }, colors = TopAppBarDefaults.topAppBarColors(containerColor = C.card)) },
        bottomBar = {
            NavigationBar(containerColor = C.card) {
                tabs.forEachIndexed { i, tb ->
                    NavigationBarItem(
                        selected = i == idx,
                        onClick = { Args.tab = i },
                        icon = { Text(tb.icon) },
                        label = { Text(tb.label) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when (role) {
                "DOCTOR" -> when (idx) { 0 -> DoctorHome(); 1 -> Appointments(); else -> Profile() }
                "ADMIN" -> if (idx == 0) Admin() else Profile()
                else -> when (idx) { 0 -> Home(); 1 -> Appointments(); 2 -> Reports(); else -> Profile() }
            }
        }
    }
}
