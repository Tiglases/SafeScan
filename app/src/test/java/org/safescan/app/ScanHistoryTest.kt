package org.safescan.app

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScanHistoryTest {
    private fun withHistory(limit: Int = 100, test: (ScanHistory, File) -> Unit) {
        val file = File.createTempFile("scan_history", ".csv")
        try {
            test(ScanHistory(file, limit), file)
        } finally {
            file.delete()
        }
    }

    @Test
    fun savesNewestFirstAndKeepsSpecialCharacters() = withHistory { history, _ ->
        val first = ScanRecord(1L, 0, 5, "https://example.com/?a=1,2&b=\"x\"")
        val second = ScanRecord(2L, 4, 80, "http://bad.example/login")
        history.add(first)
        history.add(second)
        assertEquals(listOf(second, first), history.load())
    }

    @Test
    fun keepsOnlyTheNewestRecords() = withHistory(limit = 3) { history, _ ->
        (1L..5L).forEach { history.add(ScanRecord(it, 0, 0, "https://example.com/$it")) }
        assertEquals(listOf(5L, 4L, 3L), history.load().map { it.time })
    }

    @Test
    fun skipsDamagedLinesAndClears() = withHistory { history, file ->
        file.writeText("broken\n7,9,1,\"https://x.com\"\n7,1,20,\"https://ok.com\"\n")
        assertEquals(listOf("https://ok.com"), history.load().map { it.url })
        assertNull(decodeScanRecord(""))
        history.clear()
        assertTrue(history.load().isEmpty())
    }
}
