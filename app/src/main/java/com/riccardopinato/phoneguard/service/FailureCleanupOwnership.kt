package com.riccardopinato.phoneguard.service

/**
 * Main-thread-only ownership of a delayed automatic ERROR cleanup.
 * A fresh failure replaces any previous ticket, and finishing or starting
 * an activation invalidates it. A phase check alone cannot distinguish
 * two ERROR states belonging to different activations.
 */
internal class FailureCleanupOwnership {
    private var pending: Any? = null

    fun begin(): Any = Any().also { pending = it }

    fun invalidate() {
        pending = null
    }

    /** Consume at most once, only while the matching failure is still live. */
    fun claim(ticket: Any, phase: AlarmPhase): Boolean {
        if (pending !== ticket) return false
        pending = null
        return phase == AlarmPhase.ERROR
    }
}
