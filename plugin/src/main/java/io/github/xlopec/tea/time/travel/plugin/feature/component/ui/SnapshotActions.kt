package io.github.xlopec.tea.time.travel.plugin.feature.component.ui

import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.xdebugger.impl.ui.tree.XDebuggerTree
import io.github.xlopec.tea.time.travel.plugin.feature.component.integration.PreviewSnapshot
import io.github.xlopec.tea.time.travel.plugin.feature.component.integration.RemoveAllSnapshots
import io.github.xlopec.tea.time.travel.plugin.feature.component.integration.RemoveSnapshots
import io.github.xlopec.tea.time.travel.plugin.feature.component.integration.ReplaySnapshotMessage
import io.github.xlopec.tea.time.travel.plugin.feature.component.integration.RestartFromSnapshot
import io.github.xlopec.tea.time.travel.plugin.feature.component.integration.ResumeLive
import io.github.xlopec.tea.time.travel.plugin.integration.Message
import io.github.xlopec.tea.time.travel.plugin.model.SnapshotId
import io.github.xlopec.tea.time.travel.plugin.model.State
import io.github.xlopec.tea.time.travel.plugin.model.isStarted
import io.github.xlopec.tea.time.travel.plugin.ui.ToolWindowAction
import io.github.xlopec.tea.time.travel.plugin.ui.ToolWindowActionData
import io.github.xlopec.tea.time.travel.protocol.ComponentId

internal class PreviewSnapshotAction : SnapshotAction(requiresServer = true, ::PreviewSnapshot)

internal class RestartFromSnapshotAction : SnapshotAction(
    requiresServer = true,
    { componentId, snapshotId -> RestartFromSnapshot(componentId, snapshotId, rerunCommands = false) },
)

internal class RestartFromSnapshotRerunningCommandsAction : SnapshotAction(
    requiresServer = true,
    { componentId, snapshotId -> RestartFromSnapshot(componentId, snapshotId, rerunCommands = true) },
)

internal class ReplaySnapshotMessageAction : SnapshotAction(requiresServer = true, ::ReplaySnapshotMessage)

internal class RemoveSnapshotAction : SnapshotAction(requiresServer = false, ::RemoveSnapshots)

internal class RemoveAllSnapshotsAction : SnapshotAction(requiresServer = false, { componentId, _ -> RemoveAllSnapshots(componentId) })

internal class ResumeLiveAction : ToolWindowAction() {

    override fun message(
        e: AnActionEvent,
        data: ToolWindowActionData,
        state: State,
    ): Message? {
        val component = state.debugger.selectedComponent?.let(state.debugger.components::get) ?: return null
        return ResumeLive(component.id).takeIf { state.isStarted && component.previewing != null }
    }
}

// acts on the snapshot selected in the focused snapshot tree of the selected component
internal abstract class SnapshotAction(
    private val requiresServer: Boolean,
    private val message: (ComponentId, SnapshotId) -> Message,
) : ToolWindowAction() {

    override fun message(
        e: AnActionEvent,
        data: ToolWindowActionData,
        state: State,
    ): Message? {
        // keys pressed in the state tree belong to it, even though the snapshot tree keeps its focus state
        if (XDebuggerTree.getTree(e) != null || (requiresServer && !state.isStarted)) return null

        val snapshotId = data.focusedSnapshot ?: return null
        val component = state.debugger.selectedComponent?.let(state.debugger.components::get) ?: return null

        return message(component.id, snapshotId).takeIf { component.snapshots.any { snapshot -> snapshot.meta.id == snapshotId } }
    }
}
