package com.namanbansal.forge.tools.device

import android.hardware.Sensor
import com.namanbansal.forge.ui.theme.ForgeType
import com.namanbansal.forge.ui.screens.RoundIconButton
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.clip
import androidx.compose.material3.Text
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.namanbansal.forge.core.device.LevelMath
import com.namanbansal.forge.core.device.LowPass3
import com.namanbansal.forge.core.device.SensorEffect
import com.namanbansal.forge.core.device.Tilt
import com.namanbansal.forge.core.device.ZeroCrossDetector
import com.namanbansal.forge.core.device.rememberSensorHub
import com.namanbansal.forge.core.device.rememberToolPrefs
import com.namanbansal.forge.tools.ToolHost
import com.namanbansal.forge.ui.components.ForgeButton
import com.namanbansal.forge.ui.components.InfoNote
import com.namanbansal.forge.ui.icons.ForgeIcons
import com.namanbansal.forge.ui.toolkit.KeepScreenOn
import com.namanbansal.forge.ui.toolkit.rememberHaptics
import com.namanbansal.forge.ui.theme.ForgeTheme
import kotlin.math.abs
import kotlin.math.hypot

private val LevelGreen = Color(0xFF2FB36A)

/** D1: bubble level for flat surfaces and a bar level for a phone standing on its edge. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LevelScreen(host: ToolHost) {
    val hub = rememberSensorHub()
    val prefs = rememberToolPrefs()
    val haptics = rememberHaptics()
    val c = ForgeTheme.colors
    var mode by rememberSaveable { mutableIntStateOf(0) } // 0 surface, 1 edge
    var locked by rememberSaveable { mutableStateOf(false) }
    var frozenX by rememberSaveable { mutableFloatStateOf(0f) }
    var frozenY by rememberSaveable { mutableFloatStateOf(0f) }
    var frozenEdge by rememberSaveable { mutableFloatStateOf(0f) }
    var offX by remember { mutableFloatStateOf(prefs.float("level.offX", 0f)) }
    var offY by remember { mutableFloatStateOf(prefs.float("level.offY", 0f)) }
    var offEdge by remember { mutableFloatStateOf(prefs.float("level.offEdge", 0f)) }
    var rawTilt by remember { mutableStateOf(Tilt(0f, 0f, 0f)) }
    var rawEdge by remember { mutableFloatStateOf(0f) }
    val filter = remember { LowPass3(0.15f) }
    val zero = remember { ZeroCrossDetector() }
    val hasGravity = remember(hub) { hub.isAvailable(Sensor.TYPE_GRAVITY) }
    val hasAny = hasGravity || remember(hub) { hub.isAvailable(Sensor.TYPE_ACCELEROMETER) }
    val sensorType = if (hasGravity) Sensor.TYPE_GRAVITY else Sensor.TYPE_ACCELEROMETER

    if (hasAny) SensorEffect(hub, sensorType) { s ->
        filter.push(s.values[0], s.values[1], s.values[2])
        rawTilt = LevelMath.surfaceTilt(filter.x, filter.y, filter.z)
        rawEdge = LevelMath.edgeAngle(filter.x, filter.y)
        if (!locked) {
            val shown = if (mode == 0) hypot(rawTilt.x - offX, rawTilt.y - offY) else abs(rawEdge - offEdge)
            if (zero.update(shown)) haptics.tick()
        }
    }

    val x = if (locked) frozenX else rawTilt.x - offX
    val y = if (locked) frozenY else rawTilt.y - offY
    val edge = if (locked) frozenEdge else rawEdge - offEdge
    val total = if (mode == 0) hypot(x, y) else abs(edge)
    val isLevel = total < 0.5f

    KeepScreenOn()
    val hold = {
        if (!locked) { frozenX = x; frozenY = y; frozenEdge = edge }
        locked = !locked
        haptics.tick()
    }
    fun calibrate() {
        offX = rawTilt.x; offY = rawTilt.y; offEdge = rawEdge
        prefs.putFloat("level.offX", offX); prefs.putFloat("level.offY", offY); prefs.putFloat("level.offEdge", offEdge)
        locked = false
        haptics.tick()
    }
    fun reset() {
        offX = 0f; offY = 0f; offEdge = 0f
        prefs.remove("level.offX"); prefs.remove("level.offY"); prefs.remove("level.offEdge")
    }
    val calibrated = offX != 0f || offY != 0f || offEdge != 0f
    var menu by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundIconButton(ForgeIcons.Close, "Close", host.onBack)
            Text("Level", style = ForgeType.Title, color = c.text, modifier = Modifier.weight(1f).padding(start = 4.dp))
            Box {
                RoundIconButton(ForgeIcons.Settings, "Level options", { menu = true })
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, containerColor = c.surface2) {
                    DropdownMenuItem(text = { Text(if (mode == 0) "Edge level" else "Surface level") }, onClick = { mode = 1 - mode; menu = false })
                    DropdownMenuItem(text = { Text("Reset calibration") }, enabled = calibrated, onClick = { reset(); menu = false })
                }
            }
        }
        if (!hasAny) {
            Column(Modifier.padding(16.dp)) { SensorMissing("accelerometer", icon = ForgeIcons.Level) }
            return@Column
        }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            val value = LevelMath.tenths(if (mode == 0) total else edge)
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Tilt ${LevelMath.tenths(total)}" }) {
                Text("$value°", style = ForgeType.Display.copy(fontSize = 72.sp, lineHeight = 80.sp), color = c.ember)
                Text(
                    when {
                        locked -> "Held · tap Release"
                        isLevel -> "Level"
                        mode == 1 -> "Off horizontal / vertical"
                        abs(x) >= abs(y) -> if (x > 0) "Left side is higher" else "Right side is higher"
                        else -> "Tilted front to back"
                    },
                    style = ForgeType.Small, color = c.text2,
                )
            }
            val (bx, by) = LevelMath.bubbleOffset(Tilt(x, y, total))
            BarVial(if (mode == 0) x else edge, isLevel, Modifier.fillMaxWidth().height(120.dp))
            if (mode == 0) BubbleDial(bx, by, isLevel, Modifier.fillMaxWidth(0.72f).aspectRatio(1f))
            else InfoNote("Stand the phone on its edge on the surface or against the post you want to check.")
        }
        Column(Modifier.padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            ForgeButton(if (locked) "Release" else "Hold", onClick = hold, icon = ForgeIcons.Pause, modifier = Modifier.fillMaxWidth())
            Text(
                "Zero here · press and hold to calibrate", style = ForgeType.Small, color = c.text2,
                modifier = Modifier.padding(vertical = 4.dp).clip(RoundedCornerShape(12.dp))
                    .combinedClickable(onClick = { haptics.tick() }, onLongClickLabel = "Calibrate", onLongClick = ::calibrate).padding(12.dp),
            )
        }
    }
}

/** The metal body around a vial: a soft top-lit gradient, the same idea in both themes. */
@Composable
private fun metal(): Brush = if (ForgeTheme.colors.isDark) Brush.verticalGradient(listOf(Color(0xFF3A3A40), Color(0xFF151517)))
else Brush.verticalGradient(listOf(Color(0xFFFFFFFF), Color(0xFFC4C2BF)))

@Composable
private fun BubbleDial(bx: Float, by: Float, level: Boolean, modifier: Modifier) {
    val dark = ForgeTheme.colors.isDark
    val body = metal()
    val liquid = if (dark) Color(0xFF4A5340) else Color(0xFFC4D3B0)
    val bubble = if (dark) Color(0xFFB4C39C) else Color(0xFFEEF6E2)
    val line = if (dark) Color(0x99FFFFFF) else Color(0x99000000)
    Canvas(modifier) {
        val r = size.minDimension / 2f
        val center = Offset(size.width / 2, size.height / 2)
        drawCircle(body, r, center)
        val inner = r * 0.8f
        drawCircle(liquid, inner, center)
        drawCircle(if (level) LevelGreen else Color(0x55000000), inner, center, style = Stroke(width = r * 0.04f))
        drawLine(line, Offset(center.x - inner, center.y), Offset(center.x + inner, center.y), 3f)
        drawLine(line, Offset(center.x, center.y - inner), Offset(center.x, center.y + inner), 3f)
        val br = r * 0.24f
        drawCircle(liquid, br * 1.2f, center)
        drawCircle(line, br * 1.2f, center, style = Stroke(width = 3f))
        val travel = inner - br
        val p = Offset(center.x + bx * travel, center.y + by * travel)
        drawCircle(bubble, br, p)
        drawArc(Color.White, 200f, 70f, false, Offset(p.x - br * 0.65f, p.y - br * 0.65f), Size(br * 1.3f, br * 1.3f), style = Stroke(width = br * 0.14f))
    }
}

/** Horizontal vial: the bubble slides towards the high end, +/-10 degrees across the tube. */
@Composable
private fun BarVial(angle: Float, level: Boolean, modifier: Modifier) {
    val dark = ForgeTheme.colors.isDark
    val body = metal()
    val liquid = if (dark) Color(0xFF4A5340) else Color(0xFFC4D3B0)
    val bubble = if (dark) Color(0xFFB4C39C) else Color(0xFFEEF6E2)
    val line = if (dark) Color(0x99FFFFFF) else Color(0x99000000)
    Canvas(modifier) {
        drawRoundRect(body, Offset.Zero, size, CornerRadius(24f))
        val screw = size.height * 0.03f
        for (sx in listOf(size.height * 0.14f, size.width - size.height * 0.14f)) for (sy in listOf(size.height * 0.14f, size.height * 0.86f)) {
            drawCircle(Color(0x55000000), screw, Offset(sx, sy))
        }
        val h = size.height * 0.52f
        val left = size.width * 0.09f
        val top = (size.height - h) / 2
        val w = size.width - left * 2
        drawRoundRect(liquid, Offset(left, top), Size(w, h), CornerRadius(h / 2))
        drawRoundRect(if (level) LevelGreen else Color(0x55000000), Offset(left, top), Size(w, h), CornerRadius(h / 2), style = Stroke(5f))
        val mid = size.width / 2
        val bw = h * 1.2f
        val bh = h * 0.72f
        val travel = w / 2 - bw / 2 - 4f
        val bx = mid + (-(angle) / 10f).coerceIn(-1f, 1f) * travel
        drawOval(bubble, Offset(bx - bw / 2, top + (h - bh) / 2), Size(bw, bh))
        drawArc(Color.White, 215f, 80f, false, Offset(bx - bw * 0.3f, top + h * 0.22f), Size(bw * 0.6f, bh * 0.7f), style = Stroke(width = h * 0.06f))
        val gap = bw * 0.58f
        drawLine(line, Offset(mid - gap, top + 3f), Offset(mid - gap, top + h - 3f), 3f)
        drawLine(line, Offset(mid + gap, top + 3f), Offset(mid + gap, top + h - 3f), 3f)
    }
}
