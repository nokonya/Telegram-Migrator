package app.telegrammigrator

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MigratorApp() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MigratorApp() {
    var source by remember { mutableStateOf("Не выбрана") }
    var destination by remember { mutableStateOf("Не выбрана") }
    var mediaOnly by remember { mutableStateOf(false) }
    var photos by remember { mutableStateOf(true) }
    var videos by remember { mutableStateOf(true) }
    var files by remember { mutableStateOf(false) }
    var preserveOrder by remember { mutableStateOf(true) }
    var showNotice by remember { mutableStateOf(false) }

    MaterialTheme(colorScheme = darkColorScheme()) {
        Scaffold(
            topBar = { TopAppBar(title = { Text("Telegram Migrator") }) }
        ) { padding ->
            Column(
                Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                ElevatedCard {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Подготовка переноса", style = MaterialTheme.typography.titleLarge)
                        Text("Начальная версия интерфейса. Подключение Telegram и отправка сообщений ещё не реализованы.")
                        LinearProgressIndicator(progress = { 0.15f }, modifier = Modifier.fillMaxWidth())
                        Text("Этап 1 из 6 · каркас приложения")
                    }
                }
                Text("Источник", style = MaterialTheme.typography.titleMedium)
                OutlinedButton(onClick = { source = "Выбор появится после подключения Telegram" }, modifier = Modifier.fillMaxWidth()) {
                    Text(source)
                }
                Text("Группа назначения", style = MaterialTheme.typography.titleMedium)
                OutlinedButton(onClick = { destination = "Выбор появится после подключения Telegram" }, modifier = Modifier.fillMaxWidth()) {
                    Text(destination)
                }
                HorizontalDivider()
                Text("Что переносить", style = MaterialTheme.typography.titleMedium)
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Checkbox(photos, { photos = it }); Text("Фото")
                }
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Checkbox(videos, { videos = it }); Text("Видео")
                }
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Checkbox(files, { files = it }); Text("Документы и другие файлы")
                }
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Checkbox(preserveOrder, { preserveOrder = it }); Text("Сохранять порядок сообщений")
                }
                HorizontalDivider()
                Text("Перед запуском", style = MaterialTheme.typography.titleMedium)
                Text("Перенос будет доступен только для материалов, которые тебе разрешено копировать, и при наличии необходимых прав в группе назначения.")
                Button(onClick = { showNotice = true }, modifier = Modifier.fillMaxWidth()) {
                    Text("Проверить настройки")
                }
                if (showNotice) {
                    AssistChip(onClick = { showNotice = false }, label = { Text("Проверка: Telegram API ещё не подключён") })
                }
                Text("Версия 0.1.0 · APK будет собираться автоматически через GitHub Actions", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
