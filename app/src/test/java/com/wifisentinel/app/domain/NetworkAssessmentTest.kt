package com.wifisentinel.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkAssessmentTest {
    @Test fun wpa3GetsStrongScoreAndPracticalBaseline() {
        val result = assessNetwork(NetworkSnapshot(connected = true, security = WifiSecurity.WPA3, securityLabel = "WPA3"))
        assertEquals(100, result.score)
        assertTrue(result.recommendations.any { it.contains("firmware", ignoreCase = true) || it.contains("passphrase", ignoreCase = true) })
    }

    @Test fun outdatedWepIsFlaggedAndPenalized() {
        val result = assessNetwork(NetworkSnapshot(connected = true, security = WifiSecurity.WEP))
        assertTrue(result.score < 40)
        assertTrue(result.findings.any { it.contains("outdated", ignoreCase = true) })
        assertTrue(result.recommendations.any { it.contains("WPA2-AES", ignoreCase = true) })
    }

    @Test fun unknownSecurityIsReportedAsLimitedDataNotAnObservedWeakness() {
        val result = assessNetwork(NetworkSnapshot(connected = true, security = WifiSecurity.UNKNOWN))
        assertEquals(50, result.score)
        assertEquals("Limited information", result.title)
        assertTrue(result.explanation.contains("not evidence of a weakness"))
    }

    @Test fun disconnectedNetworkIsNotPresentedAsSecure() {
        val result = assessNetwork(NetworkSnapshot())
        assertEquals(0, result.score)
        assertTrue(result.title.contains("No Wi-Fi"))
    }

    @Test fun estimatorProvidesNoAssessmentForEmptyInput() {
        assertEquals("Not assessed", estimatePasswordStrength("").label)
    }

    @Test fun commonAndPatternedPasswordCandidatesArePenalized() {
        val patterned = estimatePasswordStrength("Summer2026!summer")
        val unique = estimatePasswordStrength("cobalt-fern-orbit-lantern-84")
        assertTrue(unique.entropyBits > patterned.entropyBits)
        assertTrue(patterned.resistance.isNotBlank())
    }

    @Test fun generatedCandidatesAreLongAndUseExpectedCharacterGroups() {
        val candidate = generateCandidatePassword()
        assertEquals(20, candidate.length)
        assertTrue(candidate.any(Char::isUpperCase))
        assertTrue(candidate.any(Char::isLowerCase))
        assertTrue(candidate.any(Char::isDigit))
        assertTrue(candidate.any { !it.isLetterOrDigit() })
    }

    @Test fun wifiFrequencyMapsToCommonChannelNumbers() {
        assertEquals(1, channelForFrequency(2412))
        assertEquals(6, channelForFrequency(2437))
        assertEquals(36, channelForFrequency(5180))
        assertEquals(1, channelForFrequency(5955))
    }

    @Test fun longMixedUniqueCandidateScoresBetterThanCommonPassword() {
        val common = estimatePasswordStrength("password123")
        val candidate = estimatePasswordStrength("Mango! river lantern 84")
        assertEquals("Weak", common.label)
        assertTrue(candidate.score > common.score)
    }
}
