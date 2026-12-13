package app.telegrammigrator

import android.content.Context
import io.github.tdlibandroid.ktx.TdClient
import io.github.tdlibandroid.ktx.TdException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import org.drinkless.tdlib.TdApi
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneId

internal data class ChatOption(
    val id: Long,
    val title: String,
    val isForum: Boolean,
    val isChannel: Boolean = false
) {
    val displayTitle: String
        get() = (if (isChannel) "📢 " else if (isForum) "🗂 " else "👥 ") + title
}
internal data class TopicOption(val id: Int, val title: String)

internal data class CopyConfig(
    val sourceChatId: Long,
    val sourceChatTitle: String,
    val sourceIsForum: Boolean,
    val sourceTopicId: Int,
    val sourceTopicIds: List<Int>,
    val sourceTopicTitle: String,
    val destinationChatId: Long,
    val destinationChatTitle: String,
    val destinationTopicId: Int,
    val destinationTopicTitle: String,
    val dateFrom: String,
    val dateTo: String,
    val copyText: Boolean,
    val copyPhotos: Boolean,
    val copyVideos: Boolean,
    val copyDocuments: Boolean,
    val copyAudio: Boolean,
    val copyStickers: Boolean,
    val copyOther: Boolean,
    val removeCaptions: Boolean,
    val preserveMessageOrder: Boolean,
    val disableNotifications: Boolean,
    val batchSize: Int,
    val delaySeconds: Int
) {
    fun toJson(): String {
        val ids = JSONArray()
        sourceTopicIds.forEach { ids.put(it) }
        return JSONObject()
            .put("sourceChatId", sourceChatId)
            .put("sourceChatTitle", sourceChatTitle)
            .put("sourceIsForum", sourceIsForum)
            .put("sourceTopicId", sourceTopicId)
            .put("sourceTopicIds", ids)
            .put("sourceTopicTitle", sourceTopicTitle)
            .put("destinationChatId", destinationChatId)
            .put("destinationChatTitle", destinationChatTitle)
            .put("destinationTopicId", destinationTopicId)
            .put("destinationTopicTitle", destinationTopicTitle)
            .put("dateFrom", dateFrom)
            .put("dateTo", dateTo)
            .put("copyText", copyText)
            .put("copyPhotos", copyPhotos)
            .put("copyVideos", copyVideos)
            .put("copyDocuments", copyDocuments)
            .put("copyAudio", copyAudio)
            .put("copyStickers", copyStickers)
            .put("copyOther", copyOther)
            .put("removeCaptions", removeCaptions)
            .put("preserveMessageOrder", preserveMessageOrder)
            .put("disableNotifications", disableNotifications)
            .put("batchSize", batchSize)
            .put("delaySeconds", delaySeconds)
            .toString()
    }

    companion object {
        fun fromJson(value: String): CopyConfig? = try {
            val j = JSONObject(value)
            val ids = j.optJSONArray("sourceTopicIds") ?: JSONArray()
            CopyConfig(
                sourceChatId = j.getLong("sourceChatId"),
                sourceChatTitle = j.optString("sourceChatTitle"),
                sourceIsForum = j.optBoolean("sourceIsForum"),
                sourceTopicId = j.optInt("sourceTopicId"),
                sourceTopicIds = (0 until ids.length()).map { ids.getInt(it) },
                sourceTopicTitle = j.optString("sourceTopicTitle"),
                destinationChatId = j.getLong("destinationChatId"),
                destinationChatTitle = j.optString("destinationChatTitle"),
                destinationTopicId = j.optInt("destinationTopicId"),
                destinationTopicTitle = j.optString("destinationTopicTitle"),
                dateFrom = j.optString("dateFrom"),
                dateTo = j.optString("dateTo"),
                copyText = j.optBoolean("copyText", true),
                copyPhotos = j.optBoolean("copyPhotos", true),
                copyVideos = j.optBoolean("copyVideos", true),
                copyDocuments = j.optBoolean("copyDocuments", true),
                copyAudio = j.optBoolean("copyAudio", true),
                copyStickers = j.optBoolean("copyStickers", true),
                copyOther = j.optBoolean("copyOther", true),
                removeCaptions = j.optBoolean("removeCaptions"),
                preserveMessageOrder = j.optBoolean("preserveMessageOrder", true),
                disableNotifications = j.optBoolean("disableNotifications", true),
                batchSize = j.optInt("batchSize", 50).coerceIn(1, 100),
                delaySeconds = j.optInt("delaySeconds", 1).coerceIn(0, 60)
            )
        } catch (_: Exception) {
            null
        }
    }
}

internal data class CopyProgress(
    val phase: String,
    val scanned: Int,
    val eligible: Int,
    val copied: Int,
    val skipped: Int,
    val status: String
)

internal data class CopySummary(
    val eligible: Int,
    val copied: Int,
    val skipped: Int,
    val scanned: Int = 0,
    val groupCount: Int = 0,
    val batchCount: Int = 0,
    val startedAtMillis: Long = 0L,
    val finishedAtMillis: Long = 0L,
    val sourceTitle: String = "",
    val destinationTitle: String = "",
    val result: String = "Завершено"
) {
    fun toJson(): String = JSONObject()
        .put("eligible", eligible)
        .put("copied", copied)
        .put("skipped", skipped)
        .put("scanned", scanned)
        .put("groupCount", groupCount)
        .put("batchCount", batchCount)
        .put("startedAtMillis", startedAtMillis)
        .put("finishedAtMillis", finishedAtMillis)
        .put("sourceTitle", sourceTitle)
        .put("destinationTitle", destinationTitle)
        .put("result", result)
        .toString()

    companion object {
        fun fromJson(value: String): CopySummary? = try {
            val json = JSONObject(value)
            CopySummary(
                eligible = json.optInt("eligible"),
                copied = json.optInt("copied"),
                skipped = json.optInt("skipped"),
                scanned = json.optInt("scanned"),
                groupCount = json.optInt("groupCount"),
                batchCount = json.optInt("batchCount"),
                startedAtMillis = json.optLong("startedAtMillis"),
                finishedAtMillis = json.optLong("finishedAtMillis"),
                sourceTitle = json.optString("sourceTitle"),
                destinationTitle = json.optString("destinationTitle"),
                result = json.optString("result", "Неизвестно")
            )
        } catch (_: Exception) {
            null
        }
    }
}

internal class CopyControl {
    @Volatile private var paused = false
    @Volatile private var cancelled = false
    @Volatile private var gate = CompletableDeferred<Unit>().apply { complete(Unit) }

    @Synchronized
    fun pause() {
        if (!paused && !cancelled) {
            paused = true
            gate = CompletableDeferred()
        }
    }

    @Synchronized
    fun resume() {
        paused = false
        gate.complete(Unit)
    }

    @Synchronized
    fun cancel() {
        cancelled = true
        paused = false
        gate.complete(Unit)
    }

    suspend fun checkpoint() {
        while (true) {
            if (cancelled) throw CancellationException("Копирование остановлено")
            val currentGate = synchronized(this) { gate }
            currentGate.await()
            if (cancelled) throw CancellationException("Копирование остановлено")
            if (!paused) return
        }
    }
}

internal class CopyCheckpointStore(context: Context) {
    private val prefs = context.getSharedPreferences("telegram_copy_checkpoint", Context.MODE_PRIVATE)
    private val reportPrefs = context.getSharedPreferences("telegram_copy_report", Context.MODE_PRIVATE)

    fun loadLastReport(): CopySummary? =
        reportPrefs.getString("last_report", null)?.let(CopySummary::fromJson)

    fun saveLastReport(report: CopySummary) {
        check(reportPrefs.edit().putString("last_report", report.toJson()).commit()) {
            "Не удалось сохранить итоговый отчёт"
        }
    }

    fun loadConfig(): CopyConfig? = prefs.getString("config", null)?.let(CopyConfig::fromJson)
    fun hasActiveJob(): Boolean = loadConfig() != null && !prefs.getBoolean("complete", false)
    fun isComplete(): Boolean = prefs.getBoolean("complete", false)
    fun hasUnconfirmedBatch(): Boolean = prefs.getLong("inflightFirst", 0L) != 0L
    fun unconfirmedRange(): Pair<Long, Long>? {
        val first = prefs.getLong("inflightFirst", 0L)
        val last = prefs.getLong("inflightLast", 0L)
        return if (first > 0L && last >= first) first to last else null
    }
    fun lastCopiedMessageId(): Long = prefs.getLong("lastCopiedMessageId", 0L)
    fun copiedCount(): Int = prefs.getInt("copiedCount", 0)
    fun skippedCount(): Int = prefs.getInt("skippedCount", 0)

    fun startNew(config: CopyConfig) {
        check(
            prefs.edit()
                .putString("config", config.toJson())
                .putLong("lastCopiedMessageId", if (config.preserveMessageOrder) 0L else Long.MAX_VALUE)
                .putInt("copiedCount", 0)
                .putInt("skippedCount", 0)
                .putLong("inflightFirst", 0L)
                .putLong("inflightLast", 0L)
                .putBoolean("complete", false)
                .commit()
        ) { "Не удалось сохранить параметры задачи" }
    }

    fun markBatchStarted(firstId: Long, lastId: Long) {
        check(
            prefs.edit()
                .putLong("inflightFirst", firstId)
                .putLong("inflightLast", lastId)
                .commit()
        ) { "Не удалось сохранить контрольную точку перед отправкой" }
    }

    fun clearUnconfirmedBatch() {
        prefs.edit().putLong("inflightFirst", 0L).putLong("inflightLast", 0L).commit()
    }

    fun markBatchCompleted(lastId: Long, copied: Int, skipped: Int) {
        val currentCursor = lastCopiedMessageId()
        val preserveOrder = loadConfig()?.preserveMessageOrder != false
        val nextCursor = if (preserveOrder) {
            maxOf(currentCursor, lastId)
        } else {
            minOf(currentCursor, lastId)
        }
        check(
            prefs.edit()
                .putLong("lastCopiedMessageId", nextCursor)
                .putInt("copiedCount", copiedCount() + copied)
                .putInt("skippedCount", skippedCount() + skipped)
                .putLong("inflightFirst", 0L)
                .putLong("inflightLast", 0L)
                .commit()
        ) { "Не удалось сохранить прогресс после отправки" }
    }

    fun markComplete() {
        prefs.edit().putBoolean("complete", true).commit()
    }

    fun clear() {
        prefs.edit().clear().commit()
    }
}

internal class CopyEngine(
    private val client: TdClient,
    private val checkpoint: CopyCheckpointStore
) {
    private companion object {
        // Logical reporting groups. Each Telegram request still respects the API limit of 100.
        const val LOGICAL_GROUP_SIZE = 500
    }

    private data class MessageRef(val id: Long, val albumId: Long)

    suspend fun run(
        config: CopyConfig,
        resetProgress: Boolean,
        allowRetryOfUnconfirmedBatch: Boolean,
        control: CopyControl,
        onProgress: suspend (CopyProgress) -> Unit
    ): CopySummary {
        val startedAt = System.currentTimeMillis()
        var scannedNow = 0
        var eligibleNow = 0
        var copiedNow = 0
        var skippedNow = 0
        var batchCount = 0
        var groupsCount = 0
        var copiedBefore = checkpoint.copiedCount()
        var skippedBefore = checkpoint.skippedCount()

        fun makeSummary(result: String): CopySummary = CopySummary(
            eligible = eligibleNow,
            copied = copiedBefore + copiedNow,
            skipped = skippedBefore + skippedNow,
            scanned = scannedNow,
            groupCount = groupsCount,
            batchCount = batchCount,
            startedAtMillis = startedAt,
            finishedAtMillis = System.currentTimeMillis(),
            sourceTitle = config.sourceChatTitle,
            destinationTitle = config.destinationChatTitle,
            result = result
        )

        try {
            validateConfig(config)

            if (resetProgress) {
                checkpoint.startNew(config)
            } else {
                require(checkpoint.loadConfig()?.toJson() == config.toJson()) {
                    "Сохранённая задача не совпадает с настройками. Начни новую задачу."
                }
                if (checkpoint.hasUnconfirmedBatch()) {
                    require(allowRetryOfUnconfirmedBatch) {
                        "Предыдущая пачка могла отправиться до закрытия приложения. Проверь назначение и отдельно подтверди повтор."
                    }
                    checkpoint.clearUnconfirmedBatch()
                }
            }

            copiedBefore = checkpoint.copiedCount()
            skippedBefore = checkpoint.skippedCount()

            val candidates = scanHistory(
                config,
                checkpoint.lastCopiedMessageId(),
                control
            ) { value ->
                scannedNow = value.scanned
                eligibleNow = value.eligible
                onProgress(value)
            }

            eligibleNow = candidates.size
            if (candidates.isEmpty()) {
                checkpoint.markComplete()
                val summary = makeSummary("Завершено")
                checkpoint.saveLastReport(summary)
                onProgress(
                    CopyProgress(
                        "Готово", scannedNow, eligibleNow,
                        summary.copied, summary.skipped,
                        "Новых подходящих сообщений нет"
                    )
                )
                return summary
            }

            groupsCount = (candidates.size + LOGICAL_GROUP_SIZE - 1) / LOGICAL_GROUP_SIZE
            var index = 0
            var copiedNowLocal: Int
            while (index < candidates.size) {
                control.checkpoint()

                val groupIndex = index / LOGICAL_GROUP_SIZE
                val groupStart = groupIndex * LOGICAL_GROUP_SIZE
                val groupEnd = minOf(groupStart + LOGICAL_GROUP_SIZE, candidates.size)
                val groupItems = candidates.subList(groupStart, groupEnd)
                val batchEndInGroup = chooseBatchEnd(
                    groupItems,
                    index - groupStart,
                    minOf(config.batchSize, groupEnd - index)
                )
                val end = groupStart + batchEndInGroup
                val batch = candidates.subList(index, end)
                val ids = batch.map { it.id }
                val firstId = ids.first()
                val lastId = ids.last()
                checkpoint.markBatchStarted(firstId, lastId)
                batchCount++

                val request = TdApi.ForwardMessages().apply {
                    chatId = config.destinationChatId
                    topicId = if (config.destinationTopicId > 0) {
                        TdApi.MessageTopicForum(config.destinationTopicId)
                    } else {
                        null
                    }
                    fromChatId = config.sourceChatId
                    messageIds = ids.toLongArray()
                    options = TdApi.MessageSendOptions().apply {
                        disableNotification = config.disableNotifications
                    }
                    sendCopy = true
                    removeCaption = config.removeCaptions
                }

                val result = sendRespectingFloodWait(
                    request = request,
                    control = control,
                    scanned = scannedNow,
                    eligible = candidates.size,
                    copied = copiedBefore + copiedNow,
                    skipped = skippedBefore + skippedNow,
                    onProgress = onProgress
                )

                // TDLib returns null placeholders for messages Telegram refused to copy.
                val accepted = result.messages.count { it != null }.coerceAtMost(ids.size)
                val rejected = (ids.size - accepted).coerceAtLeast(0)
                checkpoint.markBatchCompleted(lastId, accepted, rejected)
                copiedNow += accepted
                skippedNow += rejected
                index = end

                val processedInGroup = index - groupStart
                onProgress(
                    CopyProgress(
                        "Копирование",
                        scannedNow,
                        candidates.size,
                        copiedBefore + copiedNow,
                        skippedBefore + skippedNow,
                        "Группа ${groupIndex + 1}/${groupsCount}: обработано ${processedInGroup} из ${groupEnd - groupStart}; всего ${index} из ${candidates.size}"
                    )
                )

                if (index < candidates.size && config.delaySeconds > 0) {
                    delay(config.delaySeconds * 1_000L)
                }
            }

            checkpoint.markComplete()
            val summary = makeSummary("Завершено")
            checkpoint.saveLastReport(summary)
            onProgress(
                CopyProgress(
                    "Готово",
                    scannedNow,
                    candidates.size,
                    summary.copied,
                    summary.skipped,
                    "Задача завершена"
                )
            )
            return summary
        } catch (cancelled: CancellationException) {
            runCatching { checkpoint.saveLastReport(makeSummary("Остановлено: задача прервана")) }
            throw cancelled
        } catch (error: Exception) {
            runCatching {
                checkpoint.saveLastReport(
                    makeSummary("Ошибка: ${error.message ?: error.javaClass.simpleName}")
                )
            }
            throw error
        }
    }

    private suspend fun scanHistory(
        config: CopyConfig,
        lastCopiedId: Long,
        control: CopyControl,
        onProgress: suspend (CopyProgress) -> Unit
    ): List<MessageRef> {
        val fromDate = dateBoundary(config.dateFrom, false)
        val toDateExclusive = dateBoundary(config.dateTo, true)
        val topicIds = when {
            !config.sourceIsForum -> listOf(0)
            config.sourceTopicId > 0 -> listOf(config.sourceTopicId)
            else -> config.sourceTopicIds
        }
        require(topicIds.isNotEmpty()) { "Не загружен список тем исходной супергруппы" }

        val found = ArrayList<MessageRef>()
        val seen = HashSet<Long>()
        var scanned = 0

        for (topicId in topicIds) {
            var cursor = 0L
            while (true) {
                control.checkpoint()
                val historyRequest: TdApi.Function<TdApi.Messages> = if (topicId > 0) {
                    TdApi.GetForumTopicHistory().apply {
                        chatId = config.sourceChatId
                        forumTopicId = topicId
                        fromMessageId = cursor
                        offset = 0
                        limit = 100
                    }
                } else {
                    TdApi.GetChatHistory().apply {
                        chatId = config.sourceChatId
                        fromMessageId = cursor
                        offset = 0
                        limit = 100
                        onlyLocal = false
                    }
                }
                val page: TdApi.Messages = sendRespectingFloodWait(
                    request = historyRequest,
                    control = control,
                    scanned = scanned,
                    eligible = found.size,
                    copied = checkpoint.copiedCount(),
                    skipped = checkpoint.skippedCount(),
                    onProgress = onProgress
                )

                val messages = page.messages
                if (messages.isEmpty()) break
                val minId = messages.minOf { it.id }

                for (message in messages) {
                    scanned++
                    val alreadyPassed = if (config.preserveMessageOrder) {
                        message.id <= lastCopiedId
                    } else {
                        message.id >= lastCopiedId
                    }
                    if (alreadyPassed || !seen.add(message.id)) continue
                    if (fromDate != null && message.date.toLong() < fromDate) continue
                    if (toDateExclusive != null && message.date.toLong() >= toDateExclusive) continue
                    if (!isSelectedContent(message.content, config)) continue
                    found.add(MessageRef(message.id, message.mediaAlbumId))
                }

                onProgress(
                    CopyProgress(
                        "Сканирование", scanned, found.size,
                        checkpoint.copiedCount(), checkpoint.skippedCount(),
                        "Просмотрено " + scanned + " сообщений; подходит " + found.size
                    )
                )

                // TDLib may return fewer than 100 messages even when older history exists.
                // Continue until the history is empty or the cursor stops moving.
                if (minId <= 0L || (cursor != 0L && minId >= cursor)) break
                cursor = minId
            }
        }

        if (config.preserveMessageOrder) {
            found.sortBy { it.id }
        } else {
            found.sortByDescending { it.id }
        }
        return found
    }

    private suspend fun <T : TdApi.Object> sendRespectingFloodWait(
        request: TdApi.Function<T>,
        control: CopyControl,
        scanned: Int,
        eligible: Int,
        copied: Int,
        skipped: Int,
        onProgress: suspend (CopyProgress) -> Unit
    ): T {
        while (true) {
            control.checkpoint()
            try {
                return client.send(request)
            } catch (error: TdException) {
                val seconds = parseFloodWait(error)
                    ?: throw error
                val until = System.currentTimeMillis() + seconds * 1_000L
                while (System.currentTimeMillis() < until) {
                    control.checkpoint()
                    val remaining = ((until - System.currentTimeMillis()).coerceAtLeast(0L) + 999L) / 1_000L
                    onProgress(
                        CopyProgress(
                            "Ожидание Telegram", scanned, eligible, copied, skipped,
                            "Telegram ограничил частоту запросов. Пауза: " + remaining + " сек."
                        )
                    )
                    delay(minOf(1_000L, (until - System.currentTimeMillis()).coerceAtLeast(1L)))
                }
            }
        }
    }

    private fun parseFloodWait(error: TdException): Long? {
        val message = error.message ?: ""
        val match = Regex("(?:FLOOD_WAIT_|retry after )(\\d+)", RegexOption.IGNORE_CASE).find(message)
        val parsed = match?.groupValues?.getOrNull(1)?.toLongOrNull()
        return when {
            parsed != null && parsed > 0L -> parsed
            error.isFloodWait && error.floodWaitSeconds > 0L -> error.floodWaitSeconds
            else -> null
        }
    }

    private fun chooseBatchEnd(items: List<MessageRef>, start: Int, requestedSize: Int): Int {
        var end = minOf(start + requestedSize.coerceIn(1, 100), items.size)
        if (end < items.size) {
            val albumId = items[end - 1].albumId
            if (albumId != 0L && items[end].albumId == albumId) {
                var albumStart = end - 1
                while (albumStart > start && items[albumStart - 1].albumId == albumId) {
                    albumStart--
                }

                var albumEnd = end
                while (albumEnd < items.size && items[albumEnd].albumId == albumId) {
                    albumEnd++
                }

                if (albumStart > start) {
                    end = albumStart
                } else if (albumEnd - start <= 100) {
                    end = albumEnd
                }
            }
        }
        return maxOf(start + 1, end)
    }

    private fun isSelectedContent(content: TdApi.MessageContent, config: CopyConfig): Boolean = when (content) {
        is TdApi.MessageText -> config.copyText
        is TdApi.MessagePhoto -> config.copyPhotos
        is TdApi.MessageVideo -> config.copyVideos
        is TdApi.MessageVideoNote -> config.copyVideos
        // Videos sent "as file" arrive as MessageDocument, not MessageVideo.
        is TdApi.MessageDocument -> if (isVideoDocument(content)) config.copyVideos else config.copyDocuments
        is TdApi.MessageAudio -> config.copyAudio
        is TdApi.MessageVoiceNote -> config.copyAudio
        is TdApi.MessageAnimation -> config.copyStickers
        is TdApi.MessageSticker -> config.copyStickers
        else -> config.copyOther
    }

    private fun isVideoDocument(content: TdApi.MessageDocument): Boolean {
        val document = content.document
        return document.mimeType.startsWith("video/", ignoreCase = true)
    }

    private fun dateBoundary(value: String, exclusiveEnd: Boolean): Long? {
        if (value.isBlank()) return null
        val day = LocalDate.parse(value)
        val boundary = if (exclusiveEnd) day.plusDays(1) else day
        return boundary.atStartOfDay(ZoneId.systemDefault()).toEpochSecond()
    }

    private fun validateConfig(config: CopyConfig) {
        require(config.sourceChatId != 0L && config.destinationChatId != 0L) {
            "Выбери исходный и целевой чат"
        }
        require(config.sourceChatId != config.destinationChatId) {
            "Выбери другую группу назначения. Копирование в ту же группу запрещено, чтобы не создавать дубликаты."
        }
        require(config.batchSize in 1..100) { "Размер пачки должен быть от 1 до 100" }
        require(config.delaySeconds in 0..60) { "Пауза между пачками должна быть от 0 до 60 секунд" }
        require(
            config.copyText || config.copyPhotos || config.copyVideos || config.copyDocuments ||
                config.copyAudio || config.copyStickers || config.copyOther
        ) { "Включи хотя бы один тип сообщений" }
        if (config.dateFrom.isNotBlank()) LocalDate.parse(config.dateFrom)
        if (config.dateTo.isNotBlank()) LocalDate.parse(config.dateTo)
        if (config.dateFrom.isNotBlank() && config.dateTo.isNotBlank()) {
            require(!LocalDate.parse(config.dateTo).isBefore(LocalDate.parse(config.dateFrom))) {
                "Конечная дата раньше начальной"
            }
        }
    }
}
