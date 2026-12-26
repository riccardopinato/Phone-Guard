package com.riccardopinato.phoneguard.data

import android.content.Context
import android.util.AtomicFile
import com.riccardopinato.phoneguard.model.AlarmEvent
import com.riccardopinato.phoneguard.model.AlarmEventEvidence
import com.riccardopinato.phoneguard.model.AlarmEventType
import com.riccardopinato.phoneguard.model.ProtectionMode
import java.io.File
import java.io.FileNotFoundException
import java.nio.file.Files
import java.nio.file.LinkOption
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlin.math.max
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

enum class EventHistoryHealth { READY, READ_FAILED, WRITE_FAILED }

class EventRepository(context: Context) {

    private val file =
        File(
            context.filesDir,
            "events.json"
        )

    private val atomicFile =
        AtomicFile(file)

    private val scope =
        CoroutineScope(
            SupervisorJob() +
                Dispatchers.IO
        )

    private val mutex =
        Mutex()

    private val _historyHealth = MutableStateFlow(EventHistoryHealth.READY)

    val historyHealth: StateFlow<EventHistoryHealth> = _historyHealth.asStateFlow()

    private val _events =
        MutableStateFlow(
            loadFromDisk()
        )

    val events:
        StateFlow<List<AlarmEvent>> =
        _events.asStateFlow()

    fun add(
        type: AlarmEventType,
        detail: String = "",
        evidence: AlarmEventEvidence? = null
    ): Job = scope.launch {
        mutex.withLock {
            if (_historyHealth.value != EventHistoryHealth.READY) return@withLock
            val now =
                System.currentTimeMillis()

            val event =
                AlarmEvent(
                    id =
                        nextEventId(
                            now
                        ),
                    timestamp =
                        now,
                    type =
                        type,
                    detail =
                        detail,
                    evidence =
                        evidence
                )

            val updated =
                (
                    listOf(event) +
                        _events.value
                    )
                    .take(
                        MAX_EVENTS
                    )

            persistAndPublish(updated)
        }
    }

    fun clear(): Job = scope.launch {
        mutex.withLock {
            if (_historyHealth.value != EventHistoryHealth.READY) return@withLock
            persistAndPublish(emptyList())
        }
    }

    private fun persistAndPublish(updated: List<AlarmEvent>) {
        try {
            persist(updated)
            _events.value = updated
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // History storage must not terminate the protection process. Do not
            // publish uncommitted changes or overwrite an uncertain history.
            // Reopening the process re-reads the durable state.
            _historyHealth.value = EventHistoryHealth.WRITE_FAILED
        }
    }

    private fun nextEventId(
        nowMillis: Long
    ): Long {
        val timeBased =
            nowMillis *
                ID_MULTIPLIER

        val lastId =
            _events.value
                .maxOfOrNull {
                    it.id
                }
                ?: 0L

        return max(
            timeBased,
            lastId + 1L
        )
    }

    private fun loadFromDisk():
        List<AlarmEvent> {

        // AtomicFile.openRead recovers a legacy .bak even if the primary
        // does not exist. Never infer first-run from the primary alone.
        return try {
            val raw =
                atomicFile
                    .openRead()
                    .bufferedReader(
                        Charsets.UTF_8
                    )
                    .use {
                        it.readText()
                    }

            val array =
                JSONArray(raw)

            buildList {
                for (
                    i in
                    0 until
                        array.length()
                ) {
                    val item =
                        array
                            .getJSONObject(
                                i
                            )

                    add(
                        AlarmEvent(
                            id =
                                item
                                    .optLong(
                                        "id"
                                    ),
                            timestamp =
                                item
                                    .optLong(
                                        "timestamp"
                                    ),
                            type =
                                runCatching {
                                    AlarmEventType
                                        .valueOf(
                                            item
                                                .optString(
                                                    "type"
                                                )
                                        )
                                }
                                    .getOrDefault(
                                        AlarmEventType
                                            .ERROR
                                    ),
                            detail =
                                item
                                    .optString(
                                        "detail"
                                    ),
                            evidence =
                                decodeEvidence(
                                    item.optJSONObject(
                                        "evidence"
                                    )
                                )
                        )
                    )
                }
            }
        } catch (_: FileNotFoundException) {
            // File.exists() is false both for missing and indeterminate
            // paths. Only positively established absence is a fresh history.
            val definitelyAbsent = try {
                listOf(file, File(file.path + ".bak"), File(file.path + ".new"))
                    .all { Files.notExists(it.toPath(), LinkOption.NOFOLLOW_LINKS) }
            } catch (_: SecurityException) {
                false
            }
            if (!definitelyAbsent) {
                _historyHealth.value = EventHistoryHealth.READ_FAILED
            }
            emptyList()
        } catch (_: Exception) {
            // Preserve an unreadable history: no implicit repair or overwrite.
            _historyHealth.value = EventHistoryHealth.READ_FAILED
            emptyList()
        }
    }

    private fun persist(
        events: List<AlarmEvent>
    ) {
        val array =
            JSONArray()

        events.forEach {
            event ->

            val json =
                JSONObject()
                    .put(
                        "id",
                        event.id
                    )
                    .put(
                        "timestamp",
                        event.timestamp
                    )
                    .put(
                        "type",
                        event.type.name
                    )
                    .put(
                        "detail",
                        event.detail
                    )

            event.evidence
                ?.let {
                    json.put(
                        "evidence",
                        encodeEvidence(it)
                    )
                }

            array.put(json)
        }

        val expectedBytes = array.toString().toByteArray(Charsets.UTF_8)
        val output =
            atomicFile
                .startWrite()

        try {
            output.write(expectedBytes)

            atomicFile
                .finishWrite(
                    output
                )
        } catch (
            throwable:
                Throwable
        ) {
            atomicFile
                .failWrite(
                    output
                )

            throw throwable
        }
        // AtomicFile.finishWrite may log a failed rename rather than throw.
        // Confirm the retained contents before exposing this history.
        val retainedMatches = atomicFile.openRead().buffered().use { input ->
            expectedBytes.all { input.read() == (it.toInt() and 0xff) } &&
                input.read() == -1
        }
        check(retainedMatches) {
            "Event history write could not be verified"
        }
    }

    private fun encodeEvidence(
        evidence: AlarmEventEvidence
    ): JSONObject =
        JSONObject()
            .apply {
                evidence.mode?.let {
                    put(
                        "mode",
                        it.name
                    )
                }
                evidence.source?.let {
                    put(
                        "source",
                        it
                    )
                }
                evidence.reason?.let {
                    put(
                        "reason",
                        it
                    )
                }
                evidence.confidenceScore
                    ?.let {
                        put(
                            "confidence",
                            it
                        )
                    }
                evidence.detectorState
                    ?.let {
                        put(
                            "detectorState",
                            it
                        )
                    }
                evidence.sensorSummary
                    ?.let {
                        put(
                            "sensorSummary",
                            it
                        )
                    }
                evidence.outputSummary
                    ?.let {
                        put(
                            "outputSummary",
                            it
                        )
                    }
                evidence.graceSeconds
                    ?.let {
                        put(
                            "graceSeconds",
                            it
                        )
                    }
            }

    private fun decodeEvidence(
        json: JSONObject?
    ): AlarmEventEvidence? {
        if (json == null) {
            return null
        }

        val mode =
            json
                .optString(
                    "mode"
                )
                .takeIf {
                    it.isNotBlank()
                }
                ?.let {
                    runCatching {
                        ProtectionMode
                            .valueOf(it)
                    }.getOrNull()
                }

        return AlarmEventEvidence(
            mode = mode,
            source =
                json
                    .optString(
                        "source"
                    )
                    .takeIf {
                        it.isNotBlank()
                    },
            reason =
                json
                    .optString(
                        "reason"
                    )
                    .takeIf {
                        it.isNotBlank()
                    },
            confidenceScore =
                if (
                    json.has(
                        "confidence"
                    )
                ) {
                    json.optInt(
                        "confidence"
                    )
                } else {
                    null
                },
            detectorState =
                json
                    .optString(
                        "detectorState"
                    )
                    .takeIf {
                        it.isNotBlank()
                    },
            sensorSummary =
                json
                    .optString(
                        "sensorSummary"
                    )
                    .takeIf {
                        it.isNotBlank()
                    },
            outputSummary =
                json
                    .optString(
                        "outputSummary"
                    )
                    .takeIf {
                        it.isNotBlank()
                    },
            graceSeconds =
                if (
                    json.has(
                        "graceSeconds"
                    )
                ) {
                    json.optInt(
                        "graceSeconds"
                    )
                } else {
                    null
                }
        )
    }

    private companion object {
        const val MAX_EVENTS =
            200

        const val ID_MULTIPLIER =
            1_000L
    }
}
