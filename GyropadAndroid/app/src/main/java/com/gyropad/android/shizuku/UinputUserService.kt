package com.gyropad.android.shizuku

import android.app.Service
import android.content.Intent
import android.os.IBinder
import java.io.BufferedWriter
import java.io.OutputStreamWriter

/**
 * Shizuku UserService implementation. Shizuku binds this Android Service
 * in its privileged process; the AIDL binder exposes the uinput bridge.
 */
class UinputUserService : Service() {
    private var process: Process? = null
    private var stdin: BufferedWriter? = null

    private val binder = object : IUinputService.Stub() {
        @Synchronized override fun start(registerCommandJson: String): Boolean {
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

        @Synchronized override fun sendCommand(commandJson: String) {
            if (process?.isAlive == true) writeLine(commandJson)
        }

        @Synchronized override fun isAlive(): Boolean = process?.isAlive == true

        @Synchronized override fun destroy() {
            destroyProcess()
        }
    }

    override fun onBind(intent: Intent): IBinder = binder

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

    override fun onDestroy() {
        destroyProcess()
        super.onDestroy()
    }
}
