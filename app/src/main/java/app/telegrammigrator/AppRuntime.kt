package app.telegrammigrator

import io.github.tdlibandroid.ktx.TdClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob

/**
 * Process-wide state. The copy job and the TDLib client must NOT live in the Activity:
 * when Android recreates or destroys the Activity (rotation, theme change, swipe from recents)
 * the old code cancelled the job ("Остановлено: задача прервана").
 * The UI simply re-attaches to this object.
 */
internal object AppRuntime {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Volatile var client: TdClient? = null
    @Volatile var ready = false
    @Volatile var apiId = 0
    @Volatile var chats: List<ChatOption> = emptyList()

    @Volatile var control: CopyControl? = null
    @Volatile var job: Job? = null
    @Volatile var paused = false
    @Volatile var lastProgress: CopyProgress? = null

    // Callbacks of the currently attached UI (replaced every time the UI attaches).
    @Volatile var stateSink: ((String) -> Unit)? = null
    @Volatile var chatsSink: ((List<ChatOption>) -> Unit)? = null
    @Volatile var progressSink: ((CopyProgress) -> Unit)? = null
    @Volatile var doneSink: ((CopySummary) -> Unit)? = null
    @Volatile var errorSink: ((String) -> Unit)? = null

    val isCopying: Boolean get() = job?.isActive == true
}

/** A resolved t.me message link. [topicId] is null when the link carries no topic. */
internal data class LinkInfo(val chatId: Long, val topicId: Int?, val messageId: Long, val date: Int)
