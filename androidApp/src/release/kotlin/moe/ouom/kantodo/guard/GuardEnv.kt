package moe.ouom.kantodo.guard

internal object GuardEnv {
    val shell = listOf("su")
    const val SCRIPT = "/data/adb/modules/kantodo_guard/guard.sh"
    const val LOG = "/data/adb/kantodo/guard.log"
}
