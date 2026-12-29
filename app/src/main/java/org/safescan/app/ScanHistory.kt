package org.safescan.app

import java.io.File

internal data class ScanRecord(
    val time: Long,
    val levelIndex: Int,
    val score: Int,
    val url: String,
)

/** Keeps the newest scans in a private CSV file on the phone. Nothing is uploaded. */
internal class ScanHistory(private val file: File, private val limit: Int = 100) {
    /** Newest first. Damaged lines are skipped. */
    @Synchronized
    fun load(): List<ScanRecord> {
        if (!file.isFile) return emptyList()
        return file.readLines().mapNotNull(::decodeScanRecord).asReversed()
    }

    @Synchronized
    fun add(record: ScanRecord) {
        val newest = (load().asReversed() + record).takeLast(limit)
        file.writeText(newest.joinToString("\n", postfix = "\n", transform = ::encodeScanRecord))
    }

    @Synchronized
    fun clear() {
        file.delete()
    }
}

internal fun encodeScanRecord(record: ScanRecord): String {
    val url = record.url.replace(Regex("[\\r\\n]"), "").replace("\"", "\"\"")
    return "${record.time},${record.levelIndex},${record.score},\"$url\""
}

internal fun decodeScanRecord(line: String): ScanRecord? {
    val parts = line.split(",", limit = 4)
    if (parts.size != 4) return null
    val time = parts[0].toLongOrNull() ?: return null
    val level = parts[1].toIntOrNull()?.takeIf { it in 0..4 } ?: return null
    val score = parts[2].toIntOrNull() ?: return null
    val url = parts[3].removeSurrounding("\"").replace("\"\"", "\"")
    return if (url.isBlank()) null else ScanRecord(time, level, score, url)
}
