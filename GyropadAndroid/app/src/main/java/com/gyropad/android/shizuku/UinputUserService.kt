package com.gyropad.android.shizuku

import java.io.BufferedWriter
import java.io.OutputStreamWriter

/**
 * Shizuku UserService must itself be an IBinder.
 * The AIDL Stub is instantiated directly by Shizuku in its privileged process.
 */
class UinputUserService : IUinputService.Stub() {
    private var process: Process? = null
    private var stdin: BufferedWriter? = null

    @Synchronized
    override fun start(registerCommandJson: String): Boolean {
        destroyProcess()
        return try {
            val p = ProcessBuilder("/system/bin/uinput", "-")
                .redirectErrorStream(true)
                .start()
            process = p
            stdin = BufferedWriter(OutputStreamWriter(p.outputStream))
            writeLine(registerCommandJson)
            p.isAlive
        } catch (_: Throwable) {
            destroyProcess()
            false
        }
    }

    @Synchronized
    override fun sendCommand(commandJson: String) {
        if (process?.isAlive == true) writeLine(commandJson)
    }

    @Synchronized
    override fun isAlive(): Boolean = process?.isAlive == true

    @Synchronized
    override fun destroy() {
        destroyProcess()
        // Shizuku UserService processes are not ordinary Android Services.
        // Exit after cleanup so Shizuku can finish removing this UserService.
        System.exit(0)
    }

    @Synchronized
    private fun destroyProcess() {
        runCatching { stdin?.close() }
        runCatching { process?.destroy() }
        stdin = null
        process = null
    }

    private fun writeLine(value: String) {
        val writer = stdin ?: return
        writer.write(value)
        writer.newLine()
        writer.flush()
    }
}
