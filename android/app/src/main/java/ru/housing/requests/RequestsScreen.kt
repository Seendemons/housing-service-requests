package ru.housing.requests

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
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
            Modifier.padding(padding).fillMaxSize().imePadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Header(login, account::logout)
            val width = Modifier.widthIn(max = 600.dp).fillMaxWidth().padding(horizontal = 16.dp)
            Row(width, horizontalArrangement = Arrangement.SpaceBetween) {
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
                    modifier = width,
                    form = screen,
                    account = account,
                    onChange = account::changeDraft,
                    onSave = { account.saveDraft(screen) },
                    onLatest = { account.openLatest(screen) },
                    onCancel = { account.cancelDraftForm(screen.draftId) },
                )
                return@Column
            }
            // Список и разные карточки не должны наследовать прокрутку друг друга.
            val scroll = key(detail?.summary?.id) { rememberLazyListState() }
            LazyColumn(
                state = scroll,
                modifier = width,
                contentPadding = PaddingValues(bottom = 28.dp),
            ) {
                if (screen is Screen.Cabinet) {
                    item {
                        Skyline(compact = true) {
                            Title(stringResource(R.string.my_requests))
                            Button(
                                onClick = account::openCreateDraft,
                                shape = MaterialTheme.shapes.medium,
                                modifier = Modifier.heightIn(min = 48.dp),
                                contentPadding = PaddingValues(horizontal = 16.dp),
                            ) {
                                Text("+", style = MaterialTheme.typography.titleLarge)
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(R.string.create_request))
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                    }
                    if (screen.requests.isEmpty()) {
                        item { Panel { Caption(stringResource(R.string.no_requests)) } }
                    }
                    itemsIndexed(screen.requests, key = { _, item -> item.id }) { index, item ->
                        val top = if (index == 0) 20.dp else 0.dp
                        val bottom = if (index == screen.requests.lastIndex) 20.dp else 0.dp
                        Surface(
                            onClick = { account.showRequests(item.id) },
                            shape = RoundedCornerShape(top, top, bottom, bottom),
                        ) {
                            Column {
                                if (index > 0) HorizontalDivider()
                                Column(Modifier.fillMaxWidth().padding(18.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(number(item), Modifier.weight(1f), color = colors.primary,
                                            fontWeight = FontWeight.SemiBold)
                                        Status(item.status)
                                    }
                                    Text(item.location)
                                }
                            }
                        }
                    }
                } else if (screen is Screen.Detail) {
                    val request = screen.request
                    val draft = request.summary.status == RequestStatus.Draft
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            screen.error?.let { Text(it, color = colors.error) }
                            screen.notice?.let { Text(stringResource(it)) }
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                itemVerticalAlignment = Alignment.CenterVertically,
                            ) {
                                Title(number(request.summary))
                                if (!draft) Status(request.summary.status)
                            }
                            if (draft) Caption(stringResource(R.string.draft_note))
                            Details(request, onEdit = { account.openEditDraft(request) })
                        }
                    }
                    if (draft) item {
                        Spacer(Modifier.height(14.dp))
                        Panel { DraftActions(request, account) }
                    }
                    item {
                        Spacer(Modifier.height(14.dp))
                        Panel { Attachments(request, account) }
                    }
                    item {
                        Spacer(Modifier.height(14.dp))
                        Panel {
                            Text(stringResource(R.string.history), style = MaterialTheme.typography.titleLarge)
                            if (request.history.isEmpty()) Caption(stringResource(R.string.no_history))
                            request.history.forEachIndexed { index, event ->
                                HistoryRow(event, last = index == request.history.lastIndex)
                            }
                        }
                    }
                    if (draft) item { DeleteDraft(account) }
                }
            }
        }
    }
}

@Composable
private fun DraftFormContent(
    modifier: Modifier,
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
        modifier = modifier.verticalScroll(rememberScrollState()).padding(bottom = 28.dp)
            .clip(MaterialTheme.shapes.large).background(colors.surface).padding(18.dp),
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
            shape = MaterialTheme.shapes.medium,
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
            shape = MaterialTheme.shapes.medium,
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
    Panel {
        Field(R.string.location, item.summary.location)
        Field(R.string.description, item.description)
        Field(R.string.executor, item.executor ?: stringResource(R.string.unassigned))
        Field(R.string.created_at, item.created)
        item.closingComment?.let { Field(R.string.closing_comment, it) }
        if (item.summary.status == RequestStatus.Draft) {
            OutlinedButton(onEdit, Modifier.fillMaxWidth().heightIn(min = 48.dp),
                shape = MaterialTheme.shapes.medium) {
                Text(stringResource(R.string.edit))
            }
        }
    }
}

@Composable
private fun HistoryRow(event: HistoryEvent, last: Boolean) {
    Row(
        Modifier.drawBehind {
            if (!last) {
                val start = Offset(4.dp.toPx(), 10.dp.toPx())
                drawLine(colors.outlineVariant, start, start.copy(y = size.height + 24.dp.toPx()), 1.dp.toPx())
            }
        },
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.padding(top = 6.dp).size(8.dp).background(colors.primary, CircleShape))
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
}

@Composable
private fun number(item: RequestSummary): String {
    val label = if (item.status == RequestStatus.Draft) R.string.draft_number else R.string.request_number
    return stringResource(label, item.id)
}

@Composable
private fun Field(label: Int, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Caption(stringResource(label))
        Text(value)
    }
}
