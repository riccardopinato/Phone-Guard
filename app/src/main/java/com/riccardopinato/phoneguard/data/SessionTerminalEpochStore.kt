package com.riccardopinato.phoneguard.data

import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/** This marker is separate from SharedPreferences: commit(false) there may
 * already alter the in-memory map. Do not clear the old persisted session
 * until its exact terminal epoch has independently committed. */
internal interface SessionTerminalEpochBackend {
    fun isTerminal(epoch: String): Boolean
    fun commit(epoch: String): Boolean
}

internal class SessionTerminalEpochStore(context: Context) : SessionTerminalEpochBackend {
    private val root = context.noBackupFilesDir

    private fun marker(epoch: String): AtomicFile? {
        if (!epoch.matches(Regex("(?:[0-9a-f-]{36}|legacy:-?[0-9]+)"))) return null
        // One independent record per epoch. Never overwrite another epoch,
        // even if a newer preferences mutation failed or memory was stale.
        return AtomicFile(File(root, "protection_terminal_" + epoch.replace(':', '_')))
    }

    override fun isTerminal(epoch: String): Boolean = synchronized(lock) {
        val file = marker(epoch) ?: return@synchronized false
        try {
            file.readFully().contentEquals(epoch.toByteArray(Charsets.UTF_8))
        } catch (_: IOException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }

    override fun commit(epoch: String): Boolean = synchronized(lock) {
        val file = marker(epoch) ?: return@synchronized false
        if (isTerminal(epoch)) return@synchronized true
        var pending: FileOutputStream? = null
        try {
            val stream = file.startWrite()
            pending = stream
            stream.write(epoch.toByteArray(Charsets.UTF_8))
            // Explicit sync: never rely solely on AtomicFile's logging behavior.
            stream.fd.sync()
            file.finishWrite(stream)
            pending = null
            isTerminal(epoch)
        } catch (_: IOException) {
            pending?.let { file.failWrite(it) }
            false
        } catch (_: SecurityException) {
            pending?.let { file.failWrite(it) }
            false
        }
    }

    private companion object {
        val lock = Any()
    }
}
