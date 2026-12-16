package moe.ouom.kantodo.data

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import moe.ouom.kantodo.core.FocusTimer
import moe.ouom.kantodo.core.Forest
import moe.ouom.kantodo.core.Species
import moe.ouom.kantodo.core.Tree
import moe.ouom.kantodo.notify.Reminders

/** [taskId] 为 null 表示自由专注。 */
data class FocusSession(
    val id: String,
    val taskId: String?,
    val title: String,
    val timer: FocusTimer,
    /** 不限时，正计时。 */
    val open: Boolean,
    val species: Species,
    val startedAt: Long,
    val strict: Boolean,
    /** 因离开应用而暂停的时刻。 */
    val awayAt: Long? = null,
)

/** 计时状态持久化，进程被杀后可恢复。 */
class FocusStore(context: Context, private val trees: TreeDao, private val reminders: Reminders) {
    private val prefs = context.getSharedPreferences("focus", Context.MODE_PRIVATE)
    private val state = MutableStateFlow(read())
    val session: StateFlow<FocusSession?> = state
    val forest: Flow<List<Tree>> = trees.observe().map { rows -> rows.map { it.toTree() } }

    fun set(session: FocusSession?) {
        state.value = session
        prefs.edit {
            clear()
            if (session != null) {
                putString("id", session.id)
                putString("task", session.taskId)
                putString("title", session.title)
                putLong("total", session.timer.totalMs)
                putLong("left", session.timer.leftMs)
                session.timer.endsAt?.let { putLong("ends", it) }
                putBoolean("open", session.open)
                putInt("species", session.species.ordinal)
                putLong("started", session.startedAt)
                putBoolean("strict", session.strict)
                session.awayAt?.let { putLong("away", it) }
            }
        }
        reminders.focusEnd(session?.timer?.endsAt)
    }

    /** 保存本轮的树。编号相同则覆盖，加时后不会重复。过短返回 null。 */
    suspend fun plant(session: FocusSession, now: Long): Tree? {
        val tree = Tree(session.id, session.taskId, session.title, session.species, session.startedAt, session.timer.spent(now))
        if (tree.spentMs < Forest.MIN_MINUTES * 60_000L) return null
        trees.put(tree.toRow())
        return tree
    }

    suspend fun treesSince(from: Long): List<Tree> = trees.since(from).map { it.toTree() }

    private fun read(): FocusSession? {
        val id = prefs.getString("id", null) ?: return null
        val ends = if (prefs.contains("ends")) prefs.getLong("ends", 0) else null
        return FocusSession(
            id = id,
            taskId = prefs.getString("task", null),
            title = prefs.getString("title", null).orEmpty(),
            timer = FocusTimer(prefs.getLong("total", 0), prefs.getLong("left", 0), ends),
            open = prefs.getBoolean("open", false),
            species = Species.entries.getOrElse(prefs.getInt("species", 0)) { Species.CAMPHOR },
            startedAt = prefs.getLong("started", 0),
            strict = prefs.getBoolean("strict", true),
            awayAt = if (prefs.contains("away")) prefs.getLong("away", 0) else null,
        )
    }
}
