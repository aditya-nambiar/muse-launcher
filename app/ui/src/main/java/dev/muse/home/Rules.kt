package dev.muse.home

import java.net.URI

const val MAX_PINS = 5
data class Group(val name: String, val icon: String, val ids: List<String>)
data class Space(val name: String, val icon: String, val url: String)
data class Glyph(val key: String, val name: String, val tags: String)

fun validSpace(url: String) = runCatching {
    val uri = URI(url)
    uri.scheme.equals("https", true) && !uri.host.isNullOrBlank() && uri.userInfo == null
}.getOrDefault(false)

fun matches(label: String, query: String): Boolean {
    val q = query.trim().lowercase()
    val name = label.lowercase()
    return q in name || (name == "samsung wallet" && q in "samsung pay")
}

fun toggle(items: List<String>, key: String, max: Int): List<String> = when {
    key in items -> items - key
    items.size >= max -> items
    else -> items + key
}

fun drawerSwipe(y: Float, height: Float, inset: Float, dx: Float, dy: Float) =
    y < height - maxOf(40f, inset) && dy < -36f && -dy > kotlin.math.abs(dx) * 1.3f

fun List<Glyph>.search(q: String) = filter { matches(it.name + " " + it.tags + " " + it.key, q) }
