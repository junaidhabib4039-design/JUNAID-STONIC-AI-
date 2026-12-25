package com.junaid.ai.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.junaid.ai.R
import com.junaid.ai.ai.CompanionEmotion
import com.junaid.ai.ui.theme.StonicCrimson
import com.junaid.ai.voice.VoiceGender
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

enum class OrbStatus { IDLE, LISTENING, THINKING, SPEAKING, ACTING }

private data class StarDust(val x: Float, val y: Float, val r: Float, val alpha: Float, val phase: Float)

private data class MorphSpark(
    val startX: Float,
    val startY: Float,
    val angle: Float,
    val distance: Float,
    val radius: Float,
    val bright: Boolean,
    val phase: Float
)

/**
 * Tactile, raised emerald-green pill toggle switching strictly between FEMALE and MALE voices.
 */
@Composable
fun VoiceGenderPillToggle(
    selected: VoiceGender,
    onSelect: (VoiceGender) -> Unit,
    modifier: Modifier = Modifier
) {
    val isMale = selected == VoiceGender.MALE

    BoxWithConstraints(
        modifier = modifier
            .width(236.dp)
            .height(48.dp)
            .shadow(
                elevation = 14.dp,
                shape = RoundedCornerShape(50),
                ambientColor = Color(0xFF10B981),
                spotColor = Color(0xFF10B981)
            )
            .clip(RoundedCornerShape(50))
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color(0xFF0A1D16), Color(0xFF040D09))
                )
            )
            .border(
                width = 1.5.dp,
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color(0xFF6EE7B7).copy(alpha = 0.85f),
                        Color(0xFF059669).copy(alpha = 0.75f),
                        Color(0xFF34D399).copy(alpha = 0.85f)
                    )
                ),
                shape = RoundedCornerShape(50)
            )
            .padding(4.dp)
    ) {
        val halfWidth = maxWidth / 2
        val indicatorOffset by animateDpAsState(
            targetValue = if (isMale) halfWidth else 0.dp,
            animationSpec = tween(durationMillis = 280, easing = LinearOutSlowInEasing),
            label = "gender_pill_slide"
        )

        // Glowing raised green button thumb
        Box(
            modifier = Modifier
                .offset(x = indicatorOffset)
                .width(halfWidth)
                .fillMaxHeight()
                .shadow(
                    elevation = 10.dp,
                    shape = RoundedCornerShape(50),
                    ambientColor = Color(0xFF34D399),
                    spotColor = Color(0xFF10B981)
                )
                .clip(RoundedCornerShape(50))
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color(0xFF34D399),
                            Color(0xFF10B981),
                            Color(0xFF059669)
                        )
                    )
                )
                .border(
                    width = 1.dp,
                    color = Color(0xFFA7F3D0).copy(alpha = 0.65f),
                    shape = RoundedCornerShape(50)
                )
        )

        Row(modifier = Modifier.fillMaxSize()) {
            listOf(VoiceGender.FEMALE, VoiceGender.MALE).forEach { gender ->
                val active = selected == gender
                val labelColor by animateColorAsState(
                    targetValue = if (active) Color(0xFF02140B) else Color(0xFFA7F3D0).copy(alpha = 0.82f),
                    animationSpec = tween(durationMillis = 220),
                    label = "gender_text_color"
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable(
                            indication = null,
                            interactionSource = remember { MutableInteractionSource() }
                        ) {
                            if (selected != gender) onSelect(gender)
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (gender == VoiceGender.FEMALE) "FEMALE" else "MALE",
                        color = labelColor,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 1.1.sp
                    )
                }
            }
        }
    }
}

/**
 * Fast, GPU-accelerated live companion character living strictly inside the Android app.
 * Uses the exact video-matched Female (live_spirit_character) & Male (live_spirit_male) spirits
 * with a sparkling cyan particle dissolve & reform animation on voice toggle.
 */
@Composable
fun StonicOrbCanvas(
    status: OrbStatus,
    audioLevel: Float = 0f,
    orbSize: Dp = 250.dp,
    voiceGender: VoiceGender = VoiceGender.FEMALE,
    emotion: CompanionEmotion = CompanionEmotion.CALM,
    heartBpm: Int = 68,
    healthVitality: Int = 94,
    showGenderToggle: Boolean = false,
    onSelectVoiceGender: ((VoiceGender) -> Unit)? = null,
    showTerminate: Boolean = false,
    onTerminate: (() -> Unit)? = null
) {
    val stars = remember {
        List(16) { i ->
            StarDust(
                x = ((i * 67.3f) % 100f) / 100f,
                y = ((i * 43.9f) % 100f) / 100f,
                r = 1.2f + (i % 3) * 0.75f,
                alpha = 0.24f + (i % 4) * 0.10f,
                phase = i * 0.95f
            )
        }
    }

    val morphSparks = remember {
        List(125) { i ->
            val seed = (i * 1.6180339f) % 1f
            val seed2 = (i * 2.7182818f) % 1f
            val seed3 = (i * 3.1415926f) % 1f
            val angle = seed * (2f * PI).toFloat()
            val ringR = 0.08f + seed2 * 0.34f
            MorphSpark(
                startX = 0.50f + cos(angle) * ringR * 0.85f,
                startY = 0.48f + sin(angle) * ringR * 1.05f,
                angle = angle + (seed3 - 0.5f) * 1.1f,
                distance = 0.16f + seed3 * 0.28f,
                radius = 1.2f + (i % 4) * 0.95f,
                bright = (i % 3 == 0),
                phase = seed * 6.28f
            )
        }
    }

    // Track morph transitions between FEMALE and MALE spirits with sparkling dissolve/reform burst
    var displayedGender by remember { mutableStateOf(voiceGender) }
    var previousGender by remember { mutableStateOf(voiceGender) }
    val morphProgress = remember { Animatable(1f) }

    LaunchedEffect(voiceGender) {
        if (voiceGender != displayedGender) {
            previousGender = displayedGender
            displayedGender = voiceGender
            morphProgress.snapTo(0f)
            morphProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 720, easing = LinearOutSlowInEasing)
            )
        }
    }

    val transition = rememberInfiniteTransition(label = "live_spirit_companion")
    val breathPhase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = when (status) {
                    OrbStatus.SPEAKING -> 2400
                    OrbStatus.THINKING -> 3200
                    OrbStatus.ACTING -> 2600
                    OrbStatus.LISTENING -> 3600
                    OrbStatus.IDLE -> 5200
                },
                easing = LinearEasing
            ),
            repeatMode = RepeatMode.Restart
        ),
        label = "breath_phase"
    )

    val hairFlowPhase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (status == OrbStatus.SPEAKING) 3000 else 6200,
                easing = LinearEasing
            ),
            repeatMode = RepeatMode.Restart
        ),
        label = "hair_flow"
    )

    val beatDurationMs = ((60_000f / heartBpm.coerceIn(55, 115)).toInt()).coerceIn(520, 1150)
    val beatCycle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = beatDurationMs, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "heart_beat"
    )

    val rippleCycle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (status == OrbStatus.SPEAKING) 1350 else 2100,
                easing = LinearEasing
            ),
            repeatMode = RepeatMode.Restart
        ),
        label = "voice_ripple"
    )

    val lub = exp(-((beatCycle - 0.14f) * (beatCycle - 0.14f)).toDouble() / 0.0032).toFloat()
    val dub = 0.55f * exp(-((beatCycle - 0.30f) * (beatCycle - 0.30f)).toDouble() / 0.0040).toFloat()
    val heartPulse = (lub + dub).coerceIn(0f, 1.25f)

    val micLvl = audioLevel.coerceIn(0f, 1f)
    val speechCadence = (0.36f + 0.32f * sin(hairFlowPhase * 3.0f) + 0.22f * sin(breathPhase * 5.0f + 0.8f)).coerceIn(0.10f, 0.95f)
    val lvl = when (status) {
        OrbStatus.SPEAKING -> maxOf(micLvl, speechCadence)
        OrbStatus.LISTENING -> micLvl
        OrbStatus.THINKING -> 0.18f + 0.12f * sin(hairFlowPhase * 2f)
        else -> micLvl * 0.6f
    }.coerceIn(0f, 1f)

    val vitalityFactor = 0.80f + (healthVitality.coerceIn(40, 100) / 100f) * 0.20f
    val morphT = morphProgress.value.coerceIn(0f, 1f)
    val isMorphing = morphT < 0.995f
    val outAlpha = if (isMorphing) (1f - (morphT / 0.50f)).coerceIn(0f, 1f) else 0f
    val inAlpha = if (isMorphing) ((morphT - 0.34f) / 0.66f).coerceIn(0f, 1f) else 1f
    val burstEnvelope = if (isMorphing) sin(morphT * PI.toFloat()).coerceIn(0f, 1f) else 0f

    val isMale = displayedGender == VoiceGender.MALE
    val (auraColor, heartColor, tintColor) = when {
        isMale && emotion == CompanionEmotion.EXCITED -> Triple(Color(0xFF0EA5E9), Color(0xFF7DD3FC), Color(0xFFE0F2FE))
        isMale && emotion == CompanionEmotion.HAPPY -> Triple(Color(0xFF38BDF8), Color(0xFFBAE6FD), Color(0xFFF0F9FF))
        isMale -> Triple(Color(0xFF22A6D6), Color(0xFF7DD3FC), Color(0xFFE0F2FE))
        emotion == CompanionEmotion.HAPPY -> Triple(Color(0xFF4FD1C5), Color(0xFFA7F3D0), Color(0xFFE6FFFA))
        emotion == CompanionEmotion.CARING -> Triple(Color(0xFF56CCF2), Color(0xFFCCFBF1), Color(0xFFECFEFF))
        emotion == CompanionEmotion.EMPATHETIC -> Triple(Color(0xFF38BDF8), Color(0xFFBAE6FD), Color(0xFFE0F2FE))
        emotion == CompanionEmotion.EXCITED -> Triple(Color(0xFF2DD4BF), Color(0xFF99F6E4), Color(0xFFF0FDFA))
        emotion == CompanionEmotion.THOUGHTFUL -> Triple(Color(0xFF38BDF8), Color(0xFF7DD3FC), Color(0xFFE0F7FA))
        else -> Triple(Color(0xFF3EB9C9), Color(0xFF99F6E4), Color(0xFFE0FAFC))
    }

    val breathSin = sin(breathPhase)
    val flowSin = sin(hairFlowPhase)
    val floatOffsetPx = breathSin * (if (status == OrbStatus.SPEAKING) 11f else 8f)
    val swayDeg = when (status) {
        OrbStatus.LISTENING -> breathSin * 1.8f + 1.4f
        OrbStatus.THINKING -> breathSin * 2.3f
        OrbStatus.SPEAKING -> flowSin * 1.9f
        else -> breathSin * 1.1f
    }
    val breathScaleX = 1f + breathSin * 0.018f + (if (status == OrbStatus.SPEAKING) lvl * 0.036f else lvl * 0.018f)
    val breathScaleY = 1f + breathSin * 0.028f + (if (status == OrbStatus.SPEAKING) lvl * 0.052f else lvl * 0.024f)

    val ghostShiftX = flowSin * (if (status == OrbStatus.SPEAKING) 14f else 9f)
    val ghostShiftY = floatOffsetPx * 0.65f - 4f

    val oldCharRes = if (previousGender == VoiceGender.MALE) R.drawable.live_spirit_male else R.drawable.live_spirit_character
    val newCharRes = if (displayedGender == VoiceGender.MALE) R.drawable.live_spirit_male else R.drawable.live_spirit_character
    val desc = if (displayedGender == VoiceGender.MALE) {
        "JUNAID AI live male companion character"
    } else {
        "JUNAID AI live female companion character"
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier.size(width = orbSize * 1.10f, height = orbSize),
            contentAlignment = Alignment.Center
        ) {
            // 1. Deep atmospheric halo + drifting cyan stardust + voice resonance waves
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val unit = minOf(w, h)
                val cx = w * 0.50f
                val cy = h * 0.45f

                val haloR = unit * (0.56f + breathSin * 0.03f + lvl * 0.09f + burstEnvelope * 0.10f)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            auraColor.copy(alpha = ((0.24f + lvl * 0.22f + burstEnvelope * 0.22f) * vitalityFactor).coerceIn(0f, 0.70f)),
                            auraColor.copy(alpha = (0.09f * vitalityFactor).coerceIn(0f, 0.30f)),
                            Color.Transparent
                        ),
                        center = Offset(cx, cy),
                        radius = haloR
                    ),
                    radius = haloR,
                    center = Offset(cx, cy),
                    blendMode = BlendMode.Plus
                )

                for (s in stars) {
                    val py = ((s.y - (hairFlowPhase / (2f * PI.toFloat())) * 0.14f) % 1f + 1f) % 1f
                    val px = ((s.x + sin(hairFlowPhase + s.phase) * 0.012f) % 1f + 1f) % 1f
                    val twinkle = 0.40f + 0.60f * sin(breathPhase * 2f + s.phase)
                    drawCircle(
                        color = tintColor.copy(alpha = (s.alpha * twinkle * vitalityFactor).coerceIn(0f, 0.85f)),
                        radius = s.r,
                        center = Offset(px * w, py * h)
                    )
                }

                if (status == OrbStatus.THINKING || emotion == CompanionEmotion.THOUGHTFUL || emotion == CompanionEmotion.EXCITED) {
                    val crownAlpha = (0.15f + 0.14f * sin(breathPhase * 2.2f)).coerceIn(0.05f, 0.36f)
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(auraColor.copy(alpha = crownAlpha), Color.Transparent),
                            center = Offset(w * 0.52f, h * 0.18f),
                            radius = unit * 0.28f
                        ),
                        radius = unit * 0.28f,
                        center = Offset(w * 0.52f, h * 0.18f),
                        blendMode = BlendMode.Plus
                    )
                }

                if (status == OrbStatus.SPEAKING || status == OrbStatus.LISTENING) {
                    val ringR = unit * (0.17f + rippleCycle * (0.30f + lvl * 0.15f))
                    val ringAlpha = (1f - rippleCycle) * (if (status == OrbStatus.SPEAKING) 0.34f + lvl * 0.22f else 0.22f + lvl * 0.16f)
                    drawCircle(
                        color = auraColor.copy(alpha = ringAlpha.coerceIn(0f, 0.65f)),
                        radius = ringR,
                        center = Offset(w * 0.58f, h * 0.38f + floatOffsetPx * 0.5f),
                        style = Stroke(width = 1.8f),
                        blendMode = BlendMode.Plus
                    )
                    val ring2Phase = (rippleCycle + 0.5f) % 1f
                    val ring2R = unit * (0.15f + ring2Phase * (0.28f + lvl * 0.12f))
                    val ring2Alpha = (1f - ring2Phase) * (if (status == OrbStatus.SPEAKING) 0.22f + lvl * 0.14f else 0.14f)
                    drawCircle(
                        color = tintColor.copy(alpha = ring2Alpha.coerceIn(0f, 0.45f)),
                        radius = ring2R,
                        center = Offset(w * 0.58f, h * 0.38f + floatOffsetPx * 0.5f),
                        style = Stroke(width = 1.2f),
                        blendMode = BlendMode.Plus
                    )
                }
            }

            // 2. Outgoing spirit dissolving outward when toggling FEMALE <-> MALE
            if (isMorphing && outAlpha > 0.01f) {
                Image(
                    painter = painterResource(id = oldCharRes),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            translationY = floatOffsetPx
                            scaleX = breathScaleX * (1f + morphT * 0.09f)
                            scaleY = breathScaleY * (1f + morphT * 0.09f)
                            alpha = outAlpha * 0.92f
                        }
                )
            }

            // 3. Active flowing spirit echo layer + crisp primary spirit reforming smoothly
            Image(
                painter = painterResource(id = newCharRes),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                colorFilter = ColorFilter.tint(
                    color = auraColor,
                    blendMode = BlendMode.Modulate
                ),
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        translationX = ghostShiftX
                        translationY = ghostShiftY
                        rotationZ = swayDeg * 1.3f
                        scaleX = breathScaleX * 1.05f
                        scaleY = breathScaleY * 1.03f
                        alpha = (0.17f + lvl * 0.21f).coerceIn(0.11f, 0.40f) * inAlpha
                    }
            )

            Image(
                painter = painterResource(id = newCharRes),
                contentDescription = desc,
                contentScale = ContentScale.Fit,
                colorFilter = ColorFilter.tint(
                    color = tintColor.copy(alpha = if (status == OrbStatus.SPEAKING) 1f else 0.98f),
                    blendMode = BlendMode.Modulate
                ),
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        translationY = floatOffsetPx
                        rotationZ = swayDeg
                        val reformScale = if (isMorphing) 0.94f + inAlpha * 0.06f else 1f
                        scaleX = breathScaleX * reformScale
                        scaleY = breathScaleY * reformScale
                        alpha = (0.94f + lvl * 0.06f) * vitalityFactor * inAlpha
                    }
            )

            // 4. Voice-reactive luminous cheek + double-beat heart ember + sparkling cyan morph particles
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val unit = minOf(w, h)

                val cheekCenter = Offset(w * 0.62f, h * 0.38f + floatOffsetPx * 0.85f)
                val cheekR = unit * (0.11f + lvl * 0.085f + breathSin * 0.01f)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color(0xFFECFEFF).copy(alpha = (0.08f + lvl * 0.30f).coerceIn(0f, 0.46f) * inAlpha),
                            auraColor.copy(alpha = (0.04f + lvl * 0.14f).coerceIn(0f, 0.25f) * inAlpha),
                            Color.Transparent
                        ),
                        center = cheekCenter,
                        radius = cheekR
                    ),
                    radius = cheekR,
                    center = cheekCenter,
                    blendMode = BlendMode.Plus
                )

                val heartCenter = Offset(w * 0.50f, h * 0.68f + floatOffsetPx * 0.4f)
                val heartR = unit * (0.09f + heartPulse * 0.06f + lvl * 0.025f)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            heartColor.copy(alpha = (0.12f + heartPulse * 0.26f).coerceIn(0f, 0.48f) * inAlpha),
                            auraColor.copy(alpha = (0.05f + heartPulse * 0.11f).coerceIn(0f, 0.26f) * inAlpha),
                            Color.Transparent
                        ),
                        center = heartCenter,
                        radius = heartR
                    ),
                    radius = heartR,
                    center = heartCenter,
                    blendMode = BlendMode.Plus
                )

                // Sparkling cyan particle dissolve (0..0.5) & swirling reform (0.5..1.0)
                if (isMorphing && burstEnvelope > 0.02f) {
                    val spread = sin(morphT * PI.toFloat())
                    val swirl = (morphT - 0.5f) * 1.4f
                    for (p in morphSparks) {
                        val a = p.angle + swirl
                        val px = (p.startX + cos(a) * p.distance * spread) * w
                        val py = (p.startY + sin(a) * p.distance * spread) * h
                        val sparkleAlpha = (burstEnvelope * (0.48f + 0.52f * sin(p.phase + morphT * 10f))).coerceIn(0f, 1f)
                        val sparkColor = if (p.bright) Color(0xFFECFEFF) else Color(0xFF22D3EE)
                        drawCircle(
                            color = sparkColor.copy(alpha = sparkleAlpha),
                            radius = p.radius * (0.7f + burstEnvelope * 0.6f),
                            center = Offset(px, py),
                            blendMode = BlendMode.Plus
                        )
                    }
                    // Subtle luminous emerald/cyan flash core at midpoint
                    val flashAlpha = (burstEnvelope * burstEnvelope * 0.28f).coerceIn(0f, 0.35f)
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(Color(0xFFECFEFF).copy(alpha = flashAlpha), Color.Transparent),
                            center = Offset(w * 0.50f, h * 0.46f),
                            radius = unit * 0.38f
                        ),
                        radius = unit * 0.38f,
                        center = Offset(w * 0.50f, h * 0.46f),
                        blendMode = BlendMode.Plus
                    )
                }
            }
        }

        if (showGenderToggle && onSelectVoiceGender != null) {
            Spacer(modifier = Modifier.height(10.dp))
            VoiceGenderPillToggle(
                selected = voiceGender,
                onSelect = onSelectVoiceGender
            )
        }

        if (showTerminate && onTerminate != null) {
            Spacer(modifier = Modifier.height(10.dp))
            Button(
                onClick = onTerminate,
                colors = ButtonDefaults.buttonColors(
                    containerColor = StonicCrimson.copy(alpha = 0.85f),
                    contentColor = Color.White
                ),
                border = BorderStroke(1.dp, Color(0xFFF43F5E).copy(alpha = 0.6f)),
                shape = CutCornerShape(8.dp)
            ) {
                Text("STOP VOICE", fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

