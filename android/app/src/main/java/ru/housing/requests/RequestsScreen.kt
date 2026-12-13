package ru.housing.requests

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
fun RequestsScreen(screen: Screen, account: AccountViewModel) {
    val login = when (screen) {
        is Screen.Cabinet -> screen.login
        is Screen.Detail -> screen.login
        is Screen.DraftForm -> screen.login
        else -> return
    }
    val detail = (screen as? Screen.Detail)?.request
    Scaffold { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().imePadding().wrapContentWidth()
                .widthIn(max = 600.dp).fillMaxWidth().padding(horizontal = 20.dp),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Image(painterResource(R.drawable.ic_house), null, Modifier.size(40.dp))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.account_login, login), fontWeight = FontWeight.Medium)
                    Caption(stringResource(R.string.account_role))
                }
                TextButton(account::logout) { Text(stringResource(R.string.logout)) }
            }
            HorizontalDivider()
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                when (screen) {
                    is Screen.Cabinet -> {
                        TextButton(account::checkConnection) { Text(stringResource(R.string.home)) }
                        TextButton({ account.showRequests() }) { Text(stringResource(R.string.refresh)) }
                    }
                    is Screen.Detail -> {
                        TextButton({ account.showRequests() }) { Text(stringResource(R.string.back_to_list)) }
                        TextButton({ account.showRequests(detail?.summary?.id) }) {
                            Text(stringResource(R.string.refresh))
                        }
                    }
                    is Screen.DraftForm -> {
                        TextButton({ account.cancelDraftForm(screen.draftId) }) {
                            Text(stringResource(R.string.cancel))
                        }
                    }
                    else -> Unit
                }
            }
            if (screen is Screen.DraftForm) {
                DraftFormContent(
                    form = screen,
                    account = account,
                    onChange = account::changeDraft,
                    onSave = { account.saveDraft(screen) },
                    onLatest = { account.openLatest(screen) },
                    onCancel = { account.cancelDraftForm(screen.draftId) },
                )
                return@Column
            }
            LazyColumn(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(top = 8.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (screen is Screen.Cabinet) {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Title(stringResource(R.string.my_requests))
                            Button(
                                onClick = account::openCreateDraft,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                                shape = MaterialTheme.shapes.medium,
                            ) {
                                Text(stringResource(R.string.create_request))
                            }
                        }
                    }
                    if (screen.requests.isEmpty()) {
                        item { Text(stringResource(R.string.no_requests)) }
                    }
                    items(screen.requests, key = { it.id }) { item ->
                        OutlinedCard(
                            onClick = { account.showRequests(item.id) },
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.large,
                        ) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Text(number(item), Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                                    Status(item.status)
                                }
                                Text(item.location)
                            }
                        }
                    }
                } else if (screen is Screen.Detail) {
                    val request = screen.request
                    val draft = request.summary.status == RequestStatus.Draft
                    screen.error?.let { item { Text(it, color = MaterialTheme.colorScheme.error) } }
                    screen.notice?.let { item { Text(stringResource(it)) } }
                    item { Details(request, onEdit = { account.openEditDraft(request) }) }
                    if (draft) item { DraftActions(request, account) }
                    item { Attachments(request, account) }
                    if (draft) item { DeleteDraft(account) }
                    item { HorizontalDivider() }
                    item { Text(stringResource(R.string.history), style = MaterialTheme.typography.titleLarge) }
                    if (request.history.isEmpty()) {
                        item { Caption(stringResource(R.string.no_history)) }
                    }
                    items(request.history) { event -> HistoryRow(event) }
                }
            }
        }
    }
}

@Composable
private fun DraftFormContent(
    form: Screen.DraftForm,
    account: AccountViewModel,
    onChange: (Screen.DraftForm) -> Unit,
    onSave: () -> Unit,
    onLatest: () -> Unit,
    onCancel: () -> Unit,
) {
    var submitted by remember { mutableStateOf(false) }
    val location = form.location.trim()
    val description = form.description.trim()
    val locationError = form.locationError ?: when {
        form.house == null && location.isEmpty() -> stringResource(R.string.error_location_empty)
        location.codePointCount(0, location.length) > 255 -> stringResource(R.string.error_location_long)
        else -> null
    }
    val descriptionError = form.descriptionError ?: when {
        description.isEmpty() -> stringResource(R.string.error_description_empty)
        description.codePointCount(0, description.length) > 10000 ->
            stringResource(R.string.error_description_long)
        else -> null
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(top = 8.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        val heading = if (form.draftId == null) {
            stringResource(R.string.new_draft)
        } else {
            stringResource(R.string.edit_draft, form.draftId)
        }
        Title(heading)
        Caption(stringResource(R.string.draft_note))

        if (form.conflict) {
            Text(stringResource(R.string.draft_conflict), color = MaterialTheme.colorScheme.error)
            val context = LocalContext.current
            OutlinedButton(onClick = {
                val text = listOfNotNull(form.house?.address, form.location, form.description)
                    .filter { it.isNotBlank() }.joinToString("\n")
                context.getSystemService(ClipboardManager::class.java)
                    ?.setPrimaryClip(ClipData.newPlainText(heading, text))
            }) { Text(stringResource(R.string.copy_changes)) }
        }
        form.error?.takeUnless { it == R.string.draft_conflict }?.let {
            Text(stringResource(it), color = MaterialTheme.colorScheme.error)
        }
        if (form.conflict) {
            form.house?.let { Field(R.string.selected_house, it.address) }
        } else {
            AddressPicker(form.house, account) { house ->
                onChange(form.copy(house = house, houseChanged = true, locationError = null))
            }
        }

        OutlinedTextField(
            value = form.location,
            onValueChange = { onChange(form.copy(location = it, locationError = null)) },
            readOnly = form.conflict,
            label = { Text(stringResource(R.string.location)) },
            placeholder = {
                Text(stringResource(if (form.house == null) R.string.location_hint else R.string.extra_hint))
            },
            isError = (submitted || form.locationError != null) && locationError != null,
            supportingText = if ((submitted || form.locationError != null) && locationError != null) {
                { Text(locationError) }
            } else null,
            modifier = Modifier.fillMaxWidth(),
            minLines = 2,
            maxLines = 3,
        )

        OutlinedTextField(
            value = form.description,
            onValueChange = { onChange(form.copy(description = it, descriptionError = null)) },
            readOnly = form.conflict,
            label = { Text(stringResource(R.string.description)) },
            placeholder = { Text(stringResource(R.string.description_hint)) },
            isError = (submitted || form.descriptionError != null) && descriptionError != null,
            supportingText = if ((submitted || form.descriptionError != null) && descriptionError != null) {
                { Text(descriptionError) }
            } else null,
            modifier = Modifier.fillMaxWidth(),
            minLines = 4,
            maxLines = 8,
        )

        Button(
            onClick = {
                if (form.conflict) onLatest()
                else {
                    submitted = true
                    if (locationError == null && descriptionError == null) onSave()
                }
            },
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            shape = MaterialTheme.shapes.medium,
        ) {
            Text(stringResource(if (form.conflict) R.string.open_latest else R.string.save_draft))
        }

        OutlinedButton(
            onClick = onCancel,
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            shape = MaterialTheme.shapes.medium,
        ) {
            Text(stringResource(R.string.cancel))
        }
    }
}

@Composable
private fun Details(item: RequestDetail, onEdit: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Title(number(item.summary))
        Status(item.summary.status)
        if (item.summary.status == RequestStatus.Draft) {
            Caption(stringResource(R.string.draft_note))
            Button(
                onClick = onEdit,
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                shape = MaterialTheme.shapes.medium,
            ) {
                Text(stringResource(R.string.edit))
            }
        }
        Field(R.string.location, item.summary.location)
        Field(R.string.description, item.description)
        Field(R.string.executor, item.executor ?: stringResource(R.string.unassigned))
        Field(R.string.created_at, item.created)
        item.closingComment?.let { Field(R.string.closing_comment, it) }
        HorizontalDivider()
    }
}

@Composable
private fun HistoryRow(event: HistoryEvent) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Caption(stringResource(R.string.event_actor, event.date, event.actor))
        val status = stringResource(event.status.label)
        val transition = if (event.previous == null) status else {
            stringResource(R.string.transition, stringResource(event.previous.label), status)
        }
        Text(transition, fontWeight = FontWeight.SemiBold)
        event.comment?.let { Text(it) }
    }
}

@Composable
private fun number(item: RequestSummary): String {
    val label = if (item.status == RequestStatus.Draft) R.string.draft_number else R.string.request_number
    return stringResource(label, item.id)
}

@Composable
private fun Status(status: RequestStatus) {
    val color = when (status) {
        RequestStatus.Draft -> Color(0xFF52657A)
        RequestStatus.New -> MaterialTheme.colorScheme.primary
        RequestStatus.InProgress -> Color(0xFF915400)
        RequestStatus.Closed -> Color(0xFF14714D)
    }
    Surface(shape = MaterialTheme.shapes.medium, color = color.copy(alpha = 0.10f)) {
        Text(stringResource(status.label), Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            color = color, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun Field(label: Int, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Caption(stringResource(label))
        Text(value)
    }
}

@Composable
private fun Caption(value: String) {
    Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun Title(value: String) {
    Text(value, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
}
