package app.telegrammigrator

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import io.github.tdlibandroid.ktx.TdClient
import org.drinkless.tdlib.TdApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    private var tdClient: TdClient?
        get() = AppRuntime.client
        set(value) { AppRuntime.client = value }
    private lateinit var checkpointStore: CopyCheckpointStore
    private var copyControl: CopyControl?
        get() = AppRuntime.control
        set(value) { AppRuntime.control = value }
    private var copyJob: Job?
        get() = AppRuntime.job
        set(value) { AppRuntime.job = value }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        checkpointStore = CopyCheckpointStore(applicationContext)
        val authPrefs = getSharedPreferences("telegram_auth", MODE_PRIVATE)
        val savedApiId = authPrefs.getInt("api_id", 0).takeIf { it > 0 }?.toString() ?: ""
        val savedApiHash = authPrefs.getString("api_hash", "") ?: ""
        System.loadLibrary("tdjni")
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            registerForActivityResult(ActivityResultContracts.RequestPermission()) { }
                .launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        setContent {
            ArchiveApp(
                initialApiId = savedApiId,
                initialApiHash = savedApiHash,
                onConnect = { apiId, apiHash, phone, onState, onChats ->
                    AppRuntime.stateSink = onState
                    AppRuntime.chatsSink = onChats
                    AppRuntime.scope.launch {
                        if (AppRuntime.client != null && AppRuntime.ready && AppRuntime.apiId == apiId) {
                            onState("Аккаунт подключён")
                            onChats(AppRuntime.chats)
                            return@launch
                        }
                        if (copyJob?.isActive == true) {
                            onState("Сначала останови текущее копирование")
                            return@launch
                        }
                        try {
                            AppRuntime.ready = false
                            AppRuntime.apiId = apiId
                            tdClient?.close()
                            val client = TdClient(
                                filesDir = filesDir.absolutePath + "/tdlib",
                                apiId = apiId,
                                apiHash = apiHash
                            )
                            tdClient = client
                            client.init()

                            launch {
                                client.updates.collect { update ->
                                    SendTracker.onUpdate(update)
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
                                        AppRuntime.stateSink?.invoke(label)
                                        if (auth !is TdApi.AuthorizationStateReady) AppRuntime.ready = false

                                        if (auth is TdApi.AuthorizationStateReady) {
                                            authPrefs.edit()
                                                .putInt("api_id", apiId)
                                                .putString("api_hash", apiHash)
                                                .apply()
                                            try {
                                                val chatIds = linkedSetOf<Long>()
                                                val chatLists = listOf<TdApi.ChatList>(
                                                    TdApi.ChatListMain(),
                                                    TdApi.ChatListArchive()
                                                )
                                                for (chatList in chatLists) {
                                                    try {
                                                        val page: TdApi.Chats = client.send(TdApi.GetChats(chatList, 100))
                                                        chatIds.addAll(page.chatIds.toList())
                                                    } catch (_: Exception) {
                                                        // A missing archive list must not hide the main chat list.
                                                    }
                                                }

                                                val loaded = mutableListOf<ChatOption>()
                                                for (chatId in chatIds) {
                                                    try {
                                                        val chat: TdApi.Chat = client.send(TdApi.GetChat(chatId))
                                                        when (val chatType = chat.type) {
                                                            is TdApi.ChatTypeBasicGroup -> {
                                                                loaded.add(ChatOption(chat.id, chat.title, false))
                                                            }
                                                            is TdApi.ChatTypeSupergroup -> {
                                                                if (chatType.isChannel) {
                                                                    loaded.add(ChatOption(chat.id, chat.title, false, true))
                                                                } else {
                                                                    val supergroup: TdApi.Supergroup = client.send(
                                                                        TdApi.GetSupergroup(chatType.supergroupId)
                                                                    )
                                                                    loaded.add(ChatOption(chat.id, chat.title, supergroup.isForum))
                                                                }
                                                            }
                                                            else -> Unit
                                                        }
                                                    } catch (_: Exception) {
                                                        // An inaccessible or non-group chat is ignored.
                                                    }
                                                }
                                                val sorted = loaded.sortedBy { it.title.lowercase() }
                                                AppRuntime.chats = sorted
                                                AppRuntime.ready = true
                                                AppRuntime.chatsSink?.invoke(sorted)
                                            } catch (e: Exception) {
                                                AppRuntime.stateSink?.invoke("Ошибка загрузки чатов: " + (e.message ?: "неизвестная ошибка"))
                                            }
                                        }
                                    }
                                }
                            }

                            client.awaitInit()
                            val currentAuthState: TdApi.AuthorizationState =
                                client.send(TdApi.GetAuthorizationState())
                            if (currentAuthState is TdApi.AuthorizationStateWaitPhoneNumber && phone.isNotBlank()) {
                                client.send(TdApi.SetAuthenticationPhoneNumber(phone, null))
                            }
                        } catch (e: Exception) {
                            onState("Ошибка: " + (e.message ?: "неизвестная ошибка"))
                        }
                    }
                },
                onCode = { code, onResult ->
                    AppRuntime.scope.launch {
                        if (copyJob?.isActive == true) {
                            onResult("Сначала останови текущее копирование", false)
                            return@launch
                        }
                        val client = tdClient
                        if (client == null) {
                            onResult("Сначала подключи Telegram", false)
                            return@launch
                        }
                        try {
                            client.send(TdApi.CheckAuthenticationCode(code))
                            onResult("Код принят. Проверяю авторизацию…", true)
                        } catch (e: Exception) {
                            onResult("Код не принят: " + (e.message ?: "Telegram отклонил код"), false)
                        }
                    }
                },
                onPassword = { password, onResult ->
                    AppRuntime.scope.launch {
                        if (copyJob?.isActive == true) {
                            onResult("Сначала останови текущее копирование", false)
                            return@launch
                        }
                        val client = tdClient
                        if (client == null) {
                            onResult("Сначала подключи Telegram", false)
                            return@launch
                        }
                        try {
                            client.send(TdApi.CheckAuthenticationPassword(password))
                            onResult("Пароль принят. Проверяю авторизацию…", true)
                        } catch (e: Exception) {
                            onResult("Пароль не принят: " + (e.message ?: "Telegram отклонил пароль"), false)
                        }
                    }
                },
                onLogout = { onResult ->
                    AppRuntime.scope.launch {
                        if (copyJob?.isActive == true) {
                            onResult("Сначала останови текущее копирование", false)
                            return@launch
                        }
                        val client = tdClient
                        if (client == null) {
                            onResult("Аккаунт уже отключён", false)
                            return@launch
                        }
                        try {
                            client.send(TdApi.LogOut())
                            client.close()
                            if (tdClient === client) tdClient = null
                            // Clear credentials only after an explicit successful logout.
                            authPrefs.edit().clear().commit()
                            onResult("Выход из аккаунта выполнен", true)
                        } catch (e: Exception) {
                            onResult("Не удалось выйти: " + (e.message ?: "ошибка Telegram"), false)
                        }
                    }
                },
                onLoadTopics = { chat, onTopics, onError ->
                    AppRuntime.scope.launch {
                        if (copyJob?.isActive == true) {
                            onError("Не загружай темы во время копирования")
                            return@launch
                        }
                        if (!chat.isForum) {
                            onTopics(emptyList())
                        } else {
                            try {
                                val client = tdClient ?: throw IllegalStateException("Сначала подключи Telegram")
                                val loaded = LinkedHashMap<Int, TopicOption>()
                                var offsetDate = 0
                                var offsetMessageId = 0L
                                var offsetTopicId = 0
                                var pageCount = 0
                                while (pageCount < 100) {
                                    val request = TdApi.GetForumTopics().apply {
                                        chatId = chat.id
                                        query = ""
                                        this.offsetDate = offsetDate
                                        this.offsetMessageId = offsetMessageId
                                        offsetForumTopicId = offsetTopicId
                                        limit = 100
                                    }
                                    val result: TdApi.ForumTopics = client.send(request)
                                    result.topics.forEach { item ->
                                        loaded[item.info.forumTopicId] = TopicOption(
                                            item.info.forumTopicId,
                                            item.info.name
                                        )
                                    }

                                    val nextTopic = result.nextOffsetForumTopicId
                                    if (nextTopic == 0 || nextTopic == offsetTopicId) break
                                    offsetDate = result.nextOffsetDate
                                    offsetMessageId = result.nextOffsetMessageId
                                    offsetTopicId = nextTopic
                                    pageCount++
                                }
                                onTopics(loaded.values.toList())
                            } catch (e: Exception) {
                                onError(e.message ?: "Не удалось загрузить темы")
                            }
                        }
                    }
                },
                onResolveLink = { url, onOk, onError ->
                    AppRuntime.scope.launch {
                        try {
                            val client = tdClient ?: throw IllegalStateException("Сначала подключи Telegram")
                            val clean = url.trim()
                            val info: TdApi.MessageLinkInfo = client.send(TdApi.GetMessageLinkInfo(clean))
                            val msg = info.message ?: throw IllegalStateException(
                                "Сообщение не найдено или недоступно (удалено, либо ты не состоишь в группе)"
                            )
                            onOk(LinkInfo(msg.chatId, linkTopicOf(clean), msg.id, msg.date))
                        } catch (e: Exception) {
                            onError(e.message ?: "Не удалось разобрать ссылку")
                        }
                    }
                },
                onStartCopy = { config, reset, allowRetry, onProgress, onDone, onError ->
                    AppRuntime.progressSink = onProgress
                    AppRuntime.doneSink = onDone
                    AppRuntime.errorSink = onError
                    val client = tdClient
                    if (client == null) {
                        onError("Сначала подключи Telegram")
                    } else if (copyJob?.isActive == true) {
                        onError("Копирование уже выполняется")
                    } else {
                        val control = CopyControl()
                        copyControl = control
                        AppRuntime.paused = false
                        AppRuntime.lastProgress = null
                        val appContext = applicationContext
                        val store = checkpointStore
                        CopyService.start(appContext)
                        copyJob = AppRuntime.scope.launch {
                            try {
                                val summary = CopyEngine(client, store).run(
                                    config = config,
                                    resetProgress = reset,
                                    allowRetryOfUnconfirmedBatch = allowRetry,
                                    control = control,
                                    onProgress = { value ->
                                        AppRuntime.lastProgress = value
                                        AppRuntime.progressSink?.invoke(value)
                                        CopyService.update(
                                            appContext,
                                            value.phase + ": " + value.status +
                                                "\nСкопировано: " + value.copied + " · Пропущено: " + value.skipped
                                        )
                                    }
                                )
                                AppRuntime.doneSink?.invoke(summary)
                            } catch (e: CancellationException) {
                                AppRuntime.errorSink?.invoke(e.message ?: "Копирование остановлено")
                            } catch (e: Exception) {
                                AppRuntime.errorSink?.invoke(e.message ?: "Ошибка копирования")
                            } finally {
                                AppRuntime.control = null
                                AppRuntime.job = null
                                AppRuntime.paused = false
                                CopyService.stop(appContext)
                            }
                        }
                    }
                },
                onPauseCopy = { copyControl?.pause(); AppRuntime.paused = true },
                onResumeCopy = { copyControl?.resume(); AppRuntime.paused = false },
                onCancelCopy = { copyControl?.cancel() },
                onLoadSavedTask = { checkpointStore.loadConfig() },
                onHasActiveTask = { checkpointStore.hasActiveJob() },
                onHasUnconfirmedBatch = { checkpointStore.hasUnconfirmedBatch() },
                onLoadLastReport = { checkpointStore.loadLastReport() },
                onClearSavedTask = { checkpointStore.clear() }
            )
        }
    }

    override fun onDestroy() {
        // A running copy keeps going in the foreground service; only close an idle session.
        if (isFinishing && !AppRuntime.isCopying) {
            tdClient?.close()
            tdClient = null
            AppRuntime.ready = false
        }
        super.onDestroy()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ArchiveApp(
    initialApiId: String,
    initialApiHash: String,
    onConnect: (Int, String, String, (String) -> Unit, (List<ChatOption>) -> Unit) -> Unit,
    onCode: (String, (String, Boolean) -> Unit) -> Unit,
    onPassword: (String, (String, Boolean) -> Unit) -> Unit,
    onLogout: ((String, Boolean) -> Unit) -> Unit,
    onLoadTopics: (ChatOption, (List<TopicOption>) -> Unit, (String) -> Unit) -> Unit,
    onResolveLink: (String, (LinkInfo) -> Unit, (String) -> Unit) -> Unit,
    onStartCopy: (
        CopyConfig, Boolean, Boolean,
        (CopyProgress) -> Unit,
        (CopySummary) -> Unit,
        (String) -> Unit
    ) -> Unit,
    onPauseCopy: () -> Unit,
    onResumeCopy: () -> Unit,
    onCancelCopy: () -> Unit,
    onLoadSavedTask: () -> CopyConfig?,
    onHasActiveTask: () -> Boolean,
    onHasUnconfirmedBatch: () -> Boolean,
    onLoadLastReport: () -> CopySummary?,
    onClearSavedTask: () -> Unit
) {
    var apiId by remember { mutableStateOf(initialApiId) }
    var apiHash by remember { mutableStateOf(initialApiHash) }
    var phone by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }

    var status by remember { mutableStateOf(if (AppRuntime.isCopying) "Копирование выполняется" else "Не подключено") }
    var connected by remember { mutableStateOf(AppRuntime.ready) }
    var authFeedback by remember { mutableStateOf("") }
    var authFeedbackSuccess by remember { mutableStateOf<Boolean?>(null) }
    var chats by remember { mutableStateOf(AppRuntime.chats) }

    var sourceChat by remember { mutableStateOf<ChatOption?>(null) }
    var destinationChat by remember { mutableStateOf<ChatOption?>(null) }
    var sourceTopics by remember { mutableStateOf(emptyList<TopicOption>()) }
    var destinationTopics by remember { mutableStateOf(emptyList<TopicOption>()) }
    var sourceTopicsLoading by remember { mutableStateOf(false) }
    var destinationTopicsLoading by remember { mutableStateOf(false) }
    var sourceTopicId by remember { mutableIntStateOf(0) }
    var destinationTopicId by remember { mutableIntStateOf(0) }

    var showSourceChats by remember { mutableStateOf(false) }
    var showDestinationChats by remember { mutableStateOf(false) }
    var showSourceTopics by remember { mutableStateOf(false) }
    var showDestinationTopics by remember { mutableStateOf(false) }

    var copyText by remember { mutableStateOf(true) }
    var copyPhotos by remember { mutableStateOf(true) }
    var copyVideos by remember { mutableStateOf(true) }
    var copyDocuments by remember { mutableStateOf(true) }
    var copyAudio by remember { mutableStateOf(true) }
    var copyStickers by remember { mutableStateOf(true) }
    var copyOther by remember { mutableStateOf(true) }
    var removeCaptions by remember { mutableStateOf(false) }
    var preserveMessageOrder by remember { mutableStateOf(true) }
    var disableNotifications by remember { mutableStateOf(true) }
    var dateFrom by remember { mutableStateOf("") }
    var dateTo by remember { mutableStateOf("") }
    var batchSize by remember { mutableFloatStateOf(100f) }
    var delaySeconds by remember { mutableFloatStateOf(2f) }
    var burstLimit by remember { mutableFloatStateOf(200f) }
    var cooldownSeconds by remember { mutableFloatStateOf(60f) }
    var permissionConfirmed by remember { mutableStateOf(false) }

    var rangeMode by remember { mutableStateOf(false) }
    var linkFrom by remember { mutableStateOf("") }
    var linkTo by remember { mutableStateOf("") }
    var resolvedFrom by remember { mutableStateOf<LinkInfo?>(null) }
    var resolvedTo by remember { mutableStateOf<LinkInfo?>(null) }
    var linkError by remember { mutableStateOf("") }
    var linkBusy by remember { mutableStateOf(false) }

    val ctx = LocalContext.current
    val themeStore = remember { ThemeStore(ctx.applicationContext) }
    var theme by remember { mutableStateOf(themeStore.load()) }
    LaunchedEffect(theme) {
        kotlinx.coroutines.delay(500)
        themeStore.save(theme)
    }
    val updateTheme: ((ThemeSettings) -> ThemeSettings) -> Unit = { change -> theme = change(theme) }

    var progress by remember { mutableStateOf(AppRuntime.lastProgress) }
    var running by remember { mutableStateOf(AppRuntime.isCopying) }
    var paused by remember { mutableStateOf(AppRuntime.paused) }
    var showResumeDialog by remember { mutableStateOf(false) }
    var savedConfig by remember { mutableStateOf(onLoadSavedTask()) }
    var savedTaskActive by remember { mutableStateOf(onHasActiveTask()) }
    var lastReport by remember { mutableStateOf(onLoadLastReport()) }
    val snowActive = !(running && theme.pauseFxWhileCopying)

    val handleProgress: (CopyProgress) -> Unit = { value -> progress = value; status = value.status }
    val handleDone: (CopySummary) -> Unit = { summary ->
        running = false
        paused = false
        savedTaskActive = false
        lastReport = onLoadLastReport()
        status = "Готово. Скопировано: " + summary.copied + ", пропущено: " + summary.skipped
    }
    val handleError: (String) -> Unit = { error ->
        running = false
        paused = false
        lastReport = onLoadLastReport()
        status = error
        savedConfig = onLoadSavedTask()
        savedTaskActive = onHasActiveTask()
    }


    fun chooseSource(selected: ChatOption?, topicAfterLoad: Int) {
        sourceChat = selected
        sourceTopics = emptyList()
        sourceTopicId = 0
        sourceTopicsLoading = selected?.isForum == true
        if (selected != null) {
            onLoadTopics(selected, { values ->
                if (sourceChat?.id == selected.id) {
                    sourceTopics = values
                    sourceTopicId = if (topicAfterLoad > 0 && values.any { it.id == topicAfterLoad }) topicAfterLoad else 0
                    sourceTopicsLoading = false
                }
            }, { error ->
                if (sourceChat?.id == selected.id) {
                    sourceTopics = emptyList()
                    sourceTopicsLoading = false
                    status = "Темы источника не загружены: " + error
                }
            })
        }
    }

    fun finishResolve(a: LinkInfo, b: LinkInfo?) {
        val chat = chats.firstOrNull { it.id == a.chatId }
        var err = ""
        var topic = 0
        if (chat == null) {
            err = "Группа из ссылки не найдена среди твоих чатов. Ты в ней состоишь?"
        } else if (b != null && b.chatId != a.chatId) {
            err = "Ссылки ведут в разные группы"
        } else if (sourceChat != null && sourceChat?.id != a.chatId) {
            err = "Ссылка из другой группы, чем выбранный источник (" + sourceChat?.title + ")"
        } else if (chat.isForum) {
            topic = a.topicId ?: 1
            val topicB = if (b != null) (b.topicId ?: 1) else topic
            if (topic != topicB) {
                err = "Ссылки из разных тем (#" + topic + " и #" + topicB + ")"
            } else if (sourceChat?.id == a.chatId && sourceTopicId > 0 && sourceTopicId != topic) {
                err = "Ссылка из темы #" + topic + ", а выбрана другая тема (#" + sourceTopicId +
                    "). Выбери ту же тему или «Все темы»."
            }
        }
        if (err.isNotEmpty()) {
            linkError = err
            linkBusy = false
            return
        }
        var first = a
        var last = b
        if (last != null && last.messageId < first.messageId) {
            first = last
            last = a
        }
        if (sourceChat?.id != a.chatId) {
            chooseSource(chat, topic)
        } else if (topic > 0 && sourceTopicId != topic) {
            sourceTopicId = topic
        }
        resolvedFrom = first
        resolvedTo = last
        linkError = ""
        linkBusy = false
    }

    fun resolveLinks() {
        linkError = ""
        resolvedFrom = null
        resolvedTo = null
        if (linkFrom.isBlank()) {
            linkError = "Вставь ссылку на первое сообщение"
            return
        }
        linkBusy = true
        onResolveLink(linkFrom, { a ->
            if (linkTo.isBlank()) {
                finishResolve(a, null)
            } else {
                onResolveLink(linkTo, { b -> finishResolve(a, b) }, { e ->
                    linkBusy = false
                    linkError = "Вторая ссылка: " + e
                })
            }
        }, { e ->
            linkBusy = false
            linkError = "Первая ссылка: " + e
        })
    }

    fun describeLink(info: LinkInfo): String {
        val date = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault()).format(Date(info.date * 1000L))
        val topic = if (info.topicId != null) ", тема #" + info.topicId else ""
        return "сообщение №" + (info.messageId shr 20) + " от " + date + topic
    }

    LaunchedEffect(Unit) {
        // The job lives in the process, not in this screen: re-attach after the screen is recreated.
        AppRuntime.progressSink = handleProgress
        AppRuntime.doneSink = handleDone
        AppRuntime.errorSink = handleError
        running = AppRuntime.isCopying
        paused = AppRuntime.paused
        if (!running) lastReport = onLoadLastReport()
    }

    LaunchedEffect(initialApiId, initialApiHash) {
        val id = initialApiId.toIntOrNull()
        if (id != null && initialApiHash.isNotBlank()) {
            status = "Восстановление сессии Telegram…"
            onConnect(id, initialApiHash, "", { value ->
                status = value
                connected = value == "Аккаунт подключён"
                if (connected) {
                    authFeedback = "Сессия Telegram восстановлена"
                    authFeedbackSuccess = true
                }
            }, { value ->
                chats = value
                status = "Аккаунт подключён · загружено групп: " + value.size
            })
        }
    }

    val sourceLabel = when {
        sourceChat == null -> "Выбрать исходный чат"
        sourceChat?.isForum == true && sourceTopicId == 0 -> "Все темы супергруппы"
        sourceChat?.isForum == true -> sourceTopics.firstOrNull { it.id == sourceTopicId }?.title ?: "Выбрать тему"
        sourceChat?.isChannel == true -> "Все публикации канала"
        else -> "Вся группа"
    }
    val destinationLabel = when {
        destinationChat == null -> "Выбрать чат назначения"
        destinationChat?.isForum == true -> destinationTopics.firstOrNull { it.id == destinationTopicId }?.title
            ?: "Выбрать тему назначения"
        destinationChat?.isChannel == true -> "Публикации канала"
        else -> "Вся группа"
    }

    var screen by remember { mutableIntStateOf(0) }
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val uiScope = rememberCoroutineScope()
    var showCopyScreen by remember { mutableStateOf(AppRuntime.isCopying) }
    var showConfirm by remember { mutableStateOf(false) }
    var showStopConfirm by remember { mutableStateOf(false) }
    var tuneOpen by remember { mutableStateOf(false) }

    fun selectedTypes(): String = listOfNotNull(
        if (copyText) "текст" else null,
        if (copyPhotos) "фото" else null,
        if (copyVideos) "видео" else null,
        if (copyDocuments) "файлы" else null,
        if (copyAudio) "аудио" else null,
        if (copyStickers) "стикеры/GIF" else null,
        if (copyOther) "прочее" else null
    ).joinToString(", ").ifBlank { "ничего не выбрано" }

    fun buildConfig(): CopyConfig? {
        val source = sourceChat
        val destination = destinationChat
        if (source == null || destination == null) {
            status = "Выбери источник и назначение"
            return null
        }
        val from = resolvedFrom
        val rangeProblem = when {
            !rangeMode -> ""
            from == null -> "Проверь ссылки: нажми «Проверить ссылки»"
            from.chatId != source.id -> "Ссылки не относятся к выбранному источнику. Проверь их заново"
            source.isForum && sourceTopicId != (from.topicId ?: 1) ->
                "Выбранная тема не совпадает с темой из ссылки. Проверь ссылки заново"
            else -> ""
        }
        if (rangeProblem.isNotEmpty()) {
            status = rangeProblem
            return null
        }
        val topicIds = if (source.isForum && sourceTopicId == 0) {
            sourceTopics.map { it.id }
        } else if (source.isForum && sourceTopicId > 0) {
            listOf(sourceTopicId)
        } else {
            emptyList()
        }
        return CopyConfig(
            sourceChatId = source.id,
            sourceChatTitle = source.title,
            sourceIsForum = source.isForum,
            sourceTopicId = sourceTopicId,
            sourceTopicIds = topicIds,
            sourceTopicTitle = sourceLabel,
            destinationChatId = destination.id,
            destinationChatTitle = destination.title,
            destinationTopicId = if (destination.isForum) destinationTopicId else 0,
            destinationTopicTitle = destinationLabel,
            dateFrom = if (rangeMode) "" else dateFrom.trim(),
            dateTo = if (rangeMode) "" else dateTo.trim(),
            copyText = copyText,
            copyPhotos = copyPhotos,
            copyVideos = copyVideos,
            copyDocuments = copyDocuments,
            copyAudio = copyAudio,
            copyStickers = copyStickers,
            copyOther = copyOther,
            removeCaptions = removeCaptions,
            preserveMessageOrder = preserveMessageOrder,
            disableNotifications = disableNotifications,
            batchSize = batchSize.roundToInt(),
            delaySeconds = delaySeconds.roundToInt(),
            burstLimit = burstLimit.roundToInt(),
            cooldownSeconds = cooldownSeconds.roundToInt(),
            rangeFromId = if (rangeMode) (resolvedFrom?.messageId ?: 0L) else 0L,
            rangeToId = if (rangeMode) (resolvedTo?.messageId ?: 0L) else 0L
        )
    }

    fun beginCopy() {
        val config = buildConfig() ?: return
        progress = null
        running = true
        paused = false
        savedConfig = config
        savedTaskActive = true
        showCopyScreen = true
        status = "Подготовка копирования…"
        onStartCopy(config, true, false, handleProgress, handleDone, handleError)
    }

    fun confirmSummary(): String {
        val src = (sourceChat?.title ?: "?") + (if (sourceChat?.isForum == true) " · " + sourceLabel else "")
        val dst = (destinationChat?.title ?: "?") + (if (destinationChat?.isForum == true) " · " + destinationLabel else "")
        val range = if (rangeMode) {
            "по ссылкам" + (if (resolvedTo == null) " (до конца чата)" else "")
        } else if (dateFrom.isBlank() && dateTo.isBlank()) {
            "вся история"
        } else {
            "даты " + dateFrom.ifBlank { "…" } + " — " + dateTo.ifBlank { "…" }
        }
        val burst = if (burstLimit.roundToInt() == 0) "без лимита" else burstLimit.roundToInt().toString()
        return "Откуда: " + src + "\nКуда: " + dst + "\nДиапазон: " + range +
            "\nТипы: " + selectedTypes() +
            "\nСерия: " + burst + ", охлаждение " + cooldownSeconds.roundToInt() + " сек."
    }

    val startHint = when {
        !connected -> "Подключи аккаунт: меню слева → «Аккаунт»"
        running -> "Копирование уже идёт"
        sourceChat == null || destinationChat == null -> "Выбери источник и назначение"
        sourceChat?.isForum == true && (sourceTopics.isEmpty() || sourceTopicsLoading) -> "Загружаю темы источника…"
        destinationChat?.isForum == true &&
            (destinationTopics.isEmpty() || destinationTopicId == 0 || destinationTopicsLoading) -> "Загружаю темы назначения…"
        rangeMode && resolvedFrom == null -> "Проверь ссылки диапазона"
        else -> ""
    }

    val routeHint = when {
        sourceChat?.isForum == true && destinationChat?.isForum == true ->
            "«Все темы» берёт сообщения из всех разделов. Всё попадёт в одну тему назначения."
        sourceChat?.isForum == true -> "«Все темы» берёт сообщения из всех разделов источника."
        destinationChat?.isForum == true -> "Всё попадёт в одну выбранную тему назначения."
        destinationChat?.isChannel == true -> "В канал можно публиковать только с правами администратора."
        else -> ""
    }

    val accentColor = Color(theme.accent)
    val textColor = Color(theme.textColor)
    val surfaceColor = Color(theme.surface)
    val colorScheme = darkColorScheme(
        primary = accentColor,
        onPrimary = if (accentColor.luminance() > 0.5f) Color.Black else Color.White,
        secondary = accentColor,
        secondaryContainer = lerp(surfaceColor, accentColor, 0.35f),
        onSecondaryContainer = textColor,
        background = Color(theme.bg1),
        onBackground = textColor,
        surface = surfaceColor,
        onSurface = textColor,
        surfaceVariant = lerp(surfaceColor, accentColor, 0.12f),
        onSurfaceVariant = textColor.copy(alpha = 0.8f),
        outline = textColor.copy(alpha = 0.5f)
    )
    val bgBitmap by rememberBitmap(ctx, if (theme.bgMode == 2) theme.bgImage else "")
    val spriteBitmapsAll by rememberBitmaps(ctx, if (theme.sprites.enabled) theme.spriteFiles else emptyList())
    val spriteImages = remember(spriteBitmapsAll) { spriteBitmapsAll.filterNotNull() }
    val avatarBitmap by rememberBitmap(ctx, if (theme.dialog.enabled) theme.dialog.avatarFile else "")

    MaterialTheme(colorScheme = colorScheme) {
      val cardColors = CardDefaults.elevatedCardColors(
          containerColor = surfaceColor.copy(alpha = theme.cardAlpha),
          contentColor = textColor
      )
      val fxOn = snowActive && !showCopyScreen
      val screenTitle = when (screen) { 1 -> "Аккаунт"; 2 -> "Оформление"; else -> "Копирование" }

      BackHandler(enabled = screen != 0 && !showCopyScreen) { screen = 0 }

      CompositionLocalProvider(LocalContentColor provides textColor) {
      ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = !showCopyScreen,
        drawerContent = {
            ModalDrawerSheet(drawerContainerColor = surfaceColor.copy(alpha = 0.97f)) {
                Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical = 12.dp)) {
                    Text(
                        "Telegram Migrator",
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 12.dp)
                    )
                    Text(
                        if (connected) "● Аккаунт подключён" else "○ Аккаунт не подключён",
                        color = if (connected) accentColor else textColor.copy(alpha = 0.6f),
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp)
                    )
                    HorizontalDivider(Modifier.padding(vertical = 8.dp))
                    NavigationDrawerItem(
                        label = { Text("Копирование") },
                        selected = screen == 0,
                        onClick = { screen = 0; uiScope.launch { drawerState.close() } },
                        modifier = Modifier.padding(horizontal = 12.dp)
                    )
                    NavigationDrawerItem(
                        label = { Text("Аккаунт") },
                        selected = screen == 1,
                        onClick = { screen = 1; uiScope.launch { drawerState.close() } },
                        modifier = Modifier.padding(horizontal = 12.dp)
                    )
                    NavigationDrawerItem(
                        label = { Text("Оформление") },
                        selected = screen == 2,
                        onClick = { screen = 2; uiScope.launch { drawerState.close() } },
                        modifier = Modifier.padding(horizontal = 12.dp)
                    )
                    NavigationDrawerItem(
                        label = { Text("Последний отчёт") },
                        selected = false,
                        onClick = {
                            uiScope.launch { drawerState.close() }
                            if (lastReport != null || running) showCopyScreen = true else status = "Отчётов пока нет"
                        },
                        modifier = Modifier.padding(horizontal = 12.dp)
                    )
                    Text(
                        "Версия " + BuildInfo.VERSION,
                        style = MaterialTheme.typography.bodySmall,
                        color = textColor.copy(alpha = 0.5f),
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp)
                    )
                }
            }
        }
      ) {
        Box(Modifier.fillMaxSize()) {
            AppBackground(theme, bgBitmap)
            // Effects live BEHIND the interface.
            ParticleLayer(theme.snow, null, fxOn)
            ParticleLayer(theme.sprites, spriteImages, fxOn)

            Scaffold(
                containerColor = Color.Transparent,
                contentColor = textColor,
                topBar = {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        MenuButton(surfaceColor.copy(alpha = 0.9f), textColor) {
                            uiScope.launch { drawerState.open() }
                        }
                        Column(Modifier.weight(1f)) {
                            Text(screenTitle, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                            Text(
                                status,
                                style = MaterialTheme.typography.bodySmall,
                                color = textColor.copy(alpha = 0.75f),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                },
                bottomBar = {
                    if (screen == 0) {
                        Surface(color = Color(theme.bg1).copy(alpha = 0.94f)) {
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .navigationBarsPadding()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (startHint.isNotEmpty()) {
                                    Text(startHint, style = MaterialTheme.typography.bodySmall, color = textColor.copy(alpha = 0.75f))
                                }
                                Button(
                                    onClick = { permissionConfirmed = false; showConfirm = true },
                                    enabled = startHint.isEmpty(),
                                    modifier = Modifier.fillMaxWidth().height(52.dp)
                                ) { Text("Начать копирование", style = MaterialTheme.typography.titleMedium) }
                            }
                        }
                    }
                }
            ) { padding ->
                Column(
                    Modifier
                        .padding(padding)
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (screen == 1) {
                if (connected) {
                    ElevatedCard(colors = cardColors) {
                        Column(
                            Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("Аккаунт Telegram", style = MaterialTheme.typography.titleLarge)
                            Text("Аккаунт успешно подключён. Поля входа скрыты.", style = MaterialTheme.typography.bodyMedium)
                            OutlinedButton(
                                onClick = {
                                    status = "Выполняется выход из аккаунта…"
                                    onLogout { message, success ->
                                        status = message
                                        authFeedback = message
                                        authFeedbackSuccess = success
                                        if (success) {
                                            connected = false
                                            chats = emptyList()
                                            sourceChat = null
                                            destinationChat = null
                                            sourceTopics = emptyList()
                                            destinationTopics = emptyList()
                                            sourceTopicId = 0
                                            destinationTopicId = 0
                                            sourceTopicsLoading = false
                                            destinationTopicsLoading = false
                                            phone = ""
                                            code = ""
                                            password = ""
                                            permissionConfirmed = false
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                                enabled = !running
                            ) {
                                Text("Выйти из аккаунта")
                            }
                            if (authFeedback.isNotBlank()) {
                                Text(
                                    authFeedback,
                                    color = if (authFeedbackSuccess == false) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.primary
                                    }
                                )
                            }
                        }
                    }
                } else {
                    ElevatedCard(colors = cardColors) {
                        Column(
                            Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("Подключение Telegram", style = MaterialTheme.typography.titleLarge)
                            Text(
                                "API ID и API Hash вводятся локально. Не отправляй их, коды входа и файлы сессии другим людям.",
                                style = MaterialTheme.typography.bodySmall
                            )
                            OutlinedTextField(
                                value = apiId,
                                onValueChange = { apiId = it.filter(Char::isDigit) },
                                label = { Text("API ID") },
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = apiHash,
                                onValueChange = { apiHash = it },
                                label = { Text("API Hash") },
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = phone,
                                onValueChange = { phone = it },
                                label = { Text("Номер телефона с кодом страны") },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Button(
                                onClick = {
                                    connected = false
                                    authFeedback = ""
                                    authFeedbackSuccess = null
                                    val id = apiId.toIntOrNull()
                                    if (id == null || apiHash.isBlank() || phone.isBlank()) {
                                        status = "Заполни API ID, API Hash и номер"
                                    } else {
                                        status = "Подключение…"
                                        onConnect(id, apiHash, phone, { value ->
                                            status = value
                                            connected = value == "Аккаунт подключён"
                                            if (connected) {
                                                screen = 0
                                                authFeedback = "Вход выполнен успешно"
                                                authFeedbackSuccess = true
                                                phone = ""
                                                code = ""
                                                password = ""
                                            }
                                        }, { value ->
                                            chats = value
                                            status = "Аккаунт подключён · загружено групп: " + value.size
                                        })
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                                enabled = !running
                            ) {
                                Text("Подключить")
                            }
                            OutlinedTextField(
                                value = code,
                                onValueChange = { code = it },
                                label = { Text("Код из Telegram") },
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedButton(
                                onClick = {
                                    authFeedback = "Проверка кода…"
                                    authFeedbackSuccess = null
                                    onCode(code) { message, success ->
                                        authFeedback = message
                                        authFeedbackSuccess = success
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                                enabled = !running && code.isNotBlank()
                            ) { Text("Подтвердить код") }
                            OutlinedTextField(
                                value = password,
                                onValueChange = { password = it },
                                label = { Text("Пароль двухэтапной проверки") },
                                visualTransformation = PasswordVisualTransformation(),
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedButton(
                                onClick = {
                                    authFeedback = "Проверка пароля…"
                                    authFeedbackSuccess = null
                                    onPassword(password) { message, success ->
                                        authFeedback = message
                                        authFeedbackSuccess = success
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                                enabled = !running && password.isNotBlank()
                            ) { Text("Подтвердить пароль") }
                            if (authFeedback.isNotBlank()) {
                                Text(
                                    authFeedback,
                                    color = if (authFeedbackSuccess == false) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.primary
                                    }
                                )
                            }
                        }
                    }
                }
                    } else if (screen == 2) {
                        AppearanceCard(theme = theme, cardColors = cardColors, onUpdate = updateTheme)
                    } else {
                        if (!connected) {
                            ElevatedCard(colors = cardColors) {
                                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("Сначала подключи аккаунт", style = MaterialTheme.typography.titleMedium)
                                    Text("Вход в Telegram находится в меню слева (кнопка вверху) → «Аккаунт».", style = MaterialTheme.typography.bodySmall)
                                    Button(onClick = { screen = 1 }, modifier = Modifier.fillMaxWidth()) { Text("Открыть вход") }
                                }
                            }
                        }

                        if (!running && savedTaskActive && savedConfig != null) {
                            ElevatedCard(colors = cardColors) {
                                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("Есть незавершённая задача", style = MaterialTheme.typography.titleMedium)
                                    Text(savedConfig!!.sourceChatTitle + " → " + savedConfig!!.destinationChatTitle)
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Button(
                                            onClick = { showResumeDialog = true },
                                            enabled = connected,
                                            modifier = Modifier.weight(1f)
                                        ) { Text("Продолжить") }
                                        OutlinedButton(
                                            onClick = {
                                                onClearSavedTask()
                                                savedConfig = null
                                                savedTaskActive = false
                                                status = "Сохранённая задача удалена"
                                            },
                                            modifier = Modifier.weight(1f)
                                        ) { Text("Сбросить") }
                                    }
                                }
                            }
                        }

                        ElevatedCard(colors = cardColors) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Маршрут", style = MaterialTheme.typography.titleMedium)
                                PickerField(
                                    "ОТКУДА",
                                    sourceChat?.displayTitle ?: "Выбрать исходный чат",
                                    chats.isNotEmpty() && !running
                                ) { showSourceChats = true }
                                if (sourceChat?.isForum == true) {
                                    PickerField(
                                        "ТЕМА ИСТОЧНИКА",
                                        if (sourceTopicsLoading) "Загрузка тем…" else sourceLabel,
                                        !sourceTopicsLoading && !running
                                    ) { showSourceTopics = true }
                                }
                                Text(
                                    "↓",
                                    style = MaterialTheme.typography.titleLarge,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                PickerField(
                                    "КУДА",
                                    destinationChat?.displayTitle ?: "Выбрать чат назначения",
                                    chats.isNotEmpty() && !running
                                ) { showDestinationChats = true }
                                if (destinationChat?.isForum == true) {
                                    PickerField(
                                        "ТЕМА НАЗНАЧЕНИЯ",
                                        if (destinationTopicsLoading) "Загрузка тем…" else destinationLabel,
                                        destinationTopics.isNotEmpty() && !destinationTopicsLoading && !running
                                    ) { showDestinationTopics = true }
                                }
                                if (routeHint.isNotEmpty()) {
                                    Text(routeHint, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }

                        ElevatedCard(colors = cardColors) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Что копировать", style = MaterialTheme.typography.titleMedium)
                                ChipFlow(
                                    listOf(
                                        Triple("Текст", copyText, { v: Boolean -> copyText = v }),
                                        Triple("Фото", copyPhotos, { v: Boolean -> copyPhotos = v }),
                                        Triple("Видео", copyVideos, { v: Boolean -> copyVideos = v }),
                                        Triple("Файлы", copyDocuments, { v: Boolean -> copyDocuments = v }),
                                        Triple("Аудио и голосовые", copyAudio, { v: Boolean -> copyAudio = v }),
                                        Triple("Стикеры и GIF", copyStickers, { v: Boolean -> copyStickers = v }),
                                        Triple("Прочее", copyOther, { v: Boolean -> copyOther = v })
                                    ),
                                    enabled = !running
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    TextButton(onClick = {
                                        copyText = true; copyPhotos = true; copyVideos = true; copyDocuments = true
                                        copyAudio = true; copyStickers = true; copyOther = true
                                    }, enabled = !running) { Text("Всё") }
                                    TextButton(onClick = {
                                        copyText = false; copyPhotos = true; copyVideos = true; copyDocuments = true
                                        copyAudio = true; copyStickers = true; copyOther = false
                                    }, enabled = !running) { Text("Только медиа") }
                                    TextButton(onClick = {
                                        copyText = false; copyPhotos = false; copyVideos = true; copyDocuments = false
                                        copyAudio = false; copyStickers = false; copyOther = false
                                    }, enabled = !running) { Text("Только видео") }
                                }
                                HorizontalDivider()
                                Text("Диапазон", style = MaterialTheme.typography.titleMedium)
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text(
                                        "По датам",
                                        color = if (!rangeMode) MaterialTheme.colorScheme.primary
                                        else textColor.copy(alpha = 0.6f)
                                    )
                                    Switch(checked = rangeMode, onCheckedChange = { rangeMode = it }, enabled = !running)
                                    Text(
                                        "По сообщениям (ссылки)",
                                        color = if (rangeMode) MaterialTheme.colorScheme.primary
                                        else textColor.copy(alpha = 0.6f)
                                    )
                                }
                                if (!rangeMode) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedTextField(
                                            value = dateFrom,
                                            onValueChange = { dateFrom = it },
                                            label = { Text("С даты") },
                                            placeholder = { Text("ГГГГ-ММ-ДД") },
                                            singleLine = true,
                                            modifier = Modifier.weight(1f)
                                        )
                                        OutlinedTextField(
                                            value = dateTo,
                                            onValueChange = { dateTo = it },
                                            label = { Text("По дату") },
                                            placeholder = { Text("ГГГГ-ММ-ДД") },
                                            singleLine = true,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    Text("Пусто = вся история. Конечная дата включается.", style = MaterialTheme.typography.bodySmall)
                                } else {
                                    OutlinedTextField(
                                        value = linkFrom,
                                        onValueChange = { linkFrom = it; resolvedFrom = null; resolvedTo = null },
                                        label = { Text("Ссылка на ПЕРВОЕ сообщение") },
                                        singleLine = true,
                                        enabled = !running,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    OutlinedTextField(
                                        value = linkTo,
                                        onValueChange = { linkTo = it; resolvedFrom = null; resolvedTo = null },
                                        label = { Text("Ссылка на ПОСЛЕДНЕЕ (пусто = до конца)") },
                                        singleLine = true,
                                        enabled = !running,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Button(
                                        onClick = { resolveLinks() },
                                        enabled = connected && !running && !linkBusy && linkFrom.isNotBlank(),
                                        modifier = Modifier.fillMaxWidth()
                                    ) { Text(if (linkBusy) "Проверка…" else "Проверить ссылки") }
                                    if (linkError.isNotBlank()) {
                                        Text(linkError, color = MaterialTheme.colorScheme.error)
                                    }
                                    resolvedFrom?.let { Text("С: " + describeLink(it)) }
                                    if (resolvedFrom != null) {
                                        val last = resolvedTo
                                        Text(if (last != null) "По: " + describeLink(last) else "По: до конца чата")
                                    }
                                    Text(
                                        "Границы включаются. Копируется только тема из ссылки; чат и тема подставятся сами.",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                            }
                        }

                        ElevatedCard(colors = cardColors) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    Modifier.fillMaxWidth().clickable { tuneOpen = !tuneOpen },
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text("Скорость и параметры", style = MaterialTheme.typography.titleMedium)
                                        if (!tuneOpen) {
                                            Text(
                                                "Пачка " + batchSize.roundToInt() +
                                                    " · серия " + (if (burstLimit.roundToInt() == 0) "∞" else burstLimit.roundToInt().toString()) +
                                                    " · охлаждение " + cooldownSeconds.roundToInt() + " с",
                                                style = MaterialTheme.typography.bodySmall
                                            )
                                        }
                                    }
                                    Text(if (tuneOpen) "▲" else "▼", style = MaterialTheme.typography.titleMedium)
                                }
                                if (tuneOpen) {
                                    Text("Размер пачки: " + batchSize.roundToInt())
                                    Slider(value = batchSize, onValueChange = { batchSize = it }, valueRange = 1f..100f, steps = 98)
                                    Text("Пауза между пачками: " + delaySeconds.roundToInt() + " сек.")
                                    Slider(value = delaySeconds, onValueChange = { delaySeconds = it }, valueRange = 0f..60f, steps = 59)
                                    Text(
                                        "Лимит серии: " + (if (burstLimit.roundToInt() == 0) "без лимита" else burstLimit.roundToInt().toString() + " сообщений")
                                    )
                                    Slider(value = burstLimit, onValueChange = { burstLimit = it }, valueRange = 0f..1000f, steps = 99)
                                    Text("Охлаждение после серии: " + cooldownSeconds.roundToInt() + " сек.")
                                    Slider(value = cooldownSeconds, onValueChange = { cooldownSeconds = it }, valueRange = 0f..600f, steps = 59)
                                    Text(
                                        "Приложение отправляет серию, ждёт подтверждения доставки от Telegram и делает паузу. " +
                                            "При ограничениях Telegram серия сама уменьшается, а при FLOOD_WAIT приложение ждёт и повторяет.",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                    SettingToggle("Сохранять порядок (от старых к новым)", preserveMessageOrder) { preserveMessageOrder = it }
                                    SettingToggle("Не уведомлять участников", disableNotifications) { disableNotifications = it }
                                    SettingToggle("Удалять подписи к медиа", removeCaptions) { removeCaptions = it }
                                }
                            }
                        }

                        Text(
                            "Приложение копирует только историю, доступную этому аккаунту, и не обходит ограничения Telegram. При FLOOD_WAIT отправка приостанавливается на срок, заданный сервером.",
                            style = MaterialTheme.typography.bodySmall,
                            color = textColor.copy(alpha = 0.65f)
                        )
                    }
                }
            }

            if (!showCopyScreen) {
                DialogOverlay(
                    theme.dialog, avatarBitmap, accentColor, surfaceColor,
                    Modifier
                        .align(if (theme.dialog.atTop) Alignment.TopCenter else Alignment.BottomCenter)
                        .systemBarsPadding()
                )
            }

            if (showCopyScreen) {
                BackHandler(enabled = true) { if (!running) showCopyScreen = false }
                val p = progress
                val copied = p?.copied ?: 0
                val skipped = p?.skipped ?: 0
                val eligible = p?.eligible ?: 0
                Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { } }) {
                    AppBackground(theme, bgBitmap)
                    ParticleLayer(theme.snow, null, snowActive)
                    ParticleLayer(theme.sprites, spriteImages, snowActive)
                    Column(
                        Modifier
                            .fillMaxSize()
                            .statusBarsPadding()
                            .navigationBarsPadding()
                            .verticalScroll(rememberScrollState())
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        DialogOverlay(theme.dialog, avatarBitmap, accentColor, surfaceColor)
                        if (running) {
                            Text(
                                if (paused) "⏸ Пауза" else "Идёт копирование",
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold
                            )
                            savedConfig?.let { Text(it.sourceChatTitle + " → " + it.destinationChatTitle) }
                            val scanning = p == null || p.phase == "Сканирование" || eligible == 0
                            ElevatedCard(colors = cardColors) {
                                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (scanning) {
                                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                    } else {
                                        LinearProgressIndicator(
                                            progress = { ((copied + skipped).toFloat() / eligible).coerceIn(0f, 1f) },
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                    Text(
                                        if (scanning) "Подготовка…" else ((copied + skipped) * 100L / eligible).toString() + "%",
                                        style = MaterialTheme.typography.headlineMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(p?.phase ?: "Запуск", style = MaterialTheme.typography.titleSmall)
                                    Text(p?.status ?: "Подготовка…", style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                StatTile((p?.scanned ?: 0).toString(), "просмотрено", Modifier.weight(1f))
                                StatTile(eligible.toString(), "подходит", Modifier.weight(1f))
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                StatTile(copied.toString(), "скопировано", Modifier.weight(1f))
                                StatTile(skipped.toString(), "пропущено", Modifier.weight(1f))
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedButton(
                                    onClick = {
                                        if (paused) {
                                            onResumeCopy()
                                            paused = false
                                        } else {
                                            onPauseCopy()
                                            paused = true
                                        }
                                    },
                                    modifier = Modifier.weight(1f).height(48.dp)
                                ) { Text(if (paused) "Продолжить" else "Пауза") }
                                Button(
                                    onClick = { showStopConfirm = true },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.error,
                                        contentColor = Color.White
                                    ),
                                    modifier = Modifier.weight(1f).height(48.dp)
                                ) { Text("Остановить") }
                            }
                            Text(
                                "Приложение можно свернуть: копирование идёт в фоне, в уведомлении есть кнопка «Остановить».",
                                style = MaterialTheme.typography.bodySmall,
                                color = textColor.copy(alpha = 0.7f)
                            )
                        } else {
                            val report = lastReport
                            if (report == null) {
                                Text("Отчёт", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                                Text(status)
                            } else {
                                val durationSeconds = ((report.finishedAtMillis - report.startedAtMillis).coerceAtLeast(0L) / 1000L)
                                Text(
                                    report.result,
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = if (report.result.startsWith("Ошибка")) MaterialTheme.colorScheme.error
                                    else MaterialTheme.colorScheme.primary
                                )
                                if (report.sourceTitle.isNotBlank() || report.destinationTitle.isNotBlank()) {
                                    Text(
                                        (report.sourceTitle.ifBlank { "Источник" }) + " → " +
                                            report.destinationTitle.ifBlank { "Назначение" }
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    StatTile(report.scanned.toString(), "просмотрено", Modifier.weight(1f))
                                    StatTile(report.eligible.toString(), "подходит", Modifier.weight(1f))
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    StatTile(report.copied.toString(), "скопировано", Modifier.weight(1f))
                                    StatTile(report.skipped.toString(), "не скопировано", Modifier.weight(1f))
                                }
                                ElevatedCard(colors = cardColors) {
                                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                        Text("Время: " + (durationSeconds / 60L) + " мин " + (durationSeconds % 60L) + " сек.")
                                        Text("Логических групп по 500: " + report.groupCount)
                                        Text("Запросов отправки: " + report.batchCount)
                                        if (report.notes.isNotBlank()) {
                                            Text("Подробности:\n" + report.notes)
                                        }
                                        Text(
                                            "Каждая группа отправляется несколькими запросами Telegram по 100 сообщений максимум.",
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                    }
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Button(
                                    onClick = { showCopyScreen = false },
                                    modifier = Modifier.weight(1f).height(48.dp)
                                ) { Text("Закрыть") }
                                if (savedTaskActive && savedConfig != null && connected) {
                                    OutlinedButton(
                                        onClick = { showCopyScreen = false; showResumeDialog = true },
                                        modifier = Modifier.weight(1f).height(48.dp)
                                    ) { Text("Продолжить") }
                                }
                            }
                        }
                    }
                }
            }
        }
      }
      }

        if (showConfirm) {
            AlertDialog(
                onDismissRequest = { showConfirm = false },
                title = { Text("Начать копирование?") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(confirmSummary())
                        SettingToggle(
                            "У меня есть разрешение копировать сообщения из выбранной группы",
                            permissionConfirmed
                        ) { permissionConfirmed = it }
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = { showConfirm = false; beginCopy() },
                        enabled = permissionConfirmed
                    ) { Text("Начать") }
                },
                dismissButton = { TextButton(onClick = { showConfirm = false }) { Text("Отмена") } }
            )
        }

        if (showStopConfirm) {
            AlertDialog(
                onDismissRequest = { showStopConfirm = false },
                title = { Text("Остановить копирование?") },
                text = { Text("Прогресс сохранится, позже можно продолжить с того же места.") },
                confirmButton = {
                    TextButton(onClick = {
                        showStopConfirm = false
                        onCancelCopy()
                        paused = false
                        status = "Остановка после текущего запроса…"
                    }) { Text("Остановить") }
                },
                dismissButton = { TextButton(onClick = { showStopConfirm = false }) { Text("Продолжить копирование") } }
            )
        }

        if (showSourceChats) {
            ChoiceDialog(
                title = "Исходная группа",
                options = chats.map { it.id to it.displayTitle },
                onChoose = { id ->
                    showSourceChats = false
                    resolvedFrom = null
                    resolvedTo = null
                    chooseSource(chats.firstOrNull { it.id == id }, 0)
                },
                onDismiss = { showSourceChats = false }
            )
        }

        if (showDestinationChats) {
            ChoiceDialog(
                title = "Группа назначения",
                options = chats.map { it.id to it.displayTitle },
                onChoose = { id ->
                    showDestinationChats = false
                    val selected = chats.firstOrNull { it.id == id }
                    destinationChat = selected
                    destinationTopics = emptyList()
                    destinationTopicId = 0
                    destinationTopicsLoading = selected?.isForum == true
                    if (selected != null) {
                        onLoadTopics(selected, { values ->
                            if (destinationChat?.id == selected.id) {
                                destinationTopics = values
                                destinationTopicId = values.firstOrNull { it.id == 1 }?.id
                                    ?: values.firstOrNull()?.id ?: 0
                                destinationTopicsLoading = false
                            }
                        }, { error ->
                            if (destinationChat?.id == selected.id) {
                                destinationTopics = emptyList()
                                destinationTopicsLoading = false
                                status = "Темы назначения не загружены: " + error
                            }
                        })
                    }
                },
                onDismiss = { showDestinationChats = false }
            )
        }

        if (showSourceTopics && sourceChat != null) {
            val options = listOf(0L to "Все темы супергруппы") +
                sourceTopics.map { it.id.toLong() to it.title }
            ChoiceDialog(
                title = "Исходный раздел",
                options = options,
                onChoose = { id ->
                    sourceTopicId = id.toInt()
                    resolvedFrom = null
                    resolvedTo = null
                    showSourceTopics = false
                },
                onDismiss = { showSourceTopics = false }
            )
        }

        if (showDestinationTopics && destinationChat != null) {
            ChoiceDialog(
                title = "Тема назначения",
                options = destinationTopics.map { it.id.toLong() to it.title },
                onChoose = { id ->
                    destinationTopicId = id.toInt()
                    showDestinationTopics = false
                },
                onDismiss = { showDestinationTopics = false }
            )
        }

        if (showResumeDialog && savedConfig != null) {
            val hasUnconfirmed = onHasUnconfirmedBatch()
            AlertDialog(
                onDismissRequest = { showResumeDialog = false },
                title = { Text("Продолжить копирование?") },
                text = {
                    Text(
                        if (hasUnconfirmed) {
                            "Во время предыдущего запуска запрос мог дойти до Telegram, но приложение не успело сохранить ответ. Проверь группу назначения на наличие последней пачки. Повтор может создать дубликаты."
                        } else {
                            "Продолжить с последней сохранённой контрольной точки?"
                        }
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            val config = savedConfig
                            showResumeDialog = false
                            if (config != null) {
                                running = true
                                paused = false
                                onStartCopy(
                                    config, false, hasUnconfirmed,
                                    handleProgress, handleDone, handleError
                                )
                            }
                        }
                    ) { Text("Продолжить") }
                },
                dismissButton = {
                    TextButton(onClick = { showResumeDialog = false }) { Text("Отмена") }
                }
            )
        }
    }
}

@Composable
private fun SettingToggle(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
    ) {
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
        Text(label, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun ChoiceDialog(
    title: String,
    options: List<Pair<Long, String>>,
    onChoose: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(
                Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                options.forEach { option ->
                    TextButton(
                        onClick = { onChoose(option.first) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(option.second, modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Закрыть") }
        }
    )
}
