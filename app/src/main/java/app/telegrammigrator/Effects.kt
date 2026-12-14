package app.telegrammigrator

import android.content.Context
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.sin
import kotlin.random.Random

/**
 * Particle simulation on primitive arrays: no allocations per frame, at most MAX particles.
 */
internal class ParticleSystem {
    private companion object {
        const val MAX = 300
    }

    private val x = FloatArray(MAX)
    private val y = FloatArray(MAX)
    private val speedFactor = FloatArray(MAX)
    private val sizeFactor = FloatArray(MAX)
    private val phase = FloatArray(MAX)
    private val rot = FloatArray(MAX)
    private val rotSpeed = FloatArray(MAX)
    private val sprite = IntArray(MAX)

    private var count = 0
    private var direction = 0
    private var spriteCount = 1
    private var width = 0f
    private var height = 0f
    private var margin = 80f

    fun configure(newCount: Int, newDirection: Int, sprites: Int, marginPx: Float) {
        margin = marginPx
        val c = newCount.coerceIn(0, MAX)
        val sc = maxOf(1, sprites)
        if (newDirection != direction || sc != spriteCount) {
            direction = newDirection
            spriteCount = sc
            count = 0
        }
        while (count < c) {
            spawn(count, true)
            count++
        }
        if (c < count) count = c
    }

    fun resize(w: Float, h: Float) {
        if (w == width && h == height) return
        width = w
        height = h
        for (i in 0 until count) spawn(i, true)
    }

    private fun spawn(i: Int, initial: Boolean) {
        val vertical = direction == 0 || direction == 1
        val mainLen = if (vertical) height else width
        val crossLen = if (vertical) width else height
        val cross = Random.nextFloat() * crossLen
        val main = if (initial) {
            Random.nextFloat() * mainLen
        } else if (direction == 0 || direction == 2) {
            -margin
        } else {
            mainLen + margin
        }
        if (vertical) {
            x[i] = cross
            y[i] = main
        } else {
            x[i] = main
            y[i] = cross
        }
        sizeFactor[i] = 0.5f + Random.nextFloat() * 0.5f
        speedFactor[i] = 0.6f + Random.nextFloat() * 0.8f
        phase[i] = Random.nextFloat() * 6.2831f
        rot[i] = Random.nextFloat() * 360f
        rotSpeed[i] = (Random.nextFloat() - 0.5f) * 90f
        sprite[i] = Random.nextInt(spriteCount)
    }

    fun update(dt: Float, speedPxPerSec: Float, spin: Boolean) {
        if (width <= 0f || height <= 0f) return
        for (i in 0 until count) {
            val v = speedPxPerSec * speedFactor[i] * dt
            when (direction) {
                0 -> y[i] += v
                1 -> y[i] -= v
                2 -> x[i] += v
                else -> x[i] -= v
            }
            phase[i] += dt * 1.5f
            if (spin) rot[i] += rotSpeed[i] * dt
            val gone = when (direction) {
                0 -> y[i] > height + margin
                1 -> y[i] < -margin
                2 -> x[i] > width + margin
                else -> x[i] < -margin
            }
            if (gone) spawn(i, false)
        }
    }

    fun drawSnow(scope: DrawScope, radiusPx: Float, alpha: Float, sway: Boolean) {
        val color = Color.White.copy(alpha = alpha)
        val swayAmp = radiusPx * 3f
        val vertical = direction == 0 || direction == 1
        for (i in 0 until count) {
            val off = if (sway) sin(phase[i]) * swayAmp else 0f
            val cx = if (vertical) x[i] + off else x[i]
            val cy = if (vertical) y[i] else y[i] + off
            scope.drawCircle(color, radiusPx * sizeFactor[i], Offset(cx, cy))
        }
    }

    fun drawSprites(
        scope: DrawScope,
        images: List<ImageBitmap>,
        sizePx: Float,
        alpha: Float,
        sway: Boolean,
        spin: Boolean
    ) {
        if (images.isEmpty()) return
        val swayAmp = sizePx * 0.6f
        val vertical = direction == 0 || direction == 1
        for (i in 0 until count) {
            val img = images[sprite[i] % images.size]
            val w = (sizePx * sizeFactor[i]).toInt().coerceAtLeast(1)
            val h = (w * img.height.toFloat() / img.width.toFloat()).toInt().coerceAtLeast(1)
            val off = if (sway) sin(phase[i]) * swayAmp else 0f
            val cx = if (vertical) x[i] + off else x[i]
            val cy = if (vertical) y[i] else y[i] + off
            val dstOffset = IntOffset((cx - w / 2f).toInt(), (cy - h / 2f).toInt())
            val dstSize = IntSize(w, h)
            if (spin) {
                scope.rotate(rot[i], Offset(cx, cy)) {
                    drawImage(img, dstOffset = dstOffset, dstSize = dstSize, alpha = alpha)
                }
            } else {
                scope.drawImage(img, dstOffset = dstOffset, dstSize = dstSize, alpha = alpha)
            }
        }
    }
}

/**
 * One effect layer. Redraws only the Canvas (no recomposition per frame), runs at ~30 fps
 * and stops completely when disabled/inactive.
 */
@Composable
internal fun ParticleLayer(
    cfg: ParticleCfg,
    sprites: List<ImageBitmap>?,   // null = draw snow dots, otherwise draw these sprites
    active: Boolean,
    modifier: Modifier = Modifier
) {
    if (!cfg.enabled || !active) return
    if (sprites != null && sprites.isEmpty()) return

    val density = LocalDensity.current.density
    val system = remember { ParticleSystem() }
    var tick by remember { mutableLongStateOf(0L) }
    val current by rememberUpdatedState(cfg)

    system.configure(cfg.count, cfg.direction, sprites?.size ?: 1, cfg.size * density * 1.5f)

    LaunchedEffect(Unit) {
        var last = 0L
        while (true) {
            androidx.compose.runtime.withFrameNanos { now ->
                if (last == 0L) last = now
                val dt = (now - last) / 1_000_000_000f
                if (dt >= 0.033f) {
                    last = now
                    system.update(dt.coerceAtMost(0.1f), current.speed * 60f * density, current.spin)
                    tick = now
                }
            }
        }
    }

    Canvas(modifier.fillMaxSize()) {
        @Suppress("UNUSED_VARIABLE") val frame = tick   // read => redraw on every simulation step
        system.resize(size.width, size.height)
        if (sprites == null) {
            system.drawSnow(this, cfg.size * density * 0.5f, cfg.opacity, cfg.sway)
        } else {
            system.drawSprites(this, sprites, cfg.size * density, cfg.opacity, cfg.sway, cfg.spin)
        }
    }
}

@Composable
internal fun AppBackground(theme: ThemeSettings, image: ImageBitmap?) {
    val brush = if (theme.bgMode == 1) {
        Brush.verticalGradient(listOf(Color(theme.bg1), Color(theme.bg2)))
    } else {
        Brush.verticalGradient(listOf(Color(theme.bg1), Color(theme.bg1)))
    }
    Box(Modifier.fillMaxSize().background(brush)) {
        if (theme.bgMode == 2 && image != null) {
            Image(
                bitmap = image,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = theme.bgDim)))
        }
    }
}

/** Floating character dialog; phrases are entirely the user's own (set in the appearance settings). */
@Composable
internal fun DialogOverlay(
    cfg: DialogCfg,
    avatar: ImageBitmap?,
    accent: Color,
    surface: Color,
    modifier: Modifier = Modifier
) {
    if (!cfg.enabled) return
    val phrases = cfg.phrases.filter { it.isNotBlank() }
    if (phrases.isEmpty()) return

    var index by remember(phrases) { mutableIntStateOf(0) }
    val next = {
        index = if (cfg.random && phrases.size > 1) {
            var n = Random.nextInt(phrases.size)
            if (n == index % phrases.size) n = (n + 1) % phrases.size
            n
        } else {
            (index + 1) % phrases.size
        }
    }

    LaunchedEffect(phrases, cfg.intervalSec, cfg.random) {
        while (true) {
            delay(cfg.intervalSec * 1000L)
            next()
        }
    }

    Row(
        modifier
            .padding(12.dp)
            .clickable { next() },
        verticalAlignment = Alignment.Bottom
    ) {
        if (avatar != null) {
            Image(
                bitmap = avatar,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(72.dp)
                    .clip(CircleShape)
                    .border(2.dp, accent, CircleShape)
            )
            Spacer(Modifier.width(8.dp))
        }
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = surface.copy(alpha = 0.93f),
            border = BorderStroke(1.dp, accent)
        ) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (cfg.name.isNotBlank()) {
                    Text(cfg.name, color = accent, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
                }
                Crossfade(targetState = phrases[index % phrases.size], label = "phrase") { text ->
                    Text(text, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

/** Decodes small images off the main thread; result list is aligned with [files] (null = missing). */
@Composable
internal fun rememberBitmaps(context: Context, files: List<String>): State<List<ImageBitmap?>> =
    produceState<List<ImageBitmap?>>(emptyList(), files) {
        value = withContext(Dispatchers.IO) {
            files.map { ImageIO.load(File(ImageIO.fxDir(context), it)) }
        }
    }

@Composable
internal fun rememberBitmap(context: Context, file: String): State<ImageBitmap?> =
    produceState<ImageBitmap?>(null, file) {
        value = if (file.isBlank()) null else withContext(Dispatchers.IO) {
            ImageIO.load(File(ImageIO.fxDir(context), file))
        }
    }
