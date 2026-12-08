package app.necessityq.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import app.necessityq.platform.CrashReport
import app.necessityq.platform.FreezeWatchdog
import androidx.compose.runtime.collectAsState

/**
 * After a crash: the saved stack trace, to copy and send; shown once on the next launch.
 * After a freeze ([FreezeWatchdog]): where the time went, as soon as the app answers again.
 */
@Composable
fun CrashReportDialog() {
    val context = LocalContext.current
    var report by remember { mutableStateOf(CrashReport.pending(context)) }
    val freeze by FreezeWatchdog.report.collectAsState()
    val clipboard = LocalClipboardManager.current
    val text = report
    if (text == null) {
        freeze?.let { FreezeDialog(it) }
        return
    }
    AlertDialog(
        onDismissRequest = {},
        title = { Text("האפליקציה נסגרה בפעם הקודמת") },
        text = {
            Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                Text(text, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton(onClick = { clipboard.setText(AnnotatedString(text)) }) { Text("העתקה") }
        },
        dismissButton = {
            TextButton(onClick = { CrashReport.clear(context); report = null }) { Text("סגירה") }
        },
    )
}

/** A freeze report: copied and sent, it says where the app was stuck. */
@Composable
private fun FreezeDialog(text: String) {
    val clipboard = LocalClipboardManager.current
    AlertDialog(
        onDismissRequest = FreezeWatchdog::dismiss,
        title = { Text("האפליקציה נתקעה") },
        text = {
            Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                Text(
                    "הדוח אומר איפה היא נתקעה. אפשר להעתיק ולשלוח אותו. אפשר לכבות את הדיווח ב\"אודות\".",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(text, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton(onClick = { clipboard.setText(AnnotatedString(text)) }) { Text("העתקה") }
        },
        dismissButton = { TextButton(onClick = FreezeWatchdog::dismiss) { Text("סגירה") } },
    )
}
