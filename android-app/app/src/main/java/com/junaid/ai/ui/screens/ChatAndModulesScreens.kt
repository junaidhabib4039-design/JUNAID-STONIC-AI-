package com.junaid.ai.ui.screens

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.junaid.ai.security.SecureVault
import com.junaid.ai.ui.ChatAttachmentDraft
import com.junaid.ai.ui.JunaidViewModel
import com.junaid.ai.ui.theme.StonicCrimson
import com.junaid.ai.ui.theme.StonicEmerald
import com.junaid.ai.ui.theme.StonicEmeraldBright
import com.junaid.ai.ui.theme.StonicObsidian
import com.junaid.ai.ui.theme.StonicSurface
import com.junaid.ai.ui.theme.StonicSurfaceElevated
import com.junaid.ai.ui.theme.StonicTextMuted
import com.junaid.ai.ui.theme.StonicTextPrimary
import com.junaid.ai.voice.VoiceGender
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
internal fun ScreenTopBar(title: String, subtitle: String? = null, onBack: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Home", tint = StonicTextPrimary)
        }
        Column {
            Text(title, color = StonicTextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, color = StonicTextMuted.copy(alpha = 0.8f), fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun junaidTextFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = StonicTextPrimary,
    unfocusedTextColor = StonicTextPrimary,
    focusedBorderColor = StonicEmerald,
    unfocusedBorderColor = StonicEmerald.copy(alpha = 0.35f),
    errorBorderColor = Color(0xFFFCA5A5),
    cursorColor = StonicEmeraldBright,
    focusedLabelColor = StonicEmeraldBright,
    unfocusedLabelColor = StonicTextMuted.copy(alpha = 0.75f),
    focusedPlaceholderColor = StonicTextMuted.copy(alpha = 0.55f),
    unfocusedPlaceholderColor = StonicTextMuted.copy(alpha = 0.55f),
    focusedContainerColor = StonicSurface,
    unfocusedContainerColor = StonicSurface
)

private fun formatFileSize(bytes: Long): String {
    return when {
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> "${bytes / 1024L} KB"
        else -> String.format("%.1f MB", bytes / (1024.0 * 1024.0))
    }
}

private fun openLocalAttachmentExternally(context: Context, localPath: String, mimeType: String) {
    val file = File(localPath)
    if (!file.exists()) {
        Toast.makeText(context, "File not available on device.", Toast.LENGTH_SHORT).show()
        return
    }
    runCatching {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mimeType.ifBlank { "*/*" })
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }.onFailure {
        Toast.makeText(context, "No compatible app found to open this file.", Toast.LENGTH_SHORT).show()
    }
}

@Composable
private fun rememberLocalImageBitmap(localPath: String, maxSizePx: Int = 900): Bitmap? {
    val state = produceState<Bitmap?>(initialValue = null, localPath, maxSizePx) {
        value = withContext(Dispatchers.IO) {
            if (localPath.isBlank()) return@withContext null
            val f = File(localPath)
            if (!f.exists()) return@withContext null
            runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(f.absolutePath, bounds)
                var sample = 1
                val largest = maxOf(bounds.outWidth, bounds.outHeight)
                while (largest / sample > maxSizePx * 2) sample *= 2
                BitmapFactory.decodeFile(
                    f.absolutePath,
                    BitmapFactory.Options().apply { inSampleSize = sample }
                )
            }.getOrNull()
        }
    }
    return state.value
}

@Composable
private fun rememberVideoThumbBitmap(localPath: String): Bitmap? {
    val state = produceState<Bitmap?>(initialValue = null, localPath) {
        value = withContext(Dispatchers.IO) {
            if (localPath.isBlank()) return@withContext null
            val f = File(localPath)
            if (!f.exists()) return@withContext null
            val retriever = MediaMetadataRetriever()
            runCatching {
                retriever.setDataSource(f.absolutePath)
                retriever.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            }.getOrNull().also {
                runCatching { retriever.release() }
            }
        }
    }
    return state.value
}

@Composable
private fun AttachmentPreviewStrip(
    draft: ChatAttachmentDraft,
    onRemove: () -> Unit
) {
    val imgBmp = if (draft.type == "image") rememberLocalImageBitmap(draft.localPath, 240) else null
    val vidBmp = if (draft.type == "video") rememberVideoThumbBitmap(draft.localPath) else null
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 6.dp)
            .background(StonicSurfaceElevated, RoundedCornerShape(12.dp))
            .border(1.dp, StonicEmerald.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        when {
            draft.type == "image" && imgBmp != null -> {
                Image(
                    bitmap = imgBmp.asImageBitmap(),
                    contentDescription = draft.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .border(1.dp, StonicEmerald.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                )
            }
            draft.type == "video" -> {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xFF0A1F16)),
                    contentAlignment = Alignment.Center
                ) {
                    if (vidBmp != null) {
                        Image(
                            bitmap = vidBmp.asImageBitmap(),
                            contentDescription = draft.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(22.dp)
                            .background(Color.Black.copy(alpha = 0.65f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, tint = StonicEmeraldBright, modifier = Modifier.size(14.dp))
                    }
                }
            }
            else -> {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .background(StonicEmerald.copy(alpha = 0.16f), RoundedCornerShape(8.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        if (draft.type == "video") Icons.Default.VideoFile else Icons.Default.InsertDriveFile,
                        contentDescription = null,
                        tint = StonicEmeraldBright,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = draft.name,
                color = StonicTextPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${draft.type.replaceFirstChar { it.uppercase() }} · ${formatFileSize(draft.sizeBytes)} · Ready to send",
                color = StonicEmeraldBright.copy(alpha = 0.85f),
                fontSize = 10.sp
            )
        }
        IconButton(onClick = onRemove, modifier = Modifier.size(30.dp)) {
            Icon(Icons.Default.Close, contentDescription = "Remove attachment", tint = Color(0xFFFCA5A5), modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
fun ChatScreen(vm: JunaidViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val messages by vm.chatMessages.collectAsState()
    val streaming by vm.streamingReply.collectAsState()
    val isThinking by vm.isThinking.collectAsState()
    val isGeneratingImage by vm.isGeneratingImage.collectAsState()
    val pendingAttachment by vm.pendingAttachment.collectAsState()
    val pendingComm by vm.pendingComm.collectAsState()
    val pendingPass by vm.pendingPasswordFill.collectAsState()
    val statusMsg by vm.statusMessage.collectAsState()
    var input by remember { mutableStateOf("") }
    var imageGenMode by remember { mutableStateOf(false) }
    var attachMenuOpen by remember { mutableStateOf(false) }
    var fullscreenImagePath by remember { mutableStateOf<Pair<String, String>?>(null) }
    var pendingCameraFile by remember { mutableStateOf<File?>(null) }
    val listState = rememberLazyListState()
    val keyboardController = LocalSoftwareKeyboardController.current

    val takePictureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { saved ->
        val file = pendingCameraFile
        pendingCameraFile = null
        if (saved && file != null && file.exists() && file.length() > 0L) {
            imageGenMode = false
            vm.stageCapturedCameraFile(file)
        }
    }

    val launchRealCamera: () -> Unit = {
        runCatching {
            val file = vm.createCameraCaptureFile()
            pendingCameraFile = file
            val uri: Uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
            takePictureLauncher.launch(uri)
        }.onFailure {
            Toast.makeText(context, "Could not open camera on this device.", Toast.LENGTH_SHORT).show()
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            launchRealCamera()
        } else {
            Toast.makeText(context, "Camera permission is needed to snap and solve problems.", Toast.LENGTH_SHORT).show()
        }
    }

    val visualMediaLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            imageGenMode = false
            vm.stagePickedUri(uri)
        }
    }

    val documentPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            imageGenMode = false
            vm.stagePickedUri(uri)
        }
    }

    val showLoadingBubble = isThinking && streaming.isBlank()
    val totalItems = messages.size + (if (streaming.isNotBlank() || showLoadingBubble) 1 else 0)

    LaunchedEffect(totalItems, isThinking, streaming.length) {
        if (totalItems > 0) {
            runCatching { listState.animateScrollToItem(totalItems - 1) }
        }
    }

    val submitCurrentInput: () -> Unit = {
        val trimmed = input.trim()
        if (!isThinking) {
            if (imageGenMode) {
                if (trimmed.isNotEmpty()) {
                    input = ""
                    imageGenMode = false
                    keyboardController?.hide()
                    vm.generateImageInChat(trimmed)
                }
            } else if (trimmed.isNotEmpty() || pendingAttachment != null) {
                input = ""
                keyboardController?.hide()
                vm.sendChat(trimmed)
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(StonicObsidian)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        ScreenTopBar(
            title = "JUNAID AI Chat",
            subtitle = "Camera · Photos · Videos · Files · Photo Generator",
            onBack = onBack
        )

        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(vertical = 6.dp)
        ) {
            if (messages.isEmpty() && !isThinking && streaming.isBlank()) {
                item(key = "empty_hint") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 28.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = "Ji Boss, main hazir hoon.",
                                color = StonicEmeraldBright,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Snap a problem with Camera, send photos/videos/files, or tap ★ to generate a photo right here.",
                                color = StonicTextMuted.copy(alpha = 0.78f),
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            }

            items(messages, key = { it.id }) { msg ->
                val isUser = msg.role == "user"
                val isError = msg.toolSummary == JunaidViewModel.ERROR_TAG
                val hasAttachment = msg.attachmentUri.isNotBlank() && msg.attachmentType.isNotBlank()
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = if (isUser) Alignment.End else Alignment.Start
                ) {
                    Box(
                        modifier = Modifier
                            .widthIn(max = 315.dp)
                            .background(
                                when {
                                    isError -> StonicCrimson.copy(alpha = 0.24f)
                                    isUser -> StonicEmerald.copy(alpha = 0.22f)
                                    else -> StonicSurface
                                },
                                RoundedCornerShape(14.dp)
                            )
                            .border(
                                1.dp,
                                when {
                                    isError -> Color(0xFFFCA5A5).copy(alpha = 0.55f)
                                    isUser -> StonicEmerald.copy(alpha = 0.45f)
                                    else -> StonicEmerald.copy(alpha = 0.2f)
                                },
                                RoundedCornerShape(14.dp)
                            )
                            .padding(10.dp)
                    ) {
                        Column {
                            if (isError) {
                                Text("Error", color = Color(0xFFFCA5A5), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                Spacer(modifier = Modifier.height(4.dp))
                            } else if (msg.toolSummary.isNotBlank()) {
                                Text(msg.toolSummary, color = StonicEmeraldBright, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                                Spacer(modifier = Modifier.height(4.dp))
                            }

                            if (hasAttachment && (msg.attachmentType == "image" || msg.attachmentType == "generated_image")) {
                                val bmp = rememberLocalImageBitmap(msg.attachmentUri, 1080)
                                if (bmp != null) {
                                    Image(
                                        bitmap = bmp.asImageBitmap(),
                                        contentDescription = msg.attachmentName.ifBlank { "Photo" },
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(210.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .border(1.dp, StonicEmerald.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                                            .clickable {
                                                fullscreenImagePath = msg.attachmentUri to msg.attachmentName.ifBlank { "JUNAID_AI_${msg.id}.png" }
                                            }
                                    )
                                    Spacer(modifier = Modifier.height(6.dp))
                                    if (msg.attachmentType == "generated_image") {
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.padding(bottom = 6.dp)
                                        ) {
                                            OutlinedButton(
                                                onClick = {
                                                    scope.launch {
                                                        val saved = vm.saveImageToGallery(
                                                            msg.attachmentUri,
                                                            msg.attachmentName.ifBlank { "JUNAID_AI_${msg.id}.png" }
                                                        )
                                                        Toast.makeText(
                                                            context,
                                                            saved.getOrElse { it.message ?: "Save failed" },
                                                            Toast.LENGTH_SHORT
                                                        ).show()
                                                    }
                                                },
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                                border = BorderStroke(1.dp, StonicEmerald.copy(alpha = 0.5f)),
                                                modifier = Modifier.height(30.dp)
                                            ) {
                                                Icon(Icons.Default.Download, contentDescription = null, tint = StonicEmeraldBright, modifier = Modifier.size(14.dp))
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text("Save", color = StonicEmeraldBright, fontSize = 11.sp)
                                            }
                                            Text(
                                                text = "Tap photo to zoom",
                                                color = StonicTextMuted.copy(alpha = 0.65f),
                                                fontSize = 10.sp
                                            )
                                        }
                                    }
                                } else {
                                    Text(
                                        text = "[Image: ${msg.attachmentName.ifBlank { "photo" }}]",
                                        color = StonicTextMuted,
                                        fontSize = 12.sp,
                                        modifier = Modifier.padding(bottom = 4.dp)
                                    )
                                }
                            } else if (hasAttachment && msg.attachmentType == "video") {
                                val thumb = rememberVideoThumbBitmap(msg.attachmentUri)
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(170.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(Color(0xFF0A1D14))
                                        .border(1.dp, StonicEmerald.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                                        .clickable {
                                            openLocalAttachmentExternally(context, msg.attachmentUri, msg.attachmentMime.ifBlank { "video/*" })
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (thumb != null) {
                                        Image(
                                            bitmap = thumb.asImageBitmap(),
                                            contentDescription = msg.attachmentName,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .size(44.dp)
                                            .background(Color.Black.copy(alpha = 0.65f), CircleShape),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Default.PlayArrow, contentDescription = "Play video", tint = StonicEmeraldBright, modifier = Modifier.size(28.dp))
                                    }
                                    Text(
                                        text = msg.attachmentName.ifBlank { "Video" },
                                        color = Color.White,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier
                                            .align(Alignment.BottomStart)
                                            .fillMaxWidth()
                                            .background(Color.Black.copy(alpha = 0.6f))
                                            .padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                            } else if (hasAttachment && msg.attachmentType == "file") {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(StonicObsidian.copy(alpha = 0.65f))
                                        .border(1.dp, StonicEmerald.copy(alpha = 0.3f), RoundedCornerShape(10.dp))
                                        .clickable {
                                            openLocalAttachmentExternally(context, msg.attachmentUri, msg.attachmentMime.ifBlank { "*/*" })
                                        }
                                        .padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(Icons.Default.InsertDriveFile, contentDescription = null, tint = StonicEmeraldBright, modifier = Modifier.size(22.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = msg.attachmentName.ifBlank { "Attached file" },
                                            color = StonicTextPrimary,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = msg.attachmentMime.ifBlank { "Document" } + " · Tap to open",
                                            color = StonicTextMuted.copy(alpha = 0.7f),
                                            fontSize = 10.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                            }

                            Text(
                                text = msg.text.ifBlank { "(Empty response)" },
                                color = if (isError) Color(0xFFFECACA) else StonicTextPrimary,
                                fontSize = 14.sp,
                                lineHeight = 20.sp
                            )
                        }
                    }
                }
            }

            if (showLoadingBubble) {
                item(key = "loading_bubble") {
                    Row(
                        modifier = Modifier
                            .background(StonicSurface, RoundedCornerShape(14.dp))
                            .border(1.dp, StonicEmerald.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            color = StonicEmeraldBright,
                            strokeWidth = 2.dp
                        )
                        Text(
                            text = if (isGeneratingImage) "Generating photo in chat..." else "JUNAID AI is thinking...",
                            color = StonicTextMuted,
                            fontSize = 13.sp
                        )
                    }
                }
            } else if (streaming.isNotBlank()) {
                item(key = "streaming_bubble") {
                    Column(
                        modifier = Modifier
                            .widthIn(max = 315.dp)
                            .background(StonicSurface, RoundedCornerShape(14.dp))
                            .border(1.dp, StonicEmerald.copy(alpha = 0.4f), RoundedCornerShape(14.dp))
                            .padding(12.dp)
                    ) {
                        Text(
                            text = streaming,
                            color = StonicTextPrimary,
                            fontSize = 14.sp,
                            lineHeight = 20.sp
                        )
                        if (isThinking) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(10.dp),
                                    color = StonicEmeraldBright,
                                    strokeWidth = 1.5.dp
                                )
                                Text("Generating...", color = StonicTextMuted.copy(alpha = 0.75f), fontSize = 10.sp)
                            }
                        }
                    }
                }
            }
        }

        pendingComm?.let { comm ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(StonicSurface, RoundedCornerShape(14.dp))
                    .border(1.dp, StonicEmerald, RoundedCornerShape(14.dp))
                    .padding(12.dp)
            ) {
                Text("Confirm ${comm.channel.uppercase()} to ${comm.recipient}", color = StonicEmeraldBright, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                if (comm.body.isNotBlank()) Text(comm.body, color = StonicTextPrimary, fontSize = 13.sp)
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { vm.confirmPendingCommunication() },
                        colors = ButtonDefaults.buttonColors(containerColor = StonicEmerald, contentColor = Color(0xFF031009))
                    ) { Text("Approve") }
                    OutlinedButton(onClick = { vm.dismissPendingCommunication() }) { Text("Cancel") }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
        }

        pendingPass?.let { pf ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(StonicSurface, RoundedCornerShape(14.dp))
                    .border(1.dp, StonicEmerald, RoundedCornerShape(14.dp))
                    .padding(12.dp)
            ) {
                Text(
                    "Allow JUNAID AI to type your saved Keystore password for ${pf.username} into ${pf.appLabel}?",
                    color = StonicEmeraldBright,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { vm.confirmPendingPasswordFill() },
                        colors = ButtonDefaults.buttonColors(containerColor = StonicEmerald, contentColor = Color(0xFF031009))
                    ) { Text("Allow Once") }
                    OutlinedButton(onClick = { vm.dismissPendingPasswordFill() }) { Text("Deny") }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
        }

        if (!statusMsg.isNullOrBlank()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
                    .background(StonicCrimson.copy(alpha = 0.22f), RoundedCornerShape(10.dp))
                    .border(1.dp, Color(0xFFFCA5A5).copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = statusMsg.orEmpty(),
                    color = Color(0xFFFECACA),
                    fontSize = 12.sp,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = { vm.clearStatusMessage() },
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(Icons.Default.Close, contentDescription = "Dismiss", tint = Color(0xFFFECACA), modifier = Modifier.size(16.dp))
                }
            }
        }

        if (imageGenMode) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp)
                    .background(StonicEmerald.copy(alpha = 0.16f), RoundedCornerShape(10.dp))
                    .border(1.dp, StonicEmerald.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = StonicEmeraldBright, modifier = Modifier.size(15.dp))
                    Text(
                        text = "Photo Generator active — image will appear in chat",
                        color = StonicEmeraldBright,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
                IconButton(onClick = { imageGenMode = false }, modifier = Modifier.size(22.dp)) {
                    Icon(Icons.Default.Close, contentDescription = "Exit Photo Generator", tint = StonicEmeraldBright, modifier = Modifier.size(14.dp))
                }
            }
        }

        pendingAttachment?.let { draft ->
            AttachmentPreviewStrip(
                draft = draft,
                onRemove = { vm.clearPendingAttachment() }
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            // Camera button directly inside chat
            IconButton(
                onClick = {
                    val granted = ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.CAMERA
                    ) == PackageManager.PERMISSION_GRANTED
                    if (granted) launchRealCamera()
                    else cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                },
                modifier = Modifier
                    .size(40.dp)
                    .background(StonicSurface, RoundedCornerShape(12.dp))
                    .border(1.dp, StonicEmerald.copy(alpha = 0.3f), RoundedCornerShape(12.dp))
            ) {
                Icon(Icons.Default.CameraAlt, contentDescription = "Open Camera", tint = StonicEmeraldBright, modifier = Modifier.size(19.dp))
            }

            // Attach Photos / Videos / Files button with compact dropdown
            Box {
                IconButton(
                    onClick = { attachMenuOpen = true },
                    modifier = Modifier
                        .size(40.dp)
                        .background(StonicSurface, RoundedCornerShape(12.dp))
                        .border(1.dp, StonicEmerald.copy(alpha = 0.3f), RoundedCornerShape(12.dp))
                ) {
                    Icon(Icons.Default.AttachFile, contentDescription = "Attach Photo, Video, or File", tint = StonicEmeraldBright, modifier = Modifier.size(19.dp))
                }
                DropdownMenu(
                    expanded = attachMenuOpen,
                    onDismissRequest = { attachMenuOpen = false },
                    modifier = Modifier.background(StonicSurfaceElevated)
                ) {
                    DropdownMenuItem(
                        text = { Text("Photos & Videos", color = StonicTextPrimary) },
                        leadingIcon = { Icon(Icons.Default.PhotoLibrary, contentDescription = null, tint = StonicEmeraldBright) },
                        onClick = {
                            attachMenuOpen = false
                            visualMediaLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                            )
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Files, PDFs & Docs", color = StonicTextPrimary) },
                        leadingIcon = { Icon(Icons.Default.InsertDriveFile, contentDescription = null, tint = StonicEmeraldBright) },
                        onClick = {
                            attachMenuOpen = false
                            documentPickerLauncher.launch(arrayOf("*/*"))
                        }
                    )
                }
            }

            // In-chat Photo Generator toggle button
            IconButton(
                onClick = {
                    val trimmed = input.trim()
                    if (!imageGenMode && trimmed.isNotEmpty() && pendingAttachment == null && !isThinking) {
                        input = ""
                        keyboardController?.hide()
                        vm.generateImageInChat(trimmed)
                    } else {
                        imageGenMode = !imageGenMode
                        if (imageGenMode) vm.clearPendingAttachment()
                    }
                },
                modifier = Modifier
                    .size(40.dp)
                    .background(
                        if (imageGenMode) StonicEmerald.copy(alpha = 0.28f) else StonicSurface,
                        RoundedCornerShape(12.dp)
                    )
                    .border(
                        1.dp,
                        if (imageGenMode) StonicEmeraldBright else StonicEmerald.copy(alpha = 0.3f),
                        RoundedCornerShape(12.dp)
                    )
            ) {
                Icon(Icons.Default.AutoAwesome, contentDescription = "Generate Photo in Chat", tint = StonicEmeraldBright, modifier = Modifier.size(19.dp))
            }

            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                placeholder = {
                    Text(
                        if (imageGenMode) "Describe photo..." else "Ask or attach...",
                        fontSize = 13.sp
                    )
                },
                modifier = Modifier.weight(1f),
                singleLine = false,
                maxLines = 4,
                colors = junaidTextFieldColors(),
                shape = RoundedCornerShape(14.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { submitCurrentInput() })
            )
            if (isThinking) {
                IconButton(
                    onClick = { vm.stopActiveResponse() },
                    modifier = Modifier
                        .size(44.dp)
                        .background(StonicCrimson.copy(alpha = 0.85f), RoundedCornerShape(12.dp))
                ) {
                    Icon(Icons.Default.Stop, contentDescription = "Stop", tint = Color.White)
                }
            } else {
                val canSend = if (imageGenMode) input.trim().isNotEmpty() else (input.trim().isNotEmpty() || pendingAttachment != null)
                IconButton(
                    onClick = submitCurrentInput,
                    enabled = canSend,
                    modifier = Modifier
                        .size(44.dp)
                        .background(
                            if (canSend) StonicEmerald else StonicSurfaceElevated,
                            RoundedCornerShape(12.dp)
                        )
                ) {
                    Icon(
                        if (imageGenMode) Icons.Default.AutoAwesome else Icons.AutoMirrored.Filled.Send,
                        contentDescription = if (imageGenMode) "Generate Photo" else "Send",
                        tint = if (canSend) Color(0xFF031009) else StonicTextMuted.copy(alpha = 0.4f),
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }

    fullscreenImagePath?.let { (path, fileName) ->
        val fullBmp = rememberLocalImageBitmap(path, 1920)
        Dialog(
            onDismissRequest = { fullscreenImagePath = null },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.94f))
                    .clickable { fullscreenImagePath = null }
                    .padding(16.dp)
            ) {
                if (fullBmp != null) {
                    Image(
                        bitmap = fullBmp.asImageBitmap(),
                        contentDescription = fileName,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .align(Alignment.Center)
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .statusBarsPadding(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                val res = vm.saveImageToGallery(path, fileName)
                                Toast.makeText(
                                    context,
                                    res.getOrElse { it.message ?: "Save failed" },
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        },
                        border = BorderStroke(1.dp, StonicEmeraldBright)
                    ) {
                        Icon(Icons.Default.Download, contentDescription = null, tint = StonicEmeraldBright, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Save to Gallery", color = StonicEmeraldBright, fontSize = 12.sp)
                    }
                    IconButton(onClick = { fullscreenImagePath = null }) {
                        Icon(Icons.Default.Close, contentDescription = "Close", tint = Color.White)
                    }
                }
            }
        }
    }
}

@Composable
fun MemoryAndPreferencesScreen(vm: JunaidViewModel, onBack: () -> Unit) {
    val memories by vm.memories.collectAsState()
    val prefs by vm.preferences.collectAsState()
    var title by remember { mutableStateOf("") }
    var content by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(StonicObsidian)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .padding(14.dp)
    ) {
        ScreenTopBar("Memory & Adaptive Learning", onBack = onBack)

        OutlinedTextField(
            value = title,
            onValueChange = { title = it },
            placeholder = { Text("Memory title") },
            colors = junaidTextFieldColors(),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(6.dp))
        OutlinedTextField(
            value = content,
            onValueChange = { content = it },
            placeholder = { Text("Approved detail (no passwords/OTPs)") },
            colors = junaidTextFieldColors(),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(8.dp))
        Button(
            onClick = {
                if (title.isNotBlank() && content.isNotBlank()) {
                    vm.addMemory("user", title, content)
                    title = ""
                    content = ""
                }
            },
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = StonicEmerald, contentColor = Color(0xFF031009))
        ) { Text("Save Approved Memory") }

        Spacer(modifier = Modifier.height(12.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(memories) { mem ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(StonicSurface, RoundedCornerShape(12.dp))
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(mem.title, color = StonicTextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        Text(mem.content, color = StonicTextMuted, fontSize = 12.sp)
                    }
                    IconButton(onClick = { vm.deleteMemory(mem) }) {
                        Icon(Icons.Default.Delete, contentDescription = "Delete", tint = Color(0xFFFCA5A5))
                    }
                }
            }
            items(prefs) { pref ->
                Text(
                    text = "Preference: ${pref.key} = ${pref.value}",
                    color = StonicEmeraldBright,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(vertical = 4.dp)
                )
            }
        }
    }
}

@Composable
fun ProductivityAndRemindersScreen(vm: JunaidViewModel, onBack: () -> Unit) {
    val reminders by vm.reminders.collectAsState()
    val tasks by vm.productivity.collectAsState()
    val plan by vm.activePlan.collectAsState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(StonicObsidian)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(14.dp)
    ) {
        ScreenTopBar("AI Activity & Reminders", onBack = onBack)

        Text(
            text = "Ask JUNAID AI by Voice or Chat to add reminders, tasks, or device plans automatically.",
            color = StonicTextMuted,
            fontSize = 12.sp
        )

        Spacer(modifier = Modifier.height(12.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            plan?.let { active ->
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(StonicSurface, RoundedCornerShape(12.dp))
                            .border(1.dp, StonicEmerald.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                            .padding(12.dp)
                    ) {
                        Text("Autonomous Plan: ${active.goal}", color = StonicEmeraldBright, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        Spacer(modifier = Modifier.height(6.dp))
                        active.steps.forEach { step ->
                            Text("• [${step.status}] ${step.description}", color = StonicTextPrimary, fontSize = 12.sp)
                        }
                        if (active.isRunning) {
                            Spacer(modifier = Modifier.height(8.dp))
                            OutlinedButton(onClick = { vm.planner.cancelExecution() }) {
                                Text("Stop / Cancel", color = Color(0xFFFCA5A5))
                            }
                        }
                    }
                }
            }
            items(reminders) { r ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(StonicSurface, RoundedCornerShape(10.dp))
                        .padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(checked = r.completed, onCheckedChange = { vm.toggleReminder(r) })
                    Text("Reminder: ${r.title}", color = StonicTextPrimary, fontSize = 13.sp)
                }
            }
            items(tasks) { t ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(StonicSurface, RoundedCornerShape(10.dp))
                        .padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(checked = t.done, onCheckedChange = { vm.toggleProductivity(t) })
                    Text("[${t.kind}] ${t.title}", color = StonicTextPrimary, fontSize = 13.sp)
                }
            }
        }
    }
}

@Composable
fun SettingsScreen(vm: JunaidViewModel, onBack: () -> Unit) {
    val speed by vm.speechSpeed.collectAsState()
    val selectedLang by vm.selectedLanguage.collectAsState()
    val voiceGender by vm.voiceGender.collectAsState()
    val voiceDesc by vm.voiceEngine.voiceDescription.collectAsState()
    val hasExistingKey by vm.hasSavedApiKey.collectAsState()
    val maskedKey by vm.maskedApiKey.collectAsState()
    val storageError by vm.apiKeyStorageError.collectAsState()
    val storageStatus by vm.storageStatusLabel.collectAsState()
    val modelCheckStatus by vm.modelCheckStatus.collectAsState()
    val modelCheckSucceeded by vm.modelCheckSucceeded.collectAsState()
    val isTesting by vm.isTestingConnection.collectAsState()
    val hasElevenLabsKey by vm.hasSavedElevenLabsKey.collectAsState()
    val maskedElevenLabsKey by vm.maskedElevenLabsKey.collectAsState()
    val elCheckStatus by vm.elevenLabsCheckStatus.collectAsState()
    val elCheckSucceeded by vm.elevenLabsCheckSucceeded.collectAsState()
    val isTestingEl by vm.isTestingElevenLabs.collectAsState()
    val keyboardController = LocalSoftwareKeyboardController.current

    var apiKeyInput by remember { mutableStateOf("") }
    var showApiKey by remember { mutableStateOf(false) }
    var elKeyInput by remember { mutableStateOf("") }
    var showElKey by remember { mutableStateOf(false) }
    var elLocalError by remember { mutableStateOf("") }
    var respSpeed by remember { mutableStateOf(vm.vault.getResponseSpeed()) }
    var localError by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        vm.refreshConnectionState()
        respSpeed = vm.vault.getResponseSpeed()
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(StonicObsidian)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { ScreenTopBar("AI Settings", subtitle = storageStatus, onBack = onBack) }

        // Simple API-Key-Only Setup: ONLY ONE input field + ONE Save API Key button
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(StonicSurface, RoundedCornerShape(14.dp))
                    .border(1.dp, StonicEmerald.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = when {
                        modelCheckSucceeded == true -> "Connected successfully"
                        hasExistingKey -> "API Key saved securely"
                        !storageError.isNullOrBlank() -> "Storage error"
                        else -> "Google Gemini API Key"
                    },
                    color = when {
                        modelCheckSucceeded == true || hasExistingKey -> StonicEmeraldBright
                        !storageError.isNullOrBlank() -> Color(0xFFFCA5A5)
                        else -> StonicTextPrimary
                    },
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Bold
                )

                if (hasExistingKey && maskedKey.isNotBlank()) {
                    Text(
                        text = "Saved securely: $maskedKey",
                        color = StonicTextMuted.copy(alpha = 0.85f),
                        fontSize = 11.sp
                    )
                } else if (!storageError.isNullOrBlank()) {
                    Text(
                        text = storageError.orEmpty(),
                        color = Color(0xFFFECACA),
                        fontSize = 11.sp
                    )
                }

                OutlinedTextField(
                    value = apiKeyInput,
                    onValueChange = {
                        apiKeyInput = it
                        localError = ""
                    },
                    label = { Text("Google Gemini API Key") },
                    placeholder = { Text("Paste your Google Gemini API key") },
                    visualTransformation = if (showApiKey) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = { keyboardController?.hide() }
                    ),
                    trailingIcon = {
                        IconButton(onClick = { showApiKey = !showApiKey }) {
                            Icon(
                                imageVector = if (showApiKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = if (showApiKey) "Hide API Key" else "Show API Key",
                                tint = StonicEmeraldBright
                            )
                        }
                    },
                    singleLine = true,
                    colors = junaidTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )

                Button(
                    onClick = {
                        keyboardController?.hide()
                        localError = ""
                        val keyToSave = apiKeyInput.trim()
                        if (keyToSave.isEmpty()) {
                            localError = "Please paste your Google Gemini API key."
                            return@Button
                        }
                        vm.saveApiKeyAndConnect(keyToSave) { ok, _ ->
                            if (ok) {
                                apiKeyInput = ""
                                showApiKey = false
                            }
                        }
                    },
                    enabled = !isTesting,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = StonicEmerald,
                        contentColor = Color(0xFF031009)
                    )
                ) {
                    if (isTesting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            color = Color(0xFF031009),
                            strokeWidth = 2.dp
                        )
                        Spacer(modifier = Modifier.size(8.dp))
                        Text("Connecting...", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    } else {
                        Text("Save API Key", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                }

                if (localError.isNotBlank()) {
                    Text(
                        text = localError,
                        color = Color(0xFFFECACA),
                        fontSize = 12.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(StonicCrimson.copy(alpha = 0.24f), RoundedCornerShape(10.dp))
                            .border(1.dp, Color(0xFFFCA5A5).copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                            .padding(10.dp)
                    )
                } else if (!modelCheckStatus.isNullOrBlank()) {
                    val isOk = modelCheckSucceeded == true
                    Text(
                        text = modelCheckStatus.orEmpty(),
                        color = if (isOk) StonicEmeraldBright else if (modelCheckSucceeded == false) Color(0xFFFECACA) else StonicTextMuted,
                        fontSize = 12.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                when (modelCheckSucceeded) {
                                    true -> StonicEmerald.copy(alpha = 0.14f)
                                    false -> StonicCrimson.copy(alpha = 0.24f)
                                    null -> Color.Transparent
                                },
                                RoundedCornerShape(10.dp)
                            )
                            .border(
                                1.dp,
                                when (modelCheckSucceeded) {
                                    true -> StonicEmerald.copy(alpha = 0.5f)
                                    false -> Color(0xFFFCA5A5).copy(alpha = 0.5f)
                                    null -> Color.Transparent
                                },
                                RoundedCornerShape(10.dp)
                            )
                            .padding(10.dp)
                    )
                }
            }
        }

        // Simple ElevenLabs Voice API-Key-Only Setup (NO Model ID, Voice ID, or Agent ID needed)
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(StonicSurface, RoundedCornerShape(14.dp))
                    .border(1.dp, StonicEmerald.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = when {
                            elCheckSucceeded == true -> "ElevenLabs Voice connected"
                            hasElevenLabsKey -> "ElevenLabs Voice saved"
                            else -> "ElevenLabs Voice API Key"
                        },
                        color = if (elCheckSucceeded == true || hasElevenLabsKey) StonicEmeraldBright else StonicTextPrimary,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                    if (hasElevenLabsKey) {
                        androidx.compose.material3.TextButton(
                            onClick = {
                                vm.clearElevenLabsKey()
                                elLocalError = ""
                            },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text("Remove", color = Color(0xFFFCA5A5), fontSize = 11.sp)
                        }
                    }
                }

                if (hasElevenLabsKey && maskedElevenLabsKey.isNotBlank()) {
                    Text(
                        text = "Saved securely: $maskedElevenLabsKey",
                        color = StonicTextMuted.copy(alpha = 0.85f),
                        fontSize = 11.sp
                    )
                }

                OutlinedTextField(
                    value = elKeyInput,
                    onValueChange = {
                        elKeyInput = it
                        elLocalError = ""
                    },
                    label = { Text("ElevenLabs API Key") },
                    placeholder = { Text("Paste your ElevenLabs API key") },
                    visualTransformation = if (showElKey) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = { keyboardController?.hide() }
                    ),
                    trailingIcon = {
                        IconButton(onClick = { showElKey = !showElKey }) {
                            Icon(
                                imageVector = if (showElKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = if (showElKey) "Hide Voice Key" else "Show Voice Key",
                                tint = StonicEmeraldBright
                            )
                        }
                    },
                    singleLine = true,
                    colors = junaidTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )

                Button(
                    onClick = {
                        keyboardController?.hide()
                        elLocalError = ""
                        val keyToSave = elKeyInput.trim()
                        if (keyToSave.isEmpty()) {
                            elLocalError = "Please paste your ElevenLabs API key."
                            return@Button
                        }
                        vm.saveElevenLabsKeyAndConnect(keyToSave) { ok, _ ->
                            if (ok) {
                                elKeyInput = ""
                                showElKey = false
                            }
                        }
                    },
                    enabled = !isTestingEl,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = StonicEmerald,
                        contentColor = Color(0xFF031009)
                    )
                ) {
                    if (isTestingEl) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            color = Color(0xFF031009),
                            strokeWidth = 2.dp
                        )
                        Spacer(modifier = Modifier.size(8.dp))
                        Text("Connecting Voice...", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    } else {
                        Text("Save Voice Key", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                }

                if (elLocalError.isNotBlank()) {
                    Text(
                        text = elLocalError,
                        color = Color(0xFFFECACA),
                        fontSize = 12.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(StonicCrimson.copy(alpha = 0.24f), RoundedCornerShape(10.dp))
                            .border(1.dp, Color(0xFFFCA5A5).copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                            .padding(10.dp)
                    )
                } else if (!elCheckStatus.isNullOrBlank()) {
                    val isOk = elCheckSucceeded == true
                    Text(
                        text = elCheckStatus.orEmpty(),
                        color = if (isOk) StonicEmeraldBright else if (elCheckSucceeded == false) Color(0xFFFECACA) else StonicTextMuted,
                        fontSize = 12.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                when (elCheckSucceeded) {
                                    true -> StonicEmerald.copy(alpha = 0.14f)
                                    false -> StonicCrimson.copy(alpha = 0.24f)
                                    null -> Color.Transparent
                                },
                                RoundedCornerShape(10.dp)
                            )
                            .border(
                                1.dp,
                                when (elCheckSucceeded) {
                                    true -> StonicEmerald.copy(alpha = 0.5f)
                                    false -> Color(0xFFFCA5A5).copy(alpha = 0.5f)
                                    null -> Color.Transparent
                                },
                                RoundedCornerShape(10.dp)
                            )
                            .padding(10.dp)
                    )
                }
            }
        }

        item {
            Text("Answer Speed", color = StonicTextPrimary, fontSize = 13.sp)
            Spacer(modifier = Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                listOf("fast" to "Fast", "balanced" to "Balanced", "deep" to "Deep").forEach { (key, label) ->
                    Button(
                        onClick = {
                            respSpeed = key
                            vm.vault.setResponseSpeed(key)
                        },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (respSpeed == key) StonicEmerald else StonicSurface,
                            contentColor = if (respSpeed == key) Color(0xFF031009) else StonicTextPrimary
                        )
                    ) { Text(label, fontSize = 12.sp) }
                }
            }
        }

        item {
            Text("Voice & Chat Language: $selectedLang", color = StonicTextPrimary, fontSize = 13.sp)
            Spacer(modifier = Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                listOf("Auto", "Hinglish", "Hindi", "English").forEach { lang ->
                    OutlinedButton(
                        onClick = { vm.setLanguage(lang) },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
                        border = BorderStroke(
                            1.dp,
                            if (selectedLang == lang) StonicEmeraldBright else StonicEmerald.copy(alpha = 0.25f)
                        )
                    ) {
                        Text(
                            lang,
                            fontSize = 11.sp,
                            maxLines = 1,
                            color = if (selectedLang == lang) StonicEmeraldBright else StonicTextMuted
                        )
                    }
                }
            }
        }

        item {
            Text("Assistant Voice (Android TTS): ${voiceGender.label}", color = StonicTextPrimary, fontSize = 13.sp)
            Spacer(modifier = Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                VoiceGender.entries.forEach { g ->
                    Button(
                        onClick = { vm.setVoiceGender(g) },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (voiceGender == g) StonicEmerald else StonicSurface,
                            contentColor = if (voiceGender == g) Color(0xFF031009) else StonicTextPrimary
                        )
                    ) { Text(g.label, fontSize = 12.sp) }
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(voiceDesc, color = StonicTextMuted.copy(alpha = 0.78f), fontSize = 11.sp)
        }

        item {
            Text("Voice Speed: ${"%.2f".format(speed)}x", color = StonicTextPrimary, fontSize = 13.sp)
            Slider(value = speed, onValueChange = { vm.setVoiceSpeed(it) }, valueRange = 0.7f..1.4f)

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = { vm.appControl.openAccessibilitySettings() },
                    modifier = Modifier.weight(1f)
                ) { Text("Accessibility", fontSize = 12.sp) }
                OutlinedButton(
                    onClick = { vm.appControl.openAutofillSettings() },
                    modifier = Modifier.weight(1f)
                ) { Text("Autofill", fontSize = 12.sp) }
            }
        }
    }
}

