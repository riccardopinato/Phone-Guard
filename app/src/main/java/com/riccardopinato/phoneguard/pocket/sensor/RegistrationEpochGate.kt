package com.riccardopinato.phoneguard.pocket.sensor

/** Serialized main-looper registration epochs use listener and concrete sensor identity. */
internal class RegistrationEpochGate<L : Any, S : Any> {
    private var listener: L? = null
    private var sensors: List<S> = emptyList()

    val isActive: Boolean get() = listener != null

    fun admit(candidate: L, accepted: List<S>) {
        check(listener == null) { "Previous listener still admitted" }
        sensors = accepted.toList()
        listener = candidate
    }

    fun invalidate(): L? {
        val previous = listener
        listener = null
        sensors = emptyList()
        return previous
    }

    fun admits(candidate: L, sensor: S): Boolean =
        listener === candidate && sensors.any { it === sensor }
}
