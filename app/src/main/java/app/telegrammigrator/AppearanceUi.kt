package app.telegrammigrator

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CardColors
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

private const val MAX_SPRITES = 8

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun SliderRow(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    onChange: (Float) -> Unit
) {
    Text(label)
    Slider(value = value, onValueChange = onChange, valueRange = range, steps = steps)
}

@Composable
private fun ColorField(label: String, value: Int, onChange: (Int) -> Unit) {
    var text by remember(value) { mutableStateOf(colorToHex(value)) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(
            Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(Color(value))
                .border(1.dp, Color.White.copy(alpha = 0.4f), CircleShape)
        )
        OutlinedTextField(
            value = text,
            onValueChange = { input ->
                text = input
                parseHex(input)?.let(onChange)
            },
            label = { Text(label) },
            singleLine = true,
            isError = parseHex(text) == null,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun DirectionChips(direction: Int, onChange: (Int) -> Unit) {
    val names = listOf("↓ сверху", "↑ снизу", "→ слева", "← справа")
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        names.forEachIndexed { i, name ->
            FilterChip(selected = direction == i, onClick = { onChange(i) }, label = { Text(name) })
        }
    }
}

@Composable
private fun ParticleSettings(cfg: ParticleCfg, sizeRange: ClosedFloatingPointRange<Float>, showSpin: Boolean, onChange: (ParticleCfg) -> Unit) {
    Text("Откуда летят")
    DirectionChips(cfg.direction) { onChange(cfg.copy(direction = it)) }
    SliderRow("Количество на экране: " + cfg.count, cfg.count.toFloat(), 1f..300f, 298) {
        onChange(cfg.copy(count = it.roundToInt()))
    }
    SliderRow("Скорость: " + (cfg.speed * 10).roundToInt() / 10f, cfg.speed, 0.1f..5f, 48) {
        onChange(cfg.copy(speed = it))
    }
    SliderRow("Размер: " + cfg.size.roundToInt() + " dp", cfg.size, sizeRange, 0) { onChange(cfg.copy(size = it)) }
    SliderRow("Прозрачность: " + (cfg.opacity * 100).roundToInt() + "%", cfg.opacity, 0.1f..1f, 0) {
        onChange(cfg.copy(opacity = it))
    }
    SwitchRow("Покачивание в стороны", cfg.sway) { onChange(cfg.copy(sway = it)) }
    if (showSpin) SwitchRow("Вращение", cfg.spin) { onChange(cfg.copy(spin = it)) }
}

/**
 * Appearance settings card. Every change goes through [onUpdate] (a functional update of the
 * latest settings) and is persisted by the caller.
 */
@Composable
internal fun AppearanceCard(
    theme: ThemeSettings,
    cardColors: CardColors,
    onUpdate: ((ThemeSettings) -> ThemeSettings) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val spriteBitmaps by rememberBitmaps(context, theme.spriteFiles)
    val avatarBitmap by rememberBitmap(context, theme.dialog.avatarFile)

    fun copyIn(uri: Uri, prefix: String, ext: String, maxSide: Int, png: Boolean, build: (String, ThemeSettings) -> ThemeSettings) {
        scope.launch {
            val name = prefix + "_" + System.currentTimeMillis() + "." + ext
            val ok = withContext(Dispatchers.IO) {
                ImageIO.importImage(context, uri, File(ImageIO.fxDir(context), name), maxSide, png)
            }
            if (ok) onUpdate { build(name, it) }
        }
    }

    fun deleteFile(name: String) {
        if (name.isBlank()) return
        scope.launch(Dispatchers.IO) { File(ImageIO.fxDir(context), name).delete() }
    }

    val pickBackground = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            val old = theme.bgImage
            copyIn(uri, "bg", "jpg", 1600, false) { name, t -> t.copy(bgImage = name, bgMode = 2) }
            deleteFile(old)
        }
    }
    val pickSprites = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        val room = MAX_SPRITES - theme.spriteFiles.size
        uris.take(room.coerceAtLeast(0)).forEach { uri ->
            copyIn(uri, "sprite", "png", 192, true) { name, t ->
                if (t.spriteFiles.size >= MAX_SPRITES) t
                else t.copy(spriteFiles = t.spriteFiles + name, sprites = t.sprites.copy(enabled = true))
            }
        }
    }
    val pickAvatar = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            val old = theme.dialog.avatarFile
            copyIn(uri, "avatar", "png", 320, true) { name, t -> t.copy(dialog = t.dialog.copy(avatarFile = name)) }
            deleteFile(old)
        }
    }

    ElevatedCard(colors = cardColors) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // ---------------------------------------------------------- цвета
            Text("Цвета", style = MaterialTheme.typography.titleMedium)
            Text("Цвет текста", style = MaterialTheme.typography.bodyMedium)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    "Белый" to 0xFFFFFFFF.toInt(),
                    "Светлый" to 0xFFE6E1E5.toInt(),
                    "Тёплый" to 0xFFFFE9D6.toInt(),
                    "Холодный" to 0xFFD6EBFF.toInt(),
                    "Серый" to 0xFFB5B5B5.toInt(),
                    "Тёмный" to 0xFF1B1B1F.toInt(),
                    "Акцент" to theme.accent
                ).forEach { (name, color) ->
                    FilterChip(
                        selected = theme.textColor == color,
                        onClick = { onUpdate { it.copy(textColor = color) } },
                        label = { Text(name) }
                    )
                }
            }
            ColorField("Цвет текста (HEX)", theme.textColor) { c -> onUpdate { it.copy(textColor = c) } }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PALETTES.forEach { p ->
                    FilterChip(
                        selected = theme.accent == p.accent && theme.bg1 == p.bg1 && theme.bg2 == p.bg2,
                        onClick = {
                            onUpdate {
                                it.copy(accent = p.accent, surface = p.surface, bg1 = p.bg1, bg2 = p.bg2,
                                    bgMode = if (it.bgMode == 2) 2 else 1)
                            }
                        },
                        label = { Text(p.name) }
                    )
                }
            }
            ColorField("Основной цвет (HEX)", theme.accent) { c -> onUpdate { it.copy(accent = c) } }
            ColorField("Цвет карточек (HEX)", theme.surface) { c -> onUpdate { it.copy(surface = c) } }
            SliderRow("Непрозрачность карточек: " + (theme.cardAlpha * 100).roundToInt() + "%", theme.cardAlpha, 0.3f..1f, 0) {
                v -> onUpdate { it.copy(cardAlpha = v) }
            }

            HorizontalDivider()
            // ---------------------------------------------------------- фон
            Text("Фон", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Цвет", "Градиент", "Картинка").forEachIndexed { i, name ->
                    FilterChip(selected = theme.bgMode == i, onClick = { onUpdate { it.copy(bgMode = i) } }, label = { Text(name) })
                }
            }
            ColorField(if (theme.bgMode == 1) "Фон: верх (HEX)" else "Фон (HEX)", theme.bg1) { c -> onUpdate { it.copy(bg1 = c) } }
            if (theme.bgMode == 1) {
                ColorField("Фон: низ (HEX)", theme.bg2) { c -> onUpdate { it.copy(bg2 = c) } }
            }
            if (theme.bgMode == 2) {
                OutlinedButton(onClick = { pickBackground.launch("image/*") }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (theme.bgImage.isBlank()) "Выбрать картинку фона" else "Заменить картинку фона")
                }
                SliderRow("Затемнение картинки: " + (theme.bgDim * 100).roundToInt() + "%", theme.bgDim, 0f..0.9f, 0) {
                    v -> onUpdate { it.copy(bgDim = v) }
                }
            }

            HorizontalDivider()
            // ---------------------------------------------------------- снег
            Text("Снег", style = MaterialTheme.typography.titleMedium)
            SwitchRow("Падающий снег", theme.snow.enabled) { v -> onUpdate { it.copy(snow = it.snow.copy(enabled = v)) } }
            if (theme.snow.enabled) {
                ParticleSettings(theme.snow, 2f..16f, false) { c -> onUpdate { it.copy(snow = c) } }
            }

            HorizontalDivider()
            // ---------------------------------------------------------- спрайты
            Text("Свои спрайты", style = MaterialTheme.typography.titleMedium)
            Text(
                "Добавь до $MAX_SPRITES картинок (PNG с прозрачностью лучше всего). Они будут лететь с выбранной стороны.",
                style = MaterialTheme.typography.bodySmall
            )
            if (theme.spriteFiles.isNotEmpty()) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    theme.spriteFiles.forEachIndexed { i, file ->
                        val bmp: ImageBitmap? = spriteBitmaps.getOrNull(i)
                        Box(
                            Modifier
                                .size(64.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color.White.copy(alpha = 0.08f))
                                .clickable {
                                    deleteFile(file)
                                    onUpdate { t -> t.copy(spriteFiles = t.spriteFiles.filter { it != file }) }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            if (bmp != null) {
                                Image(bitmap = bmp, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.size(56.dp))
                            }
                            Text("✕", color = Color.White.copy(alpha = 0.8f), modifier = Modifier.align(Alignment.TopEnd).padding(4.dp))
                        }
                    }
                }
                Text("Нажми на спрайт, чтобы удалить.", style = MaterialTheme.typography.bodySmall)
            }
            OutlinedButton(
                onClick = { pickSprites.launch("image/*") },
                enabled = theme.spriteFiles.size < MAX_SPRITES,
                modifier = Modifier.fillMaxWidth()
            ) { Text("Добавить спрайты (" + theme.spriteFiles.size + "/" + MAX_SPRITES + ")") }
            if (theme.spriteFiles.isNotEmpty()) {
                SwitchRow("Показывать спрайты", theme.sprites.enabled) { v -> onUpdate { it.copy(sprites = it.sprites.copy(enabled = v)) } }
                if (theme.sprites.enabled) {
                    ParticleSettings(theme.sprites, 8f..96f, true) { c -> onUpdate { it.copy(sprites = c) } }
                }
            }

            HorizontalDivider()
            // ---------------------------------------------------------- диалог
            Text("Диалоговое окно", style = MaterialTheme.typography.titleMedium)
            Text("Персонаж с твоими фразами. Фразы и картинку задаёшь сам.", style = MaterialTheme.typography.bodySmall)
            SwitchRow("Показывать диалоговое окно", theme.dialog.enabled) { v ->
                onUpdate { it.copy(dialog = it.dialog.copy(enabled = v)) }
            }
            if (theme.dialog.enabled) {
                OutlinedTextField(
                    value = theme.dialog.name,
                    onValueChange = { v -> onUpdate { it.copy(dialog = it.dialog.copy(name = v)) } },
                    label = { Text("Имя говорящего") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = theme.dialog.phrases.joinToString("\n"),
                    onValueChange = { v -> onUpdate { it.copy(dialog = it.dialog.copy(phrases = v.split("\n"))) } },
                    label = { Text("Фразы (каждая с новой строки)") },
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
                SliderRow("Менять фразу каждые " + theme.dialog.intervalSec + " сек.", theme.dialog.intervalSec.toFloat(), 3f..120f, 38) {
                    v -> onUpdate { it.copy(dialog = it.dialog.copy(intervalSec = v.roundToInt())) }
                }
                SwitchRow("Случайный порядок", theme.dialog.random) { v -> onUpdate { it.copy(dialog = it.dialog.copy(random = v)) } }
                SwitchRow("Показывать сверху (иначе снизу)", theme.dialog.atTop) { v -> onUpdate { it.copy(dialog = it.dialog.copy(atTop = v)) } }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    val avatar: ImageBitmap? = avatarBitmap
                    if (avatar != null) {
                        Image(
                            bitmap = avatar,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(48.dp).clip(CircleShape)
                        )
                    }
                    OutlinedButton(onClick = { pickAvatar.launch("image/*") }) {
                        Text(if (theme.dialog.avatarFile.isBlank()) "Добавить картинку персонажа" else "Заменить картинку")
                    }
                    if (theme.dialog.avatarFile.isNotBlank()) {
                        TextButton(onClick = {
                            deleteFile(theme.dialog.avatarFile)
                            onUpdate { it.copy(dialog = it.dialog.copy(avatarFile = "")) }
                        }) { Text("Убрать") }
                    }
                }
                Text("Нажми на окно, чтобы сменить фразу.", style = MaterialTheme.typography.bodySmall)
            }

            HorizontalDivider()
            SwitchRow("Выключать эффекты во время копирования (экономия батареи)", theme.pauseFxWhileCopying) { v ->
                onUpdate { it.copy(pauseFxWhileCopying = v) }
            }
            Button(onClick = { onUpdate { ThemeSettings.DEFAULT } }, modifier = Modifier.fillMaxWidth()) {
                Text("Сбросить оформление")
            }
        }
    }
}
