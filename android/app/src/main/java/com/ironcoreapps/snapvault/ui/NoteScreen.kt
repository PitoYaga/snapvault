package com.ironcoreapps.snapvault.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ironcoreapps.snapvault.R
import com.ironcoreapps.snapvault.core.Format
import com.ironcoreapps.snapvault.core.IncomingCopier

/** A text note with optional attachments; both end up in the same capture. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NoteScreen(
    saving: Boolean,
    copying: Boolean,
    text: String,
    textChanged: (String) -> Unit,
    attachments: List<IncomingCopier.Part>,
    pickMedia: () -> Unit,
    pickPdf: () -> Unit,
    remove: (Int) -> Unit,
    save: () -> Unit,
    cancel: () -> Unit,
) {
    var pickerOpen by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    BackHandler { if (!saving) cancel() }
    // Quick capture: the keyboard should be up as soon as the screen opens.
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.note_title)) },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onBackground,
                ),
            )
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().imePadding().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = { pickerOpen = true }, enabled = !saving) {
                    Text(stringResource(R.string.note_attach))
                }
            }
            if (copying) Text(stringResource(R.string.note_copying))
            if (attachments.isNotEmpty()) {
                Text(stringResource(R.string.note_attachments, attachments.size), style = MaterialTheme.typography.titleSmall)
                LazyColumn(Modifier.fillMaxWidth().weight(0.7f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    itemsIndexed(attachments, key = { _, part -> part.file.absolutePath }) { index, part ->
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Text(
                                "${typeLabel(part.mime)}  ${part.name} · ${Format.size(part.size)}",
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.bodySmall,
                            )
                            OutlinedButton(onClick = { remove(index) }, enabled = !saving) {
                                Text(stringResource(R.string.note_remove))
                            }
                        }
                    }
                }
            }
            OutlinedTextField(
                value = text,
                onValueChange = textChanged,
                enabled = !saving,
                placeholder = { Text(stringResource(R.string.note_hint)) },
                modifier = Modifier.fillMaxWidth().weight(1f).focusRequester(focus),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = save,
                    enabled = (text.isNotBlank() || attachments.isNotEmpty()) && !saving,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Filled.Check, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.action_save))
                }
                OutlinedButton(onClick = cancel, enabled = !saving, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        }
    }
    if (pickerOpen) {
        AlertDialog(
            onDismissRequest = { pickerOpen = false },
            title = { Text(stringResource(R.string.attach_dialog_title)) },
            text = { Text(stringResource(R.string.attach_dialog_text)) },
            confirmButton = {
                OutlinedButton(onClick = { pickerOpen = false; pickMedia() }) { Text(stringResource(R.string.attach_gallery)) }
            },
            dismissButton = {
                OutlinedButton(onClick = { pickerOpen = false; pickPdf() }) { Text(stringResource(R.string.attach_pdf)) }
            },
        )
    }
}
