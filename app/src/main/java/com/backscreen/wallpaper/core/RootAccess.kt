package com.backscreen.wallpaper.core

import android.content.Context
import kotlin.concurrent.thread

/** Direct Root is tried only after the user selects it, or after a previously granted selection. */
object RootAccess {
    @Volatile
    var ready = false
        private set

    var checking = false
        private set

    fun restore(context: Context) {
        if (prefs(context).getBoolean("enabled", false)) request(context)
    }

    fun request(context: Context, finished: (Boolean) -> Unit = {}) {
        if (checking) return
        val app = context.applicationContext
        checking = true
        thread(name = "BackScreen-root-check") {
            val result = runCatching {
                RearCommands.exec(30_000) {
                    ProcessBuilder("su", "-c", "exec /system/bin/id -u").start()
                }
            }.getOrNull()
            val granted = result?.code == 0 && result.out.trim() == "0"
            BackScreen.mainHandler.post {
                checking = false
                ready = granted
                prefs(app).edit().putBoolean("enabled", granted).apply()
                KeeperService.instance?.onAccessReady()
                finished(granted)
            }
        }
    }

    internal fun shellCommand(command: Array<String>): String =
        command.joinToString(" ", prefix = "exec ") { "'" + it.replace("'", "'\"'\"'") + "'" }

    private fun prefs(context: Context) = context.getSharedPreferences("root_access", Context.MODE_PRIVATE)
}
