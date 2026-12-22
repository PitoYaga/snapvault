package com.ironcoreapps.snapvault.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.widget.Toast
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
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.ironcoreapps.snapvault.R
import com.ironcoreapps.snapvault.core.SizeMath
import com.ironcoreapps.snapvault.core.TokenLink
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
    // Unsaved edits survive the trip to the browser; the token is deliberately NOT saveable.
    var repository by rememberSaveable { mutableStateOf(settings.repository) }
    var branch by rememberSaveable { mutableStateOf(settings.branch) }
    var token by remember { mutableStateOf("") }
    var maxMb by rememberSaveable { mutableStateOf(settings.maxFileMb.toString()) }
    val hasSavedToken = remember { settings.token.isNotEmpty() }
    val context = LocalContext.current
    val openTokenPage = {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(TokenLink.url(repository))))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, R.string.token_no_browser, Toast.LENGTH_LONG).show()
        } catch (_: SecurityException) {
            Toast.makeText(context, R.string.token_no_browser, Toast.LENGTH_LONG).show()
        }
    }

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
            if (!hasSavedToken) {
                Surface(color = Palette.card, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(stringResource(R.string.token_guide_title), style = MaterialTheme.typography.titleSmall)
                        val label = TokenLink.repoLabel(repository)
                        val steps = listOf(
                            stringResource(R.string.token_guide_step1),
                            if (label != null) {
                                stringResource(R.string.token_guide_step2_repo, label)
                            } else {
                                stringResource(R.string.token_guide_step2_any)
                            },
                            stringResource(R.string.token_guide_step3),
                            stringResource(R.string.token_guide_step4),
                        )
                        steps.forEachIndexed { i, s ->
                            Text("${i + 1}. $s", color = Palette.muted, style = MaterialTheme.typography.bodySmall)
                        }
                        Spacer(Modifier.height(4.dp))
                        Button(onClick = { openTokenPage() }, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.token_create_button))
                        }
                    }
                }
            } else {
                TextButton(onClick = { openTokenPage() }) { Text(stringResource(R.string.token_create_new)) }
            }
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
