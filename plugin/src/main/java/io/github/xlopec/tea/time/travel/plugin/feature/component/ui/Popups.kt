package io.github.xlopec.tea.time.travel.plugin.feature.component.ui

import androidx.compose.ui.platform.ClipboardManager
import androidx.compose.ui.text.AnnotatedString
import com.intellij.icons.AllIcons
import io.github.xlopec.tea.time.travel.plugin.feature.component.integration.PreviewSnapshot
import io.github.xlopec.tea.time.travel.plugin.feature.component.integration.RemoveAllSnapshots
import io.github.xlopec.tea.time.travel.plugin.feature.component.integration.RemoveSnapshots
import io.github.xlopec.tea.time.travel.plugin.feature.component.integration.ReplaySnapshotMessage
import io.github.xlopec.tea.time.travel.plugin.feature.component.integration.RestartFromSnapshot
import io.github.xlopec.tea.time.travel.plugin.integration.Platform
import io.github.xlopec.tea.time.travel.plugin.model.BooleanWrapper
import io.github.xlopec.tea.time.travel.plugin.model.CharWrapper
import io.github.xlopec.tea.time.travel.plugin.model.CollectionWrapper
import io.github.xlopec.tea.time.travel.plugin.model.Null
import io.github.xlopec.tea.time.travel.plugin.model.NumberWrapper
import io.github.xlopec.tea.time.travel.plugin.model.Ref
import io.github.xlopec.tea.time.travel.plugin.model.SnapshotId
import io.github.xlopec.tea.time.travel.plugin.model.StringWrapper
import io.github.xlopec.tea.time.travel.plugin.model.Value
import io.github.xlopec.tea.time.travel.protocol.ComponentId
import javax.swing.Icon

internal data class PopupDependencies(
    val formatter: TreeFormatter,
    val clipboardManager: ClipboardManager,
    val platform: Platform,
)

// an item of a native popup, Compose popups would render beneath Swing panels such as the state tree
internal data class PopupItem(
    val text: String,
    val icon: Icon? = null,
    val shortcutActionId: String? = null,
    val onClick: () -> Unit,
)

internal fun valuePopup(
    value: Value,
    dependencies: PopupDependencies,
): List<PopupItem> = when (value) {
    is CollectionWrapper -> listOf(copyItem(dependencies.formatter(value), dependencies))
    is Ref -> listOf(
        copyItem(value.type.name, dependencies),
        PopupItem("Jump to sources", AllIcons.Nodes.Class) { dependencies.platform.navigateToSources(value.type) },
    )
    Null, is BooleanWrapper, is CharWrapper, is NumberWrapper, is StringWrapper ->
        listOfNotNull(value.clipboardValue?.let { clipboard -> copyItem(clipboard, dependencies) })
}

internal fun snapshotActionItems(
    componentId: ComponentId,
    snapshotId: SnapshotId,
    serverStarted: Boolean,
    handler: MessageHandler,
): List<PopupItem> = buildList {
    add(PopupItem("Delete all", AllIcons.General.Remove, "TeaTimeTravel.RemoveAllSnapshots") { handler(RemoveAllSnapshots(componentId)) })
    add(PopupItem("Delete", AllIcons.General.Remove, "TeaTimeTravel.RemoveSnapshot") { handler(RemoveSnapshots(componentId, snapshotId)) })

    if (serverStarted) {
        add(
            PopupItem("Preview in app", shortcutActionId = "TeaTimeTravel.PreviewSnapshot") {
                handler(PreviewSnapshot(componentId, snapshotId))
            },
        )
        add(
            PopupItem("Restart from here", shortcutActionId = "TeaTimeTravel.RestartFromSnapshot") {
                handler(RestartFromSnapshot(componentId, snapshotId, rerunCommands = false))
            },
        )
        add(
            PopupItem("Restart from here and re-run commands", shortcutActionId = "TeaTimeTravel.RestartFromSnapshotRerunningCommands") {
                handler(RestartFromSnapshot(componentId, snapshotId, rerunCommands = true))
            },
        )
        add(
            PopupItem("Replay message", shortcutActionId = "TeaTimeTravel.ReplaySnapshotMessage") {
                handler(ReplaySnapshotMessage(componentId, snapshotId))
            },
        )
    }
}

private fun copyItem(
    clipboard: String,
    dependencies: PopupDependencies,
) = PopupItem("Copy value", AllIcons.Actions.Copy) { dependencies.clipboardManager.setText(AnnotatedString(clipboard)) }

private val Value.clipboardValue: String?
    get() = when (this) {
        is BooleanWrapper -> value.toString()
        is CharWrapper -> value.toString()
        is CollectionWrapper -> null
        Null -> null.toString()
        is NumberWrapper -> value.toString()
        is Ref -> type.name
        is StringWrapper -> value
    }
