package com.riccardopinato.phoneguard.data

import org.junit.Assert.*
import org.junit.Test

class CommittedSessionPreferencesTest {
    @Test
    fun falseCommitNeverPublishesAndNextAttemptUsesLastCommittedValues() {
        var fail = false
        var memory: Map<String, Any> = emptyMap()
        var disk: Map<String, Any> = emptyMap()
        val prefs = CommittedSessionPreferences(disk) { candidate ->
            memory = candidate.toMap()
            if (fail) false else { disk = candidate.toMap(); true }
        }
        assertTrue(prefs.edit().putString("phase", "OWNER_CHECK").putString("epoch", "a").commit())
        fail = true
        assertFalse(prefs.edit().putString("phase", "ARMED").putString("extra", "failed").commit())
        assertEquals("ARMED", memory["phase"])
        assertEquals("OWNER_CHECK", prefs.getString("phase", null))
        assertFalse(prefs.contains("extra"))
        fail = false
        assertTrue(prefs.edit().putLong("updated", 10L).commit())
        assertEquals("OWNER_CHECK", disk["phase"])
        assertEquals("a", disk["epoch"])
        assertFalse(disk.containsKey("extra"))
    }

    @Test
    fun failedClearKeepsCommittedViewAndRetryWritesCompleteEmptyMap() {
        var fail = false
        val writes = mutableListOf<Map<String, Any>>()
        val prefs = CommittedSessionPreferences(mapOf("phase" to "ARMED")) { candidate ->
            writes.add(candidate.toMap())
            !fail
        }
        fail = true
        assertFalse(prefs.edit().clear().commit())
        assertTrue(prefs.contains("phase"))
        fail = false
        assertTrue(prefs.edit().clear().commit())
        assertFalse(prefs.contains("phase"))
        assertEquals(listOf(emptyMap<String, Any>(), emptyMap<String, Any>()), writes)
    }
}
