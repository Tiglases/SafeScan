package org.safescan.app

import org.junit.Assert.assertEquals
import org.junit.Test

class OfflineAssessmentTest {
    @Test
    fun cleanLookingUrlKeepsForestOnlyAtTwentyPercent() {
        val score = offlineRiskScore(heuristicScore = 0, maliciousProbability = 1.0)

        assertEquals(20, score)
        assertEquals(1, offlineRiskLevelIndex(score))
    }

    @Test
    fun cleanLookingUrlCanBeSafeWhenForestHasNoMaliciousVotes() {
        val score = offlineRiskScore(heuristicScore = 0, maliciousProbability = 0.0)

        assertEquals(0, score)
        assertEquals(0, offlineRiskLevelIndex(score))
    }

    @Test
    fun suspiciousUrlUsesBalancedBlend() {
        val score = offlineRiskScore(heuristicScore = 15, maliciousProbability = 1.0)

        assertEquals(57, score)
        assertEquals(2, offlineRiskLevelIndex(score))
    }

    @Test
    fun suspiciousUrlCanBeLikelyDangerousOrDangerous() {
        val likelyDangerous = offlineRiskScore(heuristicScore = 60, maliciousProbability = 0.0)
        val dangerous = offlineRiskScore(heuristicScore = 60, maliciousProbability = 1.0)

        assertEquals(3, offlineRiskLevelIndex(likelyDangerous))
        assertEquals(4, offlineRiskLevelIndex(dangerous))
    }

    @Test
    fun forestCannotReduceAnExistingHeuristicScore() {
        val score = offlineRiskScore(heuristicScore = 40, maliciousProbability = 0.0)

        assertEquals(40, score)
        assertEquals(2, offlineRiskLevelIndex(score))
    }
}
