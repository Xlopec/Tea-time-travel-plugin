/*
 * MIT License
 *
 * Copyright (c) 2021. Maksym Oliinyk.
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 */

/**
 * This custom tree view implementation is a temp solution, it'll be removed
 * when officially supported composable tree view implementation is released
 */
@file:OptIn(ExperimentalFoundationApi::class) @file:Suppress("FunctionName")

package io.github.xlopec.tea.time.travel.plugin.feature.component.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.xlopec.tea.time.travel.plugin.model.BooleanWrapper
import io.github.xlopec.tea.time.travel.plugin.model.CharWrapper
import io.github.xlopec.tea.time.travel.plugin.model.CollectionWrapper
import io.github.xlopec.tea.time.travel.plugin.model.FilteredSnapshot
import io.github.xlopec.tea.time.travel.plugin.model.Null
import io.github.xlopec.tea.time.travel.plugin.model.NumberWrapper
import io.github.xlopec.tea.time.travel.plugin.model.Ref
import io.github.xlopec.tea.time.travel.plugin.model.SnapshotId
import io.github.xlopec.tea.time.travel.plugin.model.SnapshotMeta
import io.github.xlopec.tea.time.travel.plugin.model.StringWrapper
import io.github.xlopec.tea.time.travel.plugin.model.Value
import io.github.xlopec.tea.time.travel.plugin.model.stringValue
import io.github.xlopec.tea.time.travel.plugin.ui.LocalPlatform
import io.github.xlopec.tea.time.travel.plugin.util.clickable
import org.jetbrains.jewel.foundation.theme.JewelTheme
import org.jetbrains.jewel.ui.component.Icon
import org.jetbrains.jewel.ui.component.Text
import org.jetbrains.jewel.ui.icon.IconKey
import org.jetbrains.jewel.ui.icons.AllIconsKeys
import org.jetbrains.jewel.ui.theme.treeStyle

typealias TreeFormatter = (Value) -> String
typealias TreeSelectionState = MutableState<Any?>

internal fun Tag(
    value: Value,
) = "value: ${value.stringValue}"

internal fun Tag(
    meta: SnapshotMeta,
) = "filtered snapshot: ${meta.id}/${meta.timestamp}"

internal val LocalInitialExpandState = compositionLocalOf { false }
private val LocalTreeFormatter = compositionLocalOf<TreeFormatter> { error("TreeFormatter wasn't provided") }

@Composable
internal fun Tree(
    modifier: Modifier = Modifier,
    root: Value,
    formatter: TreeFormatter,
    valuePopupItems: (Value) -> List<PopupItem>,
) {
    Box(
        modifier = modifier
    ) {
        val state = rememberScrollState()
        val selection = remember { mutableStateOf<Any?>(null) }

        Column(modifier = Modifier.fillMaxSize().verticalScroll(state)) {
            CompositionLocalProvider(LocalTreeFormatter provides formatter) {
                Text(
                    modifier = Modifier.padding(all = 4.dp),
                    style = JewelTheme.defaultTextStyle.copy(fontWeight = FontWeight.SemiBold),
                    text = "State"
                )
                SubTree(root, 0, formatter(root), selection, valuePopupItems)
            }
        }

        VerticalScrollbar(
            modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight(),
            adapter = rememberScrollbarAdapter(scrollState = state)
        )
    }
}

@Composable
internal fun Tree(
    modifier: Modifier = Modifier,
    roots: List<FilteredSnapshot>,
    formatter: TreeFormatter,
    valuePopupItems: (Value) -> List<PopupItem>,
    snapshotPopupItems: (FilteredSnapshot) -> List<PopupItem>,
    onSnapshotSelected: (FilteredSnapshot) -> Unit = {},
    previewing: SnapshotId? = null,
) {
    val focusRequester = remember { FocusRequester() }

    // the tool window's snapshot actions need the tree focused, so pressing anywhere in it takes the focus
    Box(
        modifier = modifier
            .focusRequester(focusRequester)
            .focusable()
            .pointerInput(focusRequester) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    focusRequester.requestFocus()
                }
            },
    ) {
        val state = rememberScrollState()
        val selection = remember { mutableStateOf<Any?>(null) }

        Column(modifier = Modifier.fillMaxSize().verticalScroll(state)) {
            CompositionLocalProvider(LocalTreeFormatter provides formatter) {
                Text(
                    modifier = Modifier.padding(all = 4.dp),
                    style = JewelTheme.defaultTextStyle.copy(fontWeight = FontWeight.SemiBold),
                    text = "Snapshots"
                )

                roots.forEach { root ->
                    SnapshotSubTree(
                        root,
                        root.meta.id == previewing,
                        selection,
                        valuePopupItems,
                        snapshotPopupItems,
                        onSnapshotSelected,
                    )
                }
            }
        }

        VerticalScrollbar(
            modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight(),
            adapter = rememberScrollbarAdapter(
                scrollState = state
            )
        )
    }
}

@Composable
private fun SubTree(
    value: Value,
    level: Int,
    text: String,
    state: TreeSelectionState,
    valuePopupItems: (Value) -> List<PopupItem>,
) = when (value) {
    is StringWrapper, is CharWrapper, is NumberWrapper, is BooleanWrapper, Null -> LeafNode(
        modifier = Modifier.fillMaxWidth().testTag(Tag(value)),
        level = level,
        text = text,
        icon = AllIconsKeys.Nodes.Property,
        node = value,
        state = state,
        popupItems = { valuePopupItems(value) },
    )

    is CollectionWrapper -> CollectionSubTree(value, level, text, state, valuePopupItems)
    is Ref -> ReferenceSubTree(level, text, value, state, valuePopupItems)
}

@Composable
private fun SnapshotSubTree(
    snapshot: FilteredSnapshot,
    isPreviewed: Boolean,
    state: TreeSelectionState,
    valuePopupItems: (Value) -> List<PopupItem>,
    snapshotPopupItems: (FilteredSnapshot) -> List<PopupItem>,
    onSnapshotSelected: (FilteredSnapshot) -> Unit,
) {
    val expanded = LocalInitialExpandState.current
    val expandState = remember { mutableStateOf(expanded) }
    val text = toReadableString(snapshot)
    val modifier = Modifier.fillMaxWidth().testTag(Tag(snapshot.meta))
        .then(if (isPreviewed) Modifier.semantics { stateDescription = "Previewed in app" } else Modifier)
    val icon = if (isPreviewed) AllIconsKeys.Actions.Preview else AllIconsKeys.FileTypes.Any_type

    if (snapshot.message == null && snapshot.state == null) {
        LeafNode(
            modifier = modifier,
            level = 0,
            text = text,
            icon = icon,
            node = snapshot,
            state = state,
            popupItems = { snapshotPopupItems(snapshot) },
            onSelect = { onSnapshotSelected(snapshot) },
        )
    } else {
        ExpandableNode(
            modifier = modifier,
            level = 0,
            text = text,
            icon = icon,
            node = snapshot,
            state = state,
            expandedState = expandState,
            popupItems = { snapshotPopupItems(snapshot) },
            onSelect = { onSnapshotSelected(snapshot) },
        )
    }

    if (expandState.value) {
        val formatter = LocalTreeFormatter.current

        if (snapshot.message != null) {

            Text(
                style = JewelTheme.defaultTextStyle.copy(fontWeight = FontWeight.SemiBold),
                modifier = Modifier.fillMaxWidth().indentLevel(1),
                text = "Message"
            )

            SubTree(snapshot.message, 1, formatter(snapshot.message), state, valuePopupItems)
        }

        if (snapshot.state != null) {
            Text(
                style = JewelTheme.defaultTextStyle.copy(fontWeight = FontWeight.SemiBold),
                modifier = Modifier.fillMaxWidth().indentLevel(1),
                text = "State"
            )

            SubTree(snapshot.state, 1, formatter(snapshot.state), state, valuePopupItems)
        }

        if (snapshot.commands != null) {
            Text(
                style = JewelTheme.defaultTextStyle.copy(fontWeight = FontWeight.SemiBold),
                modifier = Modifier.fillMaxWidth().indentLevel(1),
                text = "Commands"
            )

            SubTree(snapshot.commands, 1, formatter(snapshot.commands), state, valuePopupItems)
        }
    }
}

@Composable
private fun ReferenceSubTree(
    level: Int,
    text: String,
    ref: Ref,
    state: TreeSelectionState,
    valuePopupItems: (Value) -> List<PopupItem>,
) {
    if (ref.properties.isEmpty()) {
        LeafNode(
            modifier = Modifier.fillMaxWidth().testTag(Tag(ref)),
            level = level,
            text = text,
            icon = AllIconsKeys.Nodes.Class,
            node = ref,
            state = state,
            popupItems = { valuePopupItems(ref) },
        )
    } else {
        val expanded = LocalInitialExpandState.current
        val expandState = remember { mutableStateOf(expanded) }

        ExpandableNode(
            modifier = Modifier.fillMaxWidth().testTag(Tag(ref)),
            level = level,
            text = text,
            icon = AllIconsKeys.Nodes.Class,
            node = ref,
            state = state,
            expandedState = expandState,
            popupItems = { valuePopupItems(ref) },
        )

        if (expandState.value) {
            val formatter = LocalTreeFormatter.current

            ref.properties.forEach {
                SubTree(it.v, level + 1, "${it.name}=${formatter(it.v)}", state, valuePopupItems)
            }
        }
    }
}

@Composable
private fun CollectionSubTree(
    collection: CollectionWrapper,
    level: Int,
    text: String,
    state: TreeSelectionState,
    valuePopupItems: (Value) -> List<PopupItem>,
) {
    if (collection.items.isEmpty()) {
        LeafNode(
            modifier = Modifier.fillMaxWidth().testTag(Tag(collection)),
            level = level,
            text = text,
            icon = AllIconsKeys.Nodes.Property,
            node = collection,
            state = state,
            popupItems = { valuePopupItems(collection) },
        )
    } else {
        val expanded = LocalInitialExpandState.current
        val expandState = remember { mutableStateOf(expanded) }

        ExpandableNode(
            modifier = Modifier.fillMaxWidth().testTag(Tag(collection)),
            level = level,
            text = text,
            icon = AllIconsKeys.Nodes.Property,
            node = collection,
            state = state,
            expandedState = expandState,
            popupItems = { valuePopupItems(collection) },
        )

        if (expandState.value) {
            val formatter = LocalTreeFormatter.current

            collection.items.forEachIndexed { index, value ->
                SubTree(value, level + 1, "[$index] = ${formatter(value)}", state, valuePopupItems)
            }
        }
    }
}

@Composable
private fun LeafNode(
    level: Int,
    text: String,
    icon: IconKey,
    node: Any,
    state: TreeSelectionState,
    popupItems: () -> List<PopupItem>,
    modifier: Modifier = Modifier,
    onSelect: () -> Unit = {},
) {
    val platform = LocalPlatform.current

    BoxWithConstraints(modifier = modifier) {
        TreeRow(
            modifier = Modifier
                .fillMaxWidth()
                .selected(state.value === node)
                .indentLevel(level)
                // TODO: should handle both left and right clicks
                .clickable { event ->
                    state.value = node
                    onSelect()

                    if (isSecondaryPressed) {
                        platform.showPopup(popupItems(), event)
                    }
                },
            text = text,
            icon = icon,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ExpandableNode(
    level: Int,
    text: String,
    icon: IconKey,
    node: Any,
    state: TreeSelectionState,
    expandedState: MutableState<Boolean>,
    popupItems: () -> List<PopupItem>,
    modifier: Modifier = Modifier,
    onSelect: () -> Unit = {},
) {
    val platform = LocalPlatform.current

    TreeRow(
        modifier = modifier
            .selected(state.value === node)
            .indentLevel(level)
            .clickable { event ->
                state.value = node
                onSelect()

                if (isPrimaryPressed) {
                    expandedState.value = !expandedState.value
                } else if (isSecondaryPressed) {
                    platform.showPopup(popupItems(), event)
                }
            },
        text = text,
        icon = icon,
        leadingIcon = {
            Icon(
                key = if (expandedState.value) AllIconsKeys.General.ChevronDown else AllIconsKeys.General.ChevronRight,
                contentDescription = null
            )
        },
    )
}

@Composable
private fun TreeRow(
    modifier: Modifier,
    text: String,
    icon: IconKey,
    leadingIcon: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = modifier,
    ) {

        Icon(
            modifier = Modifier.size(16.dp),
            key = icon,
            contentDescription = null
        )

        Spacer(Modifier.width(4.dp))

        Row {
            leadingIcon?.invoke()
            Text(text = text)
        }
    }
}

@Composable
private fun Modifier.selected(
    isSelected: Boolean,
) = background(if (isSelected) JewelTheme.treeStyle.colors.backgroundSelected else Color.Unspecified)

private fun Modifier.indentLevel(
    level: Int,
) = composed {
    val indentSize = JewelTheme.treeStyle.metrics.indentSize
    padding(
        start = (indentSize * level) + 4.dp,
        top = 2.dp,
        end = 4.dp,
        bottom = 2.dp
    )
}
