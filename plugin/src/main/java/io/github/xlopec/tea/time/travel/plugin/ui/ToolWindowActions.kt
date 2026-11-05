package io.github.xlopec.tea.time.travel.plugin.ui

import androidx.compose.runtime.staticCompositionLocalOf
import com.intellij.openapi.Disposable
import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.DataKey
import com.intellij.openapi.actionSystem.DataSink
import com.intellij.openapi.actionSystem.UiDataProvider
import com.intellij.openapi.project.DumbAwareAction
import io.github.xlopec.tea.time.travel.plugin.feature.component.ui.MessageHandler
import io.github.xlopec.tea.time.travel.plugin.feature.server.StartServer
import io.github.xlopec.tea.time.travel.plugin.feature.server.StopServer
import io.github.xlopec.tea.time.travel.plugin.integration.Message
import io.github.xlopec.tea.time.travel.plugin.model.SnapshotId
import io.github.xlopec.tea.time.travel.plugin.model.State
import io.github.xlopec.tea.time.travel.plugin.model.canStart
import io.github.xlopec.tea.time.travel.plugin.model.isStarted
import java.awt.BorderLayout
import javax.swing.JComponent
import javax.swing.JPanel

private val ToolWindowActionIds = listOf(
    "TeaTimeTravel.PreviewSnapshot",
    "TeaTimeTravel.RestartFromSnapshot",
    "TeaTimeTravel.RestartFromSnapshotRerunningCommands",
    "TeaTimeTravel.ReplaySnapshotMessage",
    "TeaTimeTravel.ResumeLive",
    "TeaTimeTravel.RemoveSnapshot",
    "TeaTimeTravel.RemoveAllSnapshots",
    "TeaTimeTravel.StartServer",
    "TeaTimeTravel.StopServer",
)

// the IDE looks action data up in the Swing hierarchy, so the composition keeps what the tool window's actions act on here
internal class ToolWindowActionData {
    var state: State? = null
    var handler: MessageHandler = {}
    var focusedSnapshot: SnapshotId? = null
}

internal val ToolWindowActionDataKey = DataKey.create<ToolWindowActionData>("TeaTimeTravel.ToolWindowActionData")

internal val LocalToolWindowActionData = staticCompositionLocalOf<ToolWindowActionData?> { null }

// shortcuts registered on the panel win over the IDE's global ones while the tool window has focus, e.g. Resume Program's F9
internal class ToolWindowPanel(
    content: JComponent,
    private val actionData: ToolWindowActionData,
    parentDisposable: Disposable,
) : JPanel(BorderLayout()), UiDataProvider {

    init {
        add(content)
        ToolWindowActionIds.forEach { id -> ActionManager.getInstance().getAction(id).registerCustomShortcutSet(this, parentDisposable) }
    }

    override fun uiDataSnapshot(
        sink: DataSink,
    ) {
        sink[ToolWindowActionDataKey] = actionData
    }
}

internal class StartServerAction : ToolWindowAction() {

    override fun message(
        e: AnActionEvent,
        data: ToolWindowActionData,
        state: State,
    ): Message? = StartServer.takeIf { state.canStart }
}

internal class StopServerAction : ToolWindowAction() {

    override fun message(
        e: AnActionEvent,
        data: ToolWindowActionData,
        state: State,
    ): Message? = StopServer.takeIf { state.isStarted }
}

// the composition updates the data on the EDT, so the actions read it there
internal abstract class ToolWindowAction : DumbAwareAction() {

    override fun getActionUpdateThread() = ActionUpdateThread.EDT

    override fun update(
        e: AnActionEvent,
    ) {
        e.presentation.isEnabled = message(e) != null
    }

    override fun actionPerformed(
        e: AnActionEvent,
    ) {
        val data = e.getData(ToolWindowActionDataKey) ?: return
        message(e)?.let(data.handler)
    }

    private fun message(
        e: AnActionEvent,
    ): Message? {
        val data = e.getData(ToolWindowActionDataKey) ?: return null
        val state = data.state ?: return null
        return message(e, data, state)
    }

    protected abstract fun message(
        e: AnActionEvent,
        data: ToolWindowActionData,
        state: State,
    ): Message?
}
