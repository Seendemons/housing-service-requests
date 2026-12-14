package ru.housing.requests

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
fun DraftActions(item: RequestDetail, account: AccountViewModel) {
    val manual = item.review == Review.Unavailable
    var confirm by remember { mutableStateOf(false) }
    val submitLabel = if (manual) R.string.send_manual else R.string.send_checked
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(stringResource(R.string.review), style = MaterialTheme.typography.titleLarge)
        val message = when (item.review) {
            Review.Unchecked -> R.string.ai_hint
            Review.NeedsDetails -> R.string.ai_questions
            Review.Ready -> R.string.ai_ready
            Review.Unavailable -> R.string.ai_failed
        }
        Caption(stringResource(message))
        item.questions.forEach { Text("• $it", fontWeight = FontWeight.Medium) }
        if (item.review == Review.Unchecked || manual) {
            Button(account::check, Modifier.fillMaxWidth().heightIn(min = 48.dp), shape = MaterialTheme.shapes.medium) {
                Text(stringResource(if (manual) R.string.retry_ai else R.string.check_ai))
            }
        }
        if (item.review == Review.NeedsDetails) {
            Button({ account.openEditDraft(item) }, Modifier.fillMaxWidth().heightIn(min = 48.dp),
                shape = MaterialTheme.shapes.medium) {
                Text(stringResource(R.string.complete_draft))
            }
        }
        if (item.review == Review.Ready || manual) {
            Text(stringResource(R.string.send_warning), style = MaterialTheme.typography.bodyMedium)
            Button({ confirm = true }, Modifier.fillMaxWidth().heightIn(min = 48.dp), shape = MaterialTheme.shapes.medium) {
                Text(stringResource(submitLabel))
            }
        }
    }
    if (confirm) {
        Confirmation(
            submitLabel, stringResource(R.string.send_warning),
            onDismiss = { confirm = false }, onConfirm = { account.submit(manual) },
        )
    }
}

@Composable
fun DeleteDraft(account: AccountViewModel) {
    var confirm by remember { mutableStateOf(false) }
    TextButton({ confirm = true }) {
        Text(stringResource(R.string.delete_draft), color = MaterialTheme.colorScheme.error)
    }
    if (confirm) {
        Confirmation(
            R.string.delete_draft, stringResource(R.string.delete_warning),
            onDismiss = { confirm = false }, onConfirm = account::deleteDraft,
        )
    }
}

@Composable
private fun Confirmation(label: Int, message: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(label), style = MaterialTheme.typography.titleLarge) },
        text = { Text(message) },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
        confirmButton = {
            Button(onConfirm, shape = MaterialTheme.shapes.medium) { Text(stringResource(label)) }
        },
    )
}

@Composable
fun Attachments(item: RequestDetail, account: AccountViewModel) {
    val draft = item.summary.status == RequestStatus.Draft
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) account.transfer(uri)
    }
    var selected by remember { mutableStateOf<Attachment?>(null) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val uri = result.data?.data
        val file = selected
        selected = null
        if (result.resultCode == Activity.RESULT_OK && uri != null && file != null) {
            account.transfer(uri, file)
        }
    }
    var removing by remember { mutableStateOf<Attachment?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.attachments), style = MaterialTheme.typography.titleLarge)
        if (item.attachments.isEmpty()) Caption(stringResource(R.string.no_files))
        item.attachments.forEach { file ->
            Text(file.name, fontWeight = FontWeight.Medium)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton({
                    selected = file
                    val intent = Intent(Intent.ACTION_CREATE_DOCUMENT)
                        .addCategory(Intent.CATEGORY_OPENABLE)
                        .setType(file.type)
                        .putExtra(Intent.EXTRA_TITLE, file.downloadName())
                    save.launch(intent)
                }) { Text(stringResource(R.string.download)) }
                if (draft) {
                    TextButton({ removing = file }) {
                        Text(stringResource(R.string.remove), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
        if (draft && item.attachments.size < 3) {
            Caption(stringResource(R.string.file_hint))
            OutlinedButton(
                { open.launch(arrayOf("image/jpeg", "image/png", "video/mp4")) },
                Modifier.fillMaxWidth().heightIn(min = 48.dp), shape = MaterialTheme.shapes.medium,
            ) { Text(stringResource(R.string.add_file)) }
        } else if (draft) Text(stringResource(R.string.file_limit))
    }
    removing?.let { file ->
        Confirmation(
            R.string.delete_file, file.name,
            onDismiss = { removing = null }, onConfirm = { account.deleteFile(file) },
        )
    }
}

private fun Attachment.downloadName(): String {
    val extension = when (type) {
        "image/jpeg" -> if (name.endsWith(".jpeg", ignoreCase = true)) "jpeg" else "jpg"
        "image/png" -> "png"
        "video/mp4" -> "mp4"
        else -> return "attachment"
    }
    return name.substringBeforeLast('.').ifBlank { "attachment" } + "." + extension
}
