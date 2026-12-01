package com.zoya.ai.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.zoya.ai.R
import com.zoya.ai.model.AnimeExpression
import com.zoya.ai.model.ZoyaState
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

// Measured facial & upper-body landmarks on 720x1280 (9:16) HD Zoya anime portrait
private const val FACE_TILT_DEG = 5.8f
private const val FACE_TILT_RAD = 0.101f

/**
 * Shared 4GB-RAM-friendly bitmap cache so full-screen MainActivity and FloatingZoyaService
 * reuse a single RGB_565 ImageBitmap (~1.8 MB) instead of decoding twice.
 */
object ZoyaAvatarBitmapCache {
    @Volatile
    private var cached: ImageBitmap? = null

    fun get(context: Context): ImageBitmap? {
        cached?.let { return it }
        return synchronized(this) {
            cached ?: run {
                val options = BitmapFactory.Options().apply {
                    inPreferredConfig = Bitmap.Config.RGB_565
                    inDither = true
                }
                BitmapFactory.decodeResource(context.applicationContext.resources, R.drawable.zoya_avatar, options)
                    ?.asImageBitmap()
                    ?.also { cached = it }
            }
        }
    }
}

/**
 * Full-Screen Edge-to-Edge Anime Avatar Canvas.
 * Renders the HD Zoya portrait (zoya_avatar.webp) using centerCrop scaling with zero circular
 * borders, halos, or neon rings. Optimized for 4GB RAM Android devices via 720x1280 WebP +
 * RGB_565 decoding (~1.8 MB bitmap RAM). Keeps only natural blinking, gentle breathing,
 * audio-driven lip-sync, facial expressions, and subtle greeting/celebration sway.
 */
@Composable
fun ZoyaOrbCanvas(
    state: ZoyaState,
    audioLevel: Float,
    isWakeGreeting: Boolean = false,
    expression: AnimeExpression = AnimeExpression.NEUTRAL,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val avatarBitmap: ImageBitmap? = remember { ZoyaAvatarBitmapCache.get(context) }

    val infiniteTransition = rememberInfiniteTransition(label = "zoya_fullscreen_anime")

    val phaseRadians by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 4200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "sway_phase"
    )

    val breathPhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = when (state) {
                    ZoyaState.SPEAKING -> 1300
                    ZoyaState.LISTENING -> 1900
                    else -> 2800
                },
                easing = FastOutSlowInEasing
            ),
            repeatMode = RepeatMode.Reverse
        ),
        label = "breath_phase"
    )

    val smoothAudio by animateFloatAsState(
        targetValue = audioLevel.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 60),
        label = "smooth_audio"
    )

    val exprSmile = when (expression) {
        AnimeExpression.CELEBRATING -> 0.96f
        AnimeExpression.HAPPY, AnimeExpression.PLAYFUL -> 0.84f
        AnimeExpression.CARING -> 0.62f
        AnimeExpression.NEUTRAL -> 0.25f
    }
    val smileAmount by animateFloatAsState(
        targetValue = when {
            isWakeGreeting -> 0.96f
            state == ZoyaState.SPEAKING -> maxOf(0.68f, exprSmile)
            state == ZoyaState.LISTENING -> 0.48f
            else -> exprSmile
        },
        animationSpec = tween(durationMillis = 240),
        label = "smile_amount"
    )

    // Natural randomized blinking scheduler (single reusable Animatable)
    val blinkAnim = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        while (isActive) {
            delay(Random.nextLong(2800L, 4600L))
            blinkAnim.animateTo(1f, tween(durationMillis = 75))
            blinkAnim.animateTo(0f, tween(durationMillis = 90))
            if (Random.nextFloat() < 0.22f) {
                delay(110L)
                blinkAnim.animateTo(1f, tween(durationMillis = 70))
                blinkAnim.animateTo(0f, tween(durationMillis = 85))
            }
        }
    }

    LaunchedEffect(state, isWakeGreeting) {
        if (state == ZoyaState.LISTENING || isWakeGreeting) {
            blinkAnim.animateTo(1f, tween(durationMillis = 65))
            blinkAnim.animateTo(0f, tween(durationMillis = 85))
        }
    }

    val blinkProgress = blinkAnim.value
    val mouthOpen = if (state == ZoyaState.SPEAKING) {
        ((smoothAudio * 1.15f - 0.04f) * (0.82f + 0.18f * sin(phaseRadians * 5f)))
            .coerceIn(0f, 1f)
    } else {
        0f
    }

    val mouthPath = remember { Path() }
    val jawPath = remember { Path() }
    val eyePath = remember { Path() }

    Canvas(modifier = modifier.fillMaxSize()) {
        drawRect(color = Color(0xFF0A0D16))

        if (avatarBitmap != null) {
            val imgW = avatarBitmap.width.toFloat().coerceAtLeast(1f)
            val imgH = avatarBitmap.height.toFloat().coerceAtLeast(1f)

            // CenterCrop fill with slight 2.5% overscan so gentle breathing/sway never shows edges
            val coverScale = max(size.width / imgW, size.height / imgH) * 1.025f
            val drawW = imgW * coverScale
            val drawH = imgH * coverScale

            // Keeps face, waving hand, and upper body centered on phones and framed cleanly on tablets
            val baseLeft = (size.width - drawW) * 0.50f
            val baseTop = (size.height - drawH) * 0.16f

            // Gentle breathing + subtle greeting/happy sway pivoted around upper torso
            val waveActive = isWakeGreeting ||
                expression == AnimeExpression.CELEBRATING ||
                expression == AnimeExpression.HAPPY ||
                expression == AnimeExpression.PLAYFUL
            val waveTiltDeg = if (waveActive) {
                sin(phaseRadians * 2f) * (if (isWakeGreeting || expression == AnimeExpression.CELEBRATING) 0.90f else 0.50f)
            } else {
                sin(phaseRadians) * 0.25f
            }
            val headTiltOffset = when (state) {
                ZoyaState.LISTENING -> -0.60f
                ZoyaState.THINKING -> 0.50f
                ZoyaState.SPEAKING -> sin(phaseRadians * 3f) * (0.35f + mouthOpen * 0.55f)
                else -> 0f
            }
            val breathScale = 1f + (breathPhase - 0.5f) * 0.011f +
                (if (state == ZoyaState.SPEAKING) mouthOpen * 0.008f else 0f)
            val breathShiftY = -(breathPhase - 0.5f) * (size.height * 0.0045f)

            val pivotX = baseLeft + drawW * 0.52f
            val pivotY = baseTop + drawH * 0.65f

            withTransform({
                translate(left = 0f, top = breathShiftY)
                rotate(degrees = waveTiltDeg + headTiltOffset, pivot = Offset(pivotX, pivotY))
                scale(scaleX = breathScale, scaleY = breathScale, pivot = Offset(pivotX, pivotY))
            }) {
                // Layer 1: Full-screen HD Zoya portrait
                drawImage(
                    image = avatarBitmap,
                    dstOffset = IntOffset(baseLeft.roundToInt(), baseTop.roundToInt()),
                    dstSize = IntSize(drawW.roundToInt(), drawH.roundToInt())
                )

                // Layer 2: Soft facial expression cheek warmth
                if (smileAmount > 0.25f) {
                    val blushAlpha = ((smileAmount - 0.25f) * 0.12f).coerceAtMost(0.09f)
                    val cheekR = drawW * 0.050f
                    val leftCheek = Offset(baseLeft + drawW * 0.405f, baseTop + drawH * 0.258f)
                    val rightCheek = Offset(baseLeft + drawW * 0.585f, baseTop + drawH * 0.270f)
                    for (c in listOf(leftCheek, rightCheek)) {
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(Color(0xFFF472B6).copy(alpha = blushAlpha), Color.Transparent),
                                center = c,
                                radius = cheekR
                            ),
                            radius = cheekR,
                            center = c
                        )
                    }
                }

                // Layer 3: Lip-sync animation while speaking (preserves natural smiling mouth when idle)
                if (mouthOpen > 0.025f) {
                    val mX = baseLeft + drawW * 0.488f
                    val mY = baseTop + drawH * 0.303f
                    val widthMod = 0.88f + 0.18f * (0.5f + 0.5f * sin(phaseRadians * 4f))
                    val cavHalfW = drawW * 0.036f * widthMod
                    val cavHalfH = drawH * (0.008f + mouthOpen * 0.011f)
                    // Neutral photo smile sits near ~0.38 openness; modulate jaw both up (closed syllables) & down (open vowels)
                    val jawShift = drawH * (mouthOpen - 0.38f) * 0.014f

                    withTransform({
                        translate(left = mX, top = mY + cavHalfH * 0.12f)
                        rotate(degrees = FACE_TILT_DEG, pivot = Offset.Zero)
                    }) {
                        mouthPath.reset()
                        mouthPath.moveTo(-cavHalfW, 0f)
                        mouthPath.quadraticTo(0f, -cavHalfH * 0.58f, cavHalfW, 0f)
                        mouthPath.quadraticTo(0f, cavHalfH * 1.32f, -cavHalfW, 0f)
                        mouthPath.close()

                        clipPath(mouthPath) {
                            drawRect(
                                brush = Brush.radialGradient(
                                    colors = listOf(
                                        Color(0xFF3A0F1E),
                                        Color(0xFF6B223B),
                                        Color(0xFFB8546E)
                                    ),
                                    center = Offset.Zero,
                                    radius = cavHalfW * 1.15f
                                ),
                                topLeft = Offset(-cavHalfW * 1.2f, -cavHalfH * 1.2f),
                                size = Size(cavHalfW * 2.4f, cavHalfH * 2.8f)
                            )
                            drawRect(
                                brush = Brush.verticalGradient(
                                    colors = listOf(
                                        Color(0xFFFAF3F2).copy(alpha = 0.90f),
                                        Color(0xFFE5CFD2).copy(alpha = 0f)
                                    ),
                                    startY = -cavHalfH * 0.55f,
                                    endY = cavHalfH * 0.12f
                                ),
                                topLeft = Offset(-cavHalfW * 0.72f, -cavHalfH * 0.6f),
                                size = Size(cavHalfW * 1.44f, cavHalfH * 0.75f)
                            )
                        }
                    }

                    // Articulate lower lip + chin slice up/down naturally with speech syllables
                    val dxJaw = -sin(FACE_TILT_RAD) * jawShift
                    val dyJaw = cos(FACE_TILT_RAD) * jawShift

                    jawPath.reset()
                    withTransform({
                        translate(left = mX, top = mY)
                        rotate(degrees = FACE_TILT_DEG, pivot = Offset.Zero)
                    }) {
                        jawPath.moveTo(-drawW * 0.056f, -drawH * 0.001f + jawShift * 0.2f)
                        jawPath.quadraticTo(
                            0f,
                            drawH * 0.007f + jawShift * 0.5f,
                            drawW * 0.056f,
                            -drawH * 0.001f + jawShift * 0.2f
                        )
                        jawPath.cubicTo(
                            drawW * 0.068f, drawH * 0.028f + jawShift,
                            drawW * 0.036f, drawH * 0.050f + jawShift,
                            0f, drawH * 0.053f + jawShift
                        )
                        jawPath.cubicTo(
                            -drawW * 0.036f, drawH * 0.050f + jawShift,
                            -drawW * 0.068f, drawH * 0.028f + jawShift,
                            -drawW * 0.056f, -drawH * 0.001f + jawShift * 0.2f
                        )
                        jawPath.close()

                        clipPath(jawPath) {
                            withTransform({
                                rotate(degrees = -FACE_TILT_DEG, pivot = Offset.Zero)
                                translate(left = -mX, top = -mY)
                            }) {
                                drawImage(
                                    image = avatarBitmap,
                                    dstOffset = IntOffset((baseLeft + dxJaw).roundToInt(), (baseTop + dyJaw).roundToInt()),
                                    dstSize = IntSize(drawW.roundToInt(), drawH.roundToInt())
                                )
                            }
                        }
                    }
                }

                // Layer 4: Natural Eyelid Blinking over both measured eyes
                if (blinkProgress > 0.02f) {
                    drawEyelidBlink(
                        eyePath = eyePath,
                        eyeX = baseLeft + drawW * 0.435f,
                        eyeY = baseTop + drawH * 0.211f,
                        rx = drawW * 0.052f,
                        ry = drawH * 0.020f,
                        blinkProgress = blinkProgress
                    )
                    drawEyelidBlink(
                        eyePath = eyePath,
                        eyeX = baseLeft + drawW * 0.592f,
                        eyeY = baseTop + drawH * 0.221f,
                        rx = drawW * 0.052f,
                        ry = drawH * 0.021f,
                        blinkProgress = blinkProgress
                    )
                }
            }
        }
    }
}

private fun DrawScope.drawEyelidBlink(
    eyePath: Path,
    eyeX: Float,
    eyeY: Float,
    rx: Float,
    ry: Float,
    blinkProgress: Float
) {
    withTransform({
        translate(left = eyeX, top = eyeY)
        rotate(degrees = FACE_TILT_DEG, pivot = Offset.Zero)
    }) {
        eyePath.reset()
        eyePath.addOval(Rect(-rx, -ry * 1.18f, rx, ry * 1.18f))
        clipPath(eyePath) {
            val lidHeight = ry * 2.36f * blinkProgress
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color(0xFFFCE3DA).copy(alpha = 0.97f),
                        Color(0xFFF4CBC0).copy(alpha = 0.98f),
                        Color(0xFFD9A79F).copy(alpha = 0.99f)
                    ),
                    startY = -ry * 1.2f,
                    endY = -ry * 1.2f + lidHeight
                ),
                topLeft = Offset(-rx * 1.25f, -ry * 1.3f),
                size = Size(rx * 2.5f, lidHeight)
            )
            val lashY = -ry * 1.12f + lidHeight * 0.93f
            drawLine(
                color = Color(0xFF261C22).copy(alpha = 0.92f),
                start = Offset(-rx * 0.92f, lashY),
                end = Offset(rx * 0.92f, lashY),
                strokeWidth = (rx * 0.16f).coerceAtLeast(2.2f),
                cap = StrokeCap.Round
            )
        }
    }
}
