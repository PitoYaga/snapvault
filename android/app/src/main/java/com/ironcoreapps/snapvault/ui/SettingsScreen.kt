package com.ironcoreapps.snapvault.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.ironcoreapps.snapvault.R
import com.ironcoreapps.snapvault.core.SizeMath
import com.ironcoreapps.snapvault.data.Settings

/** A line of feedback under the buttons. */
data class UiMessage(val text: String, val ok: Boolean)

/**
 * Settings: repository, branch, fine-grained token and the file size limit.
 *
 * The saved token is never loaded into the text field: leaving it empty keeps the stored one.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    settings: Settings,
    back: () -> Unit,
    testing: Boolean,
    message: UiMessage?,
    save: (repository: String, branch: String, token: String, maxFileMb: Int) -> Unit,
    test: (repository: String, branch: String, token: String) -> Unit,
) {
    var repository by remember { mutableStateOf(settings.repository) }
    var branch by remember { mutableStateOf(settings.branch) }
    var token by remember { mutableStateOf("") }
    var maxMb by remember { mutableStateOf(settings.maxFileMb.toString()) }
    val hasSavedToken = remember { settings.token.isNotEmpty() }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_title)) },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onBackground,
                ),
            )
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedTextField(
                value = repository,
                onValueChange = { repository = it },
                label = { Text(stringResource(R.string.settings_repo)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = branch,
                onValueChange = { branch = it },
                label = { Text(stringResource(R.string.settings_branch)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = token,
                onValueChange = { token = it },
                label = { Text(stringResource(R.string.settings_token)) },
                supportingText = {
                    Text(stringResource(if (hasSavedToken) R.string.settings_token_keep else R.string.settings_token_hint))
                },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = maxMb,
                onValueChange = { maxMb = it.filter(Char::isDigit).take(4) },
                label = { Text(stringResource(R.string.settings_max_mb)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
            )
            val mb = maxMb.toIntOrNull() ?: SizeMath.DEFAULT_MAX_FILE_MB
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = { save(repository, branch, token, mb) },
                    modifier = Modifier.weight(1f),
                ) { Text(stringResource(R.string.action_save)) }
                OutlinedButton(
                    onClick = { test(repository, branch, token) },
                    enabled = !testing,
                    modifier = Modifier.weight(1f),
                ) { Text(stringResource(if (testing) R.string.settings_testing else R.string.settings_test)) }
            }
            message?.let {
                Text(it.text, style = MaterialTheme.typography.bodySmall, color = if (it.ok) Palette.accent else Palette.red)
            }
            Spacer(Modifier.height(8.dp))
            Surface(color = Palette.card, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.how_title), style = MaterialTheme.typography.titleSmall)
                    Text(stringResource(R.string.how_flow), color = Palette.muted, style = MaterialTheme.typography.bodySmall)
                    Text(
                        stringResource(R.string.how_limit, SizeMath.mb(SizeMath.limitBytes(mb)), mb),
                        color = Palette.muted,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(stringResource(R.string.how_queue), color = Palette.muted, style = MaterialTheme.typography.bodySmall)
                }
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = back, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.action_back)) }
        }
    }
}
