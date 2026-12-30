package org.safescan.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineAssessmentTest {
    @Test
    fun modelAloneCanWarnAboutACleanLookingUrl() {
        val score = offlineRiskScore(heuristicScore = 0, maliciousProbability = 1.0)

        assertEquals(55, score)
        assertEquals(2, offlineRiskLevelIndex(score))
    }

    @Test
    fun cleanLookingUrlIsSafeWhenBothEnginesAgree() {
        assertEquals(0, offlineRiskScore(heuristicScore = 0, maliciousProbability = 0.0))
        assertEquals(0, offlineRiskScore(heuristicScore = 0, maliciousProbability = 0.5))
        assertEquals(0, offlineRiskLevelIndex(offlineRiskScore(0, 0.6)))
    }

    @Test
    fun rulesAndModelAddRiskTogether() {
        assertEquals(40, offlineRiskScore(heuristicScore = 40, maliciousProbability = 0.0))
        assertEquals(3, offlineRiskLevelIndex(offlineRiskScore(heuristicScore = 15, maliciousProbability = 1.0)))
        assertEquals(4, offlineRiskLevelIndex(offlineRiskScore(heuristicScore = 35, maliciousProbability = 1.0)))
        (0..100).forEach { assertEquals(it, offlineRiskScore(heuristicScore = it, maliciousProbability = 0.0)) }
        assertEquals(100, offlineRiskScore(heuristicScore = 100, maliciousProbability = 1.0))
    }

    @Test
    fun levelsChangeAtTheDocumentedScores() {
        val expected = mapOf(0 to 0, 14 to 0, 15 to 1, 34 to 1, 35 to 2, 59 to 2, 60 to 3, 69 to 3, 70 to 4, 100 to 4)
        expected.forEach { (score, level) -> assertEquals("score $score", level, offlineRiskLevelIndex(score)) }
    }

    /** The five demo QR images: rule score, Random Forest result and the expected level. */
    @Test
    fun demoSamplesKeepTheirFiveLevels() {
        assertEquals(0, offlineRiskLevelIndex(offlineRiskScore(0, 0.53)))
        assertEquals(1, offlineRiskLevelIndex(offlineRiskScore(20, 0.64)))
        assertEquals(2, offlineRiskLevelIndex(offlineRiskScore(10, 0.87)))
        assertEquals(3, offlineRiskLevelIndex(offlineRiskScore(35, 0.95)))
        assertEquals(4, offlineRiskLevelIndex(offlineRiskScore(40, 0.97)))
    }

    @Test
    fun modelInputIgnoresSchemeWwwAndCutOff() {
        val expected = "http://example.com/"
        listOf("https://www.example.com", "http://example.com/", "HTTPS://WWW.example.com/", "https://example.com/...").forEach {
            assertEquals(expected, normalizeForModel(it, 34))
        }
        assertEquals("http://" + "a".repeat(34), normalizeForModel("https://www." + "a".repeat(80), 34))
        assertEquals("http://a.com?q=1", normalizeForModel("https://a.com?q=1", 34))
    }

    @Test
    fun modelInputHidesTheCountryEnding() {
        assertEquals("http://maybank2u.com/", normalizeForModel("https://www.maybank2u.com.my/", 34))
        assertEquals("http://utem.edu/", normalizeForModel("https://www.utem.edu.my", 34))
        assertEquals("http://foo.com:80/a", normalizeForModel("http://foo.ru:80/a", 34))
        assertEquals("http://bit.ly/3ab", normalizeForModel("https://bit.ly/3ab", 34))
        assertEquals("http://1.2.3.4/x", normalizeForModel("http://1.2.3.4/x", 34))
    }

    @Test
    fun linksAreFoundInQrTextAndTypedText() {
        assertEquals("https://example.com/PATH", extractWebUrl("HTTPS://EXAMPLE.COM/PATH"))
        assertEquals("https://example.com/a", extractWebUrl("Pay here: https://example.com/a."))
        assertEquals("https://maybank2u.com.my", extractWebUrl(" maybank2u.com.my ", allowBareDomain = true))
        assertNull(extractWebUrl("maybank2u.com.my"))
        assertNull(extractWebUrl("WIFI:S:Home;T:WPA;P:secret;;"))
        assertNull(extractWebUrl("hello world", allowBareDomain = true))
        assertNull(extractWebUrl("https://"))
    }

    @Test
    fun shortenerDomainDoesNotMatchInsideOtherHosts() {
        listOf("microsoft.com", "www.reddit.com", "www.pinterest.com", "t.co.example.com").forEach { host ->
            assertFalse(host, hostMatchesDomain(host, "t.co"))
        }
    }

    @Test
    fun listedDomainsAndTheirSubdomainsStillMatch() {
        assertTrue(hostMatchesDomain("t.co", "t.co"))
        assertTrue(hostMatchesDomain("bit.ly:443", "bit.ly"))
        assertTrue(hostMatchesDomain("user@bit.ly", "bit.ly"))
        assertTrue(hostMatchesDomain("sites-fb-ads-2018.000webhostapp.com", "000webhostapp.com"))
    }
}
