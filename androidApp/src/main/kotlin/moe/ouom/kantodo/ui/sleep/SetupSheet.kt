package moe.ouom.kantodo.ui.sleep

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import moe.ouom.kantodo.R
import moe.ouom.kantodo.text.str
import moe.ouom.kantodo.ui.FixRow
import moe.ouom.kantodo.ui.Icon
import moe.ouom.kantodo.ui.IconView
import moe.ouom.kantodo.ui.Palette
import moe.ouom.kantodo.ui.SheetBody
import moe.ouom.kantodo.ui.SheetTitle
import moe.ouom.kantodo.ui.SoftButton
import moe.ouom.kantodo.ui.Text
import moe.ouom.kantodo.ui.press

/** 免 root 守护需要的权限。 */
data class GuardSetup(
    val service: Boolean = false,
    /** 勿扰权限，系统不支持模式效果时为 null。 */
    val mode: Boolean? = null,
    /** 已在电脑上执行过授权命令。 */
    val color: Boolean = false,
    val idle: Boolean = false,
    /** 从电脑或文件安装的应用可能被系统禁止打开无障碍服务。 */
    val restricted: Boolean = false,
)

/** 免 root 守护的授权引导。 */
@Composable
fun SetupSheet(
    setup: GuardSetup,
    canTry: Boolean,
    onService: () -> Unit,
    onAppInfo: () -> Unit,
    onMode: () -> Unit,
    onIdle: () -> Unit,
    onCopy: () -> Unit,
    onTry: () -> Unit,
) = SheetBody {
    SheetTitle(str(R.string.channel_guard))
    Text(str(R.string.setup_about), 16.sp, color = Palette.InkSoft, line = 1.5.em)
    Column {
        StepRow(str(R.string.setup_service), str(R.string.setup_service_about), setup.service, onService)
        if (!setup.service && setup.restricted) FixRow(str(R.string.setup_restricted), str(R.string.setup_restricted_about), onAppInfo)
        if (setup.mode != null && !setup.color) StepRow(str(R.string.setup_mode), str(R.string.setup_mode_about), setup.mode, onMode)
        StepRow(str(R.string.setup_idle), str(R.string.setup_idle_about), setup.idle, onIdle)
        if (!setup.color) {
            if (setup.mode == null) FixRow(str(R.string.setup_veil), str(R.string.setup_gray_about), onCopy)
            else if (setup.mode) FixRow(str(R.string.setup_gray), str(R.string.setup_gray_about), onCopy)
        }
    }
    SoftButton(str(R.string.setup_try), Modifier.fillMaxWidth(), canTry, onClick = onTry)
    Text(str(R.string.setup_module), 13.sp, color = Palette.InkMuted, line = 1.5.em)
}

@Composable
private fun StepRow(title: String, note: String, done: Boolean, onClick: () -> Unit) {
    val on = str(R.string.setup_on)
    Row(
        Modifier.fillMaxWidth().press(depth = .98f, onClick = onClick).semantics { if (done) stateDescription = on }
            .heightIn(min = 56.dp).padding(horizontal = 4.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 14.dp)) {
            Text(title, 17.sp, weight = FontWeight.Medium)
            Text(note, 14.sp, color = Palette.InkSoft)
        }
        if (done) IconView(Icon.Check, Palette.Teal, size = 22.dp) else IconView(Icon.Forward, Palette.Accent, Modifier.padding(horizontal = 4.dp), 14.dp)
    }
}
