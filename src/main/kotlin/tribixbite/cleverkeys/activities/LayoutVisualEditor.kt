package tribixbite.cleverkeys

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import tribixbite.cleverkeys.KeyValue
import tribixbite.cleverkeys.KeyValueParser
import tribixbite.cleverkeys.R
import tribixbite.cleverkeys.a11y.KeyLabels
import tribixbite.cleverkeys.customization.LayoutSubkeyXml
import tribixbite.cleverkeys.customization.SwipeDirection

/**
 * Personal addition (not upstream): a visual layout editor. Rows → keys → the entries of one key.
 *
 * The XML text is the single source of truth: every edit here rewrites [xml] through
 * [LayoutSubkeyXml] (text-level, so comments and formatting survive) and hands the result to
 * [onXmlChange]; typing in the XML tab changes [xml] and this editor re-reads it. When the XML does
 * not parse, the editor says so instead of showing stale lists.
 */
@Composable
fun LayoutVisualEditor(
    xml: String,
    onXmlChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val counts = remember(xml) { runCatching { LayoutSubkeyXml.keyCounts(xml) }.getOrNull() }
    val mains = remember(xml) { runCatching { LayoutSubkeyXml.mainValues(xml) }.getOrNull() }
    var rowIndex by rememberSaveable { mutableStateOf(-1) }
    var keyIndex by rememberSaveable { mutableStateOf(-1) }

    Column(modifier = modifier) {
        if (counts == null || mains == null) {
            Text(
                text = stringResource(R.string.layout_visual_invalid_xml),
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(16.dp),
            )
        } else {
            // The XML tab can change the structure under us: fall back to the nearest valid level.
            val row = if (rowIndex in counts.indices) rowIndex else -1
            val key = if (row >= 0 && keyIndex in 0 until counts[row]) keyIndex else -1
            when {
                row < 0 -> RowsList(xml, counts, mains, onXmlChange) { rowIndex = it; keyIndex = -1 }
                key < 0 -> KeysList(xml, row, mains[row], onXmlChange, onBack = { rowIndex = -1 }) { keyIndex = it }
                else -> KeyDetail(xml, row, key, onBack = { keyIndex = -1 }, onXmlChange = onXmlChange)
            }
        }
    }
}

@Composable
private fun RowsList(
    xml: String,
    counts: List<Int>,
    mains: List<List<String?>>,
    onXmlChange: (String) -> Unit,
    onOpen: (Int) -> Unit,
) {
    var adding by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.layout_visual_rows_title),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = { adding = true }) {
            Icon(Icons.Filled.Add, contentDescription = null)
            Spacer(Modifier.width(4.dp))
            Text(stringResource(R.string.layout_visual_add_row))
        }
    }
    ReorderableList(
        items = counts,
        onMove = { from, to -> tryEdit(onXmlChange) { LayoutSubkeyXml.moveRowTo(xml, from, to) } },
        actionsFor = { i ->
            listOf(
                MenuAction(stringResource(R.string.layout_visual_duplicate), true) {
                    tryEdit(onXmlChange) { LayoutSubkeyXml.duplicateRow(xml, i) }
                },
                // A layout needs at least one row.
                MenuAction(stringResource(R.string.layout_visual_delete), counts.size > 1) {
                    tryEdit(onXmlChange) { LayoutSubkeyXml.deleteRow(xml, i) }
                },
            )
        },
    ) { i, n ->
        Column(
            modifier = Modifier
                .weight(1f)
                .clickable { onOpen(i) }
                .padding(start = 16.dp, top = 10.dp, bottom = 10.dp)
        ) {
            Text(stringResource(R.string.layout_visual_row_title, i + 1), style = MaterialTheme.typography.bodyLarge)
            Text(
                text = stringResource(R.string.layout_visual_row_summary, n, mains[i].joinToString(" ") { it ?: "·" }),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
    if (adding) {
        ValueEditDialog(
            title = stringResource(R.string.layout_visual_new_row_title),
            initial = "",
            problemOf = { keyDefinitionProblem(it) },
            describe = true,
            allowClear = false,
            onDismiss = { adding = false },
            onSave = { value ->
                adding = false
                if (value != null) tryEdit(onXmlChange) { LayoutSubkeyXml.insertRow(xml, counts.size, value) }
            },
        )
    }
}

@Composable
private fun KeysList(
    xml: String,
    row: Int,
    mains: List<String?>,
    onXmlChange: (String) -> Unit,
    onBack: () -> Unit,
    onOpen: (Int) -> Unit,
) {
    var adding by remember { mutableStateOf(false) }
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(modifier = Modifier.weight(1f)) {
            BackHeader(stringResource(R.string.layout_visual_row_title, row + 1), onBack)
        }
        TextButton(onClick = { adding = true }, modifier = Modifier.padding(end = 8.dp)) {
            Icon(Icons.Filled.Add, contentDescription = null)
            Spacer(Modifier.width(4.dp))
            Text(stringResource(R.string.layout_visual_add_key))
        }
    }
    ReorderableList(
        items = mains,
        onMove = { from, to -> tryEdit(onXmlChange) { LayoutSubkeyXml.moveKeyTo(xml, row, from, to) } },
        actionsFor = { j ->
            listOf(
                MenuAction(stringResource(R.string.layout_visual_duplicate), true) {
                    tryEdit(onXmlChange) { LayoutSubkeyXml.duplicateKey(xml, row, j) }
                },
                // A row needs at least one key (delete the row itself instead).
                MenuAction(stringResource(R.string.layout_visual_delete), mains.size > 1) {
                    tryEdit(onXmlChange) { LayoutSubkeyXml.deleteKey(xml, row, j) }
                },
            )
        },
    ) { j, main ->
        Column(
            modifier = Modifier
                .weight(1f)
                .clickable { onOpen(j) }
                .padding(start = 16.dp, top = 10.dp, bottom = 10.dp)
        ) {
            Text(stringResource(R.string.layout_visual_key_title, j + 1), style = MaterialTheme.typography.bodyLarge)
            Text(
                text = main ?: stringResource(R.string.layout_visual_not_set),
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
    if (adding) {
        ValueEditDialog(
            title = stringResource(R.string.layout_visual_new_key_title),
            initial = "",
            problemOf = { keyDefinitionProblem(it) },
            describe = true,
            allowClear = false,
            onDismiss = { adding = false },
            onSave = { value ->
                adding = false
                if (value != null) tryEdit(onXmlChange) { LayoutSubkeyXml.insertKey(xml, row, mains.size, value) }
            },
        )
    }
}

private class MenuAction(val label: String, val enabled: Boolean, val run: () -> Unit)

/** Which item is being dragged and how far (px) it has moved from where it started. */
private class DragState {
    var from by mutableStateOf(-1)
    var offset by mutableStateOf(0f)
}

/**
 * The index the dragged item would take if dropped now: the visible item under its centre, or the
 * first / last visible one when it is held above / below the list. There is no auto-scroll, so a
 * longer list is reordered in several drags.
 */
private fun dropTarget(state: LazyListState, drag: DragState): Int {
    if (drag.from < 0) return -1
    val visible = state.layoutInfo.visibleItemsInfo
    val me = visible.firstOrNull { it.index == drag.from } ?: return drag.from
    val center = me.offset + me.size / 2f + drag.offset
    val hit = visible.firstOrNull { center >= it.offset && center < it.offset + it.size }
    return when {
        hit != null -> hit.index
        center < visible.first().offset -> visible.first().index
        else -> visible.last().index
    }
}

/**
 * A list whose rows are reordered by dragging their ≡ handle (drop = [onMove] from → to). A tap on
 * the handle opens a menu with [actionsFor] (duplicate, delete). [content] is the clickable part.
 */
@Composable
private fun <T> ReorderableList(
    items: List<T>,
    onMove: (from: Int, to: Int) -> Unit,
    actionsFor: @Composable (index: Int) -> List<MenuAction>,
    content: @Composable RowScope.(index: Int, item: T) -> Unit,
) {
    val listState = rememberLazyListState()
    val drag = remember { DragState() }
    LazyColumn(state = listState, modifier = Modifier.fillMaxWidth()) {
        itemsIndexed(items) { i, item ->
            val dragging = drag.from == i
            val isTarget = drag.from >= 0 && !dragging && dropTarget(listState, drag) == i
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .zIndex(if (dragging) 1f else 0f)
                    .graphicsLayer { translationY = if (dragging) drag.offset else 0f }
                    .background(
                        when {
                            dragging -> MaterialTheme.colorScheme.surfaceVariant
                            isTarget -> MaterialTheme.colorScheme.primaryContainer
                            else -> Color.Transparent
                        }
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                content(i, item)
                DragHandle(
                    actions = actionsFor(i),
                    onDragStart = {
                        drag.from = i
                        drag.offset = 0f
                    },
                    onDrag = { drag.offset += it },
                    onDragEnd = {
                        val from = drag.from
                        val to = dropTarget(listState, drag)
                        drag.from = -1
                        drag.offset = 0f
                        if (from >= 0 && to >= 0 && to != from) onMove(from, to)
                    },
                )
            }
        }
    }
}

/** The ≡ handle: drag it to reorder, tap it for the item's menu. */
@Composable
private fun DragHandle(
    actions: List<MenuAction>,
    onDragStart: () -> Unit,
    onDrag: (Float) -> Unit,
    onDragEnd: () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    // The gesture block outlives recompositions; always call the latest callbacks.
    val start by rememberUpdatedState(onDragStart)
    val move by rememberUpdatedState(onDrag)
    val end by rememberUpdatedState(onDragEnd)
    Box(
        modifier = Modifier
            .size(48.dp)
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { start() },
                    onDrag = { change, amount ->
                        change.consume()
                        move(amount.y)
                    },
                    onDragEnd = { end() },
                    onDragCancel = { end() },
                )
            }
            .clickable { open = true },
        contentAlignment = Alignment.Center,
    ) {
        Text("≡", style = MaterialTheme.typography.titleLarge)
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            actions.forEach { action ->
                DropdownMenuItem(
                    text = { Text(action.label) },
                    enabled = action.enabled,
                    onClick = {
                        open = false
                        action.run()
                    },
                )
            }
        }
    }
}

/** Apply a text edit; one that no longer fits the XML (it changed under us) is dropped. */
private fun tryEdit(onXmlChange: (String) -> Unit, op: () -> String) {
    try {
        onXmlChange(op())
    } catch (e: IllegalArgumentException) {
        // The XML tab shows what is wrong with the text.
    }
}

private sealed interface Slot {
    object Center : Slot
    object Width : Slot
    class Direction(val direction: SwipeDirection) : Slot
}

@Composable
private fun KeyDetail(
    xml: String,
    row: Int,
    key: Int,
    onBack: () -> Unit,
    onXmlChange: (String) -> Unit,
) {
    val attrs = remember(xml, row, key) {
        runCatching { LayoutSubkeyXml.keyAttributes(xml, row, key) }.getOrDefault(emptyMap())
    }
    var editing by remember { mutableStateOf<Slot?>(null) }
    val badNumber = stringResource(R.string.layout_visual_bad_number)
    val directions = remember { SwipeDirection.values().toList() }

    fun currentValue(slot: Slot): String? = when (slot) {
        Slot.Center -> attrs["c"] ?: attrs["key0"]
        Slot.Width -> attrs["width"]
        is Slot.Direction ->
            attrs[LayoutSubkeyXml.shortAttribute(slot.direction)] ?: attrs[LayoutSubkeyXml.numberedAttribute(slot.direction)]
    }

    fun applyEdit(slot: Slot, value: String?) {
        val out = try {
            when (slot) {
                Slot.Center -> LayoutSubkeyXml.setMain(xml, row, key, value)
                Slot.Width -> LayoutSubkeyXml.setKeyAttribute(xml, row, key, "width", value)
                is Slot.Direction -> LayoutSubkeyXml.setSubkey(xml, row, key, slot.direction, value)
            }
        } catch (e: IllegalArgumentException) {
            null
        }
        if (out != null) onXmlChange(out)
        editing = null
    }

    BackHeader(
        stringResource(R.string.layout_visual_row_title, row + 1) + " › " +
            stringResource(R.string.layout_visual_key_title, key + 1),
        onBack,
    )
    LazyColumn(modifier = Modifier.fillMaxWidth()) {
        item {
            SlotRow(stringResource(R.string.layout_visual_slot_center), currentValue(Slot.Center)) { editing = Slot.Center }
        }
        items(directions) { d ->
            val slot = Slot.Direction(d)
            SlotRow(stringResource(d.displayNameRes), currentValue(slot)) { editing = slot }
        }
        item {
            SlotRow(stringResource(R.string.layout_visual_slot_width), currentValue(Slot.Width)) { editing = Slot.Width }
        }
        val handled = setOf("c", "key0", "width") +
            directions.flatMap { listOf(LayoutSubkeyXml.shortAttribute(it), LayoutSubkeyXml.numberedAttribute(it)) }
        val others = attrs.filterKeys { it !in handled }
        if (others.isNotEmpty()) {
            item {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Text(
                        stringResource(R.string.layout_visual_other_attrs),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    others.forEach { (name, value) ->
                        Text("$name = $value", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                    }
                }
            }
        }
    }

    editing?.let { slot ->
        ValueEditDialog(
            title = slotLabel(slot),
            initial = currentValue(slot) ?: "",
            problemOf = { text ->
                if (slot == Slot.Width) {
                    if ((text.toFloatOrNull() ?: 0f) > 0f) null else badNumber
                } else {
                    keyDefinitionProblem(text)
                }
            },
            describe = slot !is Slot.Width,
            onDismiss = { editing = null },
            onSave = { applyEdit(slot, it) },
        )
    }
}

@Composable
private fun slotLabel(slot: Slot): String = when (slot) {
    Slot.Center -> stringResource(R.string.layout_visual_slot_center)
    Slot.Width -> stringResource(R.string.layout_visual_slot_width)
    is Slot.Direction -> stringResource(slot.direction.displayNameRes)
}

@Composable
private fun SlotRow(label: String, value: String?, onEdit: () -> Unit) {
    val context = LocalContext.current
    val description = remember(value) { value?.let { describeKeyValue(it, context) } }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onEdit)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                text = value ?: stringResource(R.string.layout_visual_not_set),
                style = MaterialTheme.typography.bodyMedium,
                fontFamily = FontFamily.Monospace,
            )
            if (description != null && description != value) {
                Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
        }
        Icon(Icons.Filled.Edit, contentDescription = stringResource(R.string.layout_visual_edit))
    }
}

@Composable
private fun ValueEditDialog(
    title: String,
    initial: String,
    problemOf: (String) -> String?,
    describe: Boolean,
    onDismiss: () -> Unit,
    onSave: (String?) -> Unit,
    allowClear: Boolean = true,
) {
    val context = LocalContext.current
    var text by remember { mutableStateOf(initial) }
    val problem = problemOf(text)
    val description = if (describe && problem == null && text.isNotBlank()) describeKeyValue(text, context) else null
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.layout_visual_value_label)) },
                    isError = problem != null,
                    supportingText = {
                        Text(
                            text = problem ?: if (describe) stringResource(R.string.layout_visual_value_hint) else "",
                            color = if (problem != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                )
                if (description != null && description != text) {
                    Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
            }
        },
        confirmButton = {
            TextButton(enabled = text.isNotBlank() && problem == null, onClick = { onSave(text) }) {
                Text(stringResource(R.string.common_save))
            }
        },
        dismissButton = {
            Row {
                if (allowClear) {
                    TextButton(onClick = { onSave(null) }) { Text(stringResource(R.string.layout_visual_clear)) }
                }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) }
            }
        },
    )
}

@Composable
private fun BackHeader(title: String, onBack: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.layout_visual_back))
        }
        Text(title, style = MaterialTheme.typography.titleMedium)
    }
}

/** A readable name for a key definition (what the keyboard will show / do), or null when unknown. */
private fun describeKeyValue(raw: String, context: Context): String? = try {
    KeyLabels.describe(KeyValue.getKeyByName(raw), context::getString)
} catch (e: Exception) {
    null
}

/**
 * Why [raw] is not a usable key definition, or null. Only the `:kind …` syntax can be wrong: a
 * plain name or character is always accepted (an unknown name just types its own text).
 */
private fun keyDefinitionProblem(raw: String): String? {
    if (!raw.startsWith(":")) return null
    return try {
        KeyValueParser.parse(raw)
        null
    } catch (e: Exception) {
        e.message ?: raw
    }
}
