package app.telegrammigrator

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

/** One particle effect layer (snow or custom sprites). */
internal data class ParticleCfg(
    val enabled: Boolean,
    val direction: Int,   // 0 = сверху вниз, 1 = снизу вверх, 2 = слева направо, 3 = справа налево
    val speed: Float,     // 0.1..5
    val count: Int,       // 1..300 particles on screen at once
    val size: Float,      // dp
    val opacity: Float,   // 0.1..1
    val sway: Boolean,
    val spin: Boolean
) {
    fun toJson(): JSONObject = JSONObject()
        .put("enabled", enabled).put("direction", direction).put("speed", speed.toDouble())
        .put("count", count).put("size", size.toDouble()).put("opacity", opacity.toDouble())
        .put("sway", sway).put("spin", spin)

    companion object {
        fun fromJson(j: JSONObject?, d: ParticleCfg): ParticleCfg = if (j == null) d else ParticleCfg(
            enabled = j.optBoolean("enabled", d.enabled),
            direction = j.optInt("direction", d.direction).coerceIn(0, 3),
            speed = j.optDouble("speed", d.speed.toDouble()).toFloat().coerceIn(0.1f, 5f),
            count = j.optInt("count", d.count).coerceIn(1, 300),
            size = j.optDouble("size", d.size.toDouble()).toFloat().coerceIn(2f, 96f),
            opacity = j.optDouble("opacity", d.opacity.toDouble()).toFloat().coerceIn(0.1f, 1f),
            sway = j.optBoolean("sway", d.sway),
            spin = j.optBoolean("spin", d.spin)
        )
    }
}

/** Floating dialog window (a character "saying" your own phrases). */
internal data class DialogCfg(
    val enabled: Boolean,
    val name: String,
    val phrases: List<String>,
    val intervalSec: Int,
    val random: Boolean,
    val atTop: Boolean,
    val avatarFile: String
) {
    fun toJson(): JSONObject = JSONObject()
        .put("enabled", enabled).put("name", name)
        .put("phrases", JSONArray().also { a -> phrases.forEach { a.put(it) } })
        .put("intervalSec", intervalSec).put("random", random).put("atTop", atTop)
        .put("avatarFile", avatarFile)

    companion object {
        fun fromJson(j: JSONObject?, d: DialogCfg): DialogCfg {
            if (j == null) return d
            val arr = j.optJSONArray("phrases")
            val list = if (arr == null) d.phrases else (0 until arr.length()).map { arr.getString(it) }
            return DialogCfg(
                enabled = j.optBoolean("enabled", d.enabled),
                name = j.optString("name", d.name),
                phrases = list,
                intervalSec = j.optInt("intervalSec", d.intervalSec).coerceIn(3, 120),
                random = j.optBoolean("random", d.random),
                atTop = j.optBoolean("atTop", d.atTop),
                avatarFile = j.optString("avatarFile", d.avatarFile)
            )
        }
    }
}

internal data class ThemeSettings(
    val accent: Int,
    val textColor: Int,
    val surface: Int,
    val cardAlpha: Float,
    val bgMode: Int,        // 0 = цвет, 1 = градиент, 2 = картинка
    val bg1: Int,
    val bg2: Int,
    val bgImage: String,
    val bgDim: Float,
    val snow: ParticleCfg,
    val sprites: ParticleCfg,
    val spriteFiles: List<String>,
    val pauseFxWhileCopying: Boolean,
    val dialog: DialogCfg
) {
    fun toJson(): String = JSONObject()
        .put("accent", accent).put("textColor", textColor).put("surface", surface).put("cardAlpha", cardAlpha.toDouble())
        .put("bgMode", bgMode).put("bg1", bg1).put("bg2", bg2).put("bgImage", bgImage)
        .put("bgDim", bgDim.toDouble())
        .put("snow", snow.toJson()).put("sprites", sprites.toJson())
        .put("spriteFiles", JSONArray().also { a -> spriteFiles.forEach { a.put(it) } })
        .put("pauseFxWhileCopying", pauseFxWhileCopying)
        .put("dialog", dialog.toJson())
        .toString()

    companion object {
        val DEFAULT = ThemeSettings(
            accent = 0xFFD0BCFF.toInt(),
            textColor = 0xFFE6E1E5.toInt(),
            surface = 0xFF1C1B1F.toInt(),
            cardAlpha = 0.88f,
            bgMode = 1,
            bg1 = 0xFF14121A.toInt(),
            bg2 = 0xFF2A2140.toInt(),
            bgImage = "",
            bgDim = 0.35f,
            snow = ParticleCfg(true, 0, 1f, 60, 5f, 0.85f, sway = true, spin = false),
            sprites = ParticleCfg(false, 0, 1f, 25, 36f, 0.9f, sway = true, spin = true),
            spriteFiles = emptyList(),
            pauseFxWhileCopying = false,
            dialog = DialogCfg(
                enabled = false,
                name = "Аля",
                phrases = listOf("Дурак…", "Хммммпф.", "Я вообще-то не смотрю на тебя.", "Ну давай уже, копируй."),
                intervalSec = 12,
                random = true,
                atTop = false,
                avatarFile = ""
            )
        )

        fun fromJson(value: String?): ThemeSettings {
            val d = DEFAULT
            if (value.isNullOrBlank()) return d
            return try {
                val j = JSONObject(value)
                val files = j.optJSONArray("spriteFiles")
                ThemeSettings(
                    accent = j.optInt("accent", d.accent),
                    textColor = j.optInt("textColor", d.textColor),
                    surface = j.optInt("surface", d.surface),
                    cardAlpha = j.optDouble("cardAlpha", d.cardAlpha.toDouble()).toFloat().coerceIn(0.3f, 1f),
                    bgMode = j.optInt("bgMode", d.bgMode).coerceIn(0, 2),
                    bg1 = j.optInt("bg1", d.bg1),
                    bg2 = j.optInt("bg2", d.bg2),
                    bgImage = j.optString("bgImage", d.bgImage),
                    bgDim = j.optDouble("bgDim", d.bgDim.toDouble()).toFloat().coerceIn(0f, 0.9f),
                    snow = ParticleCfg.fromJson(j.optJSONObject("snow"), d.snow),
                    sprites = ParticleCfg.fromJson(j.optJSONObject("sprites"), d.sprites),
                    spriteFiles = if (files == null) d.spriteFiles else (0 until files.length()).map { files.getString(it) },
                    pauseFxWhileCopying = j.optBoolean("pauseFxWhileCopying", d.pauseFxWhileCopying),
                    dialog = DialogCfg.fromJson(j.optJSONObject("dialog"), d.dialog)
                )
            } catch (_: Exception) {
                d
            }
        }
    }
}

internal data class Palette(val name: String, val accent: Int, val surface: Int, val bg1: Int, val bg2: Int)

internal val PALETTES = listOf(
    Palette("Сирень", 0xFFD0BCFF.toInt(), 0xFF1C1B1F.toInt(), 0xFF14121A.toInt(), 0xFF2A2140.toInt()),
    Palette("Сакура", 0xFFFF8FB8.toInt(), 0xFF22161C.toInt(), 0xFF1A0F14.toInt(), 0xFF4A2133.toInt()),
    Palette("Океан", 0xFF7CC4FF.toInt(), 0xFF121B26.toInt(), 0xFF0B1118.toInt(), 0xFF16324D.toInt()),
    Palette("Мята", 0xFF7FE0B5.toInt(), 0xFF121F1B.toInt(), 0xFF0A1411.toInt(), 0xFF164037.toInt()),
    Palette("Закат", 0xFFFFA45C.toInt(), 0xFF241912.toInt(), 0xFF170F0A.toInt(), 0xFF4D2A1A.toInt()),
    Palette("Ночь", 0xFFB0B8C8.toInt(), 0xFF15171B.toInt(), 0xFF000000.toInt(), 0xFF0E1015.toInt())
)

internal class ThemeStore(context: Context) {
    private val prefs = context.getSharedPreferences("telegram_theme", Context.MODE_PRIVATE)
    fun load(): ThemeSettings = ThemeSettings.fromJson(prefs.getString("json", null))
    fun save(settings: ThemeSettings) {
        prefs.edit().putString("json", settings.toJson()).apply()
    }
}

internal fun colorToHex(argb: Int): String = String.format("#%06X", argb and 0xFFFFFF)

internal fun parseHex(text: String): Int? {
    val t = text.trim().removePrefix("#")
    if (t.length != 6 && t.length != 8) return null
    val v = t.toLongOrNull(16) ?: return null
    return if (t.length == 6) (0xFF000000L or v).toInt() else v.toInt()
}

internal object ImageIO {
    fun fxDir(context: Context): File = File(context.filesDir, "fx").apply { mkdirs() }

    /** Copies an image from [uri] into app storage, downscaled to [maxSide] px (keeps the app light). */
    fun importImage(context: Context, uri: Uri, target: File, maxSide: Int, png: Boolean): Boolean {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return false
            var sample = 1
            while (bounds.outWidth / sample > maxSide * 2 || bounds.outHeight / sample > maxSide * 2) sample *= 2
            val decode = BitmapFactory.Options().apply { inSampleSize = sample }
            val bitmap = context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, decode)
            } ?: return false
            val scale = maxSide.toFloat() / maxOf(bitmap.width, bitmap.height)
            val out = if (scale < 1f) {
                Bitmap.createScaledBitmap(
                    bitmap,
                    (bitmap.width * scale).toInt().coerceAtLeast(1),
                    (bitmap.height * scale).toInt().coerceAtLeast(1),
                    true
                )
            } else bitmap
            FileOutputStream(target).use {
                out.compress(if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 88, it)
            }
            if (out !== bitmap) bitmap.recycle()
            true
        } catch (_: Exception) {
            false
        }
    }

    fun load(file: File): ImageBitmap? = try {
        if (file.exists()) BitmapFactory.decodeFile(file.absolutePath)?.asImageBitmap() else null
    } catch (_: Throwable) {
        null
    }
}
