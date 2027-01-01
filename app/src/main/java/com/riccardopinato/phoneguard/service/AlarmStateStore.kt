package com.riccardopinato.phoneguard.service

import com.riccardopinato.phoneguard.model.ProtectionMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.UUID

enum class AlarmPhase {
    DISARMED,
    ARMING,
    CALIBRATING,
    ARMED,
    OWNER_CHECK,
    TRIGGERED,
    ERROR
}

data class AlarmRuntimeState(
    val phase: AlarmPhase = AlarmPhase.DISARMED,
    val mode: ProtectionMode = ProtectionMode.TABLE,
    val countdownSeconds: Int = 0,
    val message: String = "Pronto",
    val lastMotionDelta: Float = 0f,
    val confidenceScore: Int = 0,
    val detectorState: String? = null,
    val ownerCheckDeadline: Long? = null,
    val journeyEndsAt: Long? = null,
    val triggeredAt: Long? = null,
    val preArmCancellationId: String? = null,
    val persistenceRecoveryRequired: Boolean = false
)

/** No-auth cancellation is confined to the same fresh, still-preparing activation.
 * Restoration or re-calibration after a protected state must remain authenticated.
 */
internal object PreArmCancellationPolicy {
    fun isPreparing(phase: AlarmPhase): Boolean =
        phase == AlarmPhase.ARMING ||
            phase == AlarmPhase.CALIBRATING ||
            phase == AlarmPhase.ERROR

    fun canCancel(current: AlarmRuntimeState, requestedId: String?): Boolean =
        requestedId != null &&
            requestedId == current.preArmCancellationId &&
            isPreparing(current.phase)
}

object AlarmStateStore {

    private val _state =
        MutableStateFlow(AlarmRuntimeState())

    val state: StateFlow<AlarmRuntimeState> =
        _state.asStateFlow()

    // Only the fresh beginArming path grants a process-local cancellation ID.
    // Saved sessions do not prove that a later calibration was never protected.
    internal fun beginFreshPreArm(value: AlarmRuntimeState) {
        require(value.phase == AlarmPhase.ARMING)
        _state.value = value.copy(preArmCancellationId = UUID.randomUUID().toString())
    }

    fun update(value: AlarmRuntimeState) {
        _state.update { current ->
            value.copy(
                persistenceRecoveryRequired = value.persistenceRecoveryRequired || current.persistenceRecoveryRequired,
                preArmCancellationId = current.preArmCancellationId?.takeIf {
                    PreArmCancellationPolicy.isPreparing(current.phase) &&
                        PreArmCancellationPolicy.isPreparing(value.phase)
                }
            )
        }
    }

    fun reset() {
        _state.value = AlarmRuntimeState()
    }
}
