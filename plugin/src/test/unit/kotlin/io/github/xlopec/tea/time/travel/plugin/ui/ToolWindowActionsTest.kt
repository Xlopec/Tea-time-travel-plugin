package io.github.xlopec.tea.time.travel.plugin.ui

import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.KeyboardShortcut
import com.intellij.openapi.actionSystem.impl.SimpleDataContext
import com.intellij.openapi.keymap.KeymapManager
import com.intellij.openapi.util.Disposer
import com.intellij.testFramework.TestActionEvent
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.xdebugger.impl.ui.tree.XDebuggerTree
import io.github.xlopec.tea.time.travel.plugin.data.NonEmptyComponentDebugState
import io.github.xlopec.tea.time.travel.plugin.data.StartedFromPairs
import io.github.xlopec.tea.time.travel.plugin.data.TestComponentId1
import io.github.xlopec.tea.time.travel.plugin.data.TestSnapshotId1
import io.github.xlopec.tea.time.travel.plugin.data.TestSnapshotMeta1
import io.github.xlopec.tea.time.travel.plugin.data.ValidTestSettings
import io.github.xlopec.tea.time.travel.plugin.feature.component.integration.PreviewSnapshot
import io.github.xlopec.tea.time.travel.plugin.feature.component.ui.StateTree
import io.github.xlopec.tea.time.travel.plugin.integration.Message
import io.github.xlopec.tea.time.travel.plugin.model.SnapshotId
import io.github.xlopec.tea.time.travel.plugin.model.State
import javax.swing.KeyStroke
import kotlin.test.assertTrue

class ToolWindowActionsTest : BasePlatformTestCase() {

    fun `test preview in app is bound to Enter`() {
        assertEquals(listOf(Shortcut("ENTER")), shortcuts(DefaultKeymap, "TeaTimeTravel.PreviewSnapshot"))
        assertEquals(listOf(Shortcut("ENTER")), shortcuts(MacKeymap, "TeaTimeTravel.PreviewSnapshot"))
    }

    fun `test preview in app asks the app to preview the focused snapshot`() {
        val messages = mutableListOf<Message>()

        perform("TeaTimeTravel.PreviewSnapshot", ActionData(StartedState, messages, TestSnapshotId1))

        assertEquals(listOf<Message>(PreviewSnapshot(TestComponentId1, TestSnapshotId1)), messages)
    }

    fun `test preview in app is disabled without a focused snapshot`() {
        assertFalse(isEnabled("TeaTimeTravel.PreviewSnapshot", ActionData(StartedState, focusedSnapshot = null)))
    }

    fun `test preview in app is disabled while the server is stopped`() {
        assertFalse(isEnabled("TeaTimeTravel.PreviewSnapshot", ActionData(State(StartedState.debugger), focusedSnapshot = TestSnapshotId1)))
    }

    fun `test preview in app leaves keys pressed in the state tree to it`() {
        val stateTree = StateTree(project)
        Disposer.register(testRootDisposable, stateTree)

        assertFalse(isEnabled("TeaTimeTravel.PreviewSnapshot", ActionData(StartedState, focusedSnapshot = TestSnapshotId1), stateTree))
    }
}

private const val DefaultKeymap = "\$default"
private const val MacKeymap = "Mac OS X 10.5+"

private val StartedState = StartedFromPairs(ValidTestSettings, NonEmptyComponentDebugState(TestComponentId1, TestSnapshotMeta1))

@Suppress("TestFunctionName")
private fun ActionData(
    state: State,
    messages: MutableList<Message> = mutableListOf(),
    focusedSnapshot: SnapshotId?,
) = ToolWindowActionData().apply {
    this.state = state
    this.handler = { message -> messages += message }
    this.focusedSnapshot = focusedSnapshot
}

@Suppress("TestFunctionName")
private fun Shortcut(
    keyStroke: String,
) = KeyboardShortcut(KeyStroke.getKeyStroke(keyStroke), null)

private fun shortcuts(
    keymap: String,
    actionId: String,
) = KeymapManager.getInstance().getKeymap(keymap)!!.getShortcuts(actionId).toList()

private fun event(
    actionId: String,
    data: ToolWindowActionData,
    focusedStateTree: XDebuggerTree? = null,
) = TestActionEvent.createTestEvent(
    ActionManager.getInstance().getAction(actionId),
    SimpleDataContext.builder()
        .add(ToolWindowActionDataKey, data)
        .add(XDebuggerTree.XDEBUGGER_TREE_KEY, focusedStateTree)
        .build(),
)

private fun isEnabled(
    actionId: String,
    data: ToolWindowActionData,
    focusedStateTree: XDebuggerTree? = null,
): Boolean {
    val event = event(actionId, data, focusedStateTree)
    ActionManager.getInstance().getAction(actionId).update(event)
    return event.presentation.isEnabled
}

private fun perform(
    actionId: String,
    data: ToolWindowActionData,
) {
    val event = event(actionId, data)
    val action = ActionManager.getInstance().getAction(actionId)
    action.update(event)
    assertTrue(event.presentation.isEnabled)
    action.actionPerformed(event)
}
