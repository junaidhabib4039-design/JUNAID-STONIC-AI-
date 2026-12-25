package com.junaid.ai.ui.screens

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint
import android.graphics.Path as AndroidPath
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import android.provider.MediaStore
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.junaid.ai.ui.theme.StonicEmerald
import com.junaid.ai.ui.theme.StonicEmeraldBright
import com.junaid.ai.ui.theme.StonicObsidian
import com.junaid.ai.ui.theme.StonicSurface
import com.junaid.ai.ui.theme.StonicTextMuted
import com.junaid.ai.ui.theme.StonicTextPrimary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

private enum class Studio2DTool(val label: String) {
    PEN("Pen"),
    LINE("Line"),
    RECT("Rect"),
    CIRCLE("Circle"),
    STAR("Star"),
    TEXT("Text")
}

private data class StudioPoint(val x: Float, val y: Float)

private data class Studio2DElement(
    val tool: Studio2DTool,
    val colorArgb: Int,
    val strokeRatio: Float, // relative to canvas min dimension (e.g. 0.008f)
    val filled: Boolean,
    val points: List<StudioPoint>,
    val text: String = "",
    val textScale: Float = 0.06f
)

private fun elementsToJson(title: String, bgArgb: Int, elements: List<Studio2DElement>): String {
    val root = JSONObject()
    root.put("title", title)
    root.put("bgArgb", bgArgb)
    val arr = JSONArray()
    elements.forEach { el ->
        val obj = JSONObject()
        obj.put("tool", el.tool.name)
        obj.put("colorArgb", el.colorArgb)
        obj.put("strokeRatio", el.strokeRatio.toDouble())
        obj.put("filled", el.filled)
        obj.put("text", el.text)
        obj.put("textScale", el.textScale.toDouble())
        val pts = JSONArray()
        el.points.forEach { pt ->
            pts.put(JSONObject().put("x", pt.x.toDouble()).put("y", pt.y.toDouble()))
        }
        obj.put("points", pts)
        arr.put(obj)
    }
    root.put("elements", arr)
    return root.toString()
}

private fun jsonToElements(raw: String): Triple<String, Int, List<Studio2DElement>> {
    val root = JSONObject(raw)
    val title = root.optString("title", "Untitled 2D Design")
    val bgArgb = root.optInt("bgArgb", android.graphics.Color.WHITE)
    val arr = root.optJSONArray("elements") ?: JSONArray()
    val list = mutableListOf<Studio2DElement>()
    for (i in 0 until arr.length()) {
        val obj = arr.optJSONObject(i) ?: continue
        val tool = runCatching { Studio2DTool.valueOf(obj.optString("tool", "PEN")) }.getOrDefault(Studio2DTool.PEN)
        val ptsArr = obj.optJSONArray("points") ?: JSONArray()
        val pts = mutableListOf<StudioPoint>()
        for (j in 0 until ptsArr.length()) {
            val p = ptsArr.optJSONObject(j) ?: continue
            pts.add(StudioPoint(p.optDouble("x", 0.0).toFloat(), p.optDouble("y", 0.0).toFloat()))
        }
        list.add(
            Studio2DElement(
                tool = tool,
                colorArgb = obj.optInt("colorArgb", android.graphics.Color.BLACK),
                strokeRatio = obj.optDouble("strokeRatio", 0.009).toFloat(),
                filled = obj.optBoolean("filled", false),
                points = pts,
                text = obj.optString("text", ""),
                textScale = obj.optDouble("textScale", 0.06).toFloat()
            )
        )
    }
    return Triple(title, bgArgb, list)
}

private fun draw2DDesignToNativeCanvas(
    canvas: AndroidCanvas,
    width: Float,
    height: Float,
    bgArgb: Int,
    elements: List<Studio2DElement>
) {
    canvas.drawColor(bgArgb)
    val minDim = min(width, height).coerceAtLeast(1f)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    for (el in elements) {
        if (el.points.isEmpty()) continue
        paint.color = el.colorArgb
        paint.strokeWidth = (el.strokeRatio * minDim).coerceAtLeast(2f)
        paint.style = if (el.filled && (el.tool == Studio2DTool.RECT || el.tool == Studio2DTool.CIRCLE || el.tool == Studio2DTool.STAR)) {
            Paint.Style.FILL
        } else {
            Paint.Style.STROKE
        }

        when (el.tool) {
            Studio2DTool.PEN -> {
                if (el.points.size == 1) {
                    val p = el.points[0]
                    paint.style = Paint.Style.FILL
                    canvas.drawCircle(p.x * width, p.y * height, paint.strokeWidth * 0.6f, paint)
                } else {
                    val path = AndroidPath()
                    path.moveTo(el.points[0].x * width, el.points[0].y * height)
                    for (i in 1 until el.points.size) {
                        path.lineTo(el.points[i].x * width, el.points[i].y * height)
                    }
                    canvas.drawPath(path, paint)
                }
            }
            Studio2DTool.LINE -> {
                if (el.points.size >= 2) {
                    val a = el.points.first()
                    val b = el.points.last()
                    canvas.drawLine(a.x * width, a.y * height, b.x * width, b.y * height, paint)
                }
            }
            Studio2DTool.RECT -> {
                if (el.points.size >= 2) {
                    val a = el.points.first()
                    val b = el.points.last()
                    val left = min(a.x, b.x) * width
                    val right = kotlin.math.max(a.x, b.x) * width
                    val top = min(a.y, b.y) * height
                    val bottom = kotlin.math.max(a.y, b.y) * height
                    canvas.drawRoundRect(RectF(left, top, right, bottom), minDim * 0.015f, minDim * 0.015f, paint)
                }
            }
            Studio2DTool.CIRCLE -> {
                if (el.points.size >= 2) {
                    val a = el.points.first()
                    val b = el.points.last()
                    val cx = a.x * width
                    val cy = a.y * height
                    val r = hypot((b.x - a.x) * width, (b.y - a.y) * height)
                    canvas.drawCircle(cx, cy, r, paint)
                }
            }
            Studio2DTool.STAR -> {
                if (el.points.size >= 2) {
                    val a = el.points.first()
                    val b = el.points.last()
                    val cx = a.x * width
                    val cy = a.y * height
                    val outer = hypot((b.x - a.x) * width, (b.y - a.y) * height)
                    val inner = outer * 0.44f
                    val path = AndroidPath()
                    for (k in 0 until 10) {
                        val angle = -Math.PI / 2.0 + k * (Math.PI / 5.0)
                        val rad = if (k % 2 == 0) outer else inner
                        val px = (cx + cos(angle) * rad).toFloat()
                        val py = (cy + sin(angle) * rad).toFloat()
                        if (k == 0) path.moveTo(px, py) else path.lineTo(px, py)
                    }
                    path.close()
                    canvas.drawPath(path, paint)
                }
            }
            Studio2DTool.TEXT -> {
                val p = el.points.first()
                paint.style = Paint.Style.FILL
                paint.textSize = (el.textScale * minDim).coerceAtLeast(16f)
                paint.isFakeBoldText = true
                canvas.drawText(el.text, p.x * width, p.y * height, paint)
            }
        }
    }
}

private fun exportDesignToPng(context: Context, title: String, bgArgb: Int, elements: List<Studio2DElement>): Result<String> {
    return runCatching {
        val w = 1400
        val h = 1050
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = AndroidCanvas(bitmap)
        draw2DDesignToNativeCanvas(c, w.toFloat(), h.toFloat(), bgArgb, elements)

        val safeName = title.replace(Regex("[^a-zA-Z0-9_-]"), "_").ifBlank { "design" }
        val fileName = "JUNAID_2D_${safeName}_${System.currentTimeMillis()}.png"

        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/JUNAID_AI_2D")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: error("Could not create PNG file in Gallery.")
        resolver.openOutputStream(uri)?.use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        } ?: error("Failed to write PNG bytes.")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        }
        bitmap.recycle()
        "Saved PNG to Pictures/JUNAID_AI_2D/$fileName"
    }
}

private fun exportDesignToPdf(context: Context, title: String, bgArgb: Int, elements: List<Studio2DElement>): Result<String> {
    return runCatching {
        val pdf = PdfDocument()
        val pageInfo = PdfDocument.PageInfo.Builder(842, 595, 1).create() // A4 Landscape 72dpi
        val page = pdf.startPage(pageInfo)
        draw2DDesignToNativeCanvas(page.canvas, 842f, 595f, bgArgb, elements)
        pdf.finishPage(page)

        val safeName = title.replace(Regex("[^a-zA-Z0-9_-]"), "_").ifBlank { "design" }
        val fileName = "JUNAID_2D_${safeName}_${System.currentTimeMillis()}.pdf"

        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, fileName)
            put(MediaStore.Downloads.MIME_TYPE, "application/pdf")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: error("Could not create PDF file in Downloads.")
        resolver.openOutputStream(uri)?.use { out ->
            pdf.writeTo(out)
        } ?: error("Failed to write PDF bytes.")
        pdf.close()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        }
        "Saved PDF to Downloads/$fileName"
    }
}

private fun print2DDesign(context: Context, title: String, bgArgb: Int, elements: List<Studio2DElement>) {
    val printManager = context.getSystemService(Context.PRINT_SERVICE) as PrintManager
    val jobName = "JUNAID AI 2D - ${title.ifBlank { "Design" }}"
    val adapter = object : PrintDocumentAdapter() {
        override fun onLayout(
            oldAttributes: PrintAttributes?,
            newAttributes: PrintAttributes?,
            cancellationSignal: CancellationSignal?,
            callback: LayoutResultCallback?,
            extras: Bundle?
        ) {
            if (cancellationSignal?.isCanceled == true) {
                callback?.onLayoutCancelled()
                return
            }
            val info = PrintDocumentInfo.Builder("$jobName.pdf")
                .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                .setPageCount(1)
                .build()
            callback?.onLayoutFinished(info, true)
        }

        override fun onWrite(
            pages: Array<out PageRange>?,
            destination: ParcelFileDescriptor?,
            cancellationSignal: CancellationSignal?,
            callback: WriteResultCallback?
        ) {
            if (destination == null) {
                callback?.onWriteFailed("No printer output destination.")
                return
            }
            val pdf = PdfDocument()
            try {
                val pageInfo = PdfDocument.PageInfo.Builder(842, 595, 1).create()
                val page = pdf.startPage(pageInfo)
                draw2DDesignToNativeCanvas(page.canvas, 842f, 595f, bgArgb, elements)
                pdf.finishPage(page)
                FileOutputStream(destination.fileDescriptor).use { out ->
                    pdf.writeTo(out)
                }
                callback?.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
            } catch (e: Exception) {
                callback?.onWriteFailed(e.message ?: "Print rendering failed.")
            } finally {
                pdf.close()
            }
        }
    }
    printManager.print(jobName, adapter, PrintAttributes.Builder().build())
}

/**
 * 2D Studio — Real 2D Illustration, Graphics, Text, Project Save/Load, PNG/PDF Export
 * & Official Android PrintManager Paper Printing (NOT 3D printing).
 */
@Composable
fun TwoDStudioScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var projectTitle by remember { mutableStateOf("My 2D Design") }
    var activeTool by remember { mutableStateOf(Studio2DTool.PEN) }
    var activeColorArgb by remember { mutableIntStateOf(android.graphics.Color.parseColor("#0F172A")) }
    var bgColorArgb by remember { mutableIntStateOf(android.graphics.Color.WHITE) }
    var strokeRatio by remember { mutableFloatStateOf(0.010f) }
    var filledShape by remember { mutableStateOf(false) }

    val elements = remember { mutableStateListOf<Studio2DElement>() }
    var draftElement by remember { mutableStateOf<Studio2DElement?>(null) }

    var statusMsg by remember { mutableStateOf<String?>(null) }
    var showTextDialog by remember { mutableStateOf(false) }
    var pendingTextPoint by remember { mutableStateOf(StudioPoint(0.25f, 0.5f)) }
    var pendingTextInput by remember { mutableStateOf("") }
    var showLoadDialog by remember { mutableStateOf(false) }
    var savedFiles by remember { mutableStateOf<List<File>>(emptyList()) }

    val projectsDir = remember {
        File(context.filesDir, "studio2d_projects").apply { mkdirs() }
    }

    val palette = remember {
        listOf(
            android.graphics.Color.parseColor("#0F172A"), // Ink dark
            android.graphics.Color.parseColor("#DC2626"), // Crimson red
            android.graphics.Color.parseColor("#059669"), // Emerald
            android.graphics.Color.parseColor("#2563EB"), // Royal blue
            android.graphics.Color.parseColor("#D97706"), // Amber
            android.graphics.Color.parseColor("#0891B2"), // Cyan
            android.graphics.Color.parseColor("#7C3AED"), // Violet
            android.graphics.Color.WHITE
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(StonicObsidian)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        ScreenTopBar(
            title = "2D Studio",
            subtitle = "2D Design, PNG / PDF Export & Paper Print",
            onBack = onBack
        )

        OutlinedTextField(
            value = projectTitle,
            onValueChange = { projectTitle = it },
            label = { Text("Project Title", color = StonicTextMuted, fontSize = 11.5.sp) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = StonicEmeraldBright,
                unfocusedBorderColor = StonicEmerald.copy(alpha = 0.35f),
                focusedTextColor = StonicTextPrimary,
                unfocusedTextColor = StonicTextPrimary
            )
        )

        // Interactive 2D Canvas (4:3 ratio matching PNG/PDF/Print output)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(4f / 3f)
                .clip(RoundedCornerShape(12.dp))
                .border(1.5.dp, StonicEmerald.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(activeTool, activeColorArgb, strokeRatio, filledShape) {
                        if (activeTool == Studio2DTool.TEXT) {
                            detectTapGestures { offset ->
                                val nx = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                                val ny = (offset.y / size.height.toFloat()).coerceIn(0f, 1f)
                                pendingTextPoint = StudioPoint(nx, ny)
                                pendingTextInput = ""
                                showTextDialog = true
                            }
                        } else {
                            detectDragGestures(
                                onDragStart = { start ->
                                    val pt = StudioPoint(
                                        (start.x / size.width.toFloat()).coerceIn(0f, 1f),
                                        (start.y / size.height.toFloat()).coerceIn(0f, 1f)
                                    )
                                    draftElement = Studio2DElement(
                                        tool = activeTool,
                                        colorArgb = activeColorArgb,
                                        strokeRatio = strokeRatio,
                                        filled = filledShape,
                                        points = listOf(pt)
                                    )
                                },
                                onDrag = { change, _ ->
                                    change.consume()
                                    val pt = StudioPoint(
                                        (change.position.x / size.width.toFloat()).coerceIn(0f, 1f),
                                        (change.position.y / size.height.toFloat()).coerceIn(0f, 1f)
                                    )
                                    draftElement?.let { cur ->
                                        draftElement = if (cur.tool == Studio2DTool.PEN) {
                                            cur.copy(points = cur.points + pt)
                                        } else {
                                            cur.copy(points = listOf(cur.points.first(), pt))
                                        }
                                    }
                                },
                                onDragEnd = {
                                    draftElement?.let { elements.add(it) }
                                    draftElement = null
                                },
                                onDragCancel = { draftElement = null }
                            )
                        }
                    }
            ) {
                val all = if (draftElement != null) elements + draftElement!! else elements
                drawIntoCanvas { canvas ->
                    draw2DDesignToNativeCanvas(canvas.nativeCanvas, size.width, size.height, bgColorArgb, all)
                }
            }
        }

        // Tool Strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Studio2DTool.entries.forEach { tool ->
                val selected = tool == activeTool
                OutlinedButton(
                    onClick = { activeTool = tool },
                    border = BorderStroke(1.dp, if (selected) StonicEmeraldBright else StonicEmerald.copy(alpha = 0.35f)),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = if (selected) StonicEmerald.copy(alpha = 0.22f) else StonicSurface
                    )
                ) {
                    Text(
                        tool.label,
                        color = if (selected) StonicEmeraldBright else StonicTextPrimary,
                        fontSize = 12.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                    )
                }
            }
        }

        // Color Palette + Paper Background
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                palette.forEach { c ->
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .clip(CircleShape)
                            .background(Color(c))
                            .border(
                                width = if (c == activeColorArgb) 2.5.dp else 1.dp,
                                color = if (c == activeColorArgb) StonicEmeraldBright else Color(0x55FFFFFF),
                                shape = CircleShape
                            )
                            .clickable { activeColorArgb = c }
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                IconButton(onClick = {
                    if (elements.isNotEmpty()) elements.removeAt(elements.lastIndex)
                }) {
                    Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "Undo", tint = StonicEmeraldBright)
                }
                IconButton(onClick = {
                    elements.clear()
                    statusMsg = "Canvas cleared."
                }) {
                    Icon(Icons.Default.Delete, contentDescription = "Clear", tint = Color(0xFFFCA5A5))
                }
            }
        }

        // Stroke Width + Fill Toggle + Paper Background
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = StonicSurface,
            border = BorderStroke(1.dp, StonicEmerald.copy(alpha = 0.3f))
        ) {
            Column(modifier = Modifier.padding(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Stroke Width", color = StonicTextMuted, fontSize = 11.5.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        TextButton(onClick = { filledShape = !filledShape }) {
                            Text(if (filledShape) "Mode: Filled" else "Mode: Outline", color = StonicEmeraldBright, fontSize = 11.5.sp)
                        }
                        TextButton(onClick = {
                            bgColorArgb = when (bgColorArgb) {
                                android.graphics.Color.WHITE -> android.graphics.Color.parseColor("#FEF9C3")
                                android.graphics.Color.parseColor("#FEF9C3") -> android.graphics.Color.parseColor("#0B1510")
                                else -> android.graphics.Color.WHITE
                            }
                        }) {
                            Text("Paper BG", color = StonicTextPrimary, fontSize = 11.5.sp)
                        }
                    }
                }
                Slider(
                    value = strokeRatio,
                    onValueChange = { strokeRatio = it },
                    valueRange = 0.004f..0.030f,
                    colors = SliderDefaults.colors(thumbColor = StonicEmeraldBright, activeTrackColor = StonicEmerald)
                )
            }
        }

        // Save / Load Project
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = {
                    val safeName = projectTitle.replace(Regex("[^a-zA-Z0-9_-]"), "_").ifBlank { "design" }
                    val file = File(projectsDir, "$safeName.json")
                    runCatching {
                        file.writeText(elementsToJson(projectTitle, bgColorArgb, elements.toList()))
                    }.onSuccess {
                        statusMsg = "Project saved: $projectTitle"
                    }.onFailure { err ->
                        statusMsg = "Save failed: ${err.message}"
                    }
                },
                modifier = Modifier.weight(1f),
                border = BorderStroke(1.dp, StonicEmerald.copy(alpha = 0.5f))
            ) {
                Icon(Icons.Default.Save, contentDescription = null, tint = StonicEmeraldBright, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.size(6.dp))
                Text("Save", color = StonicTextPrimary, fontSize = 12.sp)
            }
            OutlinedButton(
                onClick = {
                    savedFiles = projectsDir.listFiles()?.filter { it.extension == "json" }?.sortedByDescending { it.lastModified() }.orEmpty()
                    showLoadDialog = true
                },
                modifier = Modifier.weight(1f),
                border = BorderStroke(1.dp, StonicEmerald.copy(alpha = 0.5f))
            ) {
                Icon(Icons.Default.FolderOpen, contentDescription = null, tint = StonicEmeraldBright, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.size(6.dp))
                Text("Open", color = StonicTextPrimary, fontSize = 12.sp)
            }
        }

        // Real Export PNG / Export PDF / Official Android 2D Print
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    val snapshot = elements.toList()
                    scope.launch {
                        val res = withContext(Dispatchers.IO) {
                            exportDesignToPng(context, projectTitle, bgColorArgb, snapshot)
                        }
                        statusMsg = res.getOrElse { "PNG export failed: ${it.message}" }
                    }
                },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(containerColor = StonicEmerald, contentColor = Color(0xFF031009))
            ) {
                Text("PNG", fontWeight = FontWeight.Bold, fontSize = 12.sp)
            }
            Button(
                onClick = {
                    val snapshot = elements.toList()
                    scope.launch {
                        val res = withContext(Dispatchers.IO) {
                            exportDesignToPdf(context, projectTitle, bgColorArgb, snapshot)
                        }
                        statusMsg = res.getOrElse { "PDF export failed: ${it.message}" }
                    }
                },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF9F1239), contentColor = Color.White)
            ) {
                Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(modifier = Modifier.size(4.dp))
                Text("PDF", fontWeight = FontWeight.Bold, fontSize = 12.sp)
            }
            Button(
                onClick = {
                    print2DDesign(context, projectTitle, bgColorArgb, elements.toList())
                    statusMsg = "Opened Android Print Preview for 2D paper printing."
                },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1E3A8A), contentColor = Color.White)
            ) {
                Icon(Icons.Default.Print, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(modifier = Modifier.size(4.dp))
                Text("Print", fontWeight = FontWeight.Bold, fontSize = 12.sp)
            }
        }

        if (!statusMsg.isNullOrBlank()) {
            Text(statusMsg.orEmpty(), color = StonicEmeraldBright, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 4.dp))
        }
        Spacer(modifier = Modifier.height(8.dp))
    }

    if (showTextDialog) {
        AlertDialog(
            onDismissRequest = { showTextDialog = false },
            containerColor = StonicSurface,
            title = { Text("Add Text to 2D Design", color = StonicTextPrimary) },
            text = {
                OutlinedTextField(
                    value = pendingTextInput,
                    onValueChange = { pendingTextInput = it },
                    placeholder = { Text("Type text...", color = StonicTextMuted.copy(alpha = 0.55f)) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = StonicEmeraldBright,
                        focusedTextColor = StonicTextPrimary,
                        unfocusedTextColor = StonicTextPrimary
                    )
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val txt = pendingTextInput.trim()
                    if (txt.isNotEmpty()) {
                        elements.add(
                            Studio2DElement(
                                tool = Studio2DTool.TEXT,
                                colorArgb = activeColorArgb,
                                strokeRatio = strokeRatio,
                                filled = true,
                                points = listOf(pendingTextPoint),
                                text = txt,
                                textScale = 0.068f
                            )
                        )
                    }
                    showTextDialog = false
                }) {
                    Text("Add", color = StonicEmeraldBright, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showTextDialog = false }) {
                    Text("Cancel", color = StonicTextMuted)
                }
            }
        )
    }

    if (showLoadDialog) {
        AlertDialog(
            onDismissRequest = { showLoadDialog = false },
            containerColor = StonicSurface,
            title = { Text("Saved 2D Projects", color = StonicTextPrimary) },
            text = {
                if (savedFiles.isEmpty()) {
                    Text("No saved 2D projects yet.", color = StonicTextMuted)
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        savedFiles.forEach { file ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                TextButton(
                                    onClick = {
                                        runCatching {
                                            val (t, bg, list) = jsonToElements(file.readText())
                                            projectTitle = t
                                            bgColorArgb = bg
                                            elements.clear()
                                            elements.addAll(list)
                                            statusMsg = "Loaded project: $t"
                                        }.onFailure { err ->
                                            statusMsg = "Load failed: ${err.message}"
                                        }
                                        showLoadDialog = false
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(file.nameWithoutExtension, color = StonicEmeraldBright)
                                }
                                IconButton(onClick = {
                                    file.delete()
                                    savedFiles = savedFiles.filterNot { it == file }
                                }) {
                                    Icon(Icons.Default.Delete, contentDescription = "Delete", tint = Color(0xFFFCA5A5))
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showLoadDialog = false }) {
                    Text("Close", color = StonicTextMuted)
                }
            }
        )
    }
}
