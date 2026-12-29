package org.safescan.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.common.InputImage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException
import java.text.DateFormat
import java.util.Date
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

private data class SafeScanPalette(
    val ink: Color,
    val muted: Color,
    val paper: Color,
    val green: Color,
    val background: Color,
    val surface: Color,
    val divider: Color,
)

private val LightPalette = SafeScanPalette(
    ink = Color(0xFF171917),
    muted = Color(0xFF737875),
    paper = Color(0xFFF3F4F2),
    green = Color(0xFF078B61),
    background = Color.White,
    surface = Color.White,
    divider = Color(0xFFE7E9E7),
)
private val DarkPalette = SafeScanPalette(
    ink = Color(0xFFF1F7F4),
    muted = Color(0xFFAAB8B2),
    paper = Color(0xFF1E2925),
    green = Color(0xFF32F5A2),
    background = Color(0xFF0B100E),
    surface = Color(0xFF141D19),
    divider = Color(0xFF33413B),
)
private val LocalSafeScanPalette = staticCompositionLocalOf { LightPalette }
private val Ink: Color @Composable get() = LocalSafeScanPalette.current.ink
private val Muted: Color @Composable get() = LocalSafeScanPalette.current.muted
private val Paper: Color @Composable get() = LocalSafeScanPalette.current.paper
private val Green: Color @Composable get() = LocalSafeScanPalette.current.green
private val RiskColors = listOf(
    Color(0xFF078B61),
    Color(0xFF61A97E),
    Color(0xFFDBA323),
    Color(0xFFF28A00),
    Color(0xFFD92D20),
)
private val RiskNames = listOf("Safe", "Likely safe", "Suspicious", "Likely dangerous", "Dangerous")
private val RiskDescriptions = listOf(
    "No significant warning signs were detected.",
    "No strong warning patterns were detected. Review the address before opening it.",
    "Several signals deserve a closer look.",
    "Several warning signs were detected. Think twice before opening it.",
    "This address has strong warning signs. Do not enter personal information.",
)

private enum class Screen { Scan, Enter, Checking, Resetting, Result, History, Guide, About, Settings }
// Network calls cannot be interrupted, so they run here and the screen stops waiting after 10 seconds.
private val DestinationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

private enum class ThemeMode { Light, Dark, System }
private enum class FrameColor { Green, White, Black }

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { SafeScanApp() }
    }
}

@Composable
private fun SafeScanApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("safescan_settings", Context.MODE_PRIVATE) }
    val systemDark = isSystemInDarkTheme()
    var themeMode by remember { mutableStateOf(ThemeMode.valueOf(prefs.getString("theme_mode", ThemeMode.System.name) ?: ThemeMode.System.name)) }
    var qrBoxEnabled by remember { mutableStateOf(prefs.getBoolean("qr_box_enabled", true)) }
    var frameColor by remember { mutableStateOf(FrameColor.valueOf(prefs.getString("qr_box_color", FrameColor.Green.name) ?: FrameColor.Green.name)) }
    var openSafeLinksAutomatically by remember { mutableStateOf(prefs.getBoolean("open_safe_links_automatically", false)) }
    var checkDestinations by remember { mutableStateOf(prefs.getBoolean("check_destinations", true)) }
    val history = remember { ScanHistory(File(context.filesDir, "scan_history.csv")) }
    var historyRecords by remember { mutableStateOf(emptyList<ScanRecord>()) }
    val isDark = themeMode == ThemeMode.Dark || themeMode == ThemeMode.System && systemDark
    val palette = if (isDark) DarkPalette else LightPalette
    val offlineAssessment = remember { OfflineAssessment(context.applicationContext) }
    val scanner = remember {
        BarcodeScanning.getClient(
            BarcodeScannerOptions.Builder()
                .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
                .build()
        )
    }
    var screen by remember { mutableStateOf(Screen.Scan) }
    var codeText by remember { mutableStateOf("") }
    var currentUrl by remember { mutableStateOf("") }
    var assessment by remember { mutableStateOf<Assessment?>(null) }
    var assessmentRequestId by remember { mutableStateOf(0) }
    var lastCameraPayload by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var cameraGranted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }

    fun openUrl(url: String) {
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        }.onFailure {
            error = "No browser is available to open this address."
        }
    }

    suspend fun assessLink(url: String): Assessment {
        val result = withContext(Dispatchers.Default) { offlineAssessment.assess(url) }
        val checked = when {
            !checkDestinations -> result.copy(destinationReasons = listOf("Destination check is switched off in Settings."))
            result.levelIndex == 4 -> result.copy(destinationReasons = listOf("Destination not opened because the address is already Dangerous."))
            else -> {
                val visit = DestinationScope.async { checkDestination(url) }
                val destination = withTimeoutOrNull(10_000) { visit.await() }
                    ?: DestinationResult(false, url, 0, 0, listOf("Destination not checked: the site took too long to respond."))
                withContext(Dispatchers.Default) { offlineAssessment.withDestination(result, destination) }
            }
        }
        withContext(Dispatchers.IO) {
            runCatching { history.add(ScanRecord(System.currentTimeMillis(), checked.levelIndex, checked.score, url)) }
        }
        return checked
    }

    fun openHistory() {
        scope.launch {
            historyRecords = withContext(Dispatchers.IO) { runCatching { history.load() }.getOrDefault(emptyList()) }
            screen = Screen.History
        }
    }

    fun checkCode(raw: String, typed: Boolean = false) {
        val candidate = extractWebUrl(raw, allowBareDomain = typed)
        if (candidate == null) {
            error = "No complete web link was found in that code."
            screen = Screen.Enter
            return
        }
        currentUrl = candidate
        error = null
        assessment = null
        assessmentRequestId += 1
        val requestId = assessmentRequestId
        screen = Screen.Checking
        scope.launch {
            runCatching { assessLink(candidate) }
                .onSuccess {
                    if (assessmentRequestId == requestId) {
                        assessment = it
                        screen = Screen.Result
                        if (openSafeLinksAutomatically && it.levelIndex == 0) {
                            openUrl(it.url)
                        }
                    }
                }
                .onFailure {
                    if (assessmentRequestId == requestId) {
                        error = it.message ?: "This address could not be checked."
                        screen = Screen.Enter
                    }
                }
        }
    }

    fun checkCameraCode(raw: String) {
        if (lastCameraPayload == raw) return
        lastCameraPayload = raw
        checkCode(raw)
    }

    fun resetForScan() {
        assessmentRequestId += 1
        assessment = null
        currentUrl = ""
        lastCameraPayload = null
        codeText = ""
        error = null
        screen = Screen.Resetting
        scope.launch {
            withContext(Dispatchers.IO) {
                context.cacheDir.deleteRecursively()
                context.externalCacheDir?.deleteRecursively()
            }
            delay(2000)
            screen = Screen.Scan
        }
    }

    val cameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        cameraGranted = it
    }
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { imageUri ->
        if (imageUri != null) {
            error = null
            screen = Screen.Checking
            try {
                val image = InputImage.fromFilePath(context, imageUri)
                scanner.process(image)
                    .addOnSuccessListener { barcodes ->
                        val payload = barcodes.firstNotNullOfOrNull { it.rawValue }
                        if (payload == null) {
                            error = "No QR code was found in that picture."
                            screen = Screen.Enter
                        } else checkCode(payload)
                    }
                    .addOnFailureListener {
                        error = "That picture could not be scanned. Try another image."
                        screen = Screen.Enter
                    }
            } catch (_: IOException) {
                error = "That picture could not be opened. Try another image."
                screen = Screen.Enter
            }
        }
    }

    LaunchedEffect(Unit) {
        if (!cameraGranted) cameraPermission.launch(Manifest.permission.CAMERA)
        withContext(Dispatchers.Default) { runCatching { offlineAssessment.warmUp() } }
    }

    BackHandler(enabled = screen != Screen.Scan) {
        assessmentRequestId += 1
        assessment = null
        currentUrl = ""
        error = null
        screen = Screen.Scan
    }

    CompositionLocalProvider(LocalSafeScanPalette provides palette) {
        MaterialTheme(colorScheme = if (isDark) darkColorScheme(
            primary = palette.green,
            onPrimary = Color.Black,
            background = palette.background,
            surface = palette.surface,
            onSurface = palette.ink,
            error = RiskColors[4],
        ) else lightColorScheme(
            primary = palette.green,
            onPrimary = Color.White,
            background = palette.background,
            surface = palette.surface,
            onSurface = palette.ink,
            error = RiskColors[4],
        )) {
        Scaffold(
            containerColor = palette.background,
            contentWindowInsets = WindowInsets.navigationBars,
        ) { padding ->
            Surface(Modifier.fillMaxSize().padding(padding), color = palette.background) {
                AnimatedContent(targetState = screen, label = "safe-scan-screen") { activeScreen ->
                    // The camera fills the whole screen; every other page stays below the status bar.
                    Box(if (activeScreen == Screen.Scan) Modifier else Modifier.statusBarsPadding()) {
                    when (activeScreen) {
                        Screen.Scan -> ScanPage(
                            cameraGranted = cameraGranted,
                            error = error,
                            onRequestCamera = { cameraPermission.launch(Manifest.permission.CAMERA) },
                            onCameraResult = ::checkCameraCode,
                            onCameraCodeLost = { lastCameraPayload = null },
                            onUpload = { imagePicker.launch("image/*") },
                            onType = { screen = Screen.Enter; error = null },
                            onHistory = ::openHistory,
                            onGuide = { screen = Screen.Guide; error = null },
                            onAbout = { screen = Screen.About },
                            onSettings = { screen = Screen.Settings },
                            qrBoxEnabled = qrBoxEnabled,
                            frameColor = when (frameColor) {
                                FrameColor.Green -> Color(0xFF32F5A2)
                                FrameColor.White -> Color.White
                                FrameColor.Black -> Color.Black
                            },
                        )
                        Screen.Enter -> EnterPage(
                            value = codeText,
                            error = error,
                            onValueChange = { codeText = it; error = null },
                            onUpload = { imagePicker.launch("image/*") },
                            onCheck = { checkCode(codeText, typed = true) },
                            onBack = { screen = Screen.Scan; error = null },
                        )
                        Screen.Checking -> CheckingPage(currentUrl)
                        Screen.Resetting -> ResettingPage()
                        Screen.Result -> assessment?.let { result ->
                            ResultPage(
                                result = result,
                                onProceed = { openUrl(result.url) },
                                onScanAnother = ::resetForScan,
                            )
                        } ?: CheckingPage(currentUrl)
                        Screen.History -> HistoryPage(
                            records = historyRecords,
                            onCheckAgain = { checkCode(it) },
                            onClear = {
                                scope.launch {
                                    withContext(Dispatchers.IO) { history.clear() }
                                    historyRecords = emptyList()
                                }
                            },
                            onBack = { screen = Screen.Scan },
                        )
                        Screen.Guide -> GuidePage(onBack = { screen = Screen.Scan })
                        Screen.About -> AboutPage(onBack = { screen = Screen.Scan })
                        Screen.Settings -> SettingsPage(
                            themeMode = themeMode,
                            systemDark = systemDark,
                            qrBoxEnabled = qrBoxEnabled,
                            frameColor = frameColor,
                            openSafeLinksAutomatically = openSafeLinksAutomatically,
                            onThemeModeChange = {
                                themeMode = it
                                prefs.edit().putString("theme_mode", it.name).apply()
                            },
                            onQrBoxEnabledChange = {
                                qrBoxEnabled = it
                                prefs.edit().putBoolean("qr_box_enabled", it).apply()
                            },
                            onFrameColorChange = {
                                frameColor = it
                                prefs.edit().putString("qr_box_color", it.name).apply()
                            },
                            onOpenSafeLinksAutomaticallyChange = {
                                openSafeLinksAutomatically = it
                                prefs.edit().putBoolean("open_safe_links_automatically", it).apply()
                            },
                            checkDestinations = checkDestinations,
                            onCheckDestinationsChange = {
                                checkDestinations = it
                                prefs.edit().putBoolean("check_destinations", it).apply()
                            },
                            onBack = { screen = Screen.Scan },
                        )
                    }
                    }
                }
            }
        }
    }
}
}

@Composable
private fun ScanPage(
    cameraGranted: Boolean,
    error: String?,
    onRequestCamera: () -> Unit,
    onCameraResult: (String) -> Unit,
    onCameraCodeLost: () -> Unit,
    onUpload: () -> Unit,
    onType: () -> Unit,
    onHistory: () -> Unit,
    onGuide: () -> Unit,
    onAbout: () -> Unit,
    onSettings: () -> Unit,
    qrBoxEnabled: Boolean,
    frameColor: Color,
) {
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (cameraGranted) {
            CameraPreview(onCode = onCameraResult, onCodeLost = onCameraCodeLost)
            if (qrBoxEnabled) QrFrame(Modifier.size(264.dp).align(Alignment.Center), frameColor)
        } else {
            Column(
                modifier = Modifier.align(Alignment.Center).padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(Icons.Filled.QrCodeScanner, contentDescription = null, tint = Color.White, modifier = Modifier.size(36.dp))
                Spacer(Modifier.height(12.dp))
                Text("Camera access is needed to scan QR codes.", color = Color.White, fontSize = 14.sp)
                TextButton(onClick = onRequestCamera) { Text("Enable camera", color = Color(0xFF55E9A9)) }
            }
        }
        CameraMenu(
            onHistory = onHistory,
            onGuide = onGuide,
            onUploadOrType = onType,
            onAbout = onAbout,
            onSettings = onSettings,
            modifier = Modifier.align(Alignment.TopStart).padding(start = 16.dp, top = statusBarTop + 48.dp),
        )
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    onClick = onUpload,
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = frameColor,
                        contentColor = when (frameColor) {
                            Color.Black -> Color.White
                            Color.White -> Color.Black
                            else -> Color.Black
                        },
                    ),
                ) {
                    Icon(Icons.Filled.Image, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Upload QR image", fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.width(10.dp))
                Button(
                    onClick = onType,
                    modifier = Modifier.height(40.dp),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = frameColor,
                        contentColor = when (frameColor) {
                            Color.Black -> Color.White
                            Color.White -> Color.Black
                            else -> Color.Black
                        },
                    ),
                ) {
                    Text("Insert link", fontWeight = FontWeight.SemiBold)
                }
            }
            Spacer(Modifier.height(12.dp))
            Text("Align the QR code inside the frame", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text("SafeScan checks the link before opening it", color = Color.White.copy(alpha = 0.78f), fontSize = 12.sp)
            if (error != null) {
                Spacer(Modifier.height(8.dp))
                Text(error, color = Color(0xFFFF8A80), fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun QrFrame(modifier: Modifier = Modifier, color: Color) {
    Canvas(modifier) {
        val strokeWidth = 6.dp.toPx()
        val inset = strokeWidth / 2
        val radius = 12.dp.toPx()
        val cornerLength = size.minDimension * 0.2f
        val right = size.width - inset
        val bottom = size.height - inset
        val arcStyle = androidx.compose.ui.graphics.drawscope.Stroke(width = strokeWidth)

        drawArc(
            color = color,
            startAngle = 180f,
            sweepAngle = 90f,
            useCenter = false,
            topLeft = Offset(inset, inset),
            size = androidx.compose.ui.geometry.Size(radius * 2f, radius * 2f),
            style = arcStyle,
        )
        drawLine(color, Offset(inset + radius, inset), Offset(inset + cornerLength, inset), strokeWidth, cap = StrokeCap.Round)
        drawLine(color, Offset(inset, inset + radius), Offset(inset, inset + cornerLength), strokeWidth, cap = StrokeCap.Round)

        drawArc(
            color = color,
            startAngle = 270f,
            sweepAngle = 90f,
            useCenter = false,
            topLeft = Offset(right - radius * 2f, inset),
            size = androidx.compose.ui.geometry.Size(radius * 2f, radius * 2f),
            style = arcStyle,
        )
        drawLine(color, Offset(right - cornerLength, inset), Offset(right - radius, inset), strokeWidth, cap = StrokeCap.Round)
        drawLine(color, Offset(right, inset + radius), Offset(right, inset + cornerLength), strokeWidth, cap = StrokeCap.Round)

        drawArc(
            color = color,
            startAngle = 0f,
            sweepAngle = 90f,
            useCenter = false,
            topLeft = Offset(right - radius * 2f, bottom - radius * 2f),
            size = androidx.compose.ui.geometry.Size(radius * 2f, radius * 2f),
            style = arcStyle,
        )
        drawLine(color, Offset(right, bottom - cornerLength), Offset(right, bottom - radius), strokeWidth, cap = StrokeCap.Round)
        drawLine(color, Offset(right - cornerLength, bottom), Offset(right - radius, bottom), strokeWidth, cap = StrokeCap.Round)

        drawArc(
            color = color,
            startAngle = 90f,
            sweepAngle = 90f,
            useCenter = false,
            topLeft = Offset(inset, bottom - radius * 2f),
            size = androidx.compose.ui.geometry.Size(radius * 2f, radius * 2f),
            style = arcStyle,
        )
        drawLine(color, Offset(inset, bottom - cornerLength), Offset(inset, bottom - radius), strokeWidth, cap = StrokeCap.Round)
        drawLine(color, Offset(inset + radius, bottom), Offset(inset + cornerLength, bottom), strokeWidth, cap = StrokeCap.Round)
    }
}

@Composable
private fun CameraMenu(
    onHistory: () -> Unit,
    onGuide: () -> Unit,
    onUploadOrType: () -> Unit,
    onAbout: () -> Unit,
    onSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier) {
        androidx.compose.material3.Surface(shape = RoundedCornerShape(12.dp), color = Color.Black.copy(alpha = 0.62f)) {
            IconButton(onClick = { expanded = true }) {
                Icon(Icons.Filled.Menu, contentDescription = "Open menu", tint = Color.White)
            }
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = { Text("Scan history") },
                leadingIcon = { Icon(Icons.Filled.History, contentDescription = null) },
                onClick = { expanded = false; onHistory() },
            )
            DropdownMenuItem(
                text = { Text("Guide") },
                leadingIcon = { Icon(Icons.Filled.Shield, contentDescription = null) },
                onClick = { expanded = false; onGuide() },
            )
            DropdownMenuItem(
                text = { Text("Upload / type a link") },
                leadingIcon = { Icon(Icons.Filled.Image, contentDescription = null) },
                onClick = { expanded = false; onUploadOrType() },
            )
            DropdownMenuItem(
                text = { Text("About SafeScan") },
                leadingIcon = { Icon(Icons.Filled.Info, contentDescription = null) },
                onClick = { expanded = false; onAbout() },
            )
            DropdownMenuItem(
                text = { Text("Settings") },
                leadingIcon = { Icon(Icons.Filled.Settings, contentDescription = null) },
                onClick = { expanded = false; onSettings() },
            )
        }
    }
}

@Composable
private fun SettingsPage(
    themeMode: ThemeMode,
    systemDark: Boolean,
    qrBoxEnabled: Boolean,
    frameColor: FrameColor,
    openSafeLinksAutomatically: Boolean,
    checkDestinations: Boolean,
    onThemeModeChange: (ThemeMode) -> Unit,
    onQrBoxEnabledChange: (Boolean) -> Unit,
    onFrameColorChange: (FrameColor) -> Unit,
    onOpenSafeLinksAutomaticallyChange: (Boolean) -> Unit,
    onCheckDestinationsChange: (Boolean) -> Unit,
    onBack: () -> Unit,
) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp, vertical = 18.dp)) {
        TextButton(onClick = onBack, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
            Text("‹  Camera", color = Green)
        }
        Spacer(Modifier.height(10.dp))
        Text("Settings", fontSize = 25.sp, fontWeight = FontWeight.Bold, color = Ink)
        Spacer(Modifier.height(24.dp))

        Text("Appearance", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Muted)
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.LightMode, contentDescription = "Light mode", tint = if (themeMode != ThemeMode.Dark) Green else Muted)
            Spacer(Modifier.width(12.dp))
            Switch(
                checked = themeMode == ThemeMode.Dark || themeMode == ThemeMode.System && systemDark,
                onCheckedChange = { onThemeModeChange(if (it) ThemeMode.Dark else ThemeMode.Light) },
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(12.dp))
            Icon(Icons.Filled.DarkMode, contentDescription = "Dark mode", tint = if (themeMode == ThemeMode.Dark || themeMode == ThemeMode.System && systemDark) Green else Muted)
        }
        Spacer(Modifier.height(8.dp))
        val currentMode = when (themeMode) {
            ThemeMode.Light -> "Light mode"
            ThemeMode.Dark -> "Dark mode"
            ThemeMode.System -> "Following device: ${if (systemDark) "Dark mode" else "Light mode"}"
        }
        Text("Current: $currentMode", color = Muted, fontSize = 13.sp)
        Spacer(Modifier.height(12.dp))
        OutlinedButton(
            onClick = { onThemeModeChange(ThemeMode.System) },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(10.dp),
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = if (themeMode == ThemeMode.System) Paper else Color.Transparent,
                contentColor = Ink,
            ),
        ) { Text("Follow device settings", fontWeight = FontWeight.SemiBold) }

        Spacer(Modifier.height(28.dp))
        androidx.compose.material3.HorizontalDivider(color = LocalSafeScanPalette.current.divider)
        Spacer(Modifier.height(24.dp))

        Text("QR camera box", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Muted)
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Show QR placement box", color = Ink, modifier = Modifier.weight(1f))
            Switch(checked = qrBoxEnabled, onCheckedChange = onQrBoxEnabledChange)
        }
        Spacer(Modifier.height(18.dp))
        Text("Frame color", color = Muted, fontSize = 13.sp)
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FrameColor.entries.forEach { option ->
                val selected = frameColor == option
                val color = when (option) {
                    FrameColor.Green -> Color(0xFF32F5A2)
                    FrameColor.White -> Color.White
                    FrameColor.Black -> Color.Black
                }
                FilterChip(
                    selected = selected,
                    onClick = { onFrameColorChange(option) },
                    enabled = qrBoxEnabled,
                    label = { Text(option.name) },
                    leadingIcon = {
                        Box(Modifier.size(16.dp).clip(RoundedCornerShape(4.dp)).background(color))
                    },
                )
            }
        }

        Spacer(Modifier.height(28.dp))
        androidx.compose.material3.HorizontalDivider(color = LocalSafeScanPalette.current.divider)
        Spacer(Modifier.height(24.dp))

        Text("Link checking", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Muted)
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Check link destination", color = Ink, modifier = Modifier.weight(1f))
            Switch(checked = checkDestinations, onCheckedChange = onCheckDestinationsChange)
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "Uses the internet to follow redirects and look for password forms. The website can see that someone checked the link. Switch it off to check the address on your phone only.",
            color = Muted,
            fontSize = 13.sp,
        )

        Spacer(Modifier.height(28.dp))
        androidx.compose.material3.HorizontalDivider(color = LocalSafeScanPalette.current.divider)
        Spacer(Modifier.height(24.dp))

        Text("Link opening", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Muted)
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Open safe links automatically", color = Ink, modifier = Modifier.weight(1f))
            Switch(
                checked = openSafeLinksAutomatically,
                onCheckedChange = onOpenSafeLinksAutomaticallyChange,
            )
        }
        Spacer(Modifier.height(6.dp))
        Text("Only Safe results will open in your browser.", color = Muted, fontSize = 13.sp)
    }
}

@Composable
private fun EnterPage(
    value: String,
    error: String?,
    onValueChange: (String) -> Unit,
    onUpload: () -> Unit,
    onCheck: () -> Unit,
    onBack: () -> Unit,
) {
    Column(Modifier.fillMaxSize().imePadding().padding(horizontal = 22.dp, vertical = 18.dp)) {
        TextButton(onClick = onBack, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
            Text("‹  Scan", color = Green)
        }
        Spacer(Modifier.height(10.dp))
        Text("Check a code", fontSize = 25.sp, fontWeight = FontWeight.Bold, color = Ink)
        Spacer(Modifier.height(16.dp))
        Surface(
            onClick = onUpload,
            shape = RoundedCornerShape(14.dp),
            color = Paper,
            modifier = Modifier.fillMaxWidth().height(132.dp),
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Icon(Icons.Filled.Image, contentDescription = "Choose QR picture", tint = Muted, modifier = Modifier.size(28.dp))
                Spacer(Modifier.height(8.dp))
                Text("Upload a picture of the QR code", fontWeight = FontWeight.SemiBold, color = Ink)
                Text("From your photos or files", color = Muted, fontSize = 12.sp)
            }
        }
        Spacer(Modifier.height(18.dp))
        Text("Code content", color = Muted, fontSize = 12.sp)
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            placeholder = { Text("https://…", color = Muted) },
            modifier = Modifier.fillMaxWidth().height(112.dp),
            shape = RoundedCornerShape(12.dp),
            minLines = 3,
        )
        if (error != null) {
            Spacer(Modifier.height(8.dp))
            Text(error, color = RiskColors[4], fontSize = 13.sp)
        }
        Spacer(Modifier.weight(1f))
        Button(
            onClick = onCheck,
            enabled = value.isNotBlank(),
            modifier = Modifier.fillMaxWidth().height(50.dp),
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Green, disabledContainerColor = Color(0xFFA3CDBC)),
        ) {
            Icon(Icons.Filled.Shield, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Check it", fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun CheckingPage(url: String) {
    Column(
        Modifier.fillMaxSize().padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text("Checking", fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.Start))
        Spacer(Modifier.height(48.dp))
        CircularProgressIndicator(color = Green, strokeWidth = 2.dp, modifier = Modifier.size(42.dp))
        Spacer(Modifier.height(22.dp))
        Text("Please wait", fontSize = 30.sp, fontWeight = FontWeight.Bold, color = Ink)
        Text("The engines are checking this code for warning signs.", color = Muted, fontSize = 14.sp)
        Spacer(Modifier.height(24.dp))
        UrlStrip(url)
    }
}

@Composable
private fun ResettingPage() {
    Column(
        Modifier.fillMaxSize().padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text("Preparing next scan", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Ink)
        Spacer(Modifier.height(48.dp))
        CircularProgressIndicator(color = Green, strokeWidth = 3.dp, modifier = Modifier.size(48.dp))
        Spacer(Modifier.height(22.dp))
        Text("Clearing temporary data", fontSize = 30.sp, fontWeight = FontWeight.Bold, color = Ink)
        Text("SafeScan is resetting the scanner for the next QR code.", color = Muted, fontSize = 14.sp)
    }
}

@Composable
private fun ResultPage(result: Assessment, onProceed: () -> Unit, onScanAnother: () -> Unit) {
    val color = RiskColors[result.levelIndex]
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 16.dp)) {
        Text("Result", fontSize = 25.sp, fontWeight = FontWeight.Bold, color = Ink)
        Spacer(Modifier.height(16.dp))
        RiskMeter(result.levelIndex)
        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Shield, contentDescription = null, tint = color, modifier = Modifier.size(28.dp))
            Spacer(Modifier.width(8.dp))
            Text(result.level, color = color, fontSize = 27.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(5.dp))
        Text(RiskDescriptions[result.levelIndex], color = Muted, fontSize = 14.sp)
        Spacer(Modifier.height(14.dp))
        UrlStrip(result.url, maxLines = 4)
        if (result.finalUrl != result.url) {
            Spacer(Modifier.height(8.dp))
            Text("Leads to", color = Muted, fontSize = 12.sp)
            Spacer(Modifier.height(4.dp))
            UrlStrip(result.finalUrl, maxLines = 2)
        }
        Spacer(Modifier.height(20.dp))
        Text("WHY", fontSize = 11.sp, color = Muted, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp)
        Spacer(Modifier.height(5.dp))
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            ReasonGroup("Address check", result.heuristicReasons, if (result.heuristicScore > 0) color else Muted)
            ReasonGroup(
                "Machine learning (Random Forest)",
                listOf("${(result.modelScore * 100).toInt()}% similar to malicious links it learned from"),
                if (result.modelScore >= 0.5) color else Muted,
            )
            ReasonGroup("Destination check", result.destinationReasons, Muted)
            Spacer(Modifier.height(8.dp))
            Text("Risk score: ${result.score}/100. A low score is not a guarantee.", color = Muted, fontSize = 12.sp)
        }
        if (result.levelIndex < 2) {
            Button(
                onClick = onProceed,
                modifier = Modifier.fillMaxWidth().height(50.dp),
                shape = RoundedCornerShape(11.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Green),
            ) {
                Icon(Icons.Filled.OpenInNew, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Open link", fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = onScanAnother,
                modifier = Modifier.fillMaxWidth().height(48.dp),
                shape = RoundedCornerShape(11.dp),
                border = BorderStroke(0.dp, Paper),
                colors = ButtonDefaults.outlinedButtonColors(containerColor = Paper, contentColor = Ink),
            ) { Text("Scan another", fontWeight = FontWeight.SemiBold) }
        } else {
            // For risky links the safe choice is the strong button.
            Button(
                onClick = onScanAnother,
                modifier = Modifier.fillMaxWidth().height(50.dp),
                shape = RoundedCornerShape(11.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Green),
            ) { Text("Cancel", fontWeight = FontWeight.Bold) }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = onProceed,
                modifier = Modifier.fillMaxWidth().height(48.dp),
                shape = RoundedCornerShape(11.dp),
                border = BorderStroke(1.dp, color),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = color),
            ) {
                Icon(Icons.Filled.OpenInNew, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Open anyway", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun GuidePage(onBack: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp, vertical = 18.dp)) {
        TextButton(onClick = onBack, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
            Text("‹  Camera", color = Green)
        }
        Text("Guide", fontSize = 25.sp, fontWeight = FontWeight.Bold, color = Ink)
        Spacer(Modifier.height(14.dp))
        Box(
            Modifier.fillMaxWidth().height(150.dp).clip(RoundedCornerShape(14.dp)).background(Color(0xFF101A16)),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Filled.Shield, contentDescription = null, tint = Color(0xFF29C58F), modifier = Modifier.size(42.dp))
                Spacer(Modifier.height(8.dp))
                Text("Pause before you open a QR link.", color = Color.White, fontWeight = FontWeight.SemiBold)
            }
        }
        Spacer(Modifier.height(12.dp))
        Text("Scammers can place fake codes over real ones. Every code gets one of five levels.", color = Muted, fontSize = 14.sp)
        Spacer(Modifier.height(22.dp))
        Text("THE FIVE LEVELS", color = Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp)
        Spacer(Modifier.height(8.dp))
        RiskNames.indices.forEach { index ->
            Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                RiskMeter(index, Modifier.width(58.dp))
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(RiskNames[index], color = RiskColors[index], fontWeight = FontWeight.Bold)
                    Text(RiskDescriptions[index], color = Muted, fontSize = 12.sp)
                }
            }
            if (index < RiskNames.lastIndex) androidx.compose.material3.HorizontalDivider(color = LocalSafeScanPalette.current.divider)
        }
        Spacer(Modifier.height(20.dp))
        Text("WHAT WE LOOK FOR", color = Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp)
        listOf(
            "Links without a secure connection (HTTP)",
            "Shortened links that hide where they go",
            "Bare number addresses instead of names",
            "Look-alike letters and hidden @ tricks",
            "Suspicious URL patterns learned from QR examples",
            "Redirects, password forms and file downloads",
        ).forEach { label ->
            Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Warning, contentDescription = null, tint = Muted, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(10.dp))
                Text(label, color = Ink, fontSize = 14.sp)
            }
        }
        Spacer(Modifier.height(18.dp))
        Text("The address is checked on your phone. When the destination check is on, SafeScan also follows the link to look for warning signs, but it never runs the page.", color = Muted, fontSize = 12.sp)
    }
}

@Composable
private fun AboutPage(onBack: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp, vertical = 18.dp)) {
        TextButton(onClick = onBack, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
            Text("‹  Camera", color = Green)
        }
        Spacer(Modifier.height(8.dp))
        Text("About SafeScan", fontSize = 25.sp, fontWeight = FontWeight.Bold, color = Ink)
        Spacer(Modifier.height(14.dp))
        Text(
            "SafeScan is a QR-link safety checker created by Mohamad Izzuddin bin Zainuddin, a final-year Cyber Security student at the Faculty of Artificial Intelligence and Cyber Security (FAIX), Universiti Teknikal Malaysia Melaka (UTeM).",
            color = Ink,
            fontSize = 15.sp,
        )
        Spacer(Modifier.height(12.dp))
        Text(
            "The project was inspired by reports of QR phishing and scams affecting people across Malaysia. SafeScan helps users pause and assess a link before opening it.",
            color = Muted,
            fontSize = 14.sp,
        )
        Spacer(Modifier.height(18.dp))
        Text("The address is checked on your phone. The destination check uses the internet and can be switched off in Settings. Scan history stays on your phone.", color = Muted, fontSize = 12.sp)
    }
}

@Composable
private fun RiskMeter(levelIndex: Int, modifier: Modifier = Modifier) {
    Column(modifier) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
            RiskColors.indices.forEach { index ->
                Box(
                    Modifier.weight(1f).height(9.dp).clip(RoundedCornerShape(3.dp))
                        .background(if (index <= levelIndex) RiskColors[index] else Color(0xFFE8EAE8)),
                )
            }
        }
        if (modifier == Modifier) {
            Spacer(Modifier.height(5.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Safe", fontSize = 10.sp, color = Muted)
                Text("Dangerous", fontSize = 10.sp, color = Muted)
            }
        }
    }
}

@Composable
private fun UrlStrip(url: String, maxLines: Int = 1) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Paper).padding(horizontal = 11.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.QrCodeScanner, contentDescription = null, tint = Muted, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(url, color = Ink, fontSize = 12.sp, maxLines = maxLines, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        Text("LINK", color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun ReasonGroup(title: String, reasons: List<String>, color: Color) {
    if (reasons.isEmpty()) return
    Text(title, color = Muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 10.dp))
    reasons.forEach { ReasonRow(it, color) }
}

@Composable
private fun HistoryPage(
    records: List<ScanRecord>,
    onCheckAgain: (String) -> Unit,
    onClear: () -> Unit,
    onBack: () -> Unit,
) {
    val dates = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp, vertical = 18.dp)) {
        TextButton(onClick = onBack, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
            Text("‹  Camera", color = Green)
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Scan history", fontSize = 25.sp, fontWeight = FontWeight.Bold, color = Ink, modifier = Modifier.weight(1f))
            if (records.isNotEmpty()) TextButton(onClick = onClear) { Text("Clear all", color = RiskColors[4]) }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            if (records.isEmpty()) "No links checked yet." else "Tap a link to check it again. The newest 100 are kept on this phone.",
            color = Muted,
            fontSize = 13.sp,
        )
        Spacer(Modifier.height(10.dp))
        records.forEach { record ->
            Surface(onClick = { onCheckAgain(record.url) }, color = Color.Transparent, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(vertical = 10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "${RiskNames[record.levelIndex]} (${record.score}/100)",
                            color = RiskColors[record.levelIndex],
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            modifier = Modifier.weight(1f),
                        )
                        Text(dates.format(Date(record.time)), color = Muted, fontSize = 12.sp)
                    }
                    Text(record.url, color = Ink, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            androidx.compose.material3.HorizontalDivider(color = LocalSafeScanPalette.current.divider)
        }
    }
}

@Composable
private fun ReasonRow(text: String, color: Color) {
    Row(Modifier.fillMaxWidth().padding(vertical = 9.dp), verticalAlignment = Alignment.Top) {
        Icon(Icons.Filled.Warning, contentDescription = null, tint = color, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(10.dp))
        Text(text, color = Ink, fontSize = 14.sp)
    }
    androidx.compose.material3.HorizontalDivider(color = LocalSafeScanPalette.current.divider)
}

@Composable
private fun CameraPreview(onCode: (String) -> Unit, onCodeLost: () -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val cameraExecutor = remember { Executors.newSingleThreadExecutor() }
    val scanner = remember {
        BarcodeScanning.getClient(
            BarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build(),
        )
    }
    val qrVisible = remember { AtomicBoolean(false) }
    val lastQrSeenAt = remember { AtomicLong(0L) }

    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { viewContext ->
            val previewView = PreviewView(viewContext).apply { scaleType = PreviewView.ScaleType.FILL_CENTER }
            val providerFuture = ProcessCameraProvider.getInstance(viewContext)
            providerFuture.addListener({
                val provider = providerFuture.get()
                val preview = Preview.Builder().build().also { it.surfaceProvider = previewView.surfaceProvider }
                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                analysis.setAnalyzer(cameraExecutor) { imageProxy ->
                    val mediaImage = imageProxy.image
                    if (mediaImage == null) {
                        imageProxy.close()
                    } else {
                        val input = InputImage.fromMediaImage(mediaImage, imageProxy.imageInfo.rotationDegrees)
                        scanner.process(input)
                            .addOnSuccessListener { codes ->
                                val now = SystemClock.elapsedRealtime()
                                val value = codes.firstNotNullOfOrNull { it.rawValue }
                                if (value != null) {
                                    lastQrSeenAt.set(now)
                                    if (qrVisible.compareAndSet(false, true)) onCode(value)
                                } else if (qrVisible.get() && now - lastQrSeenAt.get() >= 1000L) {
                                    if (qrVisible.compareAndSet(true, false)) onCodeLost()
                                }
                            }
                            .addOnCompleteListener { imageProxy.close() }
                    }
                }
                runCatching {
                    provider.unbindAll()
                    provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
                }
            }, ContextCompat.getMainExecutor(viewContext))
            previewView
        },
    )

    DisposableEffect(Unit) {
        onDispose {
            cameraExecutor.shutdown()
            scanner.close()
        }
    }
}
