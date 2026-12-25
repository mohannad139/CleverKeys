package tribixbite.cleverkeys

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import tribixbite.cleverkeys.theme.KeyboardTheme

/**
 * Personal addition (not upstream): the Custom rows screen. The user's own rows: switch a row on or
 * off, rename it, edit its keys in the layout editor (visual and XML) and delete it. A row is one
 * `<row>…</row>` element, shown to the editor wrapped in a `<keyboard>`; it appears only in a
 * layout that holds `<insert row="NAME"/>` (see [CustomRows]), so each card shows that line.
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CustomRowsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    // The same preferences the keyboard service reads.
    val prefs = remember { DirectBootAwarePreferences.get_shared_preferences(context) }
    var rows by remember { mutableStateOf(CustomRows.load(prefs)) }

    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    var renameId by rememberSaveable { mutableStateOf<String?>(null) }
    var deleteId by rememberSaveable { mutableStateOf<String?>(null) }

    fun commit(updated: List<CustomRows.Row>) {
        rows = updated
        CustomRows.save(prefs, updated)
    }

    fun rowById(id: String?): CustomRows.Row? = rows.firstOrNull { it.id == id }

    fun replaceRow(id: String, change: (CustomRows.Row) -> CustomRows.Row) {
        commit(rows.map { if (it.id == id) change(it) else it })
    }

    // The row editor takes the whole screen while a row is edited.
    val editing = rowById(editingId)
    if (editing != null) {
        CustomRowEditorScreen(
            initialRow = editing.xml,
            onDismiss = { editingId = null },
            onSave = { xml ->
                replaceRow(editing.id) { it.copy(xml = xml) }
                editingId = null
            },
        )
        return
    }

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
                        val row = CustomRows.Row(
                            id = CustomRows.newId(),
                            name = CustomRows.nextName(rows),
                            xml = CustomRows.NEW_ROW_XML,
                        )
                        commit(rows + row)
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
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(rows, key = { it.id }) { row ->
                    RowCard(
                        row = row,
                        valid = remember(row.xml) { CustomRows.problemOf(row.xml) == null },
                        onToggle = { on -> replaceRow(row.id) { it.copy(enabled = on) } },
                        onEdit = { editingId = row.id },
                        onRename = { renameId = row.id },
                        onDelete = { deleteId = row.id },
                    )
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
                    val others = rows.filter { it.id != row.id }.map { it.name }
                    replaceRow(row.id) { it.copy(name = CustomRows.uniqueName(text, others)) }
                    renameId = null
                }) { Text(stringResource(android.R.string.ok)) }
            },
            dismissButton = { TextButton(onClick = { renameId = null }) { Text(stringResource(android.R.string.cancel)) } },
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
                    commit(rows.filterNot { it.id == row.id })
                    deleteId = null
                }) { Text(stringResource(R.string.custom_rows_delete)) }
            },
            dismissButton = { TextButton(onClick = { deleteId = null }) { Text(stringResource(android.R.string.cancel)) } },
        )
    }
}

@Composable
private fun RowCard(
    row: CustomRows.Row,
    valid: Boolean,
    onToggle: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = row.name.ifBlank { stringResource(R.string.custom_rows_unnamed) },
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clickable(onClick = onRename),
                )
                // What a layout writes to put this row where it wants it.
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Text(
                        text = "<insert row=\"${row.name}\"/>",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (!valid) {
                    Text(
                        stringResource(R.string.custom_rows_invalid),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
            IconButton(onClick = onEdit) {
                Icon(Icons.Default.Edit, contentDescription = stringResource(R.string.custom_rows_edit))
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.custom_rows_delete))
            }
            Switch(checked = row.enabled, onCheckedChange = onToggle, modifier = Modifier.padding(horizontal = 8.dp))
        }
    }
}

/**
 * The editor of one row: Visual | XML over the same text, which is just `<row>…</row>`. The visual
 * editor works on layouts, so it gets the row wrapped ([CustomRows.wrap]) and what it hands back is
 * unwrapped again; the XML tab shows the bare row.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CustomRowEditorScreen(initialRow: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf(initialRow) }
    var visual by rememberSaveable { mutableStateOf(true) }
    var confirmLeave by rememberSaveable { mutableStateOf(false) }
    val problem = remember(text) { CustomRows.problemOf(text) }

    fun requestLeave() {
        if (text != initialRow) confirmLeave = true else onDismiss()
    }
    BackHandler(onBack = { requestLeave() })

    Surface(
        modifier = Modifier.fillMaxSize().pointerInput(Unit) {},
        color = MaterialTheme.colorScheme.background,
    ) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(stringResource(R.string.custom_rows_editor_title)) },
                    navigationIcon = {
                        IconButton(onClick = { requestLeave() }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.common_back))
                        }
                    },
                    actions = {
                        // Visual | XML, as in the layout editor: both edit the same text.
                        EditorModeButton(
                            selected = visual,
                            onClick = { visual = true },
                            iconRes = R.drawable.ic_editor_visual,
                            description = stringResource(R.string.layout_visual_tab_visual),
                        )
                        EditorModeButton(
                            selected = !visual,
                            onClick = { visual = false },
                            iconRes = R.drawable.ic_editor_xml,
                            description = stringResource(R.string.layout_visual_tab_xml),
                        )
                        TextButton(onClick = { onSave(text.trim()) }, enabled = problem == null) {
                            Text(stringResource(R.string.common_save))
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        titleContentColor = MaterialTheme.colorScheme.onSurface,
                    ),
                )
            }
        ) { padding ->
            Column(modifier = Modifier.fillMaxSize().padding(padding).imePadding()) {
                if (visual) {
                    LayoutVisualEditor(
                        xml = CustomRows.wrap(text),
                        onXmlChange = { text = CustomRows.unwrap(it) },
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        rowOnly = true,
                    )
                } else {
                    // XML reads left to right in every UI language.
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        OutlinedTextField(
                            value = text,
                            onValueChange = { text = it },
                            modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp),
                            textStyle = LocalTextStyle.current.copy(
                                textAlign = TextAlign.Left,
                                textDirection = TextDirection.Ltr,
                                fontFamily = FontFamily.Monospace,
                            ),
                            label = { Text(stringResource(R.string.layout_manager_xml_label)) },
                            isError = problem != null,
                        )
                    }
                }
                problem?.let {
                    Text(
                        text = problemText(it),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                }
            }
        }
    }

    if (confirmLeave) {
        AlertDialog(
            onDismissRequest = { confirmLeave = false },
            title = { Text(stringResource(R.string.custom_rows_discard_title)) },
            text = { Text(stringResource(R.string.custom_rows_discard_message)) },
            confirmButton = {
                TextButton(onClick = { confirmLeave = false; onDismiss() }) {
                    Text(stringResource(R.string.custom_rows_discard))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmLeave = false }) { Text(stringResource(R.string.custom_rows_keep_editing)) }
            },
        )
    }
}

@Composable
private fun problemText(problem: CustomRows.Problem): String = when (problem.kind) {
    CustomRows.Problem.Kind.NOT_A_ROW -> stringResource(R.string.custom_rows_error_not_row)
    CustomRows.Problem.Kind.ROW_COUNT -> stringResource(R.string.custom_rows_error_row_count, problem.detail)
    CustomRows.Problem.Kind.UNREADABLE -> problem.detail.ifBlank { stringResource(R.string.custom_rows_error_unreadable) }
}
