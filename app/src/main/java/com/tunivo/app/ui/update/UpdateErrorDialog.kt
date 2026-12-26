package com.tunivo.app.ui.update

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.tunivo.app.update.UpdateError

/** An optional update failed. Nothing is locked and nothing else is affected; the person can retry or leave it. */
@Composable
fun UpdateErrorDialog(error: UpdateError, onRetry: () -> Unit, onClose: () -> Unit) {
    AlertDialog(
        modifier = Modifier.testTag("update_error_dialog"),
        onDismissRequest = onClose,
        title = { Text("The update could not be installed") },
        text = { Text(error.message) },
        confirmButton = { TextButton(onClick = onRetry) { Text("Retry") } },
        dismissButton = { TextButton(onClick = onClose) { Text("Close") } },
    )
}
