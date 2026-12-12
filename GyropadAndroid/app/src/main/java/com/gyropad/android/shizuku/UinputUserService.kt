package com.gyropad.android.shizuku

import java.io.BufferedWriter
import java.io.OutputStreamWriter

class UinputUserService : IUinputService.Stub() {
    private var process: Process? = null
    private var stdin: BufferedWriter? = null

    @Synchronized override fun start(registerCommandJson: String): Boolean {
        destroy()
        return try {
            val p = ProcessBuilder("/system/bin/uinput", "-").redirectErrorStream(true).start()
            process = p
            stdin = BufferedWriter(OutputStreamWriter(p.outputStream))
            writeLine(registerCommandJson)
            p.isAlive
        } catch (_: Throwable) {
            destroy()
            false
        }
    }

    @Synchronized override fun sendCommand(commandJson: String) {
        if (process?.isAlive == true) writeLine(commandJson)
    }

    override fun isAlive(): Boolean = process?.isAlive == true

    @Synchronized override fun destroy() {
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