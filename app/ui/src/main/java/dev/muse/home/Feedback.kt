package dev.muse.home

import android.content.Context
import android.util.Base64
import java.security.MessageDigest
import java.util.Locale

// A choice is scoped to one app, title/sender and repeated wording. Changes
// in counters, prices and times need not create a new example. Never generalize
// a dismissal from one topic to an entire app or conversation.
internal class Feedback(ctx: Context) {
    private val prefs = ctx.triagePrefs
    private val numbers = Regex("""\p{Nd}+""")
    private val spaces = Regex("""\s+""")
    private val prefix = "learned."
    private fun key(m: MessagePreview): String {
        fun normalize(s: String) = numbers.replace(spaces.replace(s.lowercase(Locale.ROOT).trim()," "),"#")
        val scope = listOf(m.pkg,m.direct.toString(),m.group.toString(),
            if (m.direct || m.group) m.name else normalize(m.name), normalize(m.body)).joinToString("\u0000")
        val hash = MessageDigest.getInstance("SHA-256").digest(scope.toByteArray())
        return prefix + Base64.encodeToString(hash,Base64.NO_WRAP or Base64.URL_SAFE)
    }
    private val entries get() = prefs.all.filterKeys { it.startsWith(prefix) }
    val count get() = entries.size
    fun get(m: MessagePreview): Attention? {
        if (m.protected) return null
        val value = prefs.getString(key(m),null) ?: return null
        return Attention.entries.find { it.name == value.substringAfter(':') }
    }
    fun save(m: MessagePreview, route: Attention?) {
        if (m.protected) return
        val k = key(m)
        val edit = prefs.edit()
        if (route == null) edit.remove(k) else {
            val current = entries
            if (current.size >= 256 && k !in current)
                current.minByOrNull { it.value.toString().substringBefore(':') }?.let { edit.remove(it.key) }
            edit.putString(k,"${System.currentTimeMillis()}:${route.name}")
        }
        edit.apply()
    }
    fun reset() {
        val edit = prefs.edit()
        entries.keys.forEach { edit.remove(it) }
        edit.apply()
    }
}
