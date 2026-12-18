package org.safescan.app

import android.Manifest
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
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

private val Ink = Color(0xFF171917)
private val Muted = Color(0xFF737875)
private val Paper = Color(0xFFF3F4F2)
private val Green = Color(0xFF078B61)
private val RiskColors = listOf(
    Color(0xFF078B61),
    Color(0xFF61A97E),
    Color(0xFFDBA323),
    Color(0xFFF28A00),
    Color(0xFFD92D20),
)
private val RiskNames = listOf("Safe", "Likely safe", "Okay", "Likely dangerous", "Dangerous")
private val RiskDescriptions = listOf(
    "No significant warning signs were detected.",
    "No strong warning patterns were detected. Review the address before opening it.",
    "Several signals deserve a closer look.",
    "Several warning signs were detected. Think twice before opening it.",
    "This address has strong warning signs. Do not enter personal information.",
)

private enum class Screen { Scan, Enter, Checking, Resetting, Result, Guide, About }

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

    fun checkCode(raw: String) {
        val match = Regex("https?://[^\\s,;\\\"<>]+", RegexOption.IGNORE_CASE).find(raw.trim())
        val candidate = match?.value?.trimEnd('.', ',', ';', ')', ']', '}')
        if (candidate.isNullOrBlank()) {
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
            runCatching { withContext(Dispatchers.Default) { offlineAssessment.assess(candidate) } }
                .onSuccess {
                    if (assessmentRequestId == requestId) {
                        assessment = it
                        screen = Screen.Result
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
    }

    LaunchedEffect(assessment) {
        val result = assessment
        if (screen == Screen.Result && result?.levelIndex == 0) {
            kotlinx.coroutines.delay(1200)
            openUrl(result.url)
        }
    }

    BackHandler(enabled = screen != Screen.Scan) {
        assessmentRequestId += 1
        assessment = null
        currentUrl = ""
        error = null
        screen = Screen.Scan
    }

    MaterialTheme(colorScheme = lightColorScheme(
        primary = Green,
        onPrimary = Color.White,
        background = Color.White,
        surface = Color.White,
        onSurface = Ink,
        error = RiskColors[4],
    )) {
        Scaffold(
            containerColor = Color.White,
            contentWindowInsets = WindowInsets.navigationBars,
        ) { padding ->
            Surface(Modifier.fillMaxSize().padding(padding), color = Color.White) {
                AnimatedContent(targetState = screen, label = "safe-scan-screen") { activeScreen ->
                    when (activeScreen) {
                        Screen.Scan -> ScanPage(
                            cameraGranted = cameraGranted,
                            error = error,
                            onRequestCamera = { cameraPermission.launch(Manifest.permission.CAMERA) },
                            onCameraResult = ::checkCameraCode,
                            onCameraCodeLost = { lastCameraPayload = null },
                            onUpload = { imagePicker.launch("image/*") },
                            onType = { screen = Screen.Enter; error = null },
                            onGuide = { screen = Screen.Guide; error = null },
                            onAbout = { screen = Screen.About },
                        )
                        Screen.Enter -> EnterPage(
                            value = codeText,
                            error = error,
                            onValueChange = { codeText = it; error = null },
                            onUpload = { imagePicker.launch("image/*") },
                            onCheck = { checkCode(codeText) },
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
                        Screen.Guide -> GuidePage(onBack = { screen = Screen.Scan })
                        Screen.About -> AboutPage(onBack = { screen = Screen.Scan })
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
    onGuide: () -> Unit,
    onAbout: () -> Unit,
) {
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (cameraGranted) {
            CameraPreview(onCode = onCameraResult, onCodeLost = onCameraCodeLost)
            QrFrame(Modifier.size(264.dp).align(Alignment.Center))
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
            onGuide = onGuide,
            onUploadOrType = onType,
            onAbout = onAbout,
            modifier = Modifier.align(Alignment.TopStart).padding(16.dp),
        )
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Button(
                onClick = onUpload,
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Green),
            ) {
                Icon(Icons.Filled.Image, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Upload QR image", fontWeight = FontWeight.SemiBold)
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
private fun QrFrame(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val strokeWidth = 6.dp.toPx()
        val inset = strokeWidth / 2
        val cornerLength = size.minDimension * 0.2f
        val left = inset
        val top = inset
        val right = size.width - inset
        val bottom = size.height - inset

        drawLine(Color(0xFF32F5A2), Offset(left, top + cornerLength), Offset(left, top), strokeWidth, cap = StrokeCap.Round)
        drawLine(Color(0xFF32F5A2), Offset(left, top), Offset(left + cornerLength, top), strokeWidth, cap = StrokeCap.Round)
        drawLine(Color(0xFF32F5A2), Offset(right - cornerLength, top), Offset(right, top), strokeWidth, cap = StrokeCap.Round)
        drawLine(Color(0xFF32F5A2), Offset(right, top), Offset(right, top + cornerLength), strokeWidth, cap = StrokeCap.Round)
        drawLine(Color(0xFF32F5A2), Offset(left, bottom - cornerLength), Offset(left, bottom), strokeWidth, cap = StrokeCap.Round)
        drawLine(Color(0xFF32F5A2), Offset(left, bottom), Offset(left + cornerLength, bottom), strokeWidth, cap = StrokeCap.Round)
        drawLine(Color(0xFF32F5A2), Offset(right - cornerLength, bottom), Offset(right, bottom), strokeWidth, cap = StrokeCap.Round)
        drawLine(Color(0xFF32F5A2), Offset(right, bottom - cornerLength), Offset(right, bottom), strokeWidth, cap = StrokeCap.Round)
    }
}

@Composable
private fun CameraMenu(
    onGuide: () -> Unit,
    onUploadOrType: () -> Unit,
    onAbout: () -> Unit,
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
        }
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
    Column(Modifier.fillMaxSize().padding(horizontal = 22.dp, vertical = 18.dp)) {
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
            placeholder = { Text("https://… or WiFi code…", color = Muted) },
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
        UrlStrip(result.url)
        Spacer(Modifier.height(20.dp))
        Text("WHY", fontSize = 11.sp, color = Muted, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp)
        Spacer(Modifier.height(5.dp))
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            result.reasons.forEachIndexed { index, reason ->
                ReasonRow(reason, if (index < result.reasons.size - 2 && result.heuristicScore > 0) color else Muted)
            }
            Spacer(Modifier.height(8.dp))
            Text("Offline score: ${result.score}/100", color = Muted, fontSize = 12.sp)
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
        } else if (result.levelIndex >= 2) {
            Button(
                onClick = onProceed,
                modifier = Modifier.fillMaxWidth().height(50.dp),
                shape = RoundedCornerShape(11.dp),
                colors = ButtonDefaults.buttonColors(containerColor = color),
            ) {
                Icon(Icons.Filled.OpenInNew, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Proceed anyway", fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(8.dp))
        }
        OutlinedButton(
            onClick = onScanAnother,
            modifier = Modifier.fillMaxWidth().height(48.dp),
            shape = RoundedCornerShape(11.dp),
            border = BorderStroke(0.dp, Paper),
            colors = ButtonDefaults.outlinedButtonColors(containerColor = Paper, contentColor = Ink),
        ) { Text("Scan another", fontWeight = FontWeight.SemiBold) }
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
            if (index < RiskNames.lastIndex) androidx.compose.material3.HorizontalDivider(color = Color(0xFFE7E9E7))
        }
        Spacer(Modifier.height(20.dp))
        Text("WHAT WE LOOK FOR", color = Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp)
        listOf(
            "Links without a secure connection (HTTP)",
            "Shortened links that hide where they go",
            "Bare number addresses instead of names",
            "Look-alike letters and hidden @ tricks",
            "Suspicious URL patterns learned from QR examples",
        ).forEach { label ->
            Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Warning, contentDescription = null, tint = Muted, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(10.dp))
                Text(label, color = Ink, fontSize = 14.sp)
            }
        }
        Spacer(Modifier.height(18.dp))
        Text("Checks run offline. SafeScan does not load the destination page during a scan.", color = Muted, fontSize = 12.sp)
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
            "SafeScan is an offline QR-link safety checker created by Mohamad Izzuddin bin Zainuddin, a final-year Cyber Security student at the Faculty of Artificial Intelligence and Informatics (FAIX), Universiti Teknikal Malaysia Melaka (UTeM).",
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
        Text("Checks run on your device. SafeScan does not load the destination page during a scan.", color = Muted, fontSize = 12.sp)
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
private fun UrlStrip(url: String) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Paper).padding(horizontal = 11.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.QrCodeScanner, contentDescription = null, tint = Muted, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(url, color = Color(0xFF414642), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        Text("LINK", color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun ReasonRow(text: String, color: Color) {
    Row(Modifier.fillMaxWidth().padding(vertical = 9.dp), verticalAlignment = Alignment.Top) {
        Icon(Icons.Filled.Warning, contentDescription = null, tint = color, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(10.dp))
        Text(text, color = Ink, fontSize = 14.sp)
    }
    androidx.compose.material3.HorizontalDivider(color = Color(0xFFE7E9E7))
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
