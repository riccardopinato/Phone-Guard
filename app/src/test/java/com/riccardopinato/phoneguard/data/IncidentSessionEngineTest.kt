package com.riccardopinato.phoneguard.data

import com.riccardopinato.phoneguard.model.AlarmEvent
import com.riccardopinato.phoneguard.model.AlarmEventEvidence
import com.riccardopinato.phoneguard.model.AlarmEventType
import com.riccardopinato.phoneguard.model.ProtectionMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IncidentSessionEngineTest {

    @Test
    fun groupsLifecycleIntoOneIncident() {
        val events =
            listOf(
                event(
                    id = 4,
                    timestamp = 4_000,
                    type =
                        AlarmEventType.DISARMED
                ),
                event(
                    id = 3,
                    timestamp = 3_000,
                    type =
                        AlarmEventType.TRIGGERED,
                    reason =
                        "accessory disconnected",
                    outputs =
                        "sound=active"
                ),
                event(
                    id = 2,
                    timestamp = 2_000,
                    type =
                        AlarmEventType.ARMED
                ),
                event(
                    id = 1,
                    timestamp = 1_000,
                    type =
                        AlarmEventType.ARMING_STARTED
                )
            )

        val sessions =
            IncidentSessionEngine
                .build(
                    events
                )

        assertEquals(
            1,
            sessions.size
        )

        val session =
            sessions.single()

        assertTrue(
            session.triggered
        )
        assertEquals(
            ProtectionMode.ACCESSORY,
            session.mode
        )
        assertEquals(
            4,
            session.eventCount
        )
        assertEquals(
            4_000L,
            session.endedAt
        )
        assertEquals(
            "accessory disconnected",
            session.triggerReason
        )
    }

    @Test
    fun persistenceWarningsCannotEndAnActiveIncident() {
        val events = listOf(
            event(1, 1_000, AlarmEventType.ARMING_STARTED),
            event(2, 2_000, AlarmEventType.ARMED),
            event(3, 3_000, AlarmEventType.PRE_ALARM_STARTED),
            AlarmEvent(4, 4_000, AlarmEventType.PERSISTENCE_WARNING, "warning"),
            event(5, 5_000, AlarmEventType.OWNER_VERIFIED),
            event(6, 6_000, AlarmEventType.TRIGGERED, reason = "movement"),
            AlarmEvent(7, 7_000, AlarmEventType.PERSISTENCE_WARNING, "warning")
        )
        val open = IncidentSessionEngine.build(events.reversed()).single()
        assertTrue(open.triggered)
        assertEquals(7, open.eventCount)
        assertNull(open.endedAt)
        assertFalse(IncidentSessionEngine.shareReport(open).contains("Ended:"))
        assertTrue(open.events.any { it.type == AlarmEventType.OWNER_VERIFIED })

        val closed = IncidentSessionEngine.build(
            events + event(8, 8_000, AlarmEventType.DISARMED)
        ).single()
        assertEquals(8, closed.eventCount)
        assertEquals(8_000L, closed.endedAt)
        assertEquals(AlarmEventType.DISARMED, closed.events.last().type)
        assertTrue(IncidentSessionEngine.shareReport(closed).contains("Ended:"))
    }

    @Test
    fun legacyExactWarningIsNonterminalButActualErrorsStayTerminal() {
        val legacy = AlarmEvent(
            3, 3_000, AlarmEventType.ERROR,
            "Mode=POCKET; durable protection state not confirmed"
        )
        val nearMatch = AlarmEvent(
            9, 9_000, AlarmEventType.ERROR,
            "Mode=POCKET; durable protection state not confirmed extra"
        )
        val actualError = AlarmEvent(
            6, 6_000, AlarmEventType.ERROR, "Mode=POCKET; sensors insufficient"
        )
        val events = listOf(
            event(1, 1_000, AlarmEventType.ARMING_STARTED),
            event(2, 2_000, AlarmEventType.ARMED),
            legacy,
            event(4, 4_000, AlarmEventType.OWNER_VERIFIED),
            event(5, 5_000, AlarmEventType.TRIGGERED),
            actualError,
            event(7, 7_000, AlarmEventType.ARMING_STARTED),
            event(8, 8_000, AlarmEventType.ARMED),
            nearMatch
        )
        val sessions = IncidentSessionEngine.build(events.reversed())
        assertEquals(2, sessions.size)
        assertEquals(6_000L, sessions.last().endedAt)
        assertEquals(6, sessions.last().eventCount)
        assertTrue(sessions.last().triggered)
        assertEquals(9_000L, sessions.first().endedAt)
        assertEquals(3, sessions.first().eventCount)
        assertEquals(AlarmEventType.ERROR, legacy.type)
        assertEquals(
            AlarmEventType.PERSISTENCE_WARNING,
            IncidentSessionEngine.effectiveEventType(legacy)
        )
        assertEquals(
            AlarmEventType.ERROR,
            IncidentSessionEngine.effectiveEventType(actualError)
        )
        assertEquals(
            AlarmEventType.ERROR,
            IncidentSessionEngine.effectiveEventType(nearMatch)
        )
        for (mode in ProtectionMode.entries) {
            assertEquals(
                AlarmEventType.PERSISTENCE_WARNING,
                IncidentSessionEngine.effectiveEventType(
                    legacy.copy(detail = "Mode=${mode.name}; durable protection state not confirmed")
                )
            )
        }
    }

    @Test
    fun warningAloneDoesNotInventAProtectionSession() {
        val warning = AlarmEvent(
            1, 1_000, AlarmEventType.PERSISTENCE_WARNING, "warning"
        )
        assertTrue(IncidentSessionEngine.build(listOf(warning)).isEmpty())
    }

    @Test
    fun startsNewSessionWhenAnotherArmingBegins() {
        val events =
            listOf(
                event(
                    1,
                    1_000,
                    AlarmEventType.ARMING_STARTED
                ),
                event(
                    2,
                    2_000,
                    AlarmEventType.CANCELED
                ),
                event(
                    3,
                    3_000,
                    AlarmEventType.ARMING_STARTED
                ),
                event(
                    4,
                    4_000,
                    AlarmEventType.ARMED
                )
            )

        val sessions =
            IncidentSessionEngine
                .build(
                    events
                )

        assertEquals(
            2,
            sessions.size
        )
        assertFalse(
            sessions.first()
                .triggered
        )
    }

    @Test
    fun wallClockRollbackDoesNotSplitLifecycle() {
        val events =
            listOf(
                event(
                    1,
                    50_000,
                    AlarmEventType.ARMING_STARTED
                ),
                event(
                    2,
                    49_000,
                    AlarmEventType.ARMED
                ),
                event(
                    3,
                    48_000,
                    AlarmEventType.TRIGGERED,
                    reason = "clock moved"
                ),
                event(
                    4,
                    47_000,
                    AlarmEventType.DISARMED
                )
            )

        val sessions =
            IncidentSessionEngine
                .build(
                    events
                )

        assertEquals(
            1,
            sessions.size
        )
        assertTrue(
            sessions.single()
                .triggered
        )
        assertEquals(
            4,
            sessions.single()
                .eventCount
        )
    }

    @Test
    fun shareReportStatesLocalPrivacyBoundary() {
        val session =
            IncidentSessionEngine
                .build(
                    listOf(
                        event(
                            1,
                            1_000,
                            AlarmEventType.ARMING_STARTED
                        ),
                        event(
                            2,
                            2_000,
                            AlarmEventType.TRIGGERED,
                            reason = "movement"
                        )
                    )
                )
                .single()

        val report =
            IncidentSessionEngine
                .shareReport(
                    session
                )

        assertTrue(
            report.contains(
                "no location or account data"
            )
        )
        assertTrue(
            report.contains(
                "Triggered: yes"
            )
        )
    }

    private fun event(
        id: Long,
        timestamp: Long,
        type: AlarmEventType,
        reason: String? = null,
        outputs: String? = null
    ): AlarmEvent =
        AlarmEvent(
            id = id,
            timestamp = timestamp,
            type = type,
            detail =
                reason.orEmpty(),
            evidence =
                AlarmEventEvidence(
                    mode =
                        ProtectionMode.ACCESSORY,
                    source = "APP",
                    reason = reason,
                    outputSummary = outputs,
                    graceSeconds = 5
                )
        )
}
