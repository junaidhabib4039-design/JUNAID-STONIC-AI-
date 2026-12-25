package com.junaid.ai.ui.screens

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.junaid.ai.ui.JunaidViewModel
import com.junaid.ai.ui.theme.StonicCrimson
import com.junaid.ai.ui.theme.StonicEmerald
import com.junaid.ai.ui.theme.StonicEmeraldBright
import com.junaid.ai.ui.theme.StonicObsidian
import com.junaid.ai.ui.theme.StonicSurface
import com.junaid.ai.ui.theme.StonicTextMuted
import com.junaid.ai.ui.theme.StonicTextPrimary
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

private data class DiagNode(
    val id: String,
    val label: String,
    val description: String,
    val x: Float,
    val y: Float,
    val group: String
)

private data class DiagEdge(val from: String, val to: String, val label: String)

private data class Diag2D(
    val title: String,
    val summary: String,
    val nodes: List<DiagNode>,
    val edges: List<DiagEdge>
)

private data class Layer3D(
    val name: String,
    val subtitle: String,
    val color: Color,
    val shape: String,
    val items: List<String>
)

private data class Model3D(
    val title: String,
    val summary: String,
    val layers: List<Layer3D>
)

private data class ProjectedPt(val x: Float, val y: Float, val depth: Float)

private val PRESETS_2D = listOf(
    "AI Assistant Memory & Voice Flow",
    "How an Android App Connects to Gemini",
    "Solar Power Home System Mind Map",
    "E-Commerce Order Pipeline"
)

private val PRESETS_3D = listOf(
    "Exploded AI Neural Architecture Layers",
    "3D Companion Blueprint",
    "Smartphone Hardware Stack",
    "Electric Car Battery Pack Layers"
)

private fun parseColorHex(hex: String, fallback: Color = Color(0xFF22D3EE)): Color {
    return runCatching {
        Color(android.graphics.Color.parseColor(hex.trim()))
    }.getOrDefault(fallback)
}

private fun groupColor(group: String): Color = when (group.lowercase()) {
    "core" -> Color(0xFF10B981)
    "input" -> Color(0xFF22D3EE)
    "process" -> Color(0xFF38BDF8)
    "storage" -> Color(0xFF2DD4BF)
    "output" -> Color(0xFF6EE7B7)
    else -> Color(0xFF22D3EE)
}

private fun parseDiag2D(raw: String): Diag2D {
    val obj = JSONObject(raw)
    val nodesArr = obj.optJSONArray("nodes")
    val nodes = buildList {
        if (nodesArr != null) {
            for (i in 0 until nodesArr.length()) {
                val n = nodesArr.optJSONObject(i) ?: continue
                add(
                    DiagNode(
                        id = n.optString("id", "n$i"),
                        label = n.optString("label", "Node ${i + 1}"),
                        description = n.optString("description", ""),
                        x = n.optDouble("x", 0.5).toFloat().coerceIn(0.12f, 0.88f),
                        y = n.optDouble("y", 0.5).toFloat().coerceIn(0.12f, 0.88f),
                        group = n.optString("group", "process")
                    )
                )
            }
        }
    }
    val edgesArr = obj.optJSONArray("edges")
    val edges = buildList {
        if (edgesArr != null) {
            for (i in 0 until edgesArr.length()) {
                val e = edgesArr.optJSONObject(i) ?: continue
                add(
                    DiagEdge(
                        from = e.optString("from"),
                        to = e.optString("to"),
                        label = e.optString("label", "")
                    )
                )
            }
        }
    }
    return Diag2D(
        title = obj.optString("title", "Idea Diagram"),
        summary = obj.optString("summary", ""),
        nodes = nodes,
        edges = edges
    )
}

private fun parseModel3D(raw: String): Model3D {
    val obj = JSONObject(raw)
    val layersArr = obj.optJSONArray("layers")
    val layers = buildList {
        if (layersArr != null) {
            for (i in 0 until layersArr.length()) {
                val l = layersArr.optJSONObject(i) ?: continue
                val itemsArr = l.optJSONArray("items")
                val items = buildList {
                    if (itemsArr != null) {
                        for (j in 0 until itemsArr.length()) {
                            val s = itemsArr.optString(j).trim()
                            if (s.isNotEmpty()) add(s)
                        }
                    }
                }
                add(
                    Layer3D(
                        name = l.optString("name", "Layer ${i + 1}"),
                        subtitle = l.optString("subtitle", ""),
                        color = parseColorHex(l.optString("color", "#22d3ee")),
                        shape = l.optString("shape", "plate").lowercase(),
                        items = items
                    )
                )
            }
        }
    }
    return Model3D(
        title = obj.optString("title", "3D Architecture"),
        summary = obj.optString("summary", ""),
        layers = layers
    )
}

/**
 * Interactive 2D Diagrams & 3D Workshop screen — turns ideas into real Gemini-powered
 * mind maps / flowcharts and touch-rotatable exploded holographic 3D layer blueprints.
 */
@Composable
fun DiagramWorkshopScreen(
    vm: JunaidViewModel,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var is3DTab by remember { mutableStateOf(false) }
    var prompt by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    var diag2d by remember { mutableStateOf<Diag2D?>(null) }
    var selectedNode by remember { mutableStateOf<DiagNode?>(null) }
    var zoom2d by remember { mutableFloatStateOf(1f) }

    var model3d by remember { mutableStateOf<Model3D?>(null) }
    var explode by remember { mutableFloatStateOf(0.65f) }
    var autoSpin by remember { mutableStateOf(true) }
    var yaw by remember { mutableFloatStateOf(0.62f) }
    var pitch by remember { mutableFloatStateOf(0.42f) }
    var selectedLayerIdx by remember { mutableIntStateOf(0) }

    LaunchedEffect(is3DTab, model3d, autoSpin) {
        if (!is3DTab || model3d == null || !autoSpin) return@LaunchedEffect
        while (true) {
            delay(24L)
            yaw += 0.014f
        }
    }

    val generate: (String?, Boolean?) -> Unit = { customPrompt, custom3D ->
        val target3D = custom3D ?: is3DTab
        val text = (customPrompt ?: prompt).trim()
        if (text.isEmpty()) {
            errorMsg = "Enter an idea or tap a preset above."
        } else {
            loading = true
            errorMsg = null
            scope.launch {
                val res = vm.gemini.generateDiagramJson(text, is3D = target3D)
                res.onSuccess { jsonStr ->
                    runCatching {
                        if (target3D) {
                            val m = parseModel3D(jsonStr)
                            if (m.layers.isEmpty()) error("No 3D layers generated.")
                            model3d = m
                            selectedLayerIdx = 0
                            is3DTab = true
                        } else {
                            val d = parseDiag2D(jsonStr)
                            if (d.nodes.isEmpty()) error("No diagram nodes generated.")
                            diag2d = d
                            selectedNode = d.nodes.firstOrNull()
                            zoom2d = 1f
                            is3DTab = false
                        }
                    }.onFailure { err ->
                        errorMsg = err.message ?: "Could not render generated diagram."
                    }
                }.onFailure { err ->
                    errorMsg = err.message ?: "Failed to generate diagram."
                }
                loading = false
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(listOf(Color(0xFF061613), StonicObsidian))
            )
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = StonicTextPrimary)
            }
            Text(
                text = "Diagrams & 3D Workshop",
                color = StonicTextPrimary,
                fontSize = 15.5.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.size(48.dp))
        }

        // Emerald-green pill tab switcher
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .clip(RoundedCornerShape(50))
                .background(Color(0xFF081611))
                .border(1.dp, StonicEmerald.copy(alpha = 0.45f), RoundedCornerShape(50))
                .padding(4.dp)
        ) {
            val tabs = listOf(false to "2D Diagrams", true to "3D Workshop")
            tabs.forEach { (tabIs3D, label) ->
                val active = is3DTab == tabIs3D
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(40.dp)
                        .clip(RoundedCornerShape(50))
                        .background(
                            if (active) Brush.verticalGradient(listOf(Color(0xFF34D399), Color(0xFF059669)))
                            else Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent))
                        )
                        .clickable { is3DTab = tabIs3D },
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (tabIs3D) Icons.Default.ViewInAr else Icons.Default.AccountTree,
                        contentDescription = null,
                        tint = if (active) Color(0xFF02140B) else Color(0xFFA7F3D0),
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(
                        text = label,
                        color = if (active) Color(0xFF02140B) else Color(0xFFA7F3D0),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Prompt input + Build button + Presets
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(StonicSurface, RoundedCornerShape(16.dp))
                    .border(1.dp, StonicEmerald.copy(alpha = 0.25f), RoundedCornerShape(16.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = prompt,
                        onValueChange = { prompt = it },
                        placeholder = {
                            Text(
                                if (is3DTab) "Describe a 3D exploded model…" else "Describe an idea to diagram…",
                                fontSize = 12.sp,
                                color = StonicTextMuted.copy(alpha = 0.65f)
                            )
                        },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = StonicEmeraldBright,
                            unfocusedBorderColor = StonicEmerald.copy(alpha = 0.30f),
                            focusedTextColor = StonicTextPrimary,
                            unfocusedTextColor = StonicTextPrimary
                        )
                    )
                    Button(
                        onClick = { if (!loading) generate(null, null) },
                        enabled = !loading,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = StonicEmerald,
                            contentColor = Color(0xFF031009)
                        )
                    ) {
                        if (loading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                color = Color(0xFF031009),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.size(5.dp))
                            Text("Build", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                    }
                }

                val presets = if (is3DTab) PRESETS_3D else PRESETS_2D
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    presets.forEach { preset ->
                        OutlinedButton(
                            onClick = {
                                prompt = preset
                                generate(preset, is3DTab)
                            },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            border = BorderStroke(1.dp, StonicEmerald.copy(alpha = 0.35f)),
                            shape = RoundedCornerShape(50)
                        ) {
                            Text(
                                text = preset,
                                color = Color(0xFFA7F3D0),
                                fontSize = 10.5.sp,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            if (!errorMsg.isNullOrBlank()) {
                Text(
                    text = errorMsg ?: "",
                    color = Color(0xFFFECACA),
                    fontSize = 12.sp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(StonicCrimson.copy(alpha = 0.25f), RoundedCornerShape(12.dp))
                        .border(1.dp, Color(0xFFFCA5A5).copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                        .padding(12.dp)
                )
            }

            if (!is3DTab) {
                // 2D Diagrams Card
                val activeDiag = diag2d
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF050C0B), RoundedCornerShape(18.dp))
                        .border(1.dp, StonicEmerald.copy(alpha = 0.25f), RoundedCornerShape(18.dp))
                        .clip(RoundedCornerShape(18.dp))
                ) {
                    if (activeDiag != null) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    activeDiag.title,
                                    color = StonicTextPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    activeDiag.summary,
                                    color = Color(0xFFBAE6FD).copy(alpha = 0.78f),
                                    fontSize = 11.sp,
                                    maxLines = 2
                                )
                            }
                            Row {
                                IconButton(
                                    onClick = { zoom2d = (zoom2d - 0.15f).coerceAtLeast(0.75f) },
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Icon(Icons.Default.ZoomOut, contentDescription = "Zoom out", tint = StonicEmeraldBright, modifier = Modifier.size(18.dp))
                                }
                                IconButton(
                                    onClick = { zoom2d = (zoom2d + 0.15f).coerceAtMost(1.55f) },
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Icon(Icons.Default.ZoomIn, contentDescription = "Zoom in", tint = StonicEmeraldBright, modifier = Modifier.size(18.dp))
                                }
                            }
                        }

                        Canvas(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(300.dp)
                                .background(Color(0xFF040908))
                                .pointerInput(activeDiag, zoom2d) {
                                    detectTapGestures { tap ->
                                        val w = size.width.toFloat()
                                        val h = size.height.toFloat()
                                        val cx = w / 2f
                                        val cy = h / 2f
                                        val hit = activeDiag.nodes.minByOrNull { node ->
                                            val nx = cx + (node.x * w - cx) * zoom2d
                                            val ny = cy + (node.y * h - cy) * zoom2d
                                            hypot(tap.x - nx, tap.y - ny)
                                        }
                                        if (hit != null) {
                                            val nx = cx + (hit.x * w - cx) * zoom2d
                                            val ny = cy + (hit.y * h - cy) * zoom2d
                                            if (hypot(tap.x - nx, tap.y - ny) < 88f) {
                                                selectedNode = hit
                                            }
                                        }
                                    }
                                }
                        ) {
                            val w = size.width
                            val h = size.height
                            val cx = w / 2f
                            val cy = h / 2f
                            drawRect(
                                brush = Brush.radialGradient(
                                    colors = listOf(Color(0xFF10B981).copy(alpha = 0.14f), Color.Transparent),
                                    center = Offset(cx, cy),
                                    radius = minOf(w, h) * 0.65f
                                )
                            )

                            val nodeMap = activeDiag.nodes.associateBy { it.id }
                            for (edge in activeDiag.edges) {
                                val a = nodeMap[edge.from] ?: continue
                                val b = nodeMap[edge.to] ?: continue
                                val x1 = cx + (a.x * w - cx) * zoom2d
                                val y1 = cy + (a.y * h - cy) * zoom2d
                                val x2 = cx + (b.x * w - cx) * zoom2d
                                val y2 = cy + (b.y * h - cy) * zoom2d
                                val mx = (x1 + x2) / 2f
                                val my = (y1 + y2) / 2f - 28f
                                val path = Path().apply {
                                    moveTo(x1, y1)
                                    quadraticTo(mx, my, x2, y2)
                                }
                                drawPath(
                                    path = path,
                                    color = Color(0xFF38BDF8).copy(alpha = 0.58f),
                                    style = Stroke(width = 3.2f, cap = StrokeCap.Round)
                                )
                            }

                            val paint = android.graphics.Paint().apply {
                                textAlign = android.graphics.Paint.Align.CENTER
                                isAntiAlias = true
                                textSize = 27f * zoom2d.coerceIn(0.85f, 1.25f)
                            }
                            for (node in activeDiag.nodes) {
                                val nx = cx + (node.x * w - cx) * zoom2d
                                val ny = cy + (node.y * h - cy) * zoom2d
                                val isActive = selectedNode?.id == node.id
                                val col = groupColor(node.group)
                                val label = node.label.take(18)
                                val bw = (label.length * 14.5f + 36f).coerceIn(120f, 240f) * zoom2d.coerceIn(0.85f, 1.2f)
                                val bh = 54f * zoom2d.coerceIn(0.85f, 1.2f)
                                val topLeft = Offset(nx - bw / 2f, ny - bh / 2f)

                                drawRoundRect(
                                    color = if (isActive) Color(0xFF0E2C24) else Color(0xFF081512),
                                    topLeft = topLeft,
                                    size = Size(bw, bh),
                                    cornerRadius = CornerRadius(18f, 18f)
                                )
                                drawRoundRect(
                                    color = if (isActive) Color(0xFFA7F3D0) else col,
                                    topLeft = topLeft,
                                    size = Size(bw, bh),
                                    cornerRadius = CornerRadius(18f, 18f),
                                    style = Stroke(width = if (isActive) 4.2f else 2.2f)
                                )
                                paint.color = android.graphics.Color.parseColor("#ECFEFF")
                                paint.isFakeBoldText = isActive
                                drawContext.canvas.nativeCanvas.drawText(
                                    label,
                                    nx,
                                    ny + paint.textSize * 0.34f,
                                    paint
                                )
                            }
                        }

                        selectedNode?.let { sel ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(Color(0xFF081310))
                                    .padding(14.dp)
                            ) {
                                Text(sel.label, color = StonicEmeraldBright, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                                if (sel.description.isNotBlank()) {
                                    Spacer(modifier = Modifier.height(3.dp))
                                    Text(sel.description, color = Color(0xFFD1FAE5).copy(alpha = 0.85f), fontSize = 11.5.sp)
                                }
                            }
                        }
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 42.dp, horizontal = 24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Default.AccountTree, contentDescription = null, tint = StonicEmeraldBright, modifier = Modifier.size(34.dp))
                            Text("Turn Ideas into Diagrams", color = StonicTextPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.Bold)
                            Text(
                                "Type any concept above or tap a preset to generate an interactive mind map.",
                                color = StonicTextMuted,
                                fontSize = 11.5.sp,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            } else {
                // 3D Workshop Card
                val active3d = model3d
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF050C0B), RoundedCornerShape(18.dp))
                        .border(1.dp, StonicEmerald.copy(alpha = 0.25f), RoundedCornerShape(18.dp))
                        .clip(RoundedCornerShape(18.dp))
                ) {
                    if (active3d != null) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    active3d.title,
                                    color = StonicTextPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    active3d.summary,
                                    color = Color(0xFFBAE6FD).copy(alpha = 0.78f),
                                    fontSize = 11.sp,
                                    maxLines = 2
                                )
                            }
                            Row {
                                IconButton(
                                    onClick = { autoSpin = !autoSpin },
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Icon(
                                        imageVector = if (autoSpin) Icons.Default.Pause else Icons.Default.PlayArrow,
                                        contentDescription = "Auto rotate",
                                        tint = StonicEmeraldBright,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                IconButton(
                                    onClick = { yaw = 0.62f; pitch = 0.42f },
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Icon(Icons.Default.Refresh, contentDescription = "Reset view", tint = StonicEmeraldBright, modifier = Modifier.size(18.dp))
                                }
                            }
                        }

                        Canvas(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(300.dp)
                                .background(Color(0xFF040908))
                                .pointerInput(Unit) {
                                    detectDragGestures { change, drag ->
                                        change.consume()
                                        yaw += drag.x * 0.011f
                                        pitch = (pitch + drag.y * 0.011f).coerceIn(-0.95f, 1.20f)
                                    }
                                }
                        ) {
                            val w = size.width
                            val h = size.height
                            val unit = minOf(w, h)
                            val cx = w / 2f
                            val cy = h / 2f

                            drawRect(
                                brush = Brush.radialGradient(
                                    colors = listOf(Color(0xFF10B981).copy(alpha = 0.16f), Color.Transparent),
                                    center = Offset(cx, cy),
                                    radius = unit * 0.62f
                                )
                            )

                            val cosY = cos(yaw)
                            val sinY = sin(yaw)
                            val cosP = cos(pitch)
                            val sinP = sin(pitch)

                            fun project(x: Float, y: Float, z: Float): ProjectedPt {
                                val x1 = x * cosY - z * sinY
                                val z1 = x * sinY + z * cosY
                                val y2 = y * cosP - z1 * sinP
                                val z2 = y * sinP + z1 * cosP
                                val fov = unit * 1.55f
                                val dist = fov / (fov + z2 + unit * 0.9f)
                                return ProjectedPt(cx + x1 * dist, cy + y2 * dist, z2)
                            }

                            val count = active3d.layers.size
                            val spacing = unit * (0.09f + explode * 0.15f)
                            val startY = -((count - 1) * spacing) / 2f
                            val hw = unit * 0.30f
                            val hd = unit * 0.21f

                            val dash = PathEffect.dashPathEffect(floatArrayOf(8f, 10f), 0f)
                            val corners = listOf(-hw to -hd, hw to -hd, hw to hd, -hw to hd)
                            for ((ox, oz) in corners) {
                                val top = project(ox * 0.85f, startY, oz * 0.85f)
                                val bot = project(ox * 0.85f, startY + (count - 1) * spacing, oz * 0.85f)
                                drawLine(
                                    color = Color(0xFF38BDF8).copy(alpha = 0.28f),
                                    start = Offset(top.x, top.y),
                                    end = Offset(bot.x, bot.y),
                                    strokeWidth = 1.8f,
                                    pathEffect = dash
                                )
                            }

                            val ordered = active3d.layers.mapIndexed { idx, layer ->
                                val y = startY + idx * spacing
                                Triple(idx, layer, y to project(0f, y, 0f).depth)
                            }.sortedByDescending { it.third.second }

                            val labelPaint = android.graphics.Paint().apply {
                                isAntiAlias = true
                                textSize = 24f
                            }

                            for ((idx, layer, yPair) in ordered) {
                                val y = yPair.first
                                val isSel = idx == selectedLayerIdx
                                val hexCol = layer.color

                                if (layer.shape == "ring") {
                                    val pPath = Path()
                                    for (s in 0..36) {
                                        val a = (s / 36f) * (2f * PI.toFloat())
                                        val pt = project(cos(a) * hw * 0.9f, y, sin(a) * hd * 0.98f)
                                        if (s == 0) pPath.moveTo(pt.x, pt.y) else pPath.lineTo(pt.x, pt.y)
                                    }
                                    drawPath(pPath, color = hexCol.copy(alpha = if (isSel) 0.25f else 0.12f))
                                    drawPath(
                                        pPath,
                                        color = if (isSel) Color(0xFFECFEFF) else hexCol,
                                        style = Stroke(width = if (isSel) 4.4f else 2.6f)
                                    )
                                } else if (layer.shape == "core") {
                                    val ctr = project(0f, y, 0f)
                                    val rad = unit * (if (isSel) 0.14f else 0.11f)
                                    drawCircle(
                                        brush = Brush.radialGradient(
                                            colors = listOf(Color(0xFFECFEFF), hexCol.copy(alpha = 0.72f), Color.Transparent),
                                            center = Offset(ctr.x, ctr.y),
                                            radius = rad
                                        ),
                                        radius = rad,
                                        center = Offset(ctr.x, ctr.y)
                                    )
                                    val orbit = Path()
                                    for (s in 0..28) {
                                        val a = (s / 28f) * (2f * PI.toFloat())
                                        val pt = project(cos(a) * hw * 0.56f, y, sin(a) * hw * 0.56f)
                                        if (s == 0) orbit.moveTo(pt.x, pt.y) else orbit.lineTo(pt.x, pt.y)
                                    }
                                    drawPath(
                                        orbit,
                                        color = if (isSel) Color.White else hexCol,
                                        style = Stroke(width = 2.6f)
                                    )
                                } else {
                                    val c0 = project(-hw, y, -hd)
                                    val c1 = project(hw, y, -hd)
                                    val c2 = project(hw, y, hd)
                                    val c3 = project(-hw, y, hd)
                                    val plate = Path().apply {
                                        moveTo(c0.x, c0.y)
                                        lineTo(c1.x, c1.y)
                                        lineTo(c2.x, c2.y)
                                        lineTo(c3.x, c3.y)
                                        close()
                                    }
                                    drawPath(plate, color = hexCol.copy(alpha = if (isSel) 0.30f else 0.14f))
                                    drawPath(
                                        plate,
                                        color = if (isSel) Color(0xFFECFEFF) else hexCol,
                                        style = Stroke(width = if (isSel) 4.4f else 2.6f)
                                    )
                                    if (layer.shape == "grid") {
                                        for (f in listOf(-0.5f, 0f, 0.5f)) {
                                            val a = project(hw * f, y, -hd)
                                            val b = project(hw * f, y, hd)
                                            drawLine(hexCol.copy(alpha = 0.42f), Offset(a.x, a.y), Offset(b.x, b.y), 1.4f)
                                            val d = project(-hw, y, hd * f)
                                            val e = project(hw, y, hd * f)
                                            drawLine(hexCol.copy(alpha = 0.42f), Offset(d.x, d.y), Offset(e.x, e.y), 1.4f)
                                        }
                                    }
                                    if (layer.shape == "nodes") {
                                        for ((nx, nz) in listOf(-0.5f to -0.4f, 0f to 0f, 0.5f to -0.35f, -0.38f to 0.42f, 0.4f to 0.38f)) {
                                            val np = project(hw * nx, y, hd * nz)
                                            drawCircle(Color(0xFFECFEFF), radius = if (isSel) 7f else 5.2f, center = Offset(np.x, np.y))
                                        }
                                    }
                                }

                                val labelPt = project(hw + 24f, y, 0f)
                                labelPaint.color = if (isSel) android.graphics.Color.parseColor("#ECFEFF") else android.graphics.Color.parseColor("#99CFFAFE")
                                labelPaint.isFakeBoldText = isSel
                                drawContext.canvas.nativeCanvas.drawText("L${idx + 1}", labelPt.x, labelPt.y + 8f, labelPaint)
                            }
                        }

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(Color(0xFF071210))
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Explode Layers (drag canvas to rotate)", color = Color(0xFFA7F3D0).copy(alpha = 0.85f), fontSize = 11.sp)
                                Text("${(explode * 100).toInt()}%", color = StonicEmeraldBright, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                            Slider(
                                value = explode,
                                onValueChange = { explode = it },
                                colors = SliderDefaults.colors(
                                    thumbColor = StonicEmeraldBright,
                                    activeTrackColor = StonicEmerald,
                                    inactiveTrackColor = StonicEmerald.copy(alpha = 0.25f)
                                )
                            )

                            active3d.layers.forEachIndexed { idx, layer ->
                                val active = idx == selectedLayerIdx
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(if (active) Color(0xFF0D2B22) else Color(0xFF050B09))
                                        .border(
                                            1.dp,
                                            if (active) StonicEmeraldBright.copy(alpha = 0.75f) else StonicEmerald.copy(alpha = 0.18f),
                                            RoundedCornerShape(12.dp)
                                        )
                                        .clickable { selectedLayerIdx = idx }
                                        .padding(10.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text("L${idx + 1} · ${layer.name}", color = StonicTextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                        Text(layer.shape, color = Color(0xFF67E8F9), fontSize = 10.sp)
                                    }
                                    if (layer.subtitle.isNotBlank()) {
                                        Text(layer.subtitle, color = Color(0xFFA7F3D0).copy(alpha = 0.78f), fontSize = 11.sp)
                                    }
                                    if (layer.items.isNotEmpty()) {
                                        Text(layer.items.joinToString(" · "), color = Color(0xFFBAE6FD).copy(alpha = 0.75f), fontSize = 10.sp)
                                    }
                                }
                            }
                        }
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 42.dp, horizontal = 24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Default.ViewInAr, contentDescription = null, tint = StonicEmeraldBright, modifier = Modifier.size(34.dp))
                            Text("Interactive 3D Diagram Workshop", color = StonicTextPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.Bold)
                            Text(
                                "Describe any system or tap a preset above to build a rotatable 3D exploded model.",
                                color = StonicTextMuted,
                                fontSize = 11.5.sp,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}
