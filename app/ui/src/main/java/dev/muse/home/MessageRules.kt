package dev.muse.home

import android.app.Notification
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.service.notification.StatusBarNotification

internal const val WHATSAPP = "com.whatsapp"
internal data class MessagePreview(
    val key: String, val pkg: String, val app: String, val name: String, val body: String,
    val time: Long, val group: Boolean = false, val direct: Boolean = false,
    val protected: Boolean = false,
    val snippets: List<String> = emptyList()
)

private fun String.placeholder() = trim().trimEnd('.').let {
    it.equals("Private notification",true) || it.equals("Sensitive notification content hidden",true)
}

internal val MessagePreview.redacted: Boolean get() = protected || body.placeholder() || name.placeholder() ||
    body.isBlank() && name.isBlank()

private val code = Regex("""(?i)\b(otp|passcode|verification|one.time|pin|password|security code|login code|auth code|2fa|code)\b|(?:\p{Nd}[ .-]?){4}""")
private val urgent = Regex("""(?i)\b(emergency|urgent(ly)?|asap|ambulance|stranded|accident|call (me|us) (now|back)|need (you|help) now|i need help|help me|pick (me|us|her|him|them) up|pick up (our|my|the) (daughter|son|kid|baby|kids)|at the door|locked out|right away|running late)\b""")
private val critical = Regex("""(?i)\b(water leak detected|smoke detected|carbon monoxide detected|fraud alert|unrecognized (login|sign.in)|suspicious (login|activity|sign.in)|gate changed|boarding now|flight (was )?cancelled|flight canceled|driver has arrived)\b""")
private val low = Regex("""(?i)^(thanks?( you)?|thx|ok(ay)?|lol|haha(ha)*|lmao|got it|nice|cool|good night|meme|gif|sticker)[ !.]*$""")
private val passive = Regex("""(?i)\b(sale|discount|coupon|promo|deals?|savings|unsubscribe|shop now|exclusive offer|% off)\b""")
private val negative = Regex("""(?i)\b(not (an? )?emergency|not urgent|nothing urgent|no rush|no emergency|test alert|test emergency)\b""")
private val unsafeText = Regex("""[\p{Cc}\p{Cf}]""")
private fun CharSequence?.clean(limit: Int) = this?.take(limit)?.toString().orEmpty().replace(unsafeText," ").trim()

internal fun MessagePreview.mustInterrupt(priority: Set<String>): Boolean {
    if (protected) return false
    if (direct && priority.any { it.equals(name,true) }) return true
    val text = if (direct || group) body else "$name $body"
    return !negative.containsMatchIn(text) && critical.containsMatchIn(text)
}

internal fun MessagePreview.route(model: AttentionModel, priority: Set<String>): Attention {
    if (direct && priority.any { it.equals(name,true) }) return Attention.PASS
    if (protected) return Attention.SUMMARY
    val text = if (direct || group) body else "$name $body"
    if (negative.containsMatchIn(text)) return Attention.SUMMARY
    if (!direct && !group && passive.containsMatchIn(text) && !critical.containsMatchIn(text)) return Attention.DISCARD
    if (critical.containsMatchIn(text) || ((direct || group) && urgent.containsMatchIn(body))) return Attention.PASS
    if ((direct || group) && body.isNotBlank() && (low.matches(body) || body.none(Char::isLetterOrDigit))) {
        // A bundled chat may end with a reaction after a real question.
        return if (snippets.dropLast(1).any { '?' in it || urgent.containsMatchIn(it) })
            Attention.SUMMARY else Attention.DISCARD
    }
    if (text.isBlank()) return Attention.SUMMARY
    val predicted = model.predict(text)
    if (predicted == Attention.DISCARD && (direct || '?' in body)) return Attention.SUMMARY
    if (group && predicted == Attention.PASS && !urgent.containsMatchIn(body)) return Attention.SUMMARY
    return predicted
}

private val excluded = setOf(Notification.CATEGORY_CALL, Notification.CATEGORY_ALARM,
    Notification.CATEGORY_TRANSPORT,Notification.CATEGORY_PROGRESS,Notification.CATEGORY_SERVICE,
    Notification.CATEGORY_SYSTEM,Notification.CATEGORY_NAVIGATION)

internal fun StatusBarNotification.eligible(self: String): Boolean {
    if (Build.VERSION.SDK_INT < 31 || user != Process.myUserHandle() ||
        packageName == self || packageName == MUSE_PACKAGE || packageName == "android" ||
        packageName == "com.android.systemui") return false
    val n = notification
    return n.visibility != Notification.VISIBILITY_SECRET && n.flags and (Notification.FLAG_GROUP_SUMMARY or Notification.FLAG_FOREGROUND_SERVICE or
        Notification.FLAG_ONGOING_EVENT) == 0 &&
        n.category !in excluded && !n.channelId.orEmpty().startsWith("silent_notifications")
}

@Suppress("DEPRECATION")
internal fun StatusBarNotification.preview(app: String): MessagePreview {
    val n = notification
    val individual = packageName == WHATSAPP && n.channelId.orEmpty().startsWith("individual_chat_defaults_")
    val extras = n.extras
    val group = n.channelId.orEmpty().startsWith("group_chat_defaults_") ||
        extras.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION) ||
        !extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE).isNullOrBlank()
    val direct = !group && (individual || n.category == Notification.CATEGORY_MESSAGE)
    fun privateItem() = MessagePreview(key,packageName,app,"","Private notification",postTime,
        group=group,protected=true)
    if (n.visibility == Notification.VISIBILITY_SECRET) return privateItem()
    val title = extras.getCharSequence(Notification.EXTRA_TITLE).clean(70)
    val messages = extras.getParcelableArray(Notification.EXTRA_MESSAGES)?.takeLast(6)
        ?.mapNotNull { it as? Bundle }.orEmpty()
    val latest = messages.lastOrNull()
    val body = (latest?.getCharSequence("text") ?: extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
        ?: extras.getCharSequence(Notification.EXTRA_TEXT)).clean(380)
    if (code.containsMatchIn(title) || code.containsMatchIn(body)) return privateItem()
    val snippets = messages.map { it.getCharSequence("text").clean(170) }
        .filter { it.isNotBlank() && !it.placeholder() && !code.containsMatchIn(it) }
    val stamp = latest?.getLong("time")?.takeIf { it in 1..postTime } ?: postTime
    return MessagePreview(key,packageName,app,title,body,stamp,group,direct,snippets=snippets)
}

internal data class Highlight(val item: ChatItem, val line: String, val members: List<ChatItem>) {
    val count get() = members.size
}

// Extractive digest. Group by conversation for chats or by package for other apps.
// Retain one verbatim sentence from each group. No generated facts or cloud calls.
internal object Digest {
    private val split = Regex("""(?<=[.!?])\s+""")
    private val actionable = Regex("""(?i)\b(please|reply|review|confirm|send|need|changed|delayed|due|leave|arrive|meet|appointment|pickup|tomorrow|today|tonight|deadline|rescheduled)\b|\?|\d{1,2}:\d{2}""")
    private fun score(line: String) = 3 * actionable.findAll(line).take(3).count() +
        (if (line.length in 10..130) 2 else 0) - (if (low.matches(line)) 10 else 0)
    fun summarize(items: List<ChatItem>): List<Highlight> = items.filterNot { it.message.redacted }.groupBy {
        val m = it.message
        m.pkg to if (m.group || m.direct) m.key else ""
    }.values.map { group ->
        val candidates = group.take(8).flatMap { item ->
            val m = item.message
            val lines = if (m.snippets.isEmpty() || item.attention == Attention.PASS) listOf(m.body)
                else m.snippets.asReversed()
            lines.flatMap { line -> line.split(split,limit=5) }.map { item to it.trim() }
        }.filter { it.second.isNotBlank() && !it.second.placeholder() }.distinctBy { it.second.lowercase() }
        val (item,line) = candidates.maxByOrNull { (i,s) ->
            (if (i.attention == Attention.PASS) 100 else 0) +
                (if (urgent.containsMatchIn(s) || critical.containsMatchIn(s)) 15 else 0) + score(s)
        } ?: (group.first() to "New notification")
        Highlight(item,line,listOf(item) + group.filterNot { it === item })
    }.sortedWith(compareBy<Highlight> { it.item.attention }.thenByDescending { score(it.line) }
        .thenByDescending { it.item.message.time })
}
