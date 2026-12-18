package dev.muse.home

import java.time.Instant
import java.time.ZoneId
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.util.Locale

internal const val SNAPSHOT_LIFE = 24 * 60 * 60 * 1000L
internal enum class Kind { BRIEFING, TODAY, DECISION, ALERT, COMPLETED, ACTION }
// The reference identifies a record within the board. It is never an intent or a URL.
internal enum class Board(val tab: String) { D("Muse dashboard"), T("Tasks") }
internal data class BoardItem(val board: Board, val id: String)
internal data class UpdateLine(val kind: Kind, val body: String, val item: BoardItem? = null)

// One message is a complete snapshot. Never splice lines from separate deliveries.
internal data class MuseSnapshot(val version: Long, val lines: List<UpdateLine>, val degreesF: Int? = null) {
    val incomplete get() = lines.isEmpty()
    val decisions get() = lines.filter { it.kind == Kind.DECISION || it.kind == Kind.ACTION }
    companion object {
        private val timestamp = DateTimeFormatter.ofPattern("uuuuMMddHHmm", Locale.ROOT)
            .withResolverStyle(ResolverStyle.STRICT)
        private val header = Regex("^E7 ([0-9]{12}) (?:F(-?[0-9]{1,3}) )?")
        private val field = Regex("(?:^| )(BRIEFING|TODAY|DECISION|ALERT|COMPLETED|ACTION): ")
        private val action = Regex("""([DT])/([A-Za-z0-9_-]{1,32}) (.+)""")
        private val unsafe = Regex("""[\p{C}…]|\.\.\.""")
        // A damaged body still advances the version so a late message cannot resurrect old work.
        fun parse(raw: String, now: Long): MuseSnapshot? {
            val match = header.find(raw) ?: return null
            val version = runCatching {
                LocalDateTime.parse(match.groupValues[1],timestamp).toInstant(ZoneOffset.UTC).toEpochMilli()
            }.getOrNull() ?: return null
            if (version > now + 5 * 60_000 || now - version >= SNAPSHOT_LIFE) return null
            val broken = MuseSnapshot(version,emptyList())
            if (raw.length > 90 || !raw.endsWith(" END") || unsafe.containsMatchIn(raw)) return broken
            val content = raw.removeSuffix(" END").drop(match.value.length)
            val markers = field.findAll(content).toList()
            if (markers.firstOrNull()?.range?.first != 0) return broken
            val lines = markers.mapIndexed { i, marker ->
                val end = markers.getOrNull(i+1)?.range?.first ?: content.length
                val body = content.substring(marker.range.last+1,end).trim()
                if (body.isBlank() || body.contains(" END") || body.contains("E7 ")) return broken
                val kind = Kind.valueOf(marker.groupValues[1])
                if (kind != Kind.ACTION) return@mapIndexed UpdateLine(kind,body)
                val fields = action.matchEntire(body)?.groupValues ?: return broken
                val item = BoardItem(Board.valueOf(fields[1]),fields[2])
                UpdateLine(kind,fields[3].trim(),item)
            }
            val items = lines.mapNotNull { it.item }
            if (items.distinct().size != items.size) return broken
            val degrees = match.groupValues[2].toIntOrNull()?.takeIf { it in -130..140 }
            return MuseSnapshot(version,lines,degrees)
        }
    }
}

internal fun MuseSnapshot?.accepts(next: MuseSnapshot) = this == null ||
    next.version > version || (next.version == version && incomplete && !next.incomplete)

// Keep original indices so Later always hides the correct choice.
internal fun MuseSnapshot.homeDecisions(hidden: Int) = decisions.withIndex().filter {
    hidden and (1 shl it.index) == 0 &&
        (it.value.item != null || (it.value.body.endsWith("?") && it.value.body.length > 1))
}
internal val MuseSnapshot.urgent get() = lines.firstOrNull { it.kind == Kind.ALERT }
internal fun MuseSnapshot.needsAttention(hidden: Int) = urgent != null || homeDecisions(hidden).isNotEmpty()

// A morning summary is valid for its calendar day. Active decisions retain
// their separate 24-hour limit. Never recycle yesterday's TODAY as today's.
internal fun MuseSnapshot.sameDay(now: Long, zone: ZoneId = ZoneId.systemDefault()): Boolean =
    Instant.ofEpochMilli(version).atZone(zone).toLocalDate() ==
        Instant.ofEpochMilli(now).atZone(zone).toLocalDate()

internal fun MuseSnapshot.summaryLines(now: Long, zone: ZoneId = ZoneId.systemDefault()): List<UpdateLine> {
    if (!sameDay(now,zone)) return emptyList()
    return listOf(Kind.BRIEFING,Kind.TODAY,Kind.COMPLETED).mapNotNull { section ->
        lines.firstOrNull { it.kind == section && it.body.trimEnd('.').lowercase() !in
            setOf("quiet","no verified update","nothing actionable","no updates") }
    }
}

internal fun MuseSnapshot.showOnHome(hidden: Int, compact: Boolean, now: Long): Boolean =
    needsAttention(hidden) || (compact && summaryLines(now).isNotEmpty())
