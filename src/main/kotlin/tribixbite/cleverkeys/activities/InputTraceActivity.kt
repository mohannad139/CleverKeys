package tribixbite.cleverkeys

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tribixbite.cleverkeys.theme.KeyboardTheme

/**
 * Input Trace (personal addition, not upstream): shows [InputTrace], with Refresh, Copy and
 * Clear. Use: reproduce the problem in the other app, come back here, Copy, paste it where it
 * can be read.
 */
class InputTraceActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            KeyboardTheme {
                InputTraceScreen()
            }
        }
    }

    @Composable
    private fun InputTraceScreen() {
        var text by remember { mutableStateOf(InputTrace.dump()) }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(R.string.input_trace_title),
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                text = stringResource(R.string.input_trace_intro),
                fontSize = 14.sp,
                lineHeight = 20.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(onClick = { text = InputTrace.dump() }) { Text(stringResource(R.string.input_trace_refresh)) }
                Button(onClick = {
                    val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("input trace", InputTrace.dump()))
                    Toast.makeText(this@InputTraceActivity, R.string.input_trace_copied, Toast.LENGTH_SHORT).show()
                }) { Text(stringResource(R.string.input_trace_copy)) }
                Button(onClick = {
                    InputTrace.clear()
                    text = ""
                }) { Text(stringResource(R.string.input_trace_clear)) }
            }
            SelectionContainer(modifier = Modifier.weight(1f).fillMaxWidth()) {
                Text(
                    text = text.ifEmpty { stringResource(R.string.input_trace_empty) },
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.verticalScroll(rememberScrollState())
                )
            }
        }
    }
}
