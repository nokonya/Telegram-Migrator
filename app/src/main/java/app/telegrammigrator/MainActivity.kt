package app.telegrammigrator

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.lifecycle.lifecycleScope
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import io.github.tdlibandroid.ktx.TdClient
import org.drinkless.tdlib.TdApi
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private var tdClient: TdClient? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        System.loadLibrary("tdjni")
        setContent {
            ArchiveApp(
                onConnect = { apiId, apiHash, phone, onState, onChats ->
                    lifecycleScope.launch {
                        try {
                            val client = TdClient(
                                filesDir = filesDir.absolutePath + "/tdlib",
                                apiId = apiId,
                                apiHash = apiHash
                            )
                            tdClient = client
                            client.init()

                            launch {
                                client.updates.collect { update ->
                                    if (update is TdApi.UpdateAuthorizationState) {
                                        val auth = update.authorizationState
                                        val label = when (auth) {
                                            is TdApi.AuthorizationStateWaitTdlibParameters -> "Настройка TDLib…"
                                            is TdApi.AuthorizationStateWaitPhoneNumber -> "Ожидается номер телефона"
                                            is TdApi.AuthorizationStateWaitCode -> "Ожидается код Telegram"
                                            is TdApi.AuthorizationStateWaitPassword -> "Ожидается пароль двухэтапной проверки"
                                            is TdApi.AuthorizationStateReady -> "Аккаунт подключён"
                                            is TdApi.AuthorizationStateLoggingOut -> "Выход…"
                                            is TdApi.AuthorizationStateClosing -> "Закрытие…"
                                            is TdApi.AuthorizationStateClosed -> "Соединение закрыто"
                                            else -> "Обновление авторизации"
                                        }
                                        onState(label)
                                        if (auth is TdApi.AuthorizationStateReady) {
                                            try {
                                                val result: TdApi.Chats = client.send(TdApi.GetChats(TdApi.ChatListMain(), 100))
                                                val loaded = mutableListOf<TdApi.Chat>()
                                                for (chatId in result.chatIds) {
                                                    try {
                                                        val chat: TdApi.Chat = client.send(TdApi.GetChat(chatId))
                                                        loaded.add(chat)
                                                    } catch (_: Exception) {
                                                        // A single unavailable chat must not abort the list.
                                                    }
                                                }
                                                onChats(loaded.map { chat -> chat.id to chat.title })
                                            } catch (e: Exception) {
                                                onState("Ошибка загрузки чатов: ${e.message}")
                                            }
                                        }
                                    }
                                }
                            }

                            client.awaitInit()
                            client.send(TdApi.SetAuthenticationPhoneNumber(phone, null))
                        } catch (e: Exception) {
                            onState("Ошибка: ${e.message}")
                        }
                    }
                },
                onCode = { code ->
                    lifecycleScope.launch {
                        try {
                            tdClient?.send(TdApi.CheckAuthenticationCode(code))
                        } catch (e: Exception) {
                            // TDLib emits the next authorization/error state.
                        }
                    }
                },
                onPassword = { password ->
                    lifecycleScope.launch {
                        try {
                            tdClient?.send(TdApi.CheckAuthenticationPassword(password))
                        } catch (e: Exception) {
                            // TDLib emits the next authorization/error state.
                        }
                    }
                },
                onLoadTopics = { chatId, onTopics, onError ->
                    lifecycleScope.launch {
                        try {
                            val request = TdApi.GetForumTopics().apply {
                                this.chatId = chatId
                                this.query = ""
                                this.offsetDate = 0
                                this.offsetMessageId = 0L
                                this.offsetForumTopicId = 0
                                this.limit = 100
                            }
                            val result: TdApi.ForumTopics? = tdClient?.send(request)
                            val topicRows: List<Pair<Long, String>> =
                                result?.topics?.map { topic: TdApi.ForumTopic ->
                                    topic.info.forumTopicId.toLong() to topic.info.name
                                } ?: emptyList()
                            onTopics(topicRows)
                        } catch (e: Exception) {
                            onError(e.message ?: "Не удалось загрузить темы")
                        }
                    }
                }
            )
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isFinishing) {
            tdClient?.close()
            tdClient = null
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ArchiveApp(
    onConnect: (Int, String, String, (String) -> Unit, (List<Pair<Long, String>>) -> Unit) -> Unit,
    onCode: (String) -> Unit,
    onPassword: (String) -> Unit,
    onLoadTopics: (Long, (List<Pair<Long, String>>) -> Unit, (String) -> Unit) -> Unit
) {
    var apiId by remember { mutableStateOf("") }
    var apiHash by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("Не подключено") }
    var chats by remember { mutableStateOf(emptyList<Pair<Long, String>>()) }
    var topics by remember { mutableStateOf(emptyList<Pair<Long, String>>()) }
    var selectedChat by remember { mutableStateOf<Pair<Long, String>?>(null) }

    MaterialTheme(colorScheme = darkColorScheme()) {
        Scaffold(topBar = { TopAppBar(title = { Text("Unofficial Chat Archive") }) }) { padding ->
            Column(
                Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Статус: $status", style = MaterialTheme.typography.titleMedium)
                ElevatedCard {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Подключение Telegram", style = MaterialTheme.typography.titleLarge)
                        Text("Неофициальный клиент. Использование отдельного аккаунта не исключает ограничений со стороны Telegram.")
                        OutlinedTextField(apiId, { apiId = it.filter(Char::isDigit) }, label = { Text("API ID") }, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(apiHash, { apiHash = it }, label = { Text("API Hash") }, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(phone, { phone = it }, label = { Text("Номер телефона с кодом страны") }, modifier = Modifier.fillMaxWidth())
                        Button(
                            onClick = {
                                val id = apiId.toIntOrNull()
                                if (id == null || apiHash.isBlank() || phone.isBlank()) {
                                    status = "Заполни API ID, API Hash и номер"
                                } else {
                                    onConnect(id, apiHash, phone, { status = it }, {
                                        chats = it
                                        status = "Загружено чатов: ${it.size}"
                                    })
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Подключить") }
                        OutlinedTextField(code, { code = it }, label = { Text("Код из Telegram") }, modifier = Modifier.fillMaxWidth())
                        OutlinedButton(onClick = { onCode(code) }, modifier = Modifier.fillMaxWidth()) { Text("Подтвердить код") }
                        OutlinedTextField(
                            password, { password = it },
                            label = { Text("Пароль двухэтапной проверки") },
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedButton(onClick = { onPassword(password) }, modifier = Modifier.fillMaxWidth()) { Text("Подтвердить пароль") }
                    }
                }

                Text("Доступные чаты", style = MaterialTheme.typography.titleLarge)
                chats.forEach { chat ->
                    ElevatedCard(onClick = {
                        selectedChat = chat
                        topics = emptyList()
                        onLoadTopics(chat.first, { topics = it }, { status = it })
                    }) {
                        Text(chat.second, Modifier.padding(14.dp))
                    }
                }

                selectedChat?.let { selected ->
                    Text("Форумные темы: ${selected.second}", style = MaterialTheme.typography.titleLarge)
                    if (topics.isEmpty()) Text("Темы не найдены или чат не является форумом.")
                    topics.forEach { topic ->
                        ListItem(
                            headlineContent = { Text(topic.second) },
                            supportingContent = { Text("ID темы: ${topic.first}") }
                        )
                    }
                }

                HorizontalDivider()
                Text(
                    "Эта версия подключается к аккаунту и показывает чаты и форумные темы. " +
                        "Пересылка сообщений пока не реализована. Не обходи серверные ограничения и не продолжай запросы во время FLOOD_WAIT.",
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    "Не отправляй API Hash, коды входа или файлы сессии кому-либо. " +
                        "TDLib хранит данные авторизации в закрытой папке приложения.",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}
