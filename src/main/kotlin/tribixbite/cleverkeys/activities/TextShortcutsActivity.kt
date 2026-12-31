package tribixbite.cleverkeys

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tribixbite.cleverkeys.theme.KeyboardTheme

/**
 * Text Shortcuts (personal addition, not upstream): a list of abbreviation to full text pairs.
 * Typing an abbreviation in full puts its full text first in the suggestion bar; a tap on it
 * replaces the abbreviation (see [TextShortcuts] and `SuggestionHandler`). Every change is saved
 * at once; the keyboard picks it up on the next typed letter.
 *
 * The shortcuts can be filed in categories (invocations, addresses …): a row of chips filters the
 * list, "Manage categories" adds, renames and deletes them, and a shortcut's own dialog picks its
 * category. Categories only organise the screen: every shortcut works whatever its category.
 */
class TextShortcutsActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            KeyboardTheme {
                TextShortcutsScreen()
            }
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun TextShortcutsScreen() {
        val shortcuts = remember {
            mutableStateListOf<TextShortcut>().apply { addAll(TextShortcuts.all(this@TextShortcutsActivity)) }
        }
        val categories = remember {
            mutableStateListOf<String>().apply { addAll(TextShortcuts.categories(this@TextShortcutsActivity)) }
        }
        // null = every shortcut, "" = those with no category, otherwise one category.
        var filter by remember { mutableStateOf<String?>(null) }
        // null = no dialog; -1 = adding; otherwise the index being edited.
        var editing by remember { mutableStateOf<Int?>(null) }
        var pendingDelete by remember { mutableStateOf<Int?>(null) }
        var managingCategories by remember { mutableStateOf(false) }

        fun persist() {
            TextShortcuts.save(this@TextShortcutsActivity, shortcuts.toList())
            TextShortcuts.saveCategories(this@TextShortcutsActivity, categories.toList())
        }

        // A filter on a category that is gone shows everything again.
        if (filter != null && filter != "" && filter !in categories) filter = null
        val hasUncategorized = shortcuts.any { it.category.isEmpty() }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(R.string.text_shortcuts_title),
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                text = stringResource(R.string.text_shortcuts_intro),
                fontSize = 14.sp,
                lineHeight = 20.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Button(onClick = { editing = -1 }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.text_shortcuts_add))
            }

            // The category chips: All, each category, and the shortcuts with no category.
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(
                    selected = filter == null,
                    onClick = { filter = null },
                    label = { Text(stringResource(R.string.text_shortcuts_category_all)) }
                )
                categories.forEach { name ->
                    FilterChip(
                        selected = filter == name,
                        onClick = { filter = name },
                        label = { Text(name) }
                    )
                }
                if (categories.isNotEmpty() && hasUncategorized) {
                    FilterChip(
                        selected = filter == "",
                        onClick = { filter = "" },
                        label = { Text(stringResource(R.string.text_shortcuts_category_none)) }
                    )
                }
                TextButton(onClick = { managingCategories = true }) {
                    Text(stringResource(R.string.text_shortcuts_manage_categories))
                }
            }

            // Each shortcut with its place in the full list, which edit and delete work on.
            val visible = shortcuts.withIndex().filter { (_, s) ->
                filter == null || s.category == filter
            }

            if (visible.isEmpty()) {
                Text(
                    text = stringResource(R.string.text_shortcuts_empty),
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(visible, key = { it.index.toString() + "|" + it.value.abbreviation }) { (index, shortcut) ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = shortcut.abbreviation,
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = shortcut.expansion,
                                fontSize = 14.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            // In the list of everything, say which category a shortcut is filed in.
                            if (filter == null && shortcut.category.isNotEmpty()) {
                                Text(
                                    text = shortcut.category,
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                TextButton(onClick = { editing = index }) {
                                    Text(stringResource(R.string.text_shortcuts_edit))
                                }
                                TextButton(onClick = { pendingDelete = index }) {
                                    Text(stringResource(R.string.text_shortcuts_delete))
                                }
                            }
                        }
                    }
                }
            }
        }

        editing?.let { which ->
            val initial = shortcuts.getOrNull(which)
            ShortcutDialog(
                initial = initial,
                // A new shortcut starts in the category being looked at.
                defaultCategory = filter.orEmpty(),
                categories = categories.toList(),
                takenKeys = shortcuts.filterIndexed { i, _ -> i != which }
                    .map { TextShortcuts.normalize(it.abbreviation) }.toSet(),
                onSave = { saved ->
                    if (which in shortcuts.indices) shortcuts[which] = saved else shortcuts.add(saved)
                    persist()
                    editing = null
                },
                onDismiss = { editing = null }
            )
        }

        if (managingCategories) {
            CategoriesDialog(
                categories = categories.toList(),
                countOf = { name -> shortcuts.count { it.category == name } },
                onAdd = { name ->
                    categories.add(name)
                    persist()
                },
                onRename = { old, new ->
                    val at = categories.indexOf(old)
                    if (at >= 0) categories[at] = new
                    for (i in shortcuts.indices) {
                        if (shortcuts[i].category == old) shortcuts[i] = shortcuts[i].copy(category = new)
                    }
                    if (filter == old) filter = new
                    persist()
                },
                onDelete = { name ->
                    // The shortcuts stay, without a category.
                    categories.remove(name)
                    for (i in shortcuts.indices) {
                        if (shortcuts[i].category == name) shortcuts[i] = shortcuts[i].copy(category = "")
                    }
                    persist()
                },
                onDismiss = { managingCategories = false }
            )
        }

        pendingDelete?.let { which ->
            val target = shortcuts.getOrNull(which)
            if (target == null) {
                pendingDelete = null
            } else {
                AlertDialog(
                    onDismissRequest = { pendingDelete = null },
                    title = { Text(stringResource(R.string.text_shortcuts_delete_title, target.abbreviation)) },
                    confirmButton = {
                        TextButton(onClick = {
                            shortcuts.removeAt(which)
                            persist()
                            pendingDelete = null
                        }) { Text(stringResource(R.string.text_shortcuts_delete)) }
                    },
                    dismissButton = {
                        TextButton(onClick = { pendingDelete = null }) {
                            Text(stringResource(R.string.text_shortcuts_cancel))
                        }
                    }
                )
            }
        }
    }

    /** Add, rename and delete categories. A deleted category's shortcuts are kept, with no category. */
    @Composable
    private fun CategoriesDialog(
        categories: List<String>,
        countOf: (String) -> Int,
        onAdd: (String) -> Unit,
        onRename: (old: String, new: String) -> Unit,
        onDelete: (String) -> Unit,
        onDismiss: () -> Unit
    ) {
        var newName by remember { mutableStateOf("") }
        // The category being renamed (and the name typed for it), or being deleted.
        var renaming by remember { mutableStateOf<String?>(null) }
        var renameText by remember { mutableStateOf("") }
        var deleting by remember { mutableStateOf<String?>(null) }

        fun nameError(name: String, except: String?): Int? {
            val trimmed = name.trim()
            return when {
                trimmed.isEmpty() -> R.string.text_shortcuts_category_error_empty
                categories.any { it != except && it.equals(trimmed, ignoreCase = true) } ->
                    R.string.text_shortcuts_category_error_duplicate
                else -> null
            }
        }

        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(R.string.text_shortcuts_categories_title)) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    categories.forEach { name ->
                        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(name, fontWeight = FontWeight.Bold)
                                Text(
                                    text = stringResource(R.string.text_shortcuts_category_count, countOf(name)),
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            TextButton(onClick = { renaming = name; renameText = name }) {
                                Text(stringResource(R.string.text_shortcuts_category_rename))
                            }
                            TextButton(onClick = { deleting = name }) {
                                Text(stringResource(R.string.text_shortcuts_delete))
                            }
                        }
                    }
                    val addError = if (newName.isEmpty()) null else nameError(newName, null)
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = newName,
                            onValueChange = { newName = it },
                            label = { Text(stringResource(R.string.text_shortcuts_category_new)) },
                            singleLine = true,
                            isError = addError != null,
                            supportingText = { if (addError != null) Text(stringResource(addError)) },
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            enabled = newName.isNotBlank() && addError == null,
                            onClick = {
                                onAdd(newName.trim())
                                newName = ""
                            }
                        ) { Text(stringResource(R.string.text_shortcuts_add)) }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.text_shortcuts_close)) }
            }
        )

        renaming?.let { old ->
            val error = nameError(renameText, old)
            AlertDialog(
                onDismissRequest = { renaming = null },
                title = { Text(stringResource(R.string.text_shortcuts_category_rename)) },
                text = {
                    OutlinedTextField(
                        value = renameText,
                        onValueChange = { renameText = it },
                        singleLine = true,
                        isError = error != null,
                        supportingText = { if (error != null) Text(stringResource(error)) }
                    )
                },
                confirmButton = {
                    TextButton(enabled = error == null, onClick = {
                        onRename(old, renameText.trim())
                        renaming = null
                    }) { Text(stringResource(R.string.text_shortcuts_save)) }
                },
                dismissButton = {
                    TextButton(onClick = { renaming = null }) { Text(stringResource(R.string.text_shortcuts_cancel)) }
                }
            )
        }

        deleting?.let { name ->
            AlertDialog(
                onDismissRequest = { deleting = null },
                title = { Text(stringResource(R.string.text_shortcuts_category_delete_title, name)) },
                text = { Text(stringResource(R.string.text_shortcuts_category_delete_message)) },
                confirmButton = {
                    TextButton(onClick = {
                        onDelete(name)
                        deleting = null
                    }) { Text(stringResource(R.string.text_shortcuts_delete)) }
                },
                dismissButton = {
                    TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.text_shortcuts_cancel)) }
                }
            )
        }
    }

    @Composable
    private fun ShortcutDialog(
        initial: TextShortcut?,
        defaultCategory: String,
        categories: List<String>,
        takenKeys: Set<String>,
        onSave: (TextShortcut) -> Unit,
        onDismiss: () -> Unit
    ) {
        var abbreviation by remember { mutableStateOf(initial?.abbreviation ?: "") }
        var expansion by remember { mutableStateOf(initial?.expansion ?: "") }
        var category by remember { mutableStateOf(initial?.category ?: defaultCategory) }
        var categoryMenu by remember { mutableStateOf(false) }
        var touched by remember { mutableStateOf(false) }

        val trimmed = abbreviation.trim()
        val abbreviationError = when {
            trimmed.isEmpty() -> R.string.text_shortcuts_error_empty
            !TextShortcuts.isValidAbbreviation(trimmed) -> R.string.text_shortcuts_error_letters
            TextShortcuts.normalize(trimmed) in takenKeys -> R.string.text_shortcuts_error_duplicate
            else -> null
        }
        val expansionEmpty = expansion.isBlank()

        AlertDialog(
            onDismissRequest = onDismiss,
            title = {
                Text(stringResource(if (initial == null) R.string.text_shortcuts_add else R.string.text_shortcuts_edit))
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = abbreviation,
                        onValueChange = { abbreviation = it },
                        label = { Text(stringResource(R.string.text_shortcuts_abbreviation)) },
                        singleLine = true,
                        isError = touched && abbreviationError != null,
                        supportingText = {
                            if (touched && abbreviationError != null) Text(stringResource(abbreviationError))
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = expansion,
                        onValueChange = { expansion = it },
                        label = { Text(stringResource(R.string.text_shortcuts_expansion)) },
                        isError = touched && expansionEmpty,
                        modifier = Modifier.fillMaxWidth()
                    )
                    // With no category made yet there is nothing to pick.
                    if (categories.isNotEmpty()) {
                        Box {
                            OutlinedButton(onClick = { categoryMenu = true }, modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    stringResource(R.string.text_shortcuts_category) + ": " +
                                        category.ifEmpty { stringResource(R.string.text_shortcuts_category_none) }
                                )
                            }
                            DropdownMenu(expanded = categoryMenu, onDismissRequest = { categoryMenu = false }) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.text_shortcuts_category_none)) },
                                    onClick = { category = ""; categoryMenu = false }
                                )
                                categories.forEach { name ->
                                    DropdownMenuItem(
                                        text = { Text(name) },
                                        onClick = { category = name; categoryMenu = false }
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    touched = true
                    if (abbreviationError == null && !expansionEmpty) {
                        onSave(TextShortcut(trimmed, expansion.trim(), category))
                    }
                }) { Text(stringResource(R.string.text_shortcuts_save)) }
            },
            dismissButton = {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.text_shortcuts_cancel)) }
            }
        )
    }
}
