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
    var photos by remember { mutableStateOf(true) }
    var videos by remember { mutableStateOf(true) }
    var files by remember { mutableStateOf(false) }
    var preserveOrder by remember { mutableStateOf(true) }

    MaterialTheme(colorScheme = darkColorScheme()) {
        Scaffold(
            topBar = { TopAppBar(title = { Text("Unofficial Chat Archive") }) }
        ) { padding ->
            Column(
                Modifier
                    .padding(padding)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                ElevatedCard {
                    Column(
                        Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("Подготовка резервной копии", style = MaterialTheme.typography.titleLarge)
                        Text("Версия 0.2.0 · экран предварительной настройки")
                        LinearProgressIndicator(
                            progress = { 0.25f },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text("Этап 1 из 4 · подготовка и проверка")
                    }
                }

                ElevatedCard {
                    Column(
                        Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("Важно для аккаунта", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Это неофициальный клиентский проект. Telegram предупреждает, " +
                                "что аккаунты, входящие через сторонние API-клиенты, могут " +
                                "попадать под дополнительное наблюдение."
                        )
                        Text(
                            "Массовая пересылка тысяч сообщений может вызвать FLOOD_WAIT. " +
                                "Приложение не должно обходить эту паузу или автоматически " +
                                "повторять запросы. Использование API для флуда или спама " +
                                "может привести к постоянной блокировке."
                        )
                        Text(
                            "Поэтому вход в аккаунт и отправка сообщений в этой версии " +
                                "отключены. Сначала будет реализован просмотр групп и тем."
                        )
                    }
                }

                Text("Планируемые параметры копии", style = MaterialTheme.typography.titleMedium)
                Text("Эти переключатели пока демонстрационные: они не запускают перенос.")
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Checkbox(photos, { photos = it })
                    Text("Фото")
                }
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Checkbox(videos, { videos = it })
                    Text("Видео")
                }
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Checkbox(files, { files = it })
                    Text("Документы и другие файлы")
                }
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Checkbox(preserveOrder, { preserveOrder = it })
                    Text("Сохранять порядок сообщений")
                }

                HorizontalDivider()
                Text("Следующий этап", style = MaterialTheme.typography.titleMedium)
                Text(
                    "После отдельного решения о риске неофициальной авторизации можно " +
                        "добавить подключение TDLib и только чтение списка групп и форумных тем. " +
                        "Автоматическая пересылка 21 000 сообщений не включается."
                )
                Text(
                    "Не отправляй коды входа, API hash или файлы сессии другим людям. " +
                        "Данные авторизации не должны попадать в GitHub.",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}
