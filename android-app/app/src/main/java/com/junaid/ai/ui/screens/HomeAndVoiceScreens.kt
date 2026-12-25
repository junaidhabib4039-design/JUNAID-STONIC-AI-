package com.junaid.ai.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.YuvImage
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.junaid.ai.ai.CompanionState
import com.junaid.ai.security.SecureVault
import com.junaid.ai.service.JunaidVoiceService
import com.junaid.ai.ui.JunaidViewModel
import com.junaid.ai.ui.components.OrbStatus
import com.junaid.ai.ui.components.StonicOrbCanvas
import com.junaid.ai.ui.theme.StonicCrimson
import com.junaid.ai.ui.theme.StonicEmerald
import com.junaid.ai.ui.theme.StonicEmeraldBright
import com.junaid.ai.ui.theme.StonicObsidian
import com.junaid.ai.ui.theme.StonicSurface
import com.junaid.ai.ui.theme.StonicTextMuted
import com.junaid.ai.ui.theme.StonicTextPrimary
import com.junaid.ai.voice.VoiceGender
import com.junaid.ai.voice.VoiceState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors

/**
 * Minimalist Stonic-Inspired Home Screen.
 * Emerald-green & black theme with ONLY two primary buttons: VOICE & CHAT.
 * No floating overlay orb or overlay assistant permission.
 */
@Composable
fun HomeScreen(
    vm: JunaidViewModel,
    onNavigate: (String) -> Unit
) {
    val orbStatus by vm.orbStatus.collectAsState()
    val companion by vm.companionState.collectAsState()
    val voiceGender by vm.voiceGender.collectAsState()
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    val drawerItems = listOf(
        "studio2d" to "2D Studio & Printing",
        "google" to "Google Services",
        "diagrams" to "Diagrams & 3D Workshop",
        "memory" to "Memory & Learning",
        "productivity" to "AI Activity & Reminders",
        "settings" to "Settings & Privacy"
    )

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(drawerContainerColor = StonicSurface) {
                Text(
                    text = "JUNAID AI Modules",
                    color = StonicTextPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(16.dp)
                )
                drawerItems.forEach { (route, label) ->
                    NavigationDrawerItem(
                        label = { Text(label, color = StonicTextPrimary) },
                        selected = false,
                        onClick = {
                            scope.launch { drawerState.close() }
                            onNavigate(route)
                        },
                        colors = NavigationDrawerItemDefaults.colors(
                            unselectedContainerColor = Color.Transparent
                        )
                    )
                }
            }
        }
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        colors = listOf(Color(0xFF0C2418), StonicObsidian),
                        radius = 900f
                    )
                )
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 16.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "JUNAID AI",
                        color = StonicTextPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                    IconButton(onClick = { scope.launch { drawerState.open() } }) {
                        Icon(
                            imageVector = Icons.Default.Menu,
                            contentDescription = "Open Modules",
                            tint = StonicEmeraldBright
                        )
                    }
                }

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    StonicOrbCanvas(
                        status = orbStatus,
                        orbSize = 248.dp,
                        voiceGender = voiceGender,
                        emotion = companion.emotion,
                        heartBpm = companion.heartBpm,
                        healthVitality = companion.healthVitality,
                        showGenderToggle = true,
                        onSelectVoiceGender = { vm.setVoiceGender(it) }
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = companion.emotionalScene,
                        color = Color(0xFFCFFAFE).copy(alpha = 0.80f),
                        fontSize = 12.sp,
                        fontStyle = FontStyle.Italic,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 12.dp)
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    CompanionVitalsStrip(companion = companion)
                }

                // ONLY TWO PRIMARY HOME BUTTONS: VOICE & CHAT
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Button(
                        onClick = { onNavigate("voice") },
                        modifier = Modifier
                            .weight(1f)
                            .height(58.dp),
                        shape = CutCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = StonicEmerald,
                            contentColor = Color(0xFF031009)
                        )
                    ) {
                        Icon(Icons.Default.Mic, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.size(8.dp))
                        Text("VOICE", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    }

                    OutlinedButton(
                        onClick = { onNavigate("chat") },
                        modifier = Modifier
                            .weight(1f)
                            .height(58.dp),
                        shape = CutCornerShape(10.dp),
                        border = BorderStroke(1.dp, StonicEmerald.copy(alpha = 0.55f)),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = StonicSurface,
                            contentColor = StonicTextPrimary
                        )
                    ) {
                        Icon(
                            Icons.Default.ChatBubbleOutline,
                            contentDescription = null,
                            tint = StonicEmeraldBright,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.size(8.dp))
                        Text("CHAT", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    }
                }
            }
        }
    }
}

@Composable
fun VoiceScreen(
    vm: JunaidViewModel,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val orbStatus by vm.orbStatus.collectAsState()
    val companion by vm.companionState.collectAsState()
    val voiceState by vm.voiceEngine.state.collectAsState()
    val isThinking by vm.isThinking.collectAsState()
    val rms by vm.voiceEngine.rmsDb.collectAsState()
    val partial by vm.voiceEngine.partialTranscript.collectAsState()
    val streaming by vm.streamingReply.collectAsState()
    val statusMsg by vm.statusMessage.collectAsState()
    val voiceGender by vm.voiceGender.collectAsState()
    val voiceDesc by vm.voiceEngine.voiceDescription.collectAsState()
    val backgroundServiceOn by JunaidVoiceService.isServiceRunning.collectAsState()
    val backgroundServiceStatus by JunaidVoiceService.lastStatus.collectAsState()
    val backgroundMicOn by JunaidVoiceService.isMicEnabled.collectAsState()
    var visionActive by remember { mutableStateOf(false) }
    var voiceLocalError by remember { mutableStateOf<String?>(null) }
    var pendingMicAction by remember { mutableStateOf<String?>(null) }

    val selectedLang by vm.selectedLanguage.collectAsState()
    val pendingPass by vm.pendingPasswordFill.collectAsState()
    val geminiLiveConnecting by vm.liveVoiceClient.isConnecting.collectAsState()
    val geminiLiveConnected by vm.liveVoiceClient.isConnected.collectAsState()
    val geminiLiveAiSpeaking by vm.liveVoiceClient.aiSpeaking.collectAsState()
    val geminiLiveUserText by vm.liveVoiceClient.liveUserText.collectAsState()
    val geminiLiveAiText by vm.liveVoiceClient.liveAiText.collectAsState()
    val elLiveConnecting by vm.elevenLabsClient.isConnecting.collectAsState()
    val elLiveConnected by vm.elevenLabsClient.isConnected.collectAsState()
    val elLiveAiSpeaking by vm.elevenLabsClient.aiSpeaking.collectAsState()
    val elLiveUserText by vm.elevenLabsClient.liveUserText.collectAsState()
    val elLiveAiText by vm.elevenLabsClient.liveAiText.collectAsState()

    val liveConnecting = geminiLiveConnecting || elLiveConnecting
    val liveConnected = geminiLiveConnected || elLiveConnected
    val liveAiSpeaking = geminiLiveAiSpeaking || elLiveAiSpeaking
    val liveUserText = if (elLiveConnected) elLiveUserText else geminiLiveUserText
    val liveAiText = if (elLiveConnected) elLiveAiText else geminiLiveAiText

    var lastActivityMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var lastCheckInMs by remember { mutableLongStateOf(0L) }
    var variationIndex by remember { mutableStateOf(0) }

    DisposableEffect(Unit) {
        onDispose {
            visionActive = false
            vm.stopForegroundVoiceOnly()
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            voiceLocalError = null
            when (pendingMicAction) {
                "live" -> vm.startLiveDuplexVoice()
                "turn" -> vm.startVoiceTurn()
                "restart" -> vm.restartVoiceTurn()
            }
        } else {
            voiceLocalError = "Microphone permission is required for Voice. Enable it in Android App Settings → Permissions."
        }
        pendingMicAction = null
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            voiceLocalError = null
            visionActive = true
        } else {
            visionActive = false
            voiceLocalError = "Camera permission is required for Vision Presence. Enable it in Android App Settings → Permissions."
        }
    }

    val requestAndRunMic: (String) -> Unit = { action ->
        val hasMic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (hasMic) {
            voiceLocalError = null
            when (action) {
                "live" -> vm.startLiveDuplexVoice()
                "restart" -> vm.restartVoiceTurn()
                else -> vm.startVoiceTurn()
            }
        } else {
            pendingMicAction = action
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    LaunchedEffect(liveUserText, liveAiText, liveAiSpeaking, rms) {
        if (liveAiSpeaking || rms > 0.12f || liveUserText.isNotBlank() || liveAiText.isNotBlank()) {
            lastActivityMs = System.currentTimeMillis()
        }
    }

    LaunchedEffect(liveAiSpeaking, liveConnected, voiceState, isThinking) {
        when {
            liveAiSpeaking || voiceState == VoiceState.SPEAKING -> vm.companionMind.onSpeaking()
            isThinking || voiceState == VoiceState.PROCESSING -> vm.companionMind.onThinking()
            liveConnected || voiceState == VoiceState.LISTENING -> vm.companionMind.onListening()
        }
    }

    LaunchedEffect(visionActive, liveConnected, selectedLang) {
        if (!visionActive || !liveConnected) return@LaunchedEffect
        val prompts = listOf(
            "Observe Boss silently from the camera. Boss has been quiet—speak with warmth and tehzeeb.",
            "Break the silence gracefully with adab and human warmth based on Boss's expression right now.",
            "Send a respectful, caring check-in noticing Boss's mood."
        )
        while (true) {
            delay(2000L)
            val now = System.currentTimeMillis()
            if (!liveAiSpeaking && (now - lastActivityMs >= 12_000L) && (now - lastCheckInMs >= 24_000L)) {
                lastCheckInMs = now
                lastActivityMs = now
                val cue = prompts[variationIndex % prompts.size]
                variationIndex += 1
                if (elLiveConnected) {
                    vm.elevenLabsClient.sendUserMessage(
                        "[System Spontaneous Camera Silence Check-In]: $cue Speak in $selectedLang."
                    )
                } else {
                    vm.liveVoiceClient.sendTextPrompt(
                        "[System Spontaneous Camera Silence Check-In]: $cue Speak in $selectedLang."
                    )
                }
            }
        }
    }

    DisposableEffect(visionActive, geminiLiveConnected) {
        if (visionActive && geminiLiveConnected) {
            val providerFuture = ProcessCameraProvider.getInstance(context)
            var cachedProvider: ProcessCameraProvider? = null
            val analyzerExecutor = Executors.newSingleThreadExecutor()
            var lastSentMs = 0L
            providerFuture.addListener({
                runCatching {
                    val provider = providerFuture.get()
                    cachedProvider = provider
                    val analysis = ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build()
                    analysis.setAnalyzer(analyzerExecutor) { image ->
                        val now = System.currentTimeMillis()
                        if (now - lastSentMs >= 1000L) {
                            lastSentMs = now
                            runCatching {
                                val yBuffer = image.planes[0].buffer
                                val uBuffer = image.planes[1].buffer
                                val vBuffer = image.planes[2].buffer
                                val ySize = yBuffer.remaining()
                                val uSize = uBuffer.remaining()
                                val vSize = vBuffer.remaining()
                                val nv21 = ByteArray(ySize + uSize + vSize)
                                yBuffer.get(nv21, 0, ySize)
                                vBuffer.get(nv21, ySize, vSize)
                                uBuffer.get(nv21, ySize + vSize, uSize)
                                val yuv = YuvImage(nv21, ImageFormat.NV21, image.width, image.height, null)
                                val out = ByteArrayOutputStream()
                                yuv.compressToJpeg(Rect(0, 0, image.width, image.height), 55, out)
                                val rawBytes = out.toByteArray()
                                val bmp = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size)
                                if (bmp != null) {
                                    val targetH = (420 * bmp.height) / bmp.width.coerceAtLeast(1)
                                    val scaled = Bitmap.createScaledBitmap(bmp, 420, targetH.coerceAtLeast(1), true)
                                    val jpegOut = ByteArrayOutputStream()
                                    scaled.compress(Bitmap.CompressFormat.JPEG, 55, jpegOut)
                                    val b64 = Base64.encodeToString(jpegOut.toByteArray(), Base64.NO_WRAP)
                                    vm.liveVoiceClient.sendVideoFrame(b64)
                                    if (scaled !== bmp) scaled.recycle()
                                    bmp.recycle()
                                }
                            }
                        }
                        image.close()
                    }
                    provider.unbindAll()
                    provider.bindToLifecycle(
                        lifecycleOwner,
                        CameraSelector.DEFAULT_FRONT_CAMERA,
                        analysis
                    )
                }.onFailure { err ->
                    visionActive = false
                    voiceLocalError = "Could not start camera: ${err.message ?: "Camera unavailable"}"
                }
            }, ContextCompat.getMainExecutor(context))
            onDispose {
                runCatching { cachedProvider?.unbindAll() }
                analyzerExecutor.shutdown()
            }
        } else {
            onDispose { }
        }
    }

    val modeLabel = "Voice Assistant"
    val statusBadgeText = when {
        liveAiSpeaking || voiceState == VoiceState.SPEAKING -> "Speaking"
        liveConnecting -> "Connecting..."
        isThinking || voiceState == VoiceState.PROCESSING -> "Thinking..."
        liveConnected || voiceState == VoiceState.LISTENING -> "Listening..."
        else -> "Ready"
    }
    val statusBadgeColor = when {
        liveAiSpeaking || voiceState == VoiceState.SPEAKING -> StonicEmeraldBright
        liveConnecting || isThinking || voiceState == VoiceState.PROCESSING -> Color(0xFFFBBF24)
        liveConnected || voiceState == VoiceState.LISTENING -> Color(0xFF4ADE80)
        else -> StonicTextMuted
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(
                    colors = listOf(Color(0xFF061B1E), StonicObsidian),
                    radius = 950f
                )
            )
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(16.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = {
                visionActive = false
                vm.stopForegroundVoiceOnly()
                onBack()
            }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Home", tint = StonicTextPrimary)
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("JUNAID AI Voice", color = StonicTextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                Text(modeLabel, color = StonicTextMuted.copy(alpha = 0.78f), fontSize = 10.sp)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (liveConnected) {
                    IconButton(onClick = {
                        if (visionActive) {
                            visionActive = false
                        } else {
                            val hasCam = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                                PackageManager.PERMISSION_GRANTED
                            if (hasCam) visionActive = true
                            else cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                        }
                    }) {
                        Icon(
                            imageVector = if (visionActive) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                            contentDescription = if (visionActive) "Stop Camera" else "Start Vision",
                            tint = if (visionActive) StonicEmeraldBright else StonicTextMuted
                        )
                    }
                }
                Text("Bg", color = StonicTextMuted, fontSize = 11.sp)
                Switch(
                    checked = backgroundServiceOn,
                    onCheckedChange = { enabled ->
                        if (enabled) {
                            val hasMic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                                PackageManager.PERMISSION_GRANTED
                            if (hasMic) {
                                // Release foreground mic first so background service gets exclusive access immediately
                                visionActive = false
                                vm.stopForegroundVoiceOnly()
                                JunaidVoiceService.start(context)
                            } else {
                                voiceLocalError = "Grant Microphone permission before enabling background voice."
                            }
                        } else {
                            JunaidVoiceService.stop(context)
                        }
                    }
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            val effectiveOrb = when {
                liveAiSpeaking || voiceState == VoiceState.SPEAKING -> OrbStatus.SPEAKING
                liveConnecting || isThinking || voiceState == VoiceState.PROCESSING -> OrbStatus.THINKING
                liveConnected || voiceState == VoiceState.LISTENING -> OrbStatus.LISTENING
                else -> orbStatus
            }
            StonicOrbCanvas(
                status = effectiveOrb,
                audioLevel = rms,
                orbSize = 232.dp,
                voiceGender = voiceGender,
                emotion = companion.emotion,
                heartBpm = companion.heartBpm,
                healthVitality = companion.healthVitality,
                showGenderToggle = true,
                onSelectVoiceGender = { vm.setVoiceGender(it) },
                showTerminate = false
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = companion.emotionalScene,
                color = Color(0xFFCFFAFE).copy(alpha = 0.85f),
                fontSize = 11.5.sp,
                fontStyle = FontStyle.Italic,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 8.dp)
            )
            Spacer(modifier = Modifier.height(8.dp))
            CompanionVitalsStrip(companion = companion)
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .background(StonicSurface, RoundedCornerShape(20.dp))
                    .border(1.dp, statusBadgeColor.copy(alpha = 0.45f), RoundedCornerShape(20.dp))
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (liveConnecting || isThinking || voiceState == VoiceState.PROCESSING) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(12.dp),
                        color = statusBadgeColor,
                        strokeWidth = 2.dp
                    )
                }
                Text(
                    text = "$statusBadgeText · ${companion.emotion.label} · ${voiceGender.label} Voice",
                    color = statusBadgeColor,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = if (backgroundServiceOn) "Background: $backgroundServiceStatus" else voiceDesc,
                color = if (backgroundServiceOn) StonicEmeraldBright.copy(alpha = 0.85f) else StonicTextMuted.copy(alpha = 0.65f),
                fontSize = 10.sp
            )

            Spacer(modifier = Modifier.height(12.dp))
            val shownUser = if (liveConnected) liveUserText else partial
            val shownAi = if (liveConnected) liveAiText else streaming
            if (shownUser.isNotBlank()) {
                Text(
                    text = "You: $shownUser",
                    color = StonicTextPrimary,
                    fontSize = 13.sp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(StonicSurface, RoundedCornerShape(12.dp))
                        .padding(10.dp)
                )
            }
            if (shownAi.isNotBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "JUNAID AI: $shownAi",
                    color = StonicEmeraldBright,
                    fontSize = 13.sp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(StonicSurface, RoundedCornerShape(12.dp))
                        .padding(10.dp)
                )
            }
            val displayedError = voiceLocalError ?: statusMsg
            if (!displayedError.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(StonicCrimson.copy(alpha = 0.24f), RoundedCornerShape(12.dp))
                        .border(1.dp, Color(0xFFFCA5A5).copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = displayedError,
                        color = Color(0xFFFECACA),
                        fontSize = 12.sp,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = {
                            voiceLocalError = null
                            vm.clearStatusMessage()
                        },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Dismiss", tint = Color(0xFFFECACA), modifier = Modifier.size(16.dp))
                    }
                }
            }
            pendingPass?.let { pf ->
                Spacer(modifier = Modifier.height(8.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(StonicSurface, RoundedCornerShape(14.dp))
                        .padding(12.dp)
                ) {
                    Text(
                        text = "Allow JUNAID AI to type your saved Keystore password for ${pf.username} into ${pf.appLabel}?",
                        color = StonicEmeraldBright,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { vm.confirmPendingPasswordFill() },
                            colors = ButtonDefaults.buttonColors(containerColor = StonicEmerald, contentColor = Color(0xFF031009))
                        ) { Text("Allow Once", fontSize = 11.sp) }
                        OutlinedButton(onClick = { vm.dismissPendingPasswordFill() }) {
                            Text("Deny", fontSize = 11.sp)
                        }
                    }
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                listOf("Auto", "Hinglish", "Hindi", "Urdu", "English").forEach { lang ->
                    OutlinedButton(
                        onClick = { vm.setLanguage(lang) },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 2.dp, vertical = 6.dp),
                        border = BorderStroke(
                            1.dp,
                            if (selectedLang == lang) StonicEmeraldBright else StonicEmerald.copy(alpha = 0.25f)
                        )
                    ) {
                        Text(
                            text = lang,
                            fontSize = 10.sp,
                            maxLines = 1,
                            color = if (selectedLang == lang) StonicEmeraldBright else StonicTextMuted
                        )
                    }
                }
            }

            // Real Background Mic ON / Mic OFF Toggle (hard-stops hardware mic when OFF)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(StonicSurface, RoundedCornerShape(12.dp))
                    .border(
                        1.dp,
                        if (backgroundServiceOn && backgroundMicOn) StonicEmeraldBright.copy(alpha = 0.5f)
                        else Color(0xFFFCA5A5).copy(alpha = 0.35f),
                        RoundedCornerShape(12.dp)
                    )
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = if (backgroundServiceOn && backgroundMicOn) Icons.Default.Mic else Icons.Default.MicOff,
                        contentDescription = null,
                        tint = if (backgroundServiceOn && backgroundMicOn) StonicEmeraldBright else Color(0xFFFCA5A5),
                        modifier = Modifier.size(18.dp)
                    )
                    Column {
                        Text(
                            text = if (backgroundServiceOn && backgroundMicOn) "Background Mic ON" else "Background Mic OFF",
                            color = StonicTextPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = if (backgroundServiceOn && backgroundMicOn) "Listening in background"
                            else if (backgroundServiceOn) "Muted — mic will NOT listen"
                            else "Service off",
                            color = StonicTextMuted.copy(alpha = 0.78f),
                            fontSize = 10.sp
                        )
                    }
                }
                OutlinedButton(
                    onClick = {
                        val hasMic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                            PackageManager.PERMISSION_GRANTED
                        if (!hasMic) {
                            voiceLocalError = "Grant Microphone permission first."
                            return@OutlinedButton
                        }
                        if (backgroundServiceOn && backgroundMicOn) {
                            JunaidVoiceService.setMicEnabled(context, false)
                        } else {
                            visionActive = false
                            vm.stopForegroundVoiceOnly()
                            JunaidVoiceService.setMicEnabled(context, true)
                        }
                    },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    border = BorderStroke(
                        1.dp,
                        if (backgroundServiceOn && backgroundMicOn) Color(0xFFFCA5A5).copy(alpha = 0.65f)
                        else StonicEmeraldBright.copy(alpha = 0.7f)
                    )
                ) {
                    Text(
                        text = if (backgroundServiceOn && backgroundMicOn) "Mic OFF" else "Mic ON",
                        color = if (backgroundServiceOn && backgroundMicOn) Color(0xFFFCA5A5) else StonicEmeraldBright,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            // Primary Voice Conversation Button (Speech Recognition + Gemini + TTS)
            Button(
                onClick = { requestAndRunMic("turn") },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = StonicEmerald, contentColor = Color(0xFF031009))
            ) {
                Icon(Icons.Default.Mic, contentDescription = null)
                Spacer(modifier = Modifier.size(8.dp))
                Text("Start Voice Conversation", fontWeight = FontWeight.Bold)
            }

            // Stop & Restart Controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        visionActive = false
                        vm.terminateAllActiveSessions()
                    },
                    modifier = Modifier.weight(1f),
                    border = BorderStroke(1.dp, Color(0xFFFCA5A5).copy(alpha = 0.55f))
                ) {
                    Icon(Icons.Default.Stop, contentDescription = null, tint = Color(0xFFFCA5A5), modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.size(6.dp))
                    Text("Stop", color = Color(0xFFFCA5A5), fontSize = 12.sp)
                }
                OutlinedButton(
                    onClick = { requestAndRunMic("restart") },
                    modifier = Modifier.weight(1f),
                    border = BorderStroke(1.dp, StonicEmerald.copy(alpha = 0.5f))
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = null, tint = StonicEmeraldBright, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.size(6.dp))
                    Text("Restart", color = StonicEmeraldBright, fontSize = 12.sp)
                }
            }

            OutlinedButton(
                onClick = {
                    if (liveConnected || liveConnecting) {
                        visionActive = false
                        vm.liveVoiceClient.stopSession()
                        vm.elevenLabsClient.stopSession()
                    } else {
                        requestAndRunMic("live")
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                border = BorderStroke(1.dp, StonicEmerald.copy(alpha = 0.35f))
            ) {
                Text(
                    when {
                        liveConnected -> "End Live 2-Way Voice"
                        liveConnecting -> "Cancel Live Connection..."
                        else -> "Live 2-Way Voice (Beta)"
                    },
                    color = StonicTextMuted,
                    fontSize = 11.sp
                )
            }
        }
    }
}

/**
 * Clean, quiet Brain · Heart · Health · Feeling readout living strictly inside the app.
 */
@Composable
private fun CompanionVitalsStrip(companion: CompanionState) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF071316).copy(alpha = 0.82f), RoundedCornerShape(14.dp))
            .border(1.dp, Color(0xFF56C4CC).copy(alpha = 0.25f), RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(Icons.Default.Psychology, contentDescription = null, tint = Color(0xFF7DD3FC), modifier = Modifier.size(13.dp))
                Text("Brain", color = Color(0xFFBAE6FD), fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
            }
            Text("${companion.brainFocus}%", color = Color(0xFFE0F2FE), fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(Icons.Default.Favorite, contentDescription = null, tint = Color(0xFF5EEAD4), modifier = Modifier.size(13.dp))
                Text("Heart", color = Color(0xFF99F6E4), fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
            }
            Text("${companion.heartBpm} bpm", color = Color(0xFFCCFBF1), fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(Icons.Default.HealthAndSafety, contentDescription = null, tint = Color(0xFF6EE7B7), modifier = Modifier.size(13.dp))
                Text("Health", color = Color(0xFFA7F3D0), fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
            }
            Text("${companion.healthVitality}%", color = Color(0xFFD1FAE5), fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1.1f)) {
            Text("Feeling", color = Color(0xFFCFFAFE).copy(alpha = 0.72f), fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
            Text(companion.emotion.label, color = Color(0xFFECFEFF), fontSize = 11.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }
    }
}
