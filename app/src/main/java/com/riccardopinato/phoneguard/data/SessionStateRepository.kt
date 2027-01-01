package com.riccardopinato.phoneguard.data

import android.content.Context
import android.os.SystemClock
import java.util.UUID
import com.riccardopinato.phoneguard.model.ProtectionMode
import com.riccardopinato.phoneguard.pocket.model.CalibrationProfile
import com.riccardopinato.phoneguard.pocket.model.GuardMode
import com.riccardopinato.phoneguard.sensor.MotionCalibration
import com.riccardopinato.phoneguard.service.AlarmPhase
import kotlin.math.abs

data class PersistedProtectionSession(
    val phase: AlarmPhase,
    val mode: ProtectionMode,
    val pocketGuardMode: GuardMode?,
    val updatedAtWallClock: Long,
    val journeyEndsAt: Long?,
    val tableCalibration: MotionCalibration?,
    val pocketCalibration: CalibrationProfile?,
    val journeyEndsAtElapsedRealtime: Long? = null,
    val accessoryFingerprints: Set<String> = emptySet(),
    val triggeredAtWallClock: Long? = null,
    val sessionEpoch: String? = null
)

internal enum class RecoveryAction {
    STOP,
    RECALIBRATE,
    RESTORE_TABLE,
    RESTORE_POCKET,
    RESTORE_CHARGING,
    RESTORE_ACCESSORY,
    RESTORE_ALARM
}

internal object SessionRecoveryPolicy {
    private const val BOOT_MARKER_TOLERANCE_MS = 120_000L

    fun sameBoot(
        savedBootMarker: Long,
        currentBootMarker: Long
    ): Boolean {
        if (savedBootMarker <= 0L || currentBootMarker <= 0L) {
            return false
        }

        return abs(savedBootMarker - currentBootMarker) <=
            BOOT_MARKER_TOLERANCE_MS
    }

    fun recoveryTriggeredAt(
        session: PersistedProtectionSession,
        now: Long
    ): Long =
        if (
            session.phase ==
            AlarmPhase.OWNER_CHECK
        ) {
            now
        } else {
            session.triggeredAtWallClock
                ?: session.updatedAtWallClock
        }

    fun recoveryAction(
        session: PersistedProtectionSession,
        now: Long,
        nowElapsedRealtime: Long? = null
    ): RecoveryAction {
        if (
            session.phase == AlarmPhase.TRIGGERED ||
            session.phase == AlarmPhase.OWNER_CHECK
        ) {
            return RecoveryAction.RESTORE_ALARM
        }

        val journeyExpired =
            if (
                nowElapsedRealtime != null &&
                session.journeyEndsAtElapsedRealtime != null
            ) {
                session.journeyEndsAtElapsedRealtime <=
                    nowElapsedRealtime
            } else {
                session.journeyEndsAt != null &&
                    session.journeyEndsAt <= now
            }

        if (
            session.mode == ProtectionMode.JOURNEY &&
            journeyExpired
        ) {
            return RecoveryAction.STOP
        }

        return when (session.phase) {
            AlarmPhase.ARMED ->
                when (session.mode) {
                    ProtectionMode.TABLE ->
                        if (session.tableCalibration != null) {
                            RecoveryAction.RESTORE_TABLE
                        } else {
                            RecoveryAction.RECALIBRATE
                        }

                    ProtectionMode.POCKET,
                    ProtectionMode.BAG,
                    ProtectionMode.JOURNEY ->
                        if (session.pocketCalibration != null) {
                            RecoveryAction.RESTORE_POCKET
                        } else {
                            RecoveryAction.RECALIBRATE
                        }

                    ProtectionMode.CHARGING ->
                        RecoveryAction.RESTORE_CHARGING

                    ProtectionMode.ACCESSORY ->
                        RecoveryAction.RESTORE_ACCESSORY
                }

            AlarmPhase.ARMING,
            AlarmPhase.CALIBRATING ->
                RecoveryAction.RECALIBRATE

            AlarmPhase.TRIGGERED,
            AlarmPhase.OWNER_CHECK ->
                RecoveryAction.RESTORE_ALARM

            AlarmPhase.DISARMED,
            AlarmPhase.ERROR ->
                RecoveryAction.STOP
        }
    }
}

class SessionStateRepository internal constructor(
    context: Context,
    private val terminalStore: SessionTerminalEpochBackend,
    suppliedPreferences: CommittedSessionPreferences? = null
) {
    constructor(context: Context) : this(context, SessionTerminalEpochStore(context.applicationContext))

    private val prefs = suppliedPreferences ?: CommittedSessionPreferences.of(
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    )

    /** Legacy upgraded sessions have one stable epoch until their next fresh arm. */
    private fun currentEpoch(): String? {
        if (!prefs.contains(KEY_PHASE)) return null
        return prefs.getString(KEY_SESSION_EPOCH, null)
            ?: "legacy:" + prefs.getLong(KEY_BOOT_MARKER, 0L)
    }

    /** Terminal epoch is committed independently before clearing prior protection. */
    fun terminateCurrent(expectedEpoch: String, allowedPhases: Set<AlarmPhase>): Boolean = prefs.withLock {
        if (currentEpoch() != expectedEpoch) return@withLock false
        if (terminalStore.isTerminal(expectedEpoch)) return@withLock true
        val phase = read()?.phase ?: return@withLock false
        if (phase !in allowedPhases) return@withLock false
        return@withLock terminalStore.commit(expectedEpoch)
    }

    /** Cleanup is best effort only AFTER a durable exact-epoch terminal record. */
    fun clearTerminated(expectedEpoch: String): Unit = prefs.withLock {
        if (currentEpoch() == expectedEpoch && terminalStore.isTerminal(expectedEpoch)) clear()
        Unit
    }

    fun saveState(
        mode: ProtectionMode,
        phase: AlarmPhase,
        pocketGuardMode: GuardMode? = null,
        journeyEndsAt: Long? = null,
        journeyEndsAtElapsedRealtime: Long? = null,
        triggeredAtWallClock: Long? = null,
        pocketCalibration: CalibrationProfile? = null
    ): Boolean = prefs.withLock {
        if (
            phase == AlarmPhase.DISARMED ||
            phase == AlarmPhase.ERROR
        ) {
            return@withLock clear()
        }

        val previousEpoch = currentEpoch()
        if (phase == AlarmPhase.ARMING && previousEpoch != null &&
            !terminalStore.isTerminal(previousEpoch) && read() != null) return@withLock false
        if (phase != AlarmPhase.ARMING && previousEpoch != null &&
            terminalStore.isTerminal(previousEpoch)) return@withLock false
        val epoch = if (phase == AlarmPhase.ARMING || previousEpoch == null) {
            UUID.randomUUID().toString()
        } else previousEpoch

        val now =
            System.currentTimeMillis()

        val editor =
            prefs.edit()
                .putString(KEY_SESSION_EPOCH, epoch)
                .putString(KEY_PHASE, phase.name)
                .putString(KEY_MODE, mode.name)
                .putLong(KEY_UPDATED_AT, now)
                .putLong(KEY_BOOT_MARKER, currentBootMarker())

        if (
            phase ==
            AlarmPhase.TRIGGERED
        ) {
            val persistedTrigger =
                prefs.getLong(
                    KEY_TRIGGERED_AT,
                    0L
                )
                    .takeIf {
                        it > 0L
                    }

            editor.putLong(
                KEY_TRIGGERED_AT,
                triggeredAtWallClock
                    ?: persistedTrigger
                    ?: now
            )
        } else {
            editor.remove(
                KEY_TRIGGERED_AT
            )
        }

        if (pocketGuardMode == null) {
            editor.remove(KEY_POCKET_GUARD_MODE)
        } else {
            editor.putString(
                KEY_POCKET_GUARD_MODE,
                pocketGuardMode.name
            )
        }

        if (journeyEndsAt == null) {
            editor.remove(KEY_JOURNEY_ENDS_AT)
        } else {
            editor.putLong(KEY_JOURNEY_ENDS_AT, journeyEndsAt)
        }

        if (journeyEndsAtElapsedRealtime == null) {
            editor.remove(
                KEY_JOURNEY_ENDS_AT_ELAPSED
            )
        } else {
            editor.putLong(
                KEY_JOURNEY_ENDS_AT_ELAPSED,
                journeyEndsAtElapsedRealtime
            )
        }

        if (
            phase == AlarmPhase.ARMING ||
            phase == AlarmPhase.CALIBRATING
        ) {
            removeTableCalibration(editor)
            removePocketCalibration(editor)
        }

        if (
            mode !=
            ProtectionMode.ACCESSORY
        ) {
            editor.remove(
                KEY_ACCESSORY_FINGERPRINTS
            )
        }

        if (pocketCalibration != null) writePocketCalibration(editor, pocketCalibration)
        return@withLock editor.commit()
    }

    fun saveTableCalibration(
        calibration: MotionCalibration
    ) {
        prefs.edit()
            .putFloat(KEY_BASELINE_X, calibration.baselineX)
            .putFloat(KEY_BASELINE_Y, calibration.baselineY)
            .putFloat(KEY_BASELINE_Z, calibration.baselineZ)
            .putFloat(KEY_NOISE_FLOOR, calibration.noiseFloor)
            .putBoolean(KEY_HAS_TABLE_CALIBRATION, true)
            .putLong(KEY_BOOT_MARKER, currentBootMarker())
            .putLong(KEY_UPDATED_AT, System.currentTimeMillis())
            .commit()
    }

    private fun writePocketCalibration(
        editor: CommittedSessionPreferences.Editor,
        calibration: CalibrationProfile
    ) {
        editor
            .putString(KEY_POCKET_PROFILE_MODE, calibration.mode.name)
            .putLong(KEY_POCKET_PROFILE_CREATED_AT, calibration.createdAt)
            .putFloat(KEY_POCKET_ENTER_LUX, calibration.enterLux)
            .putFloat(KEY_POCKET_EXIT_LUX, calibration.exitLux)
            .putFloat(KEY_POCKET_MOTION_NOISE, calibration.motionNoise)
            .putFloat(KEY_POCKET_ROTATION_NOISE, calibration.rotationNoise)
            .putInt(KEY_POCKET_SAMPLE_COUNT, calibration.sampleCount)
            .putBoolean(KEY_POCKET_HAS_LIGHT, calibration.hasLightData)
            .putBoolean(KEY_POCKET_HAS_GYRO, calibration.hasGyroscopeData)
            .putBoolean(KEY_HAS_POCKET_CALIBRATION, true)
    }

    fun savePocketCalibration(calibration: CalibrationProfile): Boolean {
        val editor = prefs.edit()
        writePocketCalibration(editor, calibration)
        return editor.putLong(KEY_BOOT_MARKER, currentBootMarker())
            .putLong(KEY_UPDATED_AT, System.currentTimeMillis())
            .commit()
    }

    fun saveAccessoryFingerprints(
        fingerprints: Set<String>
    ) {
        prefs.edit()
            .putStringSet(
                KEY_ACCESSORY_FINGERPRINTS,
                fingerprints.toSet()
            )
            .putLong(
                KEY_UPDATED_AT,
                System.currentTimeMillis()
            )
            .commit()
    }

    fun saveJourneyEnd(
        endAt: Long?,
        endAtElapsedRealtime: Long?
    ) {
        val editor =
            prefs.edit()
                .putLong(KEY_UPDATED_AT, System.currentTimeMillis())

        if (endAt == null) {
            editor.remove(KEY_JOURNEY_ENDS_AT)
        } else {
            editor.putLong(KEY_JOURNEY_ENDS_AT, endAt)
        }

        if (endAtElapsedRealtime == null) {
            editor.remove(
                KEY_JOURNEY_ENDS_AT_ELAPSED
            )
        } else {
            editor.putLong(
                KEY_JOURNEY_ENDS_AT_ELAPSED,
                endAtElapsedRealtime
            )
        }

        editor.commit()
    }

    fun read(): PersistedProtectionSession? = prefs.withLock {
        val phaseName =
            prefs.getString(KEY_PHASE, null)
                ?: return@withLock null
        val epoch = currentEpoch() ?: return@withLock null
        if (terminalStore.isTerminal(epoch)) return@withLock null

        val phase =
            runCatching {
                AlarmPhase.valueOf(phaseName)
            }.getOrNull()
                ?: run {
                    clear()
                    return@withLock null
                }

        if (
            phase == AlarmPhase.DISARMED ||
            phase == AlarmPhase.ERROR
        ) {
            clear()
            return@withLock null
        }

        val savedBootMarker =
            prefs.getLong(KEY_BOOT_MARKER, 0L)

        if (
            !SessionRecoveryPolicy.sameBoot(
                savedBootMarker,
                currentBootMarker()
            )
        ) {
            clear()
            return@withLock null
        }

        val mode =
            runCatching {
                ProtectionMode.valueOf(
                    prefs.getString(
                        KEY_MODE,
                        ProtectionMode.TABLE.name
                    ) ?: ProtectionMode.TABLE.name
                )
            }.getOrDefault(ProtectionMode.TABLE)

        val pocketGuardMode =
            prefs.getString(
                KEY_POCKET_GUARD_MODE,
                null
            )?.let {
                runCatching {
                    GuardMode.valueOf(it)
                }.getOrNull()
            }

        val tableCalibration =
            if (
                prefs.getBoolean(
                    KEY_HAS_TABLE_CALIBRATION,
                    false
                )
            ) {
                MotionCalibration(
                    baselineX = prefs.getFloat(KEY_BASELINE_X, 0f),
                    baselineY = prefs.getFloat(KEY_BASELINE_Y, 0f),
                    baselineZ = prefs.getFloat(KEY_BASELINE_Z, 0f),
                    noiseFloor = prefs.getFloat(KEY_NOISE_FLOOR, 0f)
                )
            } else {
                null
            }

        val pocketCalibration =
            if (
                prefs.getBoolean(
                    KEY_HAS_POCKET_CALIBRATION,
                    false
                )
            ) {
                val profileMode =
                    runCatching {
                        GuardMode.valueOf(
                            prefs.getString(
                                KEY_POCKET_PROFILE_MODE,
                                GuardMode.POCKET.name
                            ) ?: GuardMode.POCKET.name
                        )
                    }.getOrDefault(
                        pocketGuardMode ?: GuardMode.POCKET
                    )

                CalibrationProfile(
                    mode = profileMode,
                    createdAt =
                        prefs.getLong(
                            KEY_POCKET_PROFILE_CREATED_AT,
                            0L
                        ),
                    enterLux =
                        prefs.getFloat(
                            KEY_POCKET_ENTER_LUX,
                            3f
                        ),
                    exitLux =
                        prefs.getFloat(
                            KEY_POCKET_EXIT_LUX,
                            12f
                        ),
                    motionNoise =
                        prefs.getFloat(
                            KEY_POCKET_MOTION_NOISE,
                            0.03f
                        ),
                    rotationNoise =
                        prefs.getFloat(
                            KEY_POCKET_ROTATION_NOISE,
                            0.05f
                        ),
                    sampleCount =
                        prefs.getInt(
                            KEY_POCKET_SAMPLE_COUNT,
                            0
                        ),
                    hasLightData =
                        prefs.getBoolean(
                            KEY_POCKET_HAS_LIGHT,
                            false
                        ),
                    hasGyroscopeData =
                        prefs.getBoolean(
                            KEY_POCKET_HAS_GYRO,
                            false
                        )
                )
            } else {
                null
            }

        return@withLock PersistedProtectionSession(
            phase = phase,
            mode = mode,
            pocketGuardMode = pocketGuardMode,
            updatedAtWallClock =
                prefs.getLong(KEY_UPDATED_AT, 0L),
            sessionEpoch = epoch,
            journeyEndsAt =
                if (prefs.contains(KEY_JOURNEY_ENDS_AT)) {
                    prefs.getLong(KEY_JOURNEY_ENDS_AT, 0L)
                        .takeIf { it > 0L }
                } else {
                    null
                },
            tableCalibration = tableCalibration,
            pocketCalibration = pocketCalibration,
            journeyEndsAtElapsedRealtime =
                if (
                    prefs.contains(
                        KEY_JOURNEY_ENDS_AT_ELAPSED
                    )
                ) {
                    prefs.getLong(
                        KEY_JOURNEY_ENDS_AT_ELAPSED,
                        0L
                    ).takeIf { it > 0L }
                } else {
                    null
                },
            accessoryFingerprints =
                prefs.getStringSet(
                    KEY_ACCESSORY_FINGERPRINTS,
                    emptySet()
                )
                    ?.toSet()
                    ?: emptySet(),
            triggeredAtWallClock =
                prefs.getLong(
                    KEY_TRIGGERED_AT,
                    0L
                )
                    .takeIf {
                        it > 0L
                    }
        )
    }

    fun clear(): Boolean = prefs.edit().clear().commit()

    private fun currentBootMarker(): Long =
        System.currentTimeMillis() -
            SystemClock.elapsedRealtime()

    private fun removeTableCalibration(
        editor: CommittedSessionPreferences.Editor
    ) {
        editor
            .remove(KEY_BASELINE_X)
            .remove(KEY_BASELINE_Y)
            .remove(KEY_BASELINE_Z)
            .remove(KEY_NOISE_FLOOR)
            .putBoolean(KEY_HAS_TABLE_CALIBRATION, false)
    }

    private fun removePocketCalibration(
        editor: CommittedSessionPreferences.Editor
    ) {
        editor
            .remove(KEY_POCKET_PROFILE_MODE)
            .remove(KEY_POCKET_PROFILE_CREATED_AT)
            .remove(KEY_POCKET_ENTER_LUX)
            .remove(KEY_POCKET_EXIT_LUX)
            .remove(KEY_POCKET_MOTION_NOISE)
            .remove(KEY_POCKET_ROTATION_NOISE)
            .remove(KEY_POCKET_SAMPLE_COUNT)
            .remove(KEY_POCKET_HAS_LIGHT)
            .remove(KEY_POCKET_HAS_GYRO)
            .putBoolean(KEY_HAS_POCKET_CALIBRATION, false)
    }

    private companion object {
        const val PREFS_NAME = "protection_runtime_session"
        const val KEY_SESSION_EPOCH = "session_epoch"
        const val KEY_PHASE = "phase"
        const val KEY_MODE = "mode"
        const val KEY_POCKET_GUARD_MODE = "pocket_guard_mode"
        const val KEY_UPDATED_AT = "updated_at"
        const val KEY_BOOT_MARKER = "boot_marker"
        const val KEY_JOURNEY_ENDS_AT = "journey_ends_at"
        const val KEY_JOURNEY_ENDS_AT_ELAPSED =
            "journey_ends_at_elapsed"
        const val KEY_ACCESSORY_FINGERPRINTS =
            "accessory_fingerprints"
        const val KEY_TRIGGERED_AT =
            "triggered_at_wall_clock"

        const val KEY_HAS_TABLE_CALIBRATION = "has_table_calibration"
        const val KEY_BASELINE_X = "baseline_x"
        const val KEY_BASELINE_Y = "baseline_y"
        const val KEY_BASELINE_Z = "baseline_z"
        const val KEY_NOISE_FLOOR = "noise_floor"

        const val KEY_HAS_POCKET_CALIBRATION = "has_pocket_calibration"
        const val KEY_POCKET_PROFILE_MODE = "pocket_profile_mode"
        const val KEY_POCKET_PROFILE_CREATED_AT = "pocket_profile_created_at"
        const val KEY_POCKET_ENTER_LUX = "pocket_enter_lux"
        const val KEY_POCKET_EXIT_LUX = "pocket_exit_lux"
        const val KEY_POCKET_MOTION_NOISE = "pocket_motion_noise"
        const val KEY_POCKET_ROTATION_NOISE = "pocket_rotation_noise"
        const val KEY_POCKET_SAMPLE_COUNT = "pocket_sample_count"
        const val KEY_POCKET_HAS_LIGHT = "pocket_has_light"
        const val KEY_POCKET_HAS_GYRO = "pocket_has_gyro"
    }
}
