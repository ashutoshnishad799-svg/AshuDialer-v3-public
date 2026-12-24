package com.ashudialer.app.ui.screens

import android.content.Context
import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.*
import com.ashudialer.app.telecom.AudioRoute

object HyperStyle {
    private fun p(c: Context) = c.getSharedPreferences("hyper_style", Context.MODE_PRIVATE)
    private var live by mutableStateOf<Boolean?>(null)
    fun enabled(c: Context) = live ?: p(c).getBoolean("on", false)
    fun set(c: Context, v: Boolean) { live = v; p(c).edit().putBoolean("on", v).apply() }
}

@Composable
internal fun HyperOsCallScreen(
    name: String, connected: Boolean, onHold: Boolean, connectTime: Long,
    muted: Boolean, recording: Boolean, canRecord: Boolean, canHold: Boolean,
    routes: List<AudioRoute>, route: AudioRoute, ending: Boolean,
    onVideo: (() -> Unit)?, onAddCall: () -> Unit, onMute: () -> Unit, onHoldToggle: () -> Unit,
    onRecord: () -> Unit, onRoute: (AudioRoute) -> Unit, onDtmf: (Char) -> Unit, onEnd: () -> Unit,
    onMore: () -> Unit, onMessage: () -> Unit, modifier: Modifier = Modifier
) {
    var keypad by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var seconds by remember { mutableStateOf(0L) }
    LaunchedEffect(connected, connectTime) {
        val start = if (connectTime > 0) connectTime else System.currentTimeMillis()
        while (connected || connectTime > 0) {
            seconds = (System.currentTimeMillis() - start) / 1000
            kotlinx.coroutines.delay(500)
        }
    }
    HyperBackdrop(modifier) {
        Box(Modifier.fillMaxWidth()) {
            if (recording) RecWave(Modifier.align(Alignment.Center))
            IconButton(onMore, Modifier.align(Alignment.CenterEnd)) { Icon(Icons.Filled.MoreVert, "More", tint = Color.White.copy(alpha = .7f)) }
        }
        Spacer(Modifier.height(16.dp))
        Text(name, color = Color.White, fontSize = 38.sp, maxLines = 1)
        Text(
            if (onHold) "On hold" else if (connected) "%02d:%02d".format(seconds / 60, seconds % 60) else "Calling…",
            color = Color.White.copy(alpha = .6f), fontSize = 17.sp
        )
        Spacer(Modifier.weight(1f))
        AnimatedContent(keypad, label = "pad", transitionSpec = {
            (fadeIn() + scaleIn(initialScale = .9f)) togetherWith (fadeOut() + scaleOut(targetScale = .9f))
        }) { pad ->
            Column(verticalArrangement = Arrangement.spacedBy(if (pad) 16.dp else 24.dp)) {
                if (pad) listOf("123", "456", "789", "*0#").forEach { r ->
                    HyperRow { r.forEach { d -> HyperButton(null, "", text = d.toString(), sub = listOf("+", "", "ABC", "DEF", "GHI", "JKL", "MNO", "PQRS", "TUV", "WXYZ").getOrElse(d.digitToIntOrNull() ?: 1) { "" }) { onDtmf(d) } } }
                } else {
                    HyperRow {
                        HyperButton(Icons.Filled.Videocam, "Video call", enabled = onVideo != null) { onVideo?.invoke() }
                        HyperButton(Icons.Filled.Add, "Add call") { onAddCall() }
                        HyperButton(Icons.Filled.ChatBubble, "Messages") { onMessage() }
                    }
                    HyperRow {
                        HyperButton(Icons.Filled.MicOff, "Mute", active = muted) { onMute() }
                        HyperButton(Icons.Filled.Pause, "Hold", active = onHold, enabled = canHold) { onHoldToggle() }
                        HyperButton(Icons.Filled.GraphicEq, "Record", active = recording, enabled = canRecord) { onRecord() }
                    }
                }
            }
        }
        Spacer(Modifier.height(60.dp))
        HyperRow {
            Box {
                val bt = AudioRoute.BLUETOOTH in routes
                HyperButton(if (bt) Icons.Filled.Bluetooth else Icons.Filled.VolumeUp, "",
                    active = route == AudioRoute.BLUETOOTH || route == AudioRoute.SPEAKER) {
                    if (bt) menu = true
                    else onRoute(if (route == AudioRoute.SPEAKER) AudioRoute.EARPIECE else AudioRoute.SPEAKER)
                }
                DropdownMenu(menu, { menu = false }) {
                    routes.forEach { r ->
                        DropdownMenuItem(
                            text = { Text(r.name.replace('_', ' ').lowercase().replaceFirstChar { it.uppercase() }) },
                            trailingIcon = { if (r == route) Icon(Icons.Filled.Check, null) },
                            onClick = { menu = false; onRoute(r) }
                        )
                    }
                }
            }
            HyperButton(Icons.Filled.CallEnd, "", color = Color(0xFFFA382E), enabled = !ending) { onEnd() }
            HyperButton(Icons.Filled.Dialpad, "", active = keypad) { keypad = !keypad }
        }
    }
}

@Composable
private fun HyperRow(content: @Composable RowScope.() -> Unit) =
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly, content = content)

@Composable
private fun HyperButton(
    icon: ImageVector?, label: String, text: String = "", active: Boolean = false,
    enabled: Boolean = true, color: Color? = null, sub: String = "", onClick: () -> Unit
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) .9f else 1f, label = "press")
    val tint = if (active) Color.Black else Color.White
    Column(Modifier.width(80.dp).alpha(if (enabled) 1f else .4f), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(68.dp).scale(scale).clip(CircleShape)
                .background(color ?: if (active) Color(0xFFD6D2CD) else Color.Black.copy(alpha = .2f))
                .clickable(source, null, enabled = enabled, onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            if (icon != null) Icon(icon, label.ifEmpty { null }, tint = tint, modifier = Modifier.size(30.dp))
            else Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(text, color = tint, fontSize = 34.sp, lineHeight = 36.sp)
                if (sub.isNotEmpty()) Text(sub, color = tint, fontSize = 9.5.sp, lineHeight = 11.sp, letterSpacing = 2.sp)
            }
        }
        if (label.isNotEmpty()) Text(label, color = Color.White, fontSize = 14.sp, maxLines = 1, softWrap = false, modifier = Modifier.padding(top = 8.dp))
    }
}

/** App-wide HyperOS-like colours for dialer, recents, contacts and settings. */
@Composable
fun hyperPalette(base: com.ashudialer.app.ui.theme.DialerPalette): com.ashudialer.app.ui.theme.DialerPalette {
    if (!HyperStyle.enabled(androidx.compose.ui.platform.LocalContext.current)) return base
    val d = base.isDark
    val bg = if (d) Color.Black else Color(0xFFF7F7F7)
    val card = if (d) Color(0xFF1C1C1E) else Color.White
    val blue = Color(0xFF3482FF)
    return base.copy(
        background = SolidColor(bg), opaqueBackground = SolidColor(bg), glass = false, solidBackground = bg, cardBackground = card, cardBorder = card,
        navBackground = bg, accent = blue, accentSoft = blue.copy(alpha = .15f),
        textPrimary = if (d) Color.White else Color.Black, textSecondary = Color(0xFF8C8C91),
        searchBackground = if (d) card else Color(0xFFEDEDED), callGreen = Color(0xFF32C759)
    )
}

@Composable
internal fun HyperOsIncomingScreen(
    name: String, number: String, spam: Boolean,
    onAccept: () -> Unit, onDecline: () -> Unit, onMessage: () -> Unit, modifier: Modifier = Modifier
) {
    val enter = remember { androidx.compose.animation.core.MutableTransitionState(false).apply { targetState = true } }
    val bounce by androidx.compose.animation.core.rememberInfiniteTransition(label = "ring").animateFloat(
        0f, -14f,
        androidx.compose.animation.core.infiniteRepeatable(
            androidx.compose.animation.core.tween(600), androidx.compose.animation.core.RepeatMode.Reverse
        ), label = "bounce"
    )
    HyperBackdrop(modifier) {
        Spacer(Modifier.height(64.dp))
        Text(name, color = Color.White, fontSize = 28.67.sp, maxLines = 1)
        Text(if (number != name) number else "Incoming call", color = Color.White.copy(alpha = .6f), fontSize = 18.sp)
        if (spam) Text("Likely spam", color = Color(0xFFFF6B60), fontSize = 16.sp)
        Spacer(Modifier.weight(1f))
        AnimatedVisibility(enter, enter = fadeIn() + slideInVertically(androidx.compose.animation.core.spring(dampingRatio = .7f)) { it }) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                HyperButton(Icons.Filled.ChatBubble, "Message") { onMessage() }
                Spacer(Modifier.height(48.dp))
                HyperRow {
                    HyperButton(Icons.Filled.CallEnd, "Decline", color = Color(0xFFFA382E)) { onDecline() }
                    Box(Modifier.offset(y = bounce.dp)) {
                        HyperButton(Icons.Filled.Call, "Answer", color = Color(0xFF32C759)) { onAccept() }
                    }
                }
            }
        }
    }
}

/** Blurred wallpaper (lock, else home) when readable; otherwise the window's own blurred wallpaper shows through. */
@Composable
private fun HyperBackdrop(modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val modern = android.os.Build.VERSION.SDK_INT >= 31
    val wall = remember {
        runCatching {
            val wm = android.app.WallpaperManager.getInstance(ctx)
            (wm.getWallpaperFile(android.app.WallpaperManager.FLAG_LOCK)
                ?: wm.getWallpaperFile(android.app.WallpaperManager.FLAG_SYSTEM))?.use {
                android.graphics.BitmapFactory.decodeFileDescriptor(it.fileDescriptor, null,
                    android.graphics.BitmapFactory.Options().apply { inSampleSize = if (modern) 8 else 32 })
            }?.asImageBitmap()
        }.getOrNull()
    }
    val windowBlur = android.os.Build.VERSION.SDK_INT >= 31 &&
        ctx.getSystemService(android.view.WindowManager::class.java).isCrossWindowBlurEnabled
    Box(modifier.fillMaxSize()) {
        if (wall != null) Image(wall, null, Modifier.matchParentSize().blur(40.dp), contentScale = ContentScale.Crop)
        else if (!windowBlur) Box(Modifier.matchParentSize().background(
            Brush.verticalGradient(listOf(Color(0xFF4A3A06), Color(0xFF3B1D02), Color(0xFF2A1502)))))
        if (wall != null || windowBlur) Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = .4f)))
        Column(Modifier.fillMaxSize().systemBarsPadding().padding(bottom = 52.dp),
            horizontalAlignment = Alignment.CenterHorizontally, content = content)
    }
}

@Composable
private fun RecWave(modifier: Modifier) {
    val t by androidx.compose.animation.core.rememberInfiniteTransition(label = "wave").animateFloat(
        0f, 6.283f, androidx.compose.animation.core.infiniteRepeatable(
            androidx.compose.animation.core.tween(900, easing = androidx.compose.animation.core.LinearEasing)
        ), label = "phase"
    )
    Canvas(modifier.size(140.dp, 28.dp)) {
        val step = size.width / 22
        repeat(22) { i ->
            val bar = size.height * (.2f + .8f * kotlin.math.abs(kotlin.math.sin(t + i * .7f)))
            drawRoundRect(
                Color(0xFFFF6B60),
                topLeft = androidx.compose.ui.geometry.Offset(i * step, (size.height - bar) / 2),
                size = androidx.compose.ui.geometry.Size(step * .5f, bar),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(step)
            )
        }
    }
}
