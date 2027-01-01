package com.riccardopinato.phoneguard.service

/** Serialized service admission operations; the Android service supplies its
 * real repository, warning/notification path and post-commit side effects.
 * No test-only state or relaxation is present in the production functions. */
internal object PocketFailureAdmission {
    fun samplingFailure(
        isPocketSession: Boolean,
        phase: AlarmPhase,
        epoch: String?,
        terminate: (String, Set<AlarmPhase>) -> Boolean,
        onWarning: () -> Unit,
        onDurableError: () -> Unit
    ) {
        if (!isPocketSession || phase != AlarmPhase.ARMED) return
        if (!allowTerminal(epoch, setOf(AlarmPhase.ARMED), terminate, onWarning)) return
        onDurableError()
    }

    fun allowTerminal(
        epoch: String?,
        allowedPhases: Set<AlarmPhase>,
        terminate: (String, Set<AlarmPhase>) -> Boolean,
        onWarning: () -> Unit
    ): Boolean {
        if (epoch == null || !terminate(epoch, allowedPhases)) {
            onWarning()
            return false
        }
        return true
    }

    fun allowOwnerResume(
        commitArmed: () -> Boolean,
        onWarning: () -> Unit
    ): Boolean {
        if (!commitArmed()) {
            onWarning()
            return false
        }
        return true
    }

    fun warningState(
        current: AlarmRuntimeState,
        monitoringUnavailable: Boolean,
        message: String
    ): AlarmRuntimeState {
        val phase = if (monitoringUnavailable &&
            current.phase != AlarmPhase.OWNER_CHECK &&
            current.phase != AlarmPhase.TRIGGERED
        ) AlarmPhase.ERROR else current.phase
        return current.copy(
            phase = phase, message = message, persistenceRecoveryRequired = true
        )
    }
}
