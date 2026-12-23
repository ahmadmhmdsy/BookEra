package app.bookera.ui.components

import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import app.bookera.R
import app.bookera.ui.screens.reader.ExternalTextActions

/** Copies [report] to the clipboard and says so on the button. */
@Composable
fun CopyCrashReportButton(report: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val label = stringResource(R.string.crash_report_title)
    var copied by remember(report) { mutableStateOf(false) }
    OutlinedButton(
        onClick = {
            ExternalTextActions.copyToClipboard(context, label, report)
            copied = true
        },
        modifier = modifier
            .minimumInteractiveComponentSize()
            .testTag("copy_crash_report_button")
    ) {
        Text(
            stringResource(
                if (copied) R.string.crash_report_copied else R.string.crash_report_copy
            )
        )
    }
}
