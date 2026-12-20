package com.ironcoreapps.snapvault.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ironcoreapps.snapvault.R
import com.ironcoreapps.snapvault.core.Format
import com.ironcoreapps.snapvault.core.IncomingCopier
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Share-sheet entry: shows what arrived, asks for an optional reason, queues the capture. */
@Composable
fun ShareScreen(
    preparing: Boolean,
    incoming: IncomingCopier.Incoming?,
    save: (reason: String) -> Unit,
    cancel: () -> Unit,
) {
    var reason by rememberSaveable { mutableStateOf("") }
    val content = incoming
    val hasContent = content != null && !content.isEmpty

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier.fillMaxSize().systemBarsPadding().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(stringResource(R.string.share_title), style = MaterialTheme.typography.headlineSmall)

            when {
                preparing -> Centered(stringResource(R.string.share_preparing), spinner = true)
                !hasContent -> Centered(
                    buildString {
                        append(stringResource(R.string.share_nothing))
                        // Do not hide why nothing arrived.
                        content?.errors?.forEach { append("\n").append(it) }
                    },
                )
                else -> {
                    val shown = content!!
                    if (!shown.title.isNullOrBlank()) {
                        Text(shown.title, style = MaterialTheme.typography.titleMedium)
                    }
                    Preview(shown, Modifier.weight(1f))
                    OutlinedTextField(
                        value = reason,
                        onValueChange = { reason = it },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 2,
                        label = { Text(stringResource(R.string.share_reason_label)) },
                    )
                    if (shown.errors.isNotEmpty()) {
                        Text(shown.errors.joinToString("\n"), color = Palette.red, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                if (hasContent) {
                    Button(onClick = { save(reason) }, enabled = !preparing, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Filled.Check, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.action_save))
                    }
                }
                OutlinedButton(onClick = cancel, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.Centered(text: String, spinner: Boolean = false) {
    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (spinner) {
                CircularProgressIndicator(color = Palette.accent)
                Spacer(Modifier.height(12.dp))
            }
            Text(text, color = Palette.muted)
        }
    }
}

@Composable
private fun Preview(incoming: IncomingCopier.Incoming, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        incoming.parts.firstOrNull { it.mime.startsWith("image/") }?.let { ImagePreview(it.file) }

        val text = incoming.text
        if (!text.isNullOrBlank()) {
            Card { Text(if (incoming.url != null) text else text.take(800), style = MaterialTheme.typography.bodyMedium) }
        }

        incoming.parts.forEach { part ->
            Card {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(typeLabel(part.mime), color = Palette.accent, style = MaterialTheme.typography.labelMedium)
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = "${part.name} · ${Format.size(part.size)}",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun ImagePreview(file: File) {
    var image by remember { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(file.absolutePath) {
        image = withContext(Dispatchers.IO) {
            runCatching {
                val options = BitmapFactory.Options().apply { inSampleSize = 4 }
                BitmapFactory.decodeFile(file.absolutePath, options)?.asImageBitmap()
            }.getOrNull()
        }
    }
    image?.let {
        Image(
            bitmap = it,
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxWidth().heightIn(max = 240.dp).clip(RoundedCornerShape(14.dp)),
        )
    }
}

@Composable
private fun Card(content: @Composable () -> Unit) {
    Surface(color = Palette.card, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
        Box(Modifier.padding(14.dp)) { content() }
    }
}
