@file:OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)

package pk.docwise.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlinx.serialization.json.JsonElement

// ───────────── Palette (same colours as the old app) ─────────────
class Pal(
    val primary: Color, val accent: Color, val bg: Color, val card: Color, val text: Color, val muted: Color,
    val subtle: Color, val danger: Color, val dangerBg: Color, val ok: Color, val line: Color, val chip: Color,
    val inputBg: Color, val dark: Boolean,
)

val LIGHT = Pal(
    Color(0xFF0284C7), Color(0xFF0D9488), Color(0xFFF8FAFC), Color.White, Color(0xFF0F172A), Color(0xFF64748B),
    Color(0xFF94A3B8), Color(0xFFEF4444), Color(0xFFFEF2F2), Color(0xFF10B981), Color(0xFFE2E8F0), Color(0xFFF1F5F9),
    Color.White, false,
)
val DARK = Pal(
    Color(0xFF38BDF8), Color(0xFF14B8A6), Color(0xFF0B1320), Color(0xFF152238), Color(0xFFF8FAFC), Color(0xFF94A3B8),
    Color(0xFF64748B), Color(0xFFF87171), Color(0xFF371518), Color(0xFF34D399), Color(0xFF1E2E4A), Color(0xFF1A2942),
    Color(0xFF111C2E), true,
)
val LocalPal = staticCompositionLocalOf { LIGHT }
val C: Pal @Composable @ReadOnlyComposable get() = LocalPal.current
val LocalNav = staticCompositionLocalOf<NavHostController> { error("No NavController") }

@Composable
fun DocTheme(content: @Composable () -> Unit) {
    val dark = when (Session.theme) { "dark" -> true; "light" -> false; else -> isSystemInDarkTheme() }
    val p = if (dark) DARK else LIGHT
    val cs = if (dark) darkColorScheme(primary = p.primary, background = p.bg, surface = p.card, onSurface = p.text, onBackground = p.text)
    else lightColorScheme(primary = p.primary, background = p.bg, surface = p.card, onSurface = p.text, onBackground = p.text)
    CompositionLocalProvider(
        LocalPal provides p,
        LocalLayoutDirection provides if (Session.lang == "ur") LayoutDirection.Rtl else LayoutDirection.Ltr,
    ) { MaterialTheme(colorScheme = cs, content = content) }
}

// ───────────── Building blocks ─────────────
@Composable
fun Screen(scroll: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    val m = Modifier.fillMaxSize().background(C.bg).imePadding()
    if (scroll) Column(m.verticalScroll(rememberScrollState()).padding(20.dp).padding(bottom = 36.dp), content = content)
    else Column(m.padding(20.dp), content = content)
}

@Composable
fun Page(title: String, back: Boolean = true, content: @Composable () -> Unit) {
    val nav = LocalNav.current
    Scaffold(
        containerColor = C.bg,
        topBar = {
            TopAppBar(
                title = { Text(title, color = C.text) },
                navigationIcon = {
                    if (back) IconButton(onClick = { nav.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = C.text)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = C.card),
            )
        },
    ) { pad -> Box(Modifier.padding(pad).fillMaxSize()) { content() } }
}

@Composable
fun T(
    text: String, modifier: Modifier = Modifier, muted: Boolean = false, bold: Boolean = false, size: Int = 15,
    color: Color? = null, align: TextAlign? = null,
) = Text(
    text, modifier, color = color ?: if (muted) C.muted else C.text, fontSize = size.sp, lineHeight = (size * 1.45f).sp,
    fontWeight = if (bold) FontWeight.Bold else null, textAlign = align,
)

@Composable
fun H(text: String, align: TextAlign? = null) =
    Text(text, Modifier.fillMaxWidth().padding(bottom = 8.dp), color = C.text, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, textAlign = align)

@Composable
fun Panel(
    modifier: Modifier = Modifier, border: Color? = null, bg: Color? = null, content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(20.dp)
    Column(
        modifier.fillMaxWidth().padding(bottom = 16.dp).clip(shape).background(bg ?: C.card)
            .border(1.dp, border ?: C.line, shape).padding(18.dp),
        content = content,
    )
}

@Composable
fun Btn(
    title: String, modifier: Modifier = Modifier, kind: String = "primary", enabled: Boolean = true,
    loading: Boolean = false, onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(14.dp)
    val m = modifier.fillMaxWidth().padding(vertical = 5.dp).heightIn(min = 50.dp)
    val on = enabled && !loading
    val fg = if (kind == "ghost" || kind == "soft") C.primary else Color.White
    val label: @Composable RowScope.() -> Unit = {
        if (loading) CircularProgressIndicator(Modifier.size(18.dp), color = fg, strokeWidth = 2.dp)
        else Text(title, color = fg, fontWeight = FontWeight.Bold, fontSize = 15.sp)
    }
    if (kind == "ghost") OutlinedButton(onClick, m, on, shape = shape, border = BorderStroke(1.dp, C.line), content = label)
    else Button(
        onClick, m, on, shape = shape,
        colors = ButtonDefaults.buttonColors(
            containerColor = when (kind) { "danger" -> C.danger; "soft" -> C.chip; else -> C.primary },
            disabledContainerColor = C.line,
        ),
        content = label,
    )
}

@Composable
fun Field(
    label: String, value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier,
    keyboard: KeyboardType = KeyboardType.Text, password: Boolean = false, multiline: Boolean = false,
    error: String? = null, placeholder: String = "", maxLen: Int = Int.MAX_VALUE,
) {
    var showPassword by remember { mutableStateOf(false) }
    Column(modifier.fillMaxWidth().padding(bottom = 14.dp)) {
        OutlinedTextField(
            value = value, onValueChange = { if (it.length <= maxLen) onChange(it) },
            modifier = Modifier.fillMaxWidth(), label = { Text(label) },
            placeholder = if (placeholder.isEmpty()) null else ({ Text(placeholder, color = C.subtle) }),
            isError = error != null, singleLine = !multiline, minLines = if (multiline) 3 else 1,
            visualTransformation = if (password && !showPassword) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = KeyboardOptions(keyboardType = if (password) KeyboardType.Password else keyboard),
            trailingIcon = if (password) {
                {
                    IconButton(onClick = { showPassword = !showPassword }) {
                        Text(if (showPassword) "👁️‍🗨️" else "👁️", fontSize = 16.sp)
                    }
                }
            } else null,
            shape = RoundedCornerShape(14.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = C.text, unfocusedTextColor = C.text, focusedContainerColor = C.inputBg,
                unfocusedContainerColor = C.inputBg, focusedBorderColor = C.primary, unfocusedBorderColor = C.line,
                errorBorderColor = C.danger, focusedLabelColor = C.primary, unfocusedLabelColor = C.muted, cursorColor = C.primary,
            ),
        )
        if (error != null) T("⚠️ $error", color = C.danger, size = 12, modifier = Modifier.padding(top = 4.dp))
    }
}

@Composable
fun Chip(label: String, on: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(24.dp)
    Box(
        Modifier.clip(shape).background(if (on) C.primary else C.chip).border(1.dp, if (on) C.primary else C.line, shape)
            .clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
    ) { Text(label, color = if (on) Color.White else C.muted, fontWeight = FontWeight.SemiBold, fontSize = 14.sp) }
}

/** A wrapping row of chips. */
@Composable
fun Chips(content: @Composable () -> Unit) = FlowRow(
    Modifier.fillMaxWidth().padding(bottom = 8.dp),
    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
) { content() }

@Composable
fun SwitchRow(title: String, hint: String? = null, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            T(title, bold = hint != null)
            if (hint != null) T(hint, muted = true, size = 12)
        }
        Switch(checked, onChange, enabled = enabled)
    }
}

@Composable
fun Disclaimer() {
    Box(Modifier.fillMaxWidth().padding(top = 14.dp).clip(RoundedCornerShape(12.dp)).background(C.chip).padding(12.dp)) {
        T("🛡️ " + t("disclaimer"), muted = true, size = 12)
    }
}

@Composable
fun Spinner(modifier: Modifier = Modifier) =
    Box(modifier.fillMaxWidth().padding(30.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = C.primary) }

@Composable
fun Label(text: String) = T(text, muted = true, modifier = Modifier.padding(top = 6.dp, bottom = 6.dp))

@Composable
fun SpaceRow(content: @Composable RowScope.() -> Unit) =
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically, content = content)

/** Image that needs the login token (patient photo, reports, credentials). */
@Composable
fun AuthImage(url: String, modifier: Modifier, fit: ContentScale = ContentScale.Crop) {
    val ctx = LocalContext.current
    val req = ImageRequest.Builder(ctx).data(url).apply { Session.token?.let { addHeader("Authorization", "Bearer $it") } }.build()
    AsyncImage(model = req, contentDescription = null, modifier = modifier.background(C.line), contentScale = fit)
}

@Composable
fun Avatar(d: JsonElement, size: Int = 56, name: String = d["user"]["name"].s) {
    val m = Modifier.size(size.dp).clip(CircleShape)
    if (d["photoPath"].s.isNotEmpty())
        AsyncImage(model = Api.photoUrl(d["id"].s, d["photoPath"].s), contentDescription = null, modifier = m.background(C.line), contentScale = ContentScale.Crop)
    else Box(m.background(C.chip), contentAlignment = Alignment.Center) { T(name.take(1), bold = true, color = C.primary) }
}

@Composable
fun ConfirmHost() {
    val c = Ui.confirm ?: return
    AlertDialog(
        onDismissRequest = { Ui.confirm = null },
        title = { Text(c.title) },
        text = if (c.msg.isEmpty()) null else ({ Text(c.msg) }),
        confirmButton = { TextButton(onClick = { Ui.confirm = null; c.onYes() }) { Text(c.yes, color = if (c.danger) C.danger else C.primary) } },
        dismissButton = { TextButton(onClick = { Ui.confirm = null }) { Text("Cancel") } },
    )
}
