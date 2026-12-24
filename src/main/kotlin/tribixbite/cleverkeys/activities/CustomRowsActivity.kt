package tribixbite.cleverkeys

import android.content.Context
import android.content.SharedPreferences
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import tribixbite.cleverkeys.prefs.LayoutsPreference
import tribixbite.cleverkeys.prefs.ListGroupPreference
import tribixbite.cleverkeys.theme.KeyboardTheme

/**
 * Personal addition (not upstream): the Custom rows screen. The user's own rows, an ordered list
 * with one marker standing for the layout's own rows (see [CustomRows]): move any entry up or
 * down, switch a row on or off, choose the layouts it shows in, rename it, and edit its keys in
 * the layout editor (visual and XML), since a row is a small layout XML.
 */
class CustomRowsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            KeyboardTheme {
                Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
                    CustomRowsScreen(onBack = { finish() })
                }
            }
        }
    }
}

/** A layout of the user's list as the dialog offers it. */
private data class RowLayoutOption(val key: String, val label: String)

/** The layouts of the user's list with their [LayoutRowKey] and the name Layout Manager shows. */
private fun rowLayoutOptions(context: Context, prefs: SharedPreferences): List<RowLayoutOption> {
    val res = context.resources
    val names = LayoutsPreference.getLayoutNames(res)
    val display = res.getStringArray(R.array.pref_layout_entries)
    val stored = ListGroupPreference.loadFromPreferences(
        LayoutsPreference.KEY, prefs, LayoutsPreference.DEFAULT, LayoutsPreference.SERIALIZER
    ) ?: LayoutsPreference.DEFAULT
    val out = LinkedHashMap<String, String>()
    for (layout in stored) {
        val label = when (layout) {
            is LayoutsPreference.NamedLayout -> {
                val i = names.indexOf(layout.name)
                if (i in display.indices) display[i] else layout.name
            }
            is LayoutsPreference.CustomLayout ->
                layout.parsed?.name?.takeIf { it.isNotEmpty() } ?: context.getString(R.string.pref_layout_e_custom)
            else -> context.getString(R.string.pref_layout_e_system)
        }
        out.putIfAbsent(LayoutRowKey.of(layout), label)
    }
    return out.map { RowLayoutOption(it.key, it.value) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CustomRowsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    // The same preferences the keyboard service reads.
    val prefs = remember { DirectBootAwarePreferences.get_shared_preferences(context) }
    var entries by remember { mutableStateOf(CustomRows.load(prefs)) }
    val layoutOptions = remember { rowLayoutOptions(context, prefs) }

    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    var renameId by rememberSaveable { mutableStateOf<String?>(null) }
    var layoutsId by rememberSaveable { mutableStateOf<String?>(null) }
    var deleteId by rememberSaveable { mutableStateOf<String?>(null) }

    fun commit(updated: List<CustomRows.Entry>) {
        val normalized = CustomRows.withSingleMarker(updated)
        entries = normalized
        CustomRows.save(prefs, normalized)
    }

    fun rowById(id: String?): CustomRows.Row? =
        entries.firstOrNull { it is CustomRows.Row && it.id == id } as? CustomRows.Row

    fun replaceRow(id: String, change: (CustomRows.Row) -> CustomRows.Row) {
        commit(entries.map { if (it is CustomRows.Row && it.id == id) change(it) else it })
    }

    fun move(index: Int, delta: Int) {
        val target = index + delta
        if (index !in entries.indices || target !in entries.indices) return
        val list = entries.toMutableList()
        val item = list.removeAt(index)
        list.add(target, item)
        commit(list)
    }

    // The layout editor takes the whole screen while a row is edited.
    val editing = rowById(editingId)
    if (editing != null) {
        CustomLayoutEditorScreen(
            initialXml = editing.xml,
            exportThemeEntry = null,
            onDismiss = { editingId = null },
            onSave = { xml ->
                replaceRow(editing.id) { it.copy(xml = xml) }
                editingId = null
            },
        )
        return
    }

    val defaultNameFormat = stringResource(R.string.custom_rows_default_name)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.custom_rows_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.common_back))
                    }
                },
                actions = {
                    IconButton(onClick = {
                        val n = entries.count { it is CustomRows.Row } + 1
                        val row = CustomRows.Row(
                            id = CustomRows.newId(),
                            name = defaultNameFormat.format(n),
                            xml = CustomRows.NEW_ROW_XML,
                        )
                        // Just above the layout's own rows, then straight into the editor.
                        val at = entries.indexOfFirst { it === CustomRows.LayoutMarker }.coerceAtLeast(0)
                        commit(entries.toMutableList().also { it.add(at, row) })
                        editingId = row.id
                    }) {
                        Icon(Icons.Default.Add, contentDescription = stringResource(R.string.custom_rows_add))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface,
                ),
            )
        }
    ) { padding ->
        Column(modifier = Modifier.padding(padding).fillMaxSize()) {
            Text(
                text = stringResource(R.string.custom_rows_help),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                itemsIndexed(entries, key = { _, e -> if (e is CustomRows.Row) e.id else "layout-marker" }) { index, entry ->
                    when (entry) {
                        is CustomRows.LayoutMarker -> MarkerCard(
                            canMoveUp = index > 0,
                            canMoveDown = index < entries.size - 1,
                            onUp = { move(index, -1) },
                            onDown = { move(index, 1) },
                        )
                        is CustomRows.Row -> RowCard(
                            row = entry,
                            valid = remember(entry.xml) { KeyboardData.load_string(entry.xml)?.rows?.isNotEmpty() == true },
                            layoutSummary = layoutSummary(entry.layouts, layoutOptions),
                            canMoveUp = index > 0,
                            canMoveDown = index < entries.size - 1,
                            onToggle = { on -> replaceRow(entry.id) { it.copy(enabled = on) } },
                            onUp = { move(index, -1) },
                            onDown = { move(index, 1) },
                            onEdit = { editingId = entry.id },
                            onRename = { renameId = entry.id },
                            onLayouts = { layoutsId = entry.id },
                            onDelete = { deleteId = entry.id },
                        )
                    }
                }
                item { Spacer(Modifier.height(24.dp)) }
            }
        }
    }

    // Rename
    rowById(renameId)?.let { row ->
        var text by remember(row.id) { mutableStateOf(row.name) }
        AlertDialog(
            onDismissRequest = { renameId = null },
            title = { Text(stringResource(R.string.custom_rows_rename_title)) },
            text = { OutlinedTextField(value = text, onValueChange = { text = it }, singleLine = true) },
            confirmButton = {
                TextButton(onClick = {
                    replaceRow(row.id) { it.copy(name = text.trim()) }
                    renameId = null
                }) { Text(stringResource(android.R.string.ok)) }
            },
            dismissButton = { TextButton(onClick = { renameId = null }) { Text(stringResource(android.R.string.cancel)) } },
        )
    }

    // Layouts the row shows in
    rowById(layoutsId)?.let { row ->
        var all by remember(row.id) { mutableStateOf(row.layouts == null) }
        var chosen by remember(row.id) { mutableStateOf(row.layouts ?: emptySet()) }
        AlertDialog(
            onDismissRequest = { layoutsId = null },
            title = { Text(stringResource(R.string.custom_rows_layouts_title)) },
            text = {
                Column {
                    CheckRow(label = stringResource(R.string.custom_rows_layouts_all), checked = all) { all = it }
                    layoutOptions.forEach { option ->
                        CheckRow(
                            label = option.label,
                            checked = all || option.key in chosen,
                            enabled = !all,
                        ) { on -> chosen = if (on) chosen + option.key else chosen - option.key }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    replaceRow(row.id) { it.copy(layouts = if (all) null else chosen) }
                    layoutsId = null
                }) { Text(stringResource(android.R.string.ok)) }
            },
            dismissButton = { TextButton(onClick = { layoutsId = null }) { Text(stringResource(android.R.string.cancel)) } },
        )
    }

    // Delete
    rowById(deleteId)?.let { row ->
        AlertDialog(
            onDismissRequest = { deleteId = null },
            title = { Text(stringResource(R.string.custom_rows_delete_title)) },
            text = { Text(stringResource(R.string.custom_rows_delete_message, row.name)) },
            confirmButton = {
                TextButton(onClick = {
                    commit(entries.filterNot { it is CustomRows.Row && it.id == row.id })
                    deleteId = null
                }) { Text(stringResource(R.string.custom_rows_delete)) }
            },
            dismissButton = { TextButton(onClick = { deleteId = null }) { Text(stringResource(android.R.string.cancel)) } },
        )
    }
}

@Composable
private fun layoutSummary(layouts: Set<String>?, options: List<RowLayoutOption>): String {
    if (layouts == null) return stringResource(R.string.custom_rows_layouts_all)
    val known = options.filter { it.key in layouts }.map { it.label }
    return when {
        known.isEmpty() -> stringResource(R.string.custom_rows_layouts_none)
        known.size <= 2 -> known.joinToString(", ")
        else -> stringResource(R.string.custom_rows_layouts_count, known.size)
    }
}

@Composable
private fun CheckRow(label: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Checkbox(checked = checked, onCheckedChange = onChange, enabled = enabled)
        Text(text = label, modifier = Modifier.padding(start = 4.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The place of the layout's own rows in the list: moved like a row, nothing else to change. */
@Composable
private fun MarkerCard(canMoveUp: Boolean, canMoveDown: Boolean, onUp: () -> Unit, onDown: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.custom_rows_layout_marker), fontWeight = FontWeight.Bold)
                Text(
                    stringResource(R.string.custom_rows_layout_marker_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.75f),
                )
            }
            IconButton(onClick = onUp, enabled = canMoveUp) {
                Icon(Icons.Default.KeyboardArrowUp, contentDescription = stringResource(R.string.custom_rows_move_up))
            }
            IconButton(onClick = onDown, enabled = canMoveDown) {
                Icon(Icons.Default.KeyboardArrowDown, contentDescription = stringResource(R.string.custom_rows_move_down))
            }
        }
    }
}

@Composable
private fun RowCard(
    row: CustomRows.Row,
    valid: Boolean,
    layoutSummary: String,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onToggle: (Boolean) -> Unit,
    onUp: () -> Unit,
    onDown: () -> Unit,
    onEdit: () -> Unit,
    onRename: () -> Unit,
    onLayouts: () -> Unit,
    onDelete: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(modifier = Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = row.name.ifBlank { stringResource(R.string.custom_rows_unnamed) },
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.clickable(onClick = onRename),
                    )
                    if (!valid) {
                        Text(
                            stringResource(R.string.custom_rows_invalid),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
                Switch(checked = row.enabled, onCheckedChange = onToggle)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onLayouts, modifier = Modifier.weight(1f)) {
                    Text(layoutSummary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = onUp, enabled = canMoveUp) {
                    Icon(Icons.Default.KeyboardArrowUp, contentDescription = stringResource(R.string.custom_rows_move_up))
                }
                IconButton(onClick = onDown, enabled = canMoveDown) {
                    Icon(Icons.Default.KeyboardArrowDown, contentDescription = stringResource(R.string.custom_rows_move_down))
                }
                IconButton(onClick = onEdit) {
                    Icon(Icons.Default.Edit, contentDescription = stringResource(R.string.custom_rows_edit))
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.custom_rows_delete))
                }
            }
        }
    }
}
