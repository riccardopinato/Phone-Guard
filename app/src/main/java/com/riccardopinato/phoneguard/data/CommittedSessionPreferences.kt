package com.riccardopinato.phoneguard.data

import android.content.SharedPreferences
import java.util.IdentityHashMap
import java.util.UUID

/**
 * Single process-wide committed view of the runtime session preferences.
 * SharedPreferences.commit(false) may already mutate its in-memory map.
 * Never read that map again after initialization or use it as the source
 * of a later edit. Every attempt writes a complete committed-view candidate.
 */
internal class CommittedSessionPreferences(
    initial: Map<String, *>,
    private val persist: (Map<String, Any>) -> Boolean
) {
    private var committed: Map<String, Any> = initial
        .filterKeys { it != COMMIT_NONCE }
        .mapValues { (_, value) -> copyValue(requireNotNull(value)) }

    fun <T> withLock(block: () -> T): T = synchronized(this, block)

    fun contains(key: String) = withLock { committed.containsKey(key) }
    fun getString(key: String, default: String?): String? =
        withLock { (committed[key] as String?) ?: default }
    fun getLong(key: String, default: Long): Long =
        withLock { (committed[key] as Long?) ?: default }
    fun getFloat(key: String, default: Float): Float =
        withLock { (committed[key] as Float?) ?: default }
    fun getInt(key: String, default: Int): Int =
        withLock { (committed[key] as Int?) ?: default }
    fun getBoolean(key: String, default: Boolean): Boolean =
        withLock { (committed[key] as Boolean?) ?: default }

    @Suppress("UNCHECKED_CAST")
    fun getStringSet(key: String, default: Set<String>?): Set<String>? =
        withLock { ((committed[key] as Set<String>?) ?: default)?.toSet() }

    fun edit(): Editor = Editor(this)

    private fun applyChanges(
        clear: Boolean,
        changed: Map<String, Any>,
        removed: Set<String>
    ): Boolean = withLock {
        val candidate = if (clear) mutableMapOf() else committed.toMutableMap()
        removed.forEach { candidate.remove(it) }
        changed.forEach { (key, value) -> candidate[key] = copyValue(value) }
        val immutable = candidate.toMap()
        // Only a positively acknowledged platform commit advances the view.
        if (!persist(immutable)) return@withLock false
        committed = immutable
        true
    }

    class Editor internal constructor(private val owner: CommittedSessionPreferences) {
        private var clear = false
        private val changed = mutableMapOf<String, Any>()
        private val removed = mutableSetOf<String>()

        fun clear() = apply { clear = true }
        fun remove(key: String) = apply { changed.remove(key); removed.add(key) }
        private fun put(key: String, value: Any?) = apply {
            if (value == null) remove(key) else {
                removed.remove(key)
                changed[key] = copyValue(value)
            }
        }
        fun putString(key: String, value: String?) = put(key, value)
        fun putLong(key: String, value: Long) = put(key, value)
        fun putFloat(key: String, value: Float) = put(key, value)
        fun putInt(key: String, value: Int) = put(key, value)
        fun putBoolean(key: String, value: Boolean) = put(key, value)
        fun putStringSet(key: String, value: Set<String>?) = put(key, value)
        fun commit(): Boolean = owner.applyChanges(clear, changed, removed)
    }

    companion object {
        private const val COMMIT_NONCE = "_runtime_commit_nonce"
        // Android caches SharedPreferences instances per file/process. The
        // exact same store is shared by every repository consumer.
        private val stores = IdentityHashMap<SharedPreferences, CommittedSessionPreferences>()

        fun of(prefs: SharedPreferences): CommittedSessionPreferences = synchronized(stores) {
            stores[prefs] ?: CommittedSessionPreferences(prefs.all) { candidate ->
                try {
                    val editor = prefs.edit().clear()
                    for ((key, value) in candidate) {
                        when (value) {
                            is String -> editor.putString(key, value)
                            is Long -> editor.putLong(key, value)
                            is Float -> editor.putFloat(key, value)
                            is Int -> editor.putInt(key, value)
                            is Boolean -> editor.putBoolean(key, value)
                            is Set<*> -> editor.putStringSet(key, value.map { it as String }.toSet())
                            else -> error("Unsupported runtime session preference")
                        }
                    }
                    // Force a real write even when a prior failed editor already
                    // placed identical candidate values in SharedPreferences memory.
                    editor.putString(COMMIT_NONCE, UUID.randomUUID().toString()).commit()
                } catch (_: RuntimeException) {
                    false
                }
            }.also { stores[prefs] = it }
        }

        private fun copyValue(value: Any): Any = when (value) {
            is String, is Long, is Float, is Int, is Boolean -> value
            is Set<*> -> value.map { it as String }.toSet()
            else -> error("Unsupported runtime session preference")
        }
    }
}
