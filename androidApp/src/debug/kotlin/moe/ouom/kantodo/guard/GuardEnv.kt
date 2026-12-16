package moe.ouom.kantodo.guard

import android.os.Build

/** 模拟器没有 su，改连 adb shell 开的本机端口，见 guard/android-ksu/emulator.sh。 */
internal object GuardEnv {
    private val emulator = Build.HARDWARE == "ranchu"
    val shell = if (emulator) listOf("nc", "127.0.0.1", "7777") else listOf("su")
    val SCRIPT = if (emulator) "/data/local/tmp/kantodo/guard.sh" else "/data/adb/modules/kantodo_guard/guard.sh"
    val LOG = if (emulator) "/data/local/tmp/kantodo/d/guard.log" else "/data/adb/kantodo/guard.log"
}
