package moe.ouom.kantodo.focus

import android.content.Context
import android.content.Intent
import java.util.UUID
import moe.ouom.kantodo.KantodoApp
import moe.ouom.kantodo.core.FocusTimer
import moe.ouom.kantodo.core.Task
import moe.ouom.kantodo.core.Tree
import moe.ouom.kantodo.data.FocusSession

/** 专注的状态控制，界面、通知和服务共用。 */
class FocusControl(private val app: KantodoApp) {
    private val store get() = app.focus
    private fun now() = System.currentTimeMillis()

    /** [minutes] 为 null 表示不限时。 */
    fun start(task: Task?, minutes: Int?) {
        val s = app.settings.values.value
        val timer = FocusTimer.ofMinutes(minutes ?: MAX_OPEN_MINUTES)
        store.set(
            FocusSession(
                id = UUID.randomUUID().toString(), taskId = task?.id, title = task?.title.orEmpty(), timer = timer.start(now()),
                open = minutes == null, species = s.species, startedAt = now(), strict = s.strict,
            ),
        )
        app.notifier.dismissFocus()
        task?.let { app.notifier.dismissTask(it.id) }
        ensureService()
    }

    /** 前台服务只能在应用可见时启动，被系统停止后回到应用时补上。 */
    fun ensureService() {
        val s = store.session.value ?: return
        if (app.visible.value && !s.timer.finished(now())) app.startService(Intent(app as Context, FocusService::class.java))
    }

    fun toggle() = update { s -> s.copy(timer = if (s.timer.running) s.timer.pause(now()) else s.timer.start(now()), awayAt = null) }

    fun extend(minutes: Int) {
        update { s -> s.copy(timer = s.timer.extend(minutes * 60_000L, now()).start(now()), awayAt = null) }
        app.notifier.dismissFocus()
        ensureService()
    }

    /** 切换任务，计时不中断。 */
    fun switchTo(task: Task?) = update { it.copy(taskId = task?.id, title = task?.title.orEmpty()) }

    fun setStrict(on: Boolean) {
        app.settings.update { it.copy(strict = on) }
        update { it.copy(strict = on) }
    }

    /** 离开超时，按离开时刻暂停。 */
    fun leave(since: Long) = update { s -> if (s.timer.running) s.copy(timer = s.timer.pause(since), awayAt = since) else s }

    /** 返回应用。返回值为离开时长，未因此暂停为 null。 */
    fun back(): Long? {
        val s = store.session.value ?: return null
        val since = s.awayAt ?: return null
        store.set(s.copy(timer = s.timer.start(now()), awayAt = null))
        app.notifier.dismissFocus()
        return now() - since
    }

    /** 计时结束。先保存记录，任务是否完成由用户决定。 */
    suspend fun finished() {
        val s = store.session.value ?: return
        if (!s.timer.finished(now() + 1000)) return
        val tree = store.plant(s, now())
        if (!app.visible.value) app.notifier.focusEnd(s, tree)
    }

    /** 结束本轮，[done] 为同时完成的任务。 */
    suspend fun end(done: Task?): Tree? {
        val s = store.session.value ?: return null
        val tree = store.plant(s, now())
        store.set(null)
        app.notifier.dismissFocus()
        if (done != null && !done.done) {
            // 有时长的任务按签到处理，从专注开始时计
            if (done.lasting) {
                app.tasks.start(done.id, true, s.startedAt)
                app.tasks.settle()
            } else app.tasks.setDone(done.id, true)
        }
        return tree
    }

    private fun update(block: (FocusSession) -> FocusSession) {
        val s = store.session.value ?: return
        store.set(block(s))
    }

    companion object {
        const val DEFAULT_MINUTES = 25
        const val MAX_OPEN_MINUTES = 240
    }
}
