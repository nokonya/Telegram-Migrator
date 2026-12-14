package app.telegrammigrator

import android.content.Context
import io.github.tdlibandroid.ktx.TdClient
import io.github.tdlibandroid.ktx.TdException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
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
    val delaySeconds: Int,
    val burstLimit: Int,
    val cooldownSeconds: Int,
    val rangeFromId: Long = 0L,
    val rangeToId: Long = 0L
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
            .put("burstLimit", burstLimit)
            .put("cooldownSeconds", cooldownSeconds)
            .put("rangeFromId", rangeFromId)
            .put("rangeToId", rangeToId)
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
                delaySeconds = j.optInt("delaySeconds", 1).coerceIn(0, 60),
                burstLimit = j.optInt("burstLimit", 200).coerceIn(0, 5000),
                cooldownSeconds = j.optInt("cooldownSeconds", 60).coerceIn(0, 3600),
                rangeFromId = j.optLong("rangeFromId", 0L),
                rangeToId = j.optLong("rangeToId", 0L)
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
    val result: String = "Завершено",
    val notes: String = ""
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
        .put("notes", notes)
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
                result = json.optString("result", "Неизвестно"),
                notes = json.optString("notes")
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

internal sealed class SendState {
    object Ok : SendState()
    class Failed(val error: TdApi.Error) : SendState()
}

/**
 * TDLib's forwardMessages only QUEUES messages and returns instantly with temporary ids.
 * The real result arrives later as updateMessageSendSucceeded / updateMessageSendFailed.
 * The old engine ignored them, so it reported "copied" for messages that were still queued
 * (or silently failed). This tracker lets the engine wait for the real delivery result.
 */
internal object SendTracker {
    private val states = ConcurrentHashMap<Long, SendState>()
    private val seen = AtomicLong(0)

    fun updatesSeen(): Long = seen.get()

    fun onUpdate(update: Any?) {
        when (update) {
            is TdApi.UpdateMessageSendSucceeded -> {
                states[update.oldMessageId] = SendState.Ok
                seen.incrementAndGet()
            }
            is TdApi.UpdateMessageSendFailed -> {
                states[update.oldMessageId] = SendState.Failed(update.error)
                seen.incrementAndGet()
            }
            else -> Unit
        }
    }

    fun take(id: Long): SendState? = states.remove(id)
}

internal class CopyEngine(
    private val client: TdClient,
    private val checkpoint: CopyCheckpointStore
) {
    private companion object {
        // Logical reporting groups. Each Telegram request still respects the API limit of 100.
        const val LOGICAL_GROUP_SIZE = 500
        const val MAX_RETRIES = 6
        val RETRY_AFTER = Regex("(?:FLOOD_WAIT_|SLOWMODE_WAIT_|retry after )(\\d+)", RegexOption.IGNORE_CASE)
    }

    private data class MessageRef(val id: Long, val albumId: Long)

    private class BatchOutcome {
        var accepted = 0
        var rejected = 0
        var throttledSeconds = 0L
        fun merge(o: BatchOutcome) {
            accepted += o.accepted
            rejected += o.rejected
            throttledSeconds = maxOf(throttledSeconds, o.throttledSeconds)
        }
    }

    private val notes = LinkedHashMap<String, Int>()
    private fun note(reason: String, count: Int = 1) {
        notes[reason] = (notes[reason] ?: 0) + count
    }

    suspend fun run(
        config: CopyConfig,
        resetProgress: Boolean,
        allowRetryOfUnconfirmedBatch: Boolean,
        control: CopyControl,
        onProgress: suspend (CopyProgress) -> Unit
    ): CopySummary {
        val startedAt = System.currentTimeMillis()
        notes.clear()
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
            result = result,
            notes = notes.entries.joinToString("\n") { it.key + ": " + it.value }
        )

        suspend fun report(phase: String, text: String) {
            onProgress(
                CopyProgress(
                    phase, scannedNow, eligibleNow,
                    copiedBefore + copiedNow, skippedBefore + skippedNow, text
                )
            )
        }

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
                control,
                { phase, text -> report(phase, text) }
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
                report("Готово", "Новых подходящих сообщений нет")
                return summary
            }

            groupsCount = (candidates.size + LOGICAL_GROUP_SIZE - 1) / LOGICAL_GROUP_SIZE

            // Burst control: send up to `burstLimit` messages, then cool down.
            val configuredBurst = if (config.burstLimit > 0) config.burstLimit else Int.MAX_VALUE
            var effectiveBurst = configuredBurst
            var sentInBurst = 0

            var index = 0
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

                val outcome = sendBatchConfirmed(config, ids, control, true) { phase, text ->
                    report(phase, text)
                }

                checkpoint.markBatchCompleted(lastId, outcome.accepted, outcome.rejected)
                copiedNow += outcome.accepted
                skippedNow += outcome.rejected
                index = end
                sentInBurst += ids.size

                if (outcome.throttledSeconds > 0L) {
                    // Telegram pushed back: shrink the burst so the next ones stay under the limit.
                    effectiveBurst = maxOf(20, minOf(effectiveBurst, sentInBurst) * 6 / 10)
                }

                val burstText = if (effectiveBurst == Int.MAX_VALUE) "без лимита серии"
                else "серия $sentInBurst/$effectiveBurst"
                report(
                    "Копирование",
                    "Группа ${groupIndex + 1}/$groupsCount: всего $index из ${candidates.size} · $burstText"
                )

                if (index < candidates.size) {
                    if (sentInBurst >= effectiveBurst) {
                        sentInBurst = 0
                        if (config.cooldownSeconds > 0) {
                            countdown(
                                config.cooldownSeconds.toLong(), control, "Пауза между сериями",
                                { left -> "Отправлено $index из ${candidates.size}. Охлаждение: $left сек." },
                                { phase, text -> report(phase, text) }
                            )
                        }
                        if (effectiveBurst < configuredBurst) {
                            effectiveBurst = minOf(configuredBurst, effectiveBurst + 20)
                        }
                    } else if (config.delaySeconds > 0) {
                        countdown(
                            config.delaySeconds.toLong(), control, "Копирование",
                            { left -> "Пауза между пачками: $left сек." },
                            { phase, text -> report(phase, text) }
                        )
                    }
                }
            }

            checkpoint.markComplete()
            val summary = makeSummary("Завершено")
            checkpoint.saveLastReport(summary)
            report("Готово", "Задача завершена")
            return summary
        } catch (cancelled: CancellationException) {
            copiedBefore = checkpoint.copiedCount(); copiedNow = 0
            skippedBefore = checkpoint.skippedCount(); skippedNow = 0
            runCatching { checkpoint.saveLastReport(makeSummary("Остановлено: задача прервана")) }
            throw cancelled
        } catch (error: Exception) {
            copiedBefore = checkpoint.copiedCount(); copiedNow = 0
            skippedBefore = checkpoint.skippedCount(); skippedNow = 0
            runCatching {
                checkpoint.saveLastReport(
                    makeSummary("Ошибка: ${error.message ?: error.javaClass.simpleName}")
                )
            }
            throw error
        }
    }

    // ------------------------------------------------------------------ history scan

    private suspend fun scanHistory(
        config: CopyConfig,
        lastCopiedId: Long,
        control: CopyControl,
        report: suspend (String, String) -> Unit,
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

        val rangeFrom = config.rangeFromId
        val rangeTo = config.rangeToId
        val found = ArrayList<MessageRef>()
        val taken = HashSet<Long>()
        var scanned = 0

        for (topicId in topicIds) {
            // With an upper bound start right at it (inclusive); history is read newest-first.
            var cursor = if (rangeTo > 0L) rangeTo else 0L
            var emptyPages = 0
            val visited = HashSet<Long>()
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
                val page: TdApi.Messages = sendRespectingFloodWait(historyRequest, control, report)
                val messages = page.messages

                // TDLib may return an empty page or only the cursor message while the history
                // is still being loaded. Only several consecutive "nothing new" pages mean the end.
                val fresh = messages.filter { visited.add(it.id) }
                if (fresh.isEmpty()) {
                    emptyPages++
                    if (emptyPages > 3) break
                    delay(1_000L * emptyPages)
                    continue
                }
                emptyPages = 0

                for (message in fresh) {
                    scanned++
                    val alreadyPassed = if (config.preserveMessageOrder) {
                        message.id <= lastCopiedId
                    } else {
                        message.id >= lastCopiedId
                    }
                    if (alreadyPassed || !taken.add(message.id)) continue
                    if (rangeFrom > 0L && message.id < rangeFrom) continue
                    if (rangeTo > 0L && message.id > rangeTo) continue
                    if (fromDate != null && message.date.toLong() < fromDate) continue
                    if (toDateExclusive != null && message.date.toLong() >= toDateExclusive) continue
                    if (!isSelectedContent(message.content, config)) continue
                    found.add(MessageRef(message.id, message.mediaAlbumId))
                }

                onProgress(
                    CopyProgress(
                        "Сканирование", scanned, found.size,
                        checkpoint.copiedCount(), checkpoint.skippedCount(),
                        "Просмотрено $scanned сообщений; подходит ${found.size}"
                    )
                )

                val minId = messages.minOf { it.id }
                if (minId <= 1L) break
                // Reached the first message of the requested range: everything older is out of range.
                if (rangeFrom > 0L && minId <= rangeFrom) break
                // History is newest-first: once we reach what was already copied, stop early.
                if (config.preserveMessageOrder && lastCopiedId > 0L && minId <= lastCopiedId) break
                // Older than the requested date range: nothing more to find.
                if (fromDate != null && messages.all { it.date.toLong() < fromDate }) break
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

    // ------------------------------------------------------------------ sending

    private fun buildForward(config: CopyConfig, ids: List<Long>) = TdApi.ForwardMessages().apply {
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

    /**
     * Forwards [ids] and WAITS until Telegram confirms every message (or reports an error).
     * Retriable errors (flood / slow mode / 5xx) are retried after the required pause.
     */
    private suspend fun sendBatchConfirmed(
        config: CopyConfig,
        ids: List<Long>,
        control: CopyControl,
        salvageOnCancel: Boolean,
        report: suspend (String, String) -> Unit
    ): BatchOutcome {
        val outcome = BatchOutcome()
        var pending: List<Long> = ids
        var attempt = 0
        var requestErrors = 0
        while (pending.isNotEmpty()) {
            attempt++
            if (attempt > MAX_RETRIES) {
                outcome.rejected += pending.size
                note("Не доставлено после $MAX_RETRIES попыток", pending.size)
                break
            }
            val result: TdApi.Messages = try {
                sendRespectingFloodWait(buildForward(config, pending), control, report)
            } catch (error: TdException) {
                if (pending.size > 1) {
                    // One bad message must not sink the whole batch: split and retry halves.
                    val mid = pending.size / 2
                    outcome.merge(sendBatchConfirmed(config, pending.subList(0, mid), control, false, report))
                    outcome.merge(sendBatchConfirmed(config, pending.subList(mid, pending.size), control, false, report))
                    return outcome
                }
                requestErrors++
                if (requestErrors <= 3) {
                    delay(5_000L)
                    attempt--
                    continue
                }
                outcome.rejected++
                note("Ошибка запроса: " + (error.message ?: "").take(80))
                return outcome
            }

            val tempToSource = LinkedHashMap<Long, Long>()
            val messages = result.messages
            for (i in pending.indices) {
                val m = messages.getOrNull(i)
                if (m == null) {
                    outcome.rejected++
                    note("Telegram отказал в копировании (защита контента, права или тип)")
                } else {
                    tempToSource[m.id] = pending[i]
                }
            }

            pending = awaitDelivery(
                config, tempToSource, control, outcome, salvageOnCancel && attempt == 1, report
            )
        }
        return outcome
    }

    private suspend fun awaitDelivery(
        config: CopyConfig,
        tempToSource: LinkedHashMap<Long, Long>,
        control: CopyControl,
        outcome: BatchOutcome,
        salvageOnCancel: Boolean,
        report: suspend (String, String) -> Unit
    ): List<Long> {
        if (tempToSource.isEmpty()) return emptyList()
        val unresolved = LinkedHashMap(tempToSource)
        val confirmed = HashSet<Long>()
        val retryList = ArrayList<Pair<Long, Long>>() // temp id -> source id
        val brokenTemps = ArrayList<Long>()
        var retryAfter = 0L
        val total = tempToSource.size
        val startedAt = System.currentTimeMillis()
        val updatesAtStart = SendTracker.updatesSeen()
        var lastFallback = startedAt
        var lastReport = 0L

        try {
            while (unresolved.isNotEmpty()) {
                control.checkpoint()

                val iterator = unresolved.entries.iterator()
                while (iterator.hasNext()) {
                    val entry = iterator.next()
                    when (val state = SendTracker.take(entry.key)) {
                        is SendState.Ok -> {
                            outcome.accepted++
                            confirmed.add(entry.key)
                            iterator.remove()
                        }
                        is SendState.Failed -> {
                            iterator.remove()
                            val text = state.error.message ?: ""
                            val code = state.error.code
                            val wait = retryAfterSeconds(text)
                            val retriable = code == 429 || code >= 500 || wait != null ||
                                text.contains("FLOOD", true) || text.contains("SLOWMODE", true)
                            if (retriable) {
                                val w = wait ?: 5L
                                retryList.add(entry.key to entry.value)
                                retryAfter = maxOf(retryAfter, w)
                                outcome.throttledSeconds = maxOf(outcome.throttledSeconds, w)
                            } else {
                                outcome.rejected++
                                brokenTemps.add(entry.key)
                                note("Ошибка Telegram: " + text.take(80))
                            }
                        }
                        null -> Unit
                    }
                }
                if (unresolved.isEmpty()) break

                val now = System.currentTimeMillis()
                val elapsed = (now - startedAt) / 1000L
                if (elapsed >= 45L) outcome.throttledSeconds = maxOf(outcome.throttledSeconds, elapsed)

                if (now - lastReport >= 1_500L) {
                    lastReport = now
                    report(
                        "Доставка",
                        "Подтверждено ${total - unresolved.size} из $total" +
                            if (elapsed >= 15L) ". Telegram держит очередь, жду ($elapsed с)…" else "…"
                    )
                }

                // Safety net if the update stream never delivers send results.
                if (now - lastFallback > 30_000L && SendTracker.updatesSeen() == updatesAtStart) {
                    lastFallback = now
                    fallbackPoll(config.destinationChatId, unresolved, outcome, brokenTemps)
                }
                delay(400)
            }

            deleteLocal(config.destinationChatId, brokenTemps)
            if (retryList.isEmpty()) return emptyList()

            // TDLib may auto-resend a flood-limited message itself. Wait out the limit first,
            // and only re-forward what is still not delivered (avoids duplicates).
            countdown(
                retryAfter + 3L, control, "Ожидание Telegram",
                { left -> "Лимит Telegram: жду $left сек., потом повторю ${retryList.size} сообщ." },
                report
            )
            val stillFailed = ArrayList<Pair<Long, Long>>()
            for (pair in retryList) {
                val state = SendTracker.take(pair.first)
                if (state is SendState.Ok) outcome.accepted++ else stillFailed.add(pair)
            }
            deleteLocal(config.destinationChatId, stillFailed.map { it.first })
            return stillFailed.map { it.second }
        } catch (cancelled: CancellationException) {
            withContext(NonCancellable) {
                runCatching {
                    client.send(
                        TdApi.DeleteMessages(config.destinationChatId, unresolved.keys.toLongArray(), false)
                    )
                }
                if (salvageOnCancel) {
                    var prefixLast = 0L
                    var prefixCount = 0
                    for (entry in tempToSource.entries) {
                        if (entry.key in confirmed) {
                            prefixLast = entry.value
                            prefixCount++
                        } else break
                    }
                    if (prefixCount > 0) {
                        checkpoint.markBatchCompleted(prefixLast, prefixCount, 0)
                    } else {
                        checkpoint.clearUnconfirmedBatch()
                    }
                }
            }
            throw cancelled
        }
    }

    private suspend fun fallbackPoll(
        chatId: Long,
        unresolved: MutableMap<Long, Long>,
        outcome: BatchOutcome,
        brokenTemps: MutableList<Long>
    ) {
        val iterator = unresolved.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            try {
                val message: TdApi.Message = client.send(TdApi.GetMessage(chatId, entry.key))
                val sending = message.sendingState
                if (sending is TdApi.MessageSendingStateFailed) {
                    outcome.rejected++
                    brokenTemps.add(entry.key)
                    note("Ошибка Telegram: " + (sending.error.message ?: "").take(80))
                    iterator.remove()
                }
            } catch (_: TdException) {
                // Temporary id no longer exists: the message has been replaced by the real one.
                outcome.accepted++
                iterator.remove()
            }
        }
    }

    private suspend fun deleteLocal(chatId: Long, ids: List<Long>) {
        if (ids.isEmpty()) return
        runCatching { client.send(TdApi.DeleteMessages(chatId, ids.toLongArray(), false)) }
    }

    private suspend fun countdown(
        seconds: Long,
        control: CopyControl,
        phase: String,
        text: (Long) -> String,
        report: suspend (String, String) -> Unit
    ) {
        val until = System.currentTimeMillis() + seconds * 1_000L
        while (true) {
            control.checkpoint()
            val left = until - System.currentTimeMillis()
            if (left <= 0L) break
            report(phase, text((left + 999L) / 1_000L))
            delay(minOf(1_000L, left))
        }
    }

    private suspend fun <T : TdApi.Object> sendRespectingFloodWait(
        request: TdApi.Function<T>,
        control: CopyControl,
        report: suspend (String, String) -> Unit
    ): T {
        while (true) {
            control.checkpoint()
            try {
                return client.send(request)
            } catch (error: TdException) {
                val seconds = parseFloodWait(error) ?: throw error
                countdown(
                    seconds + 1L, control, "Ожидание Telegram",
                    { left -> "Telegram ограничил частоту запросов. Пауза: $left сек." },
                    report
                )
            }
        }
    }

    private fun retryAfterSeconds(message: String): Long? =
        RETRY_AFTER.find(message)?.groupValues?.getOrNull(1)?.toLongOrNull()?.takeIf { it > 0L }

    private fun parseFloodWait(error: TdException): Long? {
        val parsed = retryAfterSeconds(error.message ?: "")
        return when {
            parsed != null -> parsed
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
        require(config.burstLimit in 0..5000) { "Лимит серии должен быть от 0 до 5000" }
        if (config.rangeFromId > 0L && config.rangeToId > 0L) {
            require(config.rangeFromId <= config.rangeToId) { "Первое сообщение диапазона новее последнего" }
        }
        require(config.cooldownSeconds in 0..3600) { "Охлаждение должно быть от 0 до 3600 секунд" }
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
