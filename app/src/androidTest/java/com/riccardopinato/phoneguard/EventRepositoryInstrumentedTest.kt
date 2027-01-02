package com.riccardopinato.phoneguard

import android.content.Context
import android.content.ContextWrapper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.riccardopinato.phoneguard.data.EventHistoryHealth
import com.riccardopinato.phoneguard.data.EventRepository
import com.riccardopinato.phoneguard.data.IncidentSessionEngine
import com.riccardopinato.phoneguard.model.AlarmEventType
import java.io.File
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EventRepositoryInstrumentedTest {
    private val raw = """[{"id":123,"timestamp":456,"type":"TRIGGERED","detail":"fixture"}]"""

    private fun withFixture(block: (Context, File) -> Unit) {
        val app = ApplicationProvider.getApplicationContext<Context>()
        val directory = java.nio.file.Files.createTempDirectory(app.cacheDir.toPath(), "event-fixture-").toFile()
        val context = object : ContextWrapper(app) {
            override fun getFilesDir(): File = directory
        }
        try {
            block(context, File(directory, "events.json"))
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun legacyAtomicBackupRecoversWithoutPrimaryAndSurvivesAppend() = withFixture { context, file ->
        val backup = File(file.path + ".bak")
        backup.writeText(raw)
        assertFalse(file.exists())
        val repo = EventRepository(context)
        assertEquals(EventHistoryHealth.READY, repo.historyHealth.value)
        assertEquals(listOf(123L), repo.events.value.map { it.id })
        runBlocking { withTimeout(5_000) { repo.add(AlarmEventType.ARMED).join() } }
        assertEquals(2, repo.events.value.size)
        assertTrue(repo.events.value.any { it.id == 123L && it.detail == "fixture" })
        assertEquals(repo.events.value, EventRepository(context).events.value)
    }

    @Test
    fun typedWarningRoundTripsWithUnchangedLegacyWarning() = withFixture { context, file ->
        val legacy = """[{"id":2,"timestamp":2000,"type":"ERROR","detail":"Mode=POCKET; durable protection state not confirmed"},{"id":1,"timestamp":1000,"type":"ARMED","detail":"fixture"}]"""
        file.writeText(legacy)
        val repo = EventRepository(context)
        assertEquals(EventHistoryHealth.READY, repo.historyHealth.value)
        assertEquals(legacy, file.readText())
        runBlocking {
            withTimeout(5_000) {
                repo.add(AlarmEventType.PERSISTENCE_WARNING, "fixture warning").join()
                repo.add(AlarmEventType.DISARMED).join()
            }
        }
        val reopened = EventRepository(context)
        assertEquals(EventHistoryHealth.READY, reopened.historyHealth.value)
        assertEquals(repo.events.value, reopened.events.value)
        assertTrue(reopened.events.value.any {
            it.id == 2L && it.type == AlarmEventType.ERROR
        })
        assertTrue(reopened.events.value.any {
            it.type == AlarmEventType.PERSISTENCE_WARNING
        })
        val session = IncidentSessionEngine.build(reopened.events.value).single()
        assertEquals(4, session.eventCount)
        assertEquals(
            reopened.events.value.first { it.type == AlarmEventType.DISARMED }.timestamp,
            session.endedAt
        )
    }

    @Test
    fun unreadableHistoryIsNotReplacedByAppendOrClear() = withFixture { context, file ->
        val corrupt = """[{"id":123},truncated"""
        file.writeText(corrupt)
        val repo = EventRepository(context)
        assertEquals(EventHistoryHealth.READ_FAILED, repo.historyHealth.value)
        runBlocking {
            withTimeout(5_000) {
                repo.add(AlarmEventType.ARMED).join()
                repo.clear().join()
            }
        }
        assertEquals(corrupt, file.readText())
        assertTrue(repo.events.value.isEmpty())
        assertEquals(EventHistoryHealth.READ_FAILED, repo.historyHealth.value)
    }

    @Test
    fun danglingPrimaryIsNotMistakenForAnAbsentHistory() = withFixture { context, file ->
        val missingTarget = File(file.parentFile, "missing-target.json")
        java.nio.file.Files.createSymbolicLink(file.toPath(), missingTarget.toPath())
        assertFalse(file.exists()) // Follows link; absence is not established.
        val repo = EventRepository(context)
        assertEquals(EventHistoryHealth.READ_FAILED, repo.historyHealth.value)
        runBlocking {
            withTimeout(5_000) {
                repo.add(AlarmEventType.ARMED).join()
                repo.clear().join()
            }
        }
        assertTrue(java.nio.file.Files.isSymbolicLink(file.toPath()))
        assertFalse(missingTarget.exists())
    }

    @Test
    fun independentFirstRunCanAppendAndExplicitlyClear() = withFixture { context, file ->
        val repo = EventRepository(context)
        assertEquals(EventHistoryHealth.READY, repo.historyHealth.value)
        assertTrue(repo.events.value.isEmpty())
        runBlocking { withTimeout(5_000) { repo.add(AlarmEventType.ARMED).join() } }
        assertEquals(1, repo.events.value.size)
        assertEquals(repo.events.value, EventRepository(context).events.value)
        runBlocking { withTimeout(5_000) { repo.clear().join() } }
        assertEquals("[]", file.readText())
        assertTrue(repo.events.value.isEmpty())
        assertEquals(EventHistoryHealth.READY, repo.historyHealth.value)
    }

    @Test
    fun failedWriteKeepsConfirmedHistoryAndBlocksFurtherMutations() = withFixture { context, file ->
        file.writeText(raw)
        val repo = EventRepository(context)
        // Android AtomicFile.startWrite uses .new. A directory cannot be opened
        // as a file, providing deterministic isolated failure without permission changes.
        val obstruction = File(file.path + ".new")
        assertTrue(obstruction.mkdir())
        runBlocking { withTimeout(5_000) { repo.add(AlarmEventType.ARMED).join() } }
        assertEquals(EventHistoryHealth.WRITE_FAILED, repo.historyHealth.value)
        assertEquals(listOf(123L), repo.events.value.map { it.id })
        assertEquals(raw, file.readText())
        assertTrue(obstruction.delete())
        runBlocking {
            withTimeout(5_000) {
                repo.add(AlarmEventType.ERROR).join()
                repo.clear().join()
            }
        }
        assertEquals(raw, file.readText())
        assertEquals(EventHistoryHealth.WRITE_FAILED, repo.historyHealth.value)
        assertEquals(listOf(123L), EventRepository(context).events.value.map { it.id })
    }
}
