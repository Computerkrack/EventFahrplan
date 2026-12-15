package nerd.tuxmobil.fahrplan.congress.sync

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import nerd.tuxmobil.fahrplan.congress.R
import nerd.tuxmobil.fahrplan.congress.designsystem.bars.TopBar
import nerd.tuxmobil.fahrplan.congress.designsystem.themes.EventFahrplanTheme

class NextcloudSyncSettingsActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            EventFahrplanTheme {
                NextcloudSyncSettingsScreen(onBack = ::finish)
            }
        }
    }
}

@Composable
private fun NextcloudSyncSettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val store = remember(context) { NextcloudCredentialsStore(context) }
    val scope = rememberCoroutineScope()
    var serverUrl by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var appPassword by remember { mutableStateOf("") }
    var enabled by remember { mutableStateOf(true) }
    var savedConfig by remember { mutableStateOf<NextcloudSyncConfig?>(null) }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val savedMessage = stringResource(R.string.nextcloud_sync_status_saved)
    val connectionMessage = stringResource(R.string.nextcloud_sync_status_connection_ok)
    val syncMessage = stringResource(R.string.nextcloud_sync_status_sync_ok)

    LaunchedEffect(store) {
        try {
            savedConfig = withContext(Dispatchers.IO) { store.read() }
            savedConfig?.let { config ->
                serverUrl = config.serverUrl
                username = config.username
                enabled = config.enabled
            }
        } catch (exception: Exception) {
            status = exception.message ?: "Could not read the saved Nextcloud settings."
        }
    }

    fun configFromFields(): NextcloudSyncConfig {
        val password = appPassword.ifBlank { savedConfig?.appPassword.orEmpty() }
        require(serverUrl.isNotBlank()) { "Enter your Nextcloud server URL." }
        require(username.isNotBlank()) { "Enter your Nextcloud username." }
        require(password.isNotBlank()) { "Enter your Nextcloud app password." }
        return NextcloudSyncConfig(
            serverUrl.trim().trimEnd('/'),
            username.trim(),
            password,
            enabled,
        ).also(NextcloudSyncConfig::validate)
    }

    fun saveAndRun(action: suspend (NextcloudSyncConfig) -> String) {
        scope.launch {
            busy = true
            status = ""
            try {
                val config = configFromFields()
                withContext(Dispatchers.IO) {
                    store.save(config)
                    if (config.enabled) {
                        FavoriteSyncScheduler.schedule(context)
                    } else {
                        FavoriteSyncScheduler.cancel(context)
                    }
                    action(config)
                }.also {
                    savedConfig = config
                    appPassword = ""
                    status = it
                }
            } catch (exception: Exception) {
                status = exception.message ?: "Nextcloud sync failed."
            } finally {
                busy = false
            }
        }
    }

    Scaffold(
        topBar = {
            TopBar(
                title = stringResource(R.string.nextcloud_sync_title),
                onBack = onBack,
            )
        },
        contentWindowInsets = WindowInsets.safeDrawing,
    ) { contentPadding ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(contentPadding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.nextcloud_sync_instructions))
            OutlinedTextField(
                value = serverUrl,
                onValueChange = { serverUrl = it },
                label = { Text(stringResource(R.string.nextcloud_sync_server_url)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = username,
                onValueChange = { username = it },
                label = { Text(stringResource(R.string.nextcloud_sync_username)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = appPassword,
                onValueChange = { appPassword = it },
                label = { Text(stringResource(R.string.nextcloud_sync_app_password)) },
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = enabled, onCheckedChange = { enabled = it })
                Text(stringResource(R.string.nextcloud_sync_enabled))
            }
            Button(
                onClick = {
                    saveAndRun {
                        savedMessage
                    }
                },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.nextcloud_sync_save))
            }
            Button(
                onClick = {
                    saveAndRun { config ->
                        NextcloudFavoritesSynchronizer(context).testConnection(config)
                        connectionMessage
                    }
                },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.nextcloud_sync_test))
            }
            Button(
                onClick = {
                    saveAndRun { config ->
                        NextcloudFavoritesSynchronizer(context).sync(config)
                        syncMessage
                    }
                },
                enabled = !busy && enabled,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.nextcloud_sync_now))
            }
            if (status.isNotBlank()) {
                Text(status)
            }
        }
    }
}
