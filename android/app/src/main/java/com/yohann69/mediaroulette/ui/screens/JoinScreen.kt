package com.yohann69.mediaroulette.ui.screens

import androidx.compose.ui.draw.alpha
import android.Manifest
import android.content.pm.PackageManager
import android.util.Size
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.keyframes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.NotFoundException
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.yohann69.mediaroulette.R
import com.yohann69.mediaroulette.game.GameClient
import com.yohann69.mediaroulette.ui.GameMode
import com.yohann69.mediaroulette.ui.LocalApp
import com.yohann69.mediaroulette.ui.components.*
import kotlinx.coroutines.launch
import java.util.concurrent.Executors

/** The PIN in an invitation: app link, web link, or just the digits. */
fun pinFrom(text: String): String? =
    Regex("[?&]pin=(\\d{6})(?!\\d)").find(text)?.groupValues?.get(1)
        ?: Regex("/j/(\\d{6})(?!\\d)").find(text)?.groupValues?.get(1)
        ?: Regex("^\\s*(\\d{6})\\s*$").find(text)?.groupValues?.get(1)

@Composable
fun JoinScreen(pin: String, onPin: (String) -> Unit, onBack: () -> Unit) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    val gate = rememberLibraryGate()
    val haptics = LocalHapticFeedback.current
    val shake = remember { Animatable(0f) }
    var busy by remember { mutableStateOf(false) }
    var wrong by remember { mutableStateOf(false) }
    var offline by remember { mutableStateOf(false) }
    var scanning by remember { mutableStateOf(false) }

    suspend fun join() {
        if (busy || app.prefs.username.isBlank()) return
        busy = true
        try {
            if (!gate.allowed()) return onPin("")
            when (app.game.join(pin, app.prefs.username)) {
                GameClient.JoinResult.Ok -> Unit
                GameClient.JoinResult.Offline -> { offline = true; onPin("") }
                GameClient.JoinResult.NotFound -> {
                    wrong = true
                    haptics.performHapticFeedback(HapticFeedbackType.Reject)
                    shake.animateTo(0f, keyframes { durationMillis = 420; -22f at 60; 20f at 130; -14f at 210; 9f at 290; 0f at 420 })
                    onPin("")
                }
            }
        } finally { busy = false }
    }
    // Six digits are enough: no button to press.
    LaunchedEffect(pin) { if (pin.length == 6) scope.launch { join() } }

    if (scanning) {
        ScannerScreen({ scanning = false }) { scanning = false; wrong = false; onPin(it) }
        return
    }
    Page(stringResource(R.string.join_title), onBack) {
        Column(Modifier.fillMaxSize().padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            // The code sits in the middle, the keypad at the bottom: both within reach of one thumb.
            Column(Modifier.weight(1f), Arrangement.Center, Alignment.CenterHorizontally) {
                val spoken = stringResource(R.string.join_pin_label)
                Row(
                    Modifier.fillMaxWidth().offset { androidx.compose.ui.unit.IntOffset(shake.value.dp.roundToPx(), 0) }
                        .semantics(mergeDescendants = true) { contentDescription = "$spoken: ${pin.toList().joinToString(" ")}" },
                    Arrangement.spacedBy(6.dp),
                ) { repeat(6) { i -> Digit(pin.getOrNull(i), i == pin.length, wrong && pin.length == 6, Modifier.weight(1f)) } }
                Text(
                    if (wrong) stringResource(R.string.join_error) else "", Modifier.padding(top = 16.dp), textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.titleMedium,
                )
            }
            Box(contentAlignment = Alignment.Center) {
                Keypad(
                    !busy, onDigit = { if (pin.length < 6) { wrong = false; onPin(pin + it) } },
                    onDelete = { onPin(pin.dropLast(1)) }, onScan = { scanning = true }, Modifier.alpha(if (busy) 0f else 1f),
                )
                if (busy) LoadingIndicator(Modifier.size(96.dp))
            }
        }
    }
    if (offline) ConnectionDialog { offline = false }
}

@Composable
private fun Digit(digit: Char?, next: Boolean, error: Boolean, modifier: Modifier) {
    val c = MaterialTheme.colorScheme
    val color by animateColorAsState(if (error) c.errorContainer else if (digit != null) c.primary else if (next) c.surfaceContainerHighest else c.surfaceContainer, label = "digit")
    Box(modifier.aspectRatio(0.85f).background(color, morphingShape(MaterialShapes.Square, MaterialShapes.Cookie4Sided, digit != null, 0f)), Alignment.Center) {
        Text(digit?.toString().orEmpty(), color = if (error) c.onErrorContainer else c.onPrimary, style = MaterialTheme.typography.headlineLargeEmphasized)
    }
}

@Composable
private fun Keypad(enabled: Boolean, onDigit: (Char) -> Unit, onDelete: () -> Unit, onScan: () -> Unit, modifier: Modifier) {
    val haptics = LocalHapticFeedback.current
    val scan = stringResource(R.string.join_scan_qr)
    val delete = stringResource(R.string.delete_digit)
    Column(modifier.padding(bottom = 12.dp), Arrangement.spacedBy(4.dp)) {
        listOf("123", "456", "789", "q0<").forEach { row ->
            Row(Modifier.fillMaxWidth().height(68.dp), Arrangement.spacedBy(8.dp)) {
                row.forEach { key ->
                    val special = !key.isDigit()
                    androidx.compose.material3.Button(
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.KeyboardTap)
                            when (key) { 'q' -> onScan(); '<' -> onDelete(); else -> onDigit(key) }
                        },
                        enabled = enabled,
                        shapes = ButtonDefaults.shapesFor(56.dp),
                        modifier = Modifier.weight(1f).fillMaxSize(),
                        colors = when (key) {
                            'q' -> quietButton()
                            else -> ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface)
                        },
                    ) {
                        if (special) Icon(if (key == 'q') Icons.Rounded.QrCodeScanner else Icons.AutoMirrored.Rounded.Backspace, if (key == 'q') scan else delete, Modifier.size(32.dp))
                        else Text("$key", style = MaterialTheme.typography.headlineLargeEmphasized)
                    }
                }
            }
        }
    }
}

@Composable
private fun ScannerScreen(onBack: () -> Unit, onPin: (String) -> Unit) {
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it }
    LaunchedEffect(Unit) { if (!allowed) ask.launch(Manifest.permission.CAMERA) }
    BackHandler(onBack = onBack)
    Page(stringResource(R.string.qr_scanner_title), onBack) {
        Column(Modifier.fillMaxSize().padding(24.dp), Arrangement.spacedBy(24.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
            if (allowed) {
                CameraPreview(Modifier.fillMaxWidth().aspectRatio(1f).clip(MaterialShapes.Cookie4Sided.toShape()), onPin)
                Text(stringResource(R.string.qr_scanner_description), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
            } else {
                Surface(Modifier.size(140.dp), MaterialShapes.Cookie9Sided.toShape(), MaterialTheme.colorScheme.primaryContainer) {
                    Box(contentAlignment = Alignment.Center) { Icon(Icons.Rounded.PhotoCamera, null, Modifier.size(56.dp)) }
                }
                Text(stringResource(R.string.qr_scanner_camera_permission_message), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                BigButton(stringResource(R.string.qr_scanner_grant_permission), { ask.launch(Manifest.permission.CAMERA) })
            }
        }
    }
}

@Composable
private fun CameraPreview(modifier: Modifier, onPin: (String) -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val haptics = LocalHapticFeedback.current
    val found by rememberUpdatedState(onPin)
    val view = remember { PreviewView(context).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE } }
    DisposableEffect(owner) {
        val worker = Executors.newSingleThreadExecutor()
        val reader = MultiFormatReader().apply { setHints(mapOf(DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE))) }
        var provider: ProcessCameraProvider? = null
        var done = false
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            if (done) return@addListener
            provider = future.get()
            val analysis = ImageAnalysis.Builder()
                .setResolutionSelector(ResolutionSelector.Builder().setResolutionStrategy(ResolutionStrategy(Size(1280, 720), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER)).build())
                .build()
            analysis.setAnalyzer(worker) { image ->
                image.use {
                    val plane = it.planes[0]
                    val bytes = ByteArray(plane.buffer.remaining()).also(plane.buffer::get)
                    val source = PlanarYUVLuminanceSource(bytes, plane.rowStride, it.height, 0, 0, it.width, it.height, false)
                    val text = try { reader.decodeWithState(BinaryBitmap(HybridBinarizer(source))).text } catch (_: NotFoundException) { null } finally { reader.reset() }
                    val pin = text?.let(::pinFrom) ?: return@setAnalyzer
                    context.mainExecutor.execute {
                        if (!done) { done = true; haptics.performHapticFeedback(HapticFeedbackType.Confirm); found(pin) }
                    }
                }
            }
            val preview = Preview.Builder().build().also { it.surfaceProvider = view.surfaceProvider }
            runCatching { provider?.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis) }
        }, ContextCompat.getMainExecutor(context))
        onDispose { done = true; provider?.unbindAll(); worker.shutdown() }
    }
    AndroidView({ view }, modifier)
}
