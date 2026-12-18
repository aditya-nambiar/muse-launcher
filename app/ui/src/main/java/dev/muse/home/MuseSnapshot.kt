package dev.muse.home

import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.util.Locale

internal const val SNAPSHOT_LIFE = 24 * 60 * 60 * 1000L
internal enum class Kind { BRIEFING, TODAY, DECISION, ALERT, COMPLETED }
internal data class UpdateLine(val kind: Kind, val body: String)

// One message is a complete snapshot. Never splice lines from separate deliveries.
internal data class MuseSnapshot(val version: Long, val lines: List<UpdateLine>) {
    val incomplete get() = lines.isEmpty()
    val decisions get() = lines.filter { it.kind == Kind.DECISION }
    companion object {
        private val timestamp = DateTimeFormatter.ofPattern("uuuuMMddHHmm", Locale.ROOT)
            .withResolverStyle(ResolverStyle.STRICT)
        private val header = Regex("^E7 ([0-9]{12}) ")
        private val field = Regex("(?:^| )(BRIEFING|TODAY|DECISION|ALERT|COMPLETED): ")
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
                UpdateLine(Kind.valueOf(marker.groupValues[1]),body)
            }
            return MuseSnapshot(version,lines)
        }
    }
}

internal fun MuseSnapshot?.accepts(next: MuseSnapshot) = this == null ||
    next.version > version || (next.version == version && incomplete && !next.incomplete)
