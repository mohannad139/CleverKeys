package tribixbite.cleverkeys

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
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
 * Text Shortcuts (personal addition, not upstream): a list of abbreviation → full text pairs.
 * Typing an abbreviation in full puts its full text first in the suggestion bar; a tap on it
 * replaces the abbreviation (see [TextShortcuts] and `SuggestionHandler`). Every change is saved
 * at once; the keyboard picks it up on the next typed letter.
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

    @Composable
    private fun TextShortcutsScreen() {
        val shortcuts = remember {
            mutableStateListOf<TextShortcut>().apply { addAll(TextShortcuts.all(this@TextShortcutsActivity)) }
        }
        // null = no dialog; -1 = adding; otherwise the index being edited.
        var editing by remember { mutableStateOf<Int?>(null) }
        var pendingDelete by remember { mutableStateOf<Int?>(null) }

        fun persist() = TextShortcuts.save(this@TextShortcutsActivity, shortcuts.toList())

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

            if (shortcuts.isEmpty()) {
                Text(
                    text = stringResource(R.string.text_shortcuts_empty),
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(shortcuts) { index, shortcut ->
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

    @Composable
    private fun ShortcutDialog(
        initial: TextShortcut?,
        takenKeys: Set<String>,
        onSave: (TextShortcut) -> Unit,
        onDismiss: () -> Unit
    ) {
        var abbreviation by remember { mutableStateOf(initial?.abbreviation ?: "") }
        var expansion by remember { mutableStateOf(initial?.expansion ?: "") }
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
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    touched = true
                    if (abbreviationError == null && !expansionEmpty) {
                        onSave(TextShortcut(trimmed, expansion.trim()))
                    }
                }) { Text(stringResource(R.string.text_shortcuts_save)) }
            },
            dismissButton = {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.text_shortcuts_cancel)) }
            }
        )
    }
}
