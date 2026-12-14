package app.telegrammigrator

/**
 * Extracts the forum topic id from a message link.
 *  t.me/c/123/7/45      -> 7      (topic 7, message 45)
 *  t.me/name/7/45       -> 7
 *  t.me/c/123/45        -> null   (no topic: General or a non-forum chat)
 *  t.me/c/123/45?thread=7 -> 7
 */
internal fun linkTopicOf(raw: String): Int? {
    val text = raw.trim()
    val q = text.indexOf('?')
    val path = if (q >= 0) text.substring(0, q) else text
    val query = if (q >= 0) text.substring(q + 1) else ""
    for (pair in query.split('&')) {
        val kv = pair.split('=', limit = 2)
        if (kv.size == 2 && kv[0] == "thread") kv[1].toIntOrNull()?.let { return it }
    }
    val segments = path.substringAfter("://").split('/').filter { it.isNotEmpty() }.drop(1)
    val rest = if (segments.firstOrNull() == "c") segments.drop(2) else segments.drop(1)
    val nums = rest.mapNotNull { it.toLongOrNull() }
    return if (nums.size >= 2 && nums.size == rest.size) nums[0].toInt() else null
}
