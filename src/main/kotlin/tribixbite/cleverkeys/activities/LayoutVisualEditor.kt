package tribixbite.cleverkeys

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import tribixbite.cleverkeys.KeyValue
import tribixbite.cleverkeys.KeyValueParser
import tribixbite.cleverkeys.R
import tribixbite.cleverkeys.a11y.KeyLabels
import tribixbite.cleverkeys.customization.CommandPaletteDialog
import tribixbite.cleverkeys.customization.KeyDefinitionParts
import tribixbite.cleverkeys.customization.KeyDefinitionText
import tribixbite.cleverkeys.customization.LayoutSubkeyXml
import tribixbite.cleverkeys.customization.ShortSwipeMapping
import tribixbite.cleverkeys.customization.SlotFields
import tribixbite.cleverkeys.customization.XmlAttributeMapper
import tribixbite.cleverkeys.customization.SwipeDirection
import tribixbite.cleverkeys.customization.VariantListEditor

/**
 * Personal addition (not upstream): a visual layout editor. The whole keyboard sits at the bottom:
 * tap a key there and its settings open above it. Without a key picked, the editing area lists the
 * rows, then the keys of a row (add, duplicate, delete, drag to reorder), then one key's slots.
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
    // The picked key waits for the key to swap places with, tapped on the keyboard below.
    var swapping by remember { mutableStateOf(false) }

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
            Column(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when {
                    row < 0 -> RowsList(xml, counts, mains, onXmlChange) { rowIndex = it; keyIndex = -1 }
                    key < 0 -> KeysList(xml, row, mains[row], onXmlChange, onBack = { rowIndex = -1 }) { keyIndex = it }
                    else -> KeyDetail(
                        xml, row, key, keysInRow = counts[row],
                        onBack = { keyIndex = -1; swapping = false },
                        onSelect = { r, k -> rowIndex = r; keyIndex = k; swapping = false },
                        swapping = swapping,
                        onToggleSwap = { swapping = !swapping },
                        onXmlChange = onXmlChange,
                    )
                }
            }
            // The keyboard itself: a tap picks that key, whatever the editing area showed before.
            EditableLayoutPreview(
                xml = xml,
                selected = if (row >= 0 && key >= 0) row to key else null,
                onKeyTapped = { r, k ->
                    if (swapping && row >= 0 && key >= 0) {
                        swapping = false
                        if (r != row || k != key) {
                            val out = try {
                                LayoutSubkeyXml.swapKeys(xml, row, key, r, k)
                            } catch (e: IllegalArgumentException) {
                                null
                            }
                            if (out != null) {
                                onXmlChange(out)
                                // The picked key stays the picked one, at the place it moved to.
                                rowIndex = r
                                keyIndex = k
                            }
                        }
                    } else {
                        rowIndex = r
                        keyIndex = k
                    }
                },
                maxHeight = 260.dp,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            )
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
    object Variants : Slot
    class Direction(val direction: SwipeDirection) : Slot
}

/** The key's nine slots in grid order, rows top to bottom: the eight directions around the center (null). */
private val GRID_SLOTS: List<SwipeDirection?> = listOf(
    SwipeDirection.NW, SwipeDirection.N, SwipeDirection.NE,
    SwipeDirection.W, null, SwipeDirection.E,
    SwipeDirection.SW, SwipeDirection.S, SwipeDirection.SE,
)
private const val CENTER_CELL = 4

/** The independent option flags shown as switches under the value fields, in this order. */
private val SHOWN_FLAGS = listOf("dim", "small", "hidden")

/**
 * What holding the key does, as one choice: Pointers lets FLAG_FORCE_REPEAT win over FLAG_FORCE_POPOVER,
 * so having both set means nothing more than repeat alone. They are shown as radio options, with a
 * third for neither (the keyboard's own setting decides).
 */
private val HOLD_FLAGS = listOf("force_repeat", "force_popover")

private fun isCommandName(text: String): Boolean = KeyValue.getSpecialKeyByName(text) != null

/**
 * One key, laid out like the keyboard draws it: a 3×3 grid of its slots (the tap value in the middle,
 * the eight swipe directions around it). A small button inside the middle cell swaps the nine cells for
 * the key's long-press variants, one line per `;` row with one button per item. Tap a cell or a variant
 * to pick it; its value, label and options are edited beside it. A variant is a key definition like any
 * other slot, so each one has the same settings.
 *
 * The top row has done, delete, and the structure buttons: add a key left/right of this one, add a row
 * above/below it, and swap this key (with everything on it) with another one tapped on the keyboard.
 *
 * Laid out left-to-right whatever the app's language: the directions are physical (west is the left
 * edge of the key), so mirroring the grid in a right-to-left locale would swap them.
 */
@Composable
private fun KeyDetail(
    xml: String,
    row: Int,
    key: Int,
    /** How many keys the row has: the last one cannot be deleted (delete the row instead). */
    keysInRow: Int,
    onBack: () -> Unit,
    /** Make another key the picked one: the one just added, or this one at its new place after a swap. */
    onSelect: (row: Int, key: Int) -> Unit,
    /** True while the next key tapped on the keyboard below is the one to swap places with. */
    swapping: Boolean,
    onToggleSwap: () -> Unit,
    onXmlChange: (String) -> Unit,
) {
    val attrs = remember(xml, row, key) {
        runCatching { LayoutSubkeyXml.keyAttributes(xml, row, key) }.getOrDefault(emptyMap())
    }
    var selected by rememberSaveable(row, key) { mutableStateOf(CENTER_CELL) }
    var selectedVariant by rememberSaveable(row, key) { mutableStateOf(-1) }
    var editingWidth by remember { mutableStateOf(false) }
    var editingText by remember { mutableStateOf(false) }
    // The row of the variants a new one goes to (the row count = a new row); null when not adding.
    var addingVariantRow by remember { mutableStateOf<Int?>(null) }
    var confirmDeleteKey by remember { mutableStateOf(false) }
    // Where a key (its index in this row) or a row (its index among the rows) is being added; null when not.
    var addingKeyAt by remember { mutableStateOf<Int?>(null) }
    var addingRowAt by remember { mutableStateOf<Int?>(null) }
    var keyMenu by remember { mutableStateOf(false) }
    var rowMenu by remember { mutableStateOf(false) }
    // The variants take the place of the nine cells while this is on.
    var showVariants by rememberSaveable(row, key) { mutableStateOf(false) }
    val badNumber = stringResource(R.string.layout_visual_bad_number)
    val badVariantChar = stringResource(R.string.layout_visual_variant_bad_char)
    val directions = remember { SwipeDirection.values().toList() }

    fun slotAt(index: Int): Slot = GRID_SLOTS[index]?.let { Slot.Direction(it) } ?: Slot.Center

    fun currentValue(slot: Slot): String? = when (slot) {
        Slot.Center -> attrs["c"] ?: attrs["key0"]
        Slot.Width -> attrs["width"]
        Slot.Variants -> attrs["variants"]
        is Slot.Direction ->
            attrs[LayoutSubkeyXml.shortAttribute(slot.direction)] ?: attrs[LayoutSubkeyXml.numberedAttribute(slot.direction)]
    }

    fun commit(slot: Slot, value: String?) {
        val out = try {
            when (slot) {
                Slot.Center -> LayoutSubkeyXml.setMain(xml, row, key, value)
                Slot.Width -> LayoutSubkeyXml.setKeyAttribute(xml, row, key, "width", value)
                Slot.Variants -> LayoutSubkeyXml.setKeyAttribute(xml, row, key, "variants", value)
                is Slot.Direction -> LayoutSubkeyXml.setSubkey(xml, row, key, slot.direction, value)
            }
        } catch (e: IllegalArgumentException) {
            null
        }
        if (out != null) onXmlChange(out)
    }

    fun fieldsOf(slot: Slot) = SlotFields(currentValue(slot), ::isCommandName)

    val variantRows = VariantListEditor.parse(currentValue(Slot.Variants))
    val variantItems = VariantListEditor.flatten(variantRows)
    val variantActive = selectedVariant in variantItems.indices
    val slot = slotAt(selected)
    // What the panel edits: the picked variant, else the picked cell of the grid.
    val activeRaw = if (variantActive) variantItems[selectedVariant] else currentValue(slot)
    val fields = SlotFields(activeRaw, ::isCommandName)
    // The middle cell is the key itself: clearing it means deleting the key and what hangs off it.
    val isMainKey = !variantActive && selected == CENTER_CELL
    // FLAG_HIDDEN_LABEL only suppresses the small corner label that a swipe direction draws; the
    // middle label and the variants popup never read it, so it is not offered for them.
    val hiddenLabelApplies = !isMainKey && !variantActive
    // A display-only key does nothing and the parser reads none of its flags (":display" builds the key
    // from its text alone), so no option can change it. Nor can they on a definition that has no flags
    // to edit (a command name, a macro).
    val optionsApply = fields.canEditFlags && !fields.displayOnly

    fun problemOf(candidate: String?): String? = when {
        candidate == null -> null
        variantActive && !VariantListEditor.isValidItem(candidate) -> badVariantChar
        else -> keyDefinitionProblem(candidate)
    }

    fun commitActive(newRaw: String?) {
        if (variantActive) {
            // A variant goes away with the delete button, never by emptying its text.
            if (newRaw == null || !VariantListEditor.isValidItem(newRaw)) return
            commit(Slot.Variants, VariantListEditor.format(VariantListEditor.replaceAt(variantRows, selectedVariant, newRaw)))
        } else {
            commit(slot, newRaw)
        }
    }

    fun clearActive() {
        if (variantActive) {
            commit(Slot.Variants, VariantListEditor.format(VariantListEditor.removeAt(variantRows, selectedVariant)))
            selectedVariant = -1
        } else {
            commit(slot, null)
        }
    }

    // The text boxes keep what is typed; they start over when another target is picked or the stored text changes.
    var valueText by remember(selected, selectedVariant, fields.raw) { mutableStateOf(fields.value) }
    var labelText by remember(selected, selectedVariant, fields.raw) { mutableStateOf(fields.label) }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SquareButton(onClick = onBack) {
                    Icon(Icons.Filled.Check, contentDescription = stringResource(R.string.layout_visual_done))
                }
                // Clears the picked cell or variant; on the middle cell it deletes the whole key (asked first).
                SquareButton(
                    enabled = !isMainKey || keysInRow > 1,
                    onClick = { if (isMainKey) confirmDeleteKey = true else clearActive() },
                ) {
                    Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.layout_visual_delete))
                }
                // A new key beside this one, in this row.
                Box {
                    SquareButton(onClick = { keyMenu = true }) {
                        Icon(painterResource(R.drawable.ic_editor_add_key), contentDescription = stringResource(R.string.layout_visual_add_key))
                    }
                    DropdownMenu(expanded = keyMenu, onDismissRequest = { keyMenu = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.layout_visual_add_key_left)) },
                            onClick = { keyMenu = false; addingKeyAt = key },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.layout_visual_add_key_right)) },
                            onClick = { keyMenu = false; addingKeyAt = key + 1 },
                        )
                    }
                }
                // A new row above or below the one this key is in.
                Box {
                    SquareButton(onClick = { rowMenu = true }) {
                        Icon(painterResource(R.drawable.ic_editor_add_row), contentDescription = stringResource(R.string.layout_visual_add_row))
                    }
                    DropdownMenu(expanded = rowMenu, onDismissRequest = { rowMenu = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.layout_visual_add_row_above)) },
                            onClick = { rowMenu = false; addingRowAt = row },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.layout_visual_add_row_below)) },
                            onClick = { rowMenu = false; addingRowAt = row + 1 },
                        )
                    }
                }
                // Swap this key, with all it carries, for the next one tapped on the keyboard below.
                SquareButton(highlighted = swapping, onClick = onToggleSwap) {
                    Icon(painterResource(R.drawable.ic_editor_swap), contentDescription = stringResource(R.string.layout_visual_swap_key))
                }
            }
            if (swapping) {
                Text(
                    text = stringResource(R.string.layout_visual_swap_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val valueProblem = problemOf(fields.withValue(valueText))
                    OutlinedTextField(
                        value = valueText,
                        onValueChange = { typed ->
                            valueText = typed
                            val candidate = fields.withValue(typed)
                            if (problemOf(candidate) == null) commitActive(candidate)
                        },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        isError = valueProblem != null,
                        label = { Text(stringResource(R.string.layout_visual_key_value)) },
                        supportingText = if (valueProblem != null) { { Text(valueProblem, maxLines = 2) } } else null,
                    )
                    OutlinedTextField(
                        value = labelText,
                        onValueChange = { typed ->
                            labelText = typed
                            val candidate = fields.withLabel(typed)
                            if (problemOf(candidate) == null) commitActive(candidate)
                        },
                        enabled = fields.canEditLabel,
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text(stringResource(R.string.layout_visual_key_label)) },
                    )
                    FlagRow(
                        label = stringResource(R.string.layout_visual_kind_display),
                        checked = fields.displayOnly,
                        enabled = fields.canToggleDisplayOnly,
                    ) { commitActive(fields.withDisplayOnly(it)) }
                    // A key that has variants always opens its variants grid when held (Pointers checks that
                    // first), so neither hold flag can have any effect on it.
                    val holdChoice = HOLD_FLAGS.firstOrNull { it in fields.flags }
                    val hasVariants = variantItems.isNotEmpty()
                    run {
                        fun chooseHold(choice: String?) {
                            if (choice != holdChoice) commitActive(fields.withExclusiveFlag(HOLD_FLAGS, choice))
                        }
                        // "Default" stays available while a flag is set, so a leftover one can still be cleared.
                        RadioRow(
                            label = stringResource(R.string.layout_visual_hold_default),
                            selected = holdChoice == null,
                            enabled = optionsApply && (!hasVariants || holdChoice != null),
                        ) { chooseHold(null) }
                        HOLD_FLAGS.forEach { flag ->
                            RadioRow(
                                label = stringResource(flagLabelRes(flag)),
                                selected = holdChoice == flag,
                                enabled = optionsApply && !hasVariants,
                            ) { chooseHold(flag) }
                        }
                    }
                    SHOWN_FLAGS.forEach { flag ->
                        FlagRow(
                            label = stringResource(flagLabelRes(flag)),
                            checked = flag in fields.flags,
                            enabled = optionsApply && (flag != "hidden" || hiddenLabelApplies),
                        ) { commitActive(fields.withFlag(flag, it)) }
                    }
                    TextButton(onClick = { editingText = true }) {
                        Icon(Icons.Filled.Edit, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.layout_visual_edit_as_text))
                    }
                }
                // Three cells of 60dp and the gaps between them: the variants use the same width.
                Column(modifier = Modifier.width(188.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (showVariants) {
                        VariantsGrid(
                            rows = variantRows,
                            selectedFlat = if (variantActive) selectedVariant else -1,
                            onSelect = { selectedVariant = it },
                            onAdd = { addingVariantRow = it },
                            onBack = {
                                showVariants = false
                                selectedVariant = -1
                            },
                        )
                    } else {
                        for (r in 0 until 3) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                for (c in 0 until 3) {
                                    val index = r * 3 + c
                                    val cell = fieldsOf(slotAt(index))
                                    val pick = {
                                        selected = index
                                        selectedVariant = -1
                                    }
                                    if (index == CENTER_CELL) {
                                        val variantsDescription = stringResource(R.string.layout_visual_slot_variants)
                                        Box(modifier = Modifier.size(60.dp)) {
                                            CellBox(
                                                text = cell.label.ifEmpty { cell.value },
                                                selected = index == selected && !variantActive,
                                                modifier = Modifier.fillMaxSize(),
                                                onClick = pick,
                                            )
                                            // Small button inside the key: opens its variants in place of these
                                            // nine cells. It shows how many there are, a plus when there are none.
                                            Box(
                                                modifier = Modifier
                                                    .align(Alignment.BottomEnd)
                                                    .padding(3.dp)
                                                    .size(22.dp)
                                                    .clip(RoundedCornerShape(6.dp))
                                                    .background(MaterialTheme.colorScheme.primary)
                                                    .semantics { contentDescription = variantsDescription }
                                                    .clickable {
                                                        selected = CENTER_CELL
                                                        selectedVariant = if (variantItems.isEmpty()) -1 else 0
                                                        showVariants = true
                                                    },
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Text(
                                                    text = if (variantItems.isEmpty()) "+" else variantItems.size.toString(),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onPrimary,
                                                )
                                            }
                                        }
                                    } else {
                                        CellBox(
                                            text = cell.label.ifEmpty { cell.value },
                                            selected = index == selected && !variantActive,
                                            modifier = Modifier.size(60.dp),
                                            onClick = pick,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            SlotRow(stringResource(R.string.layout_visual_slot_width), currentValue(Slot.Width)) { editingWidth = true }
            val handled = setOf("c", "key0", "width", "variants") +
                directions.flatMap { listOf(LayoutSubkeyXml.shortAttribute(it), LayoutSubkeyXml.numberedAttribute(it)) }
            val others = attrs.filterKeys { it !in handled }
            if (others.isNotEmpty()) {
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

    if (editingWidth) {
        ValueEditDialog(
            title = slotLabel(Slot.Width),
            initial = currentValue(Slot.Width).orEmpty(),
            problemOf = { text -> if ((text.toFloatOrNull() ?: 0f) > 0f) null else badNumber },
            describe = false,
            onDismiss = { editingWidth = false },
            onSave = { commit(Slot.Width, it); editingWidth = false },
        )
    }

    if (editingText) {
        ValueEditDialog(
            title = if (variantActive) stringResource(R.string.layout_visual_variant_title) else slotLabel(slot),
            initial = activeRaw.orEmpty(),
            problemOf = { text -> problemOf(text) },
            describe = true,
            onDismiss = { editingText = false },
            onSave = { value ->
                if (value == null && variantActive) clearActive() else commitActive(value)
                editingText = false
            },
        )
    }

    addingVariantRow?.let { targetRow ->
        var item by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { addingVariantRow = null },
            title = { Text(stringResource(R.string.layout_visual_new_variant_title)) },
            text = {
                OutlinedTextField(
                    value = item,
                    onValueChange = { item = it },
                    singleLine = true,
                    isError = item.isNotEmpty() && !VariantListEditor.isValidItem(item),
                    label = { Text(stringResource(R.string.layout_visual_variants_label)) },
                    supportingText = if (item.isNotEmpty() && !VariantListEditor.isValidItem(item)) {
                        { Text(badVariantChar) }
                    } else {
                        null
                    },
                )
            },
            confirmButton = {
                TextButton(
                    enabled = VariantListEditor.isValidItem(item),
                    onClick = {
                        val picked = VariantListEditor.flatIndexOfAdded(variantRows, targetRow)
                        commit(Slot.Variants, VariantListEditor.format(VariantListEditor.addToRow(variantRows, targetRow, item)))
                        // The new variant is picked, ready for its own label and options.
                        selectedVariant = picked
                        addingVariantRow = null
                    },
                ) { Text(stringResource(R.string.common_save)) }
            },
            dismissButton = {
                TextButton(onClick = { addingVariantRow = null }) { Text(stringResource(R.string.common_cancel)) }
            },
        )
    }

    addingKeyAt?.let { at ->
        ValueEditDialog(
            title = stringResource(R.string.layout_visual_new_key_title),
            initial = "",
            problemOf = { keyDefinitionProblem(it) },
            describe = true,
            allowClear = false,
            onDismiss = { addingKeyAt = null },
            onSave = { value ->
                addingKeyAt = null
                if (value != null) {
                    val out = try { LayoutSubkeyXml.insertKey(xml, row, at, value) } catch (e: IllegalArgumentException) { null }
                    if (out != null) {
                        onXmlChange(out)
                        // The new key is the picked one, so another press adds beside it, in order.
                        onSelect(row, at)
                    }
                }
            },
        )
    }

    addingRowAt?.let { at ->
        ValueEditDialog(
            title = stringResource(R.string.layout_visual_new_row_title),
            initial = "",
            problemOf = { keyDefinitionProblem(it) },
            describe = true,
            allowClear = false,
            onDismiss = { addingRowAt = null },
            onSave = { value ->
                addingRowAt = null
                if (value != null) {
                    val out = try { LayoutSubkeyXml.insertRow(xml, at, value) } catch (e: IllegalArgumentException) { null }
                    if (out != null) {
                        onXmlChange(out)
                        onSelect(at, 0)
                    }
                }
            },
        )
    }

    if (confirmDeleteKey) {
        AlertDialog(
            onDismissRequest = { confirmDeleteKey = false },
            title = { Text(stringResource(R.string.layout_visual_delete_key_title)) },
            text = { Text(stringResource(R.string.layout_visual_delete_key_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDeleteKey = false
                        tryEdit(onXmlChange) { LayoutSubkeyXml.deleteKey(xml, row, key) }
                        // The key is gone: back to the row's list of keys.
                        onBack()
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text(stringResource(R.string.layout_visual_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteKey = false }) { Text(stringResource(R.string.common_cancel)) }
            },
        )
    }
}

/**
 * A key's variants as the long-press popup lays them out: one line per `;` row of the attribute, each
 * item its own button (the lines are read with [VariantListEditor.parse], so a row stays a row). A small
 * plus ends each line for another item there, and one more under the last line starts a new line.
 * [selectedFlat] counts the items in reading order, as [VariantListEditor.flatten] does.
 */
@Composable
private fun VariantsGrid(
    rows: List<List<String>>,
    selectedFlat: Int,
    onSelect: (flatIndex: Int) -> Unit,
    onAdd: (rowIndex: Int) -> Unit,
    onBack: () -> Unit,
) {
    // Where each line's first item sits in reading order.
    val starts = rows.runningFold(0) { total, row -> total + row.size }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SmallButton(onClick = onBack) {
            Icon(
                Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = stringResource(R.string.layout_visual_back),
                modifier = Modifier.size(18.dp),
            )
        }
        rows.forEachIndexed { r, row ->
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                row.forEachIndexed { c, item ->
                    val shown = SlotFields(item, ::isCommandName)
                    CellBox(
                        text = shown.label.ifEmpty { shown.value },
                        selected = starts[r] + c == selectedFlat,
                        modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                    ) { onSelect(starts[r] + c) }
                }
                SmallButton(onClick = { onAdd(r) }) {
                    Icon(
                        Icons.Filled.Add,
                        contentDescription = stringResource(R.string.layout_visual_variant_add),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
        SmallButton(onClick = { onAdd(rows.size) }) {
            Icon(
                painterResource(R.drawable.ic_editor_add_row),
                contentDescription = stringResource(R.string.layout_visual_variant_add_row),
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

/** A small rounded button, for controls that sit inside a cell grid rather than in the top row. */
@Composable
private fun SmallButton(onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { content() }
}

/** A rounded square button for the editor's icon actions; [highlighted] marks a mode that is on. */
@Composable
private fun SquareButton(
    onClick: () -> Unit,
    enabled: Boolean = true,
    highlighted: Boolean = false,
    content: @Composable () -> Unit,
) {
    val base = if (highlighted) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(base.copy(alpha = if (enabled) 1f else 0.4f))
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { content() }
}

/** A grid cell or variant button: rounded, with an outline while it is the selected one. */
@Composable
private fun CellBox(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .then(if (selected) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, shape) else Modifier)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(2.dp),
        )
    }
}

/** One option of a group of which only one can be on, drawn as a radio button with its label. */
@Composable
private fun RadioRow(label: String, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth()
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null, enabled = enabled)
        Spacer(Modifier.width(8.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = if (enabled) Color.Unspecified else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
        )
    }
}

@Composable
private fun FlagRow(label: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(enabled = enabled) { onChange(!checked) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = null, enabled = enabled)
        Spacer(Modifier.width(8.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = if (enabled) Color.Unspecified else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
        )
    }
}

@Composable
private fun slotLabel(slot: Slot): String = when (slot) {
    Slot.Center -> stringResource(R.string.layout_visual_slot_center)
    Slot.Width -> stringResource(R.string.layout_visual_slot_width)
    Slot.Variants -> stringResource(R.string.layout_visual_slot_variants)
    is Slot.Direction -> stringResource(slot.direction.displayNameRes)
}

@Composable
private fun SlotRow(label: String, value: String?, describe: Boolean = true, onEdit: () -> Unit) {
    val context = LocalContext.current
    val description = remember(value, describe) { if (describe) value?.let { describeKeyValue(it, context) } else null }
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
    var palette by remember { mutableStateOf(false) }
    val problem = problemOf(text)
    val description = if (describe && problem == null && text.isNotBlank()) describeKeyValue(text, context) else null
    // The detail fields are a view of [text]: edits write the whole definition back into it.
    val parts = remember(text, describe) { if (describe) KeyDefinitionText.parse(text) else null }
    // A plain text key can be turned into the detailed form (label, flags …); a command name cannot.
    val asDetailed = remember(text, describe) {
        if (describe && text.isNotEmpty() && !text.contains(':') && KeyValue.getSpecialKeyByName(text) == null) {
            KeyDefinitionText.fromText(text)
        } else {
            null
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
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
                if (describe) {
                    if (parts != null) {
                        DefinitionFields(parts) { text = KeyDefinitionText.format(it) }
                    } else if (asDetailed != null) {
                        TextButton(onClick = { text = KeyDefinitionText.format(asDetailed) }) {
                            Text(stringResource(R.string.layout_visual_add_options))
                        }
                    }
                    TextButton(onClick = { palette = true }) {
                        Text(stringResource(R.string.layout_visual_pick_command))
                    }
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
    if (palette) {
        CommandPaletteDialog(
            onDismiss = { palette = false },
            onMappingSelected = { selection ->
                palette = false
                val value = try {
                    XmlAttributeMapper.layoutValue(
                        ShortSwipeMapping(
                            keyCode = "layout_editor",
                            direction = SwipeDirection.N,
                            displayText = selection.displayLabel,
                            actionType = selection.actionType,
                            actionValue = selection.actionValue,
                            useKeyFont = selection.useKeyFont,
                        )
                    )
                } catch (e: IllegalArgumentException) {
                    null
                }
                if (value != null) {
                    text = value
                } else {
                    Toast.makeText(context, R.string.layout_visual_not_layout, Toast.LENGTH_LONG).show()
                }
            },
        )
    }
}

/** What a key shows, what it does and its options, as fields; every edit is reported as new [KeyDefinitionParts]. */
@Composable
private fun DefinitionFields(parts: KeyDefinitionParts, onChange: (KeyDefinitionParts) -> Unit) {
    val isKindSyntax = parts.syntax == KeyDefinitionParts.Syntax.KIND
    val kinds = if (isKindSyntax) KeyDefinitionText.KIND_KINDS else KeyDefinitionText.LABELED_KINDS
    Text(
        stringResource(R.string.layout_visual_details),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    var kindMenu by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { kindMenu = true }, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.layout_visual_kind) + ": " + stringResource(kindLabelRes(parts.kind)))
        }
        DropdownMenu(expanded = kindMenu, onDismissRequest = { kindMenu = false }) {
            kinds.forEach { kind ->
                DropdownMenuItem(
                    text = { Text(stringResource(kindLabelRes(kind))) },
                    onClick = {
                        kindMenu = false
                        onChange(parts.copy(kind = kind))
                    },
                )
            }
        }
    }
    // A display-only key shows its text and has no separate label.
    if (!(isKindSyntax && parts.kind == "display")) {
        OutlinedTextField(
            value = parts.symbol,
            onValueChange = { onChange(parts.copy(symbol = it)) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text(stringResource(R.string.layout_visual_field_symbol)) },
        )
    }
    OutlinedTextField(
        value = parts.payload,
        onValueChange = { onChange(parts.copy(payload = it)) },
        modifier = Modifier.fillMaxWidth(),
        label = { Text(stringResource(payloadLabelRes(parts.kind))) },
    )
    if (isKindSyntax) {
        KeyDefinitionText.KNOWN_FLAGS.forEach { flag ->
            val on = flag in parts.flags
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onChange(parts.copy(flags = KeyDefinitionText.withFlag(parts.flags, flag, !on))) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(checked = on, onCheckedChange = null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(flagLabelRes(flag)), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

private fun kindLabelRes(kind: String): Int = when (kind) {
    "str", "text" -> R.string.layout_visual_kind_text
    "char" -> R.string.layout_visual_kind_char
    "keyevent" -> R.string.layout_visual_kind_keyevent
    "template" -> R.string.layout_visual_kind_template
    "timestamp" -> R.string.layout_visual_kind_timestamp
    "display" -> R.string.layout_visual_kind_display
    else -> R.string.layout_visual_kind_name
}

private fun payloadLabelRes(kind: String): Int = when (kind) {
    "str", "text" -> R.string.layout_visual_field_text
    "char" -> R.string.layout_visual_field_char
    "keyevent" -> R.string.layout_visual_field_keycode
    "template" -> R.string.layout_visual_field_template
    "timestamp" -> R.string.layout_visual_field_pattern
    "display" -> R.string.layout_visual_field_display
    else -> R.string.layout_visual_field_name
}

private fun flagLabelRes(flag: String): Int = when (flag) {
    "dim" -> R.string.layout_visual_flag_dim
    "small" -> R.string.layout_visual_flag_small
    "hidden" -> R.string.layout_visual_flag_hidden
    "force_repeat" -> R.string.layout_visual_flag_force_repeat
    else -> R.string.layout_visual_flag_force_popover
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
 * Why [raw] is not a usable key definition, or null. A plain name or character is always accepted
 * (an unknown name just types its own text); a `:kind …` definition, or a `label:action` one that
 * clearly means an action, must parse.
 */
private fun keyDefinitionProblem(raw: String): String? {
    val intendsDefinition = (raw.startsWith(":") && raw.length > 1) ||
        Regex(":(?:'|keyevent:|template:|timestamp:|intent:)").containsMatchIn(raw)
    if (!intendsDefinition) return null
    return try {
        KeyValueParser.parse(raw)
        null
    } catch (e: Exception) {
        e.message ?: raw
    }
}
