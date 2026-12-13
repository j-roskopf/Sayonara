package com.sayonara.app.feature.connect

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.sayonara.app.api.ServerInfo
import com.sayonara.app.data.server.ServerRepository
import com.sayonara.app.data.settings.ServerConfig
import com.sayonara.app.platform.isWebPlatform
import com.sayonara.app.platform.pageOrigin
import com.sayonara.app.ui.ErrorBanner
import com.sayonara.app.ui.SayonaraAppIcon
import com.sayonara.app.ui.SurfaceCard
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class ConnectUiState(
    val serverUrl: String = "",
    val token: String = "",
    val testing: Boolean = false,
    val connected: Boolean = false,
    val serverInfo: ServerInfo? = null,
    val error: String? = null,
    val isWeb: Boolean = isWebPlatform(),
)

class ConnectViewModel(
    private val config: ServerConfig,
    private val server: ServerRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(
        ConnectUiState(
            serverUrl = config.serverUrl.value ?: if (isWebPlatform()) pageOrigin() else "http://",
            token = config.token.value.orEmpty(),
        ),
    )
    val state: StateFlow<ConnectUiState> = _state.asStateFlow()

    fun setUrl(value: String) {
        _state.value = _state.value.copy(serverUrl = value, error = null)
    }

    fun setToken(value: String) {
        _state.value = _state.value.copy(token = value, error = null)
    }

    fun connect() {
        val current = _state.value
        if (current.serverUrl.isBlank() || current.token.isBlank()) {
            _state.value = current.copy(error = "Enter the server URL and API token.")
            return
        }
        _state.value = current.copy(testing = true, error = null)
        viewModelScope.launch {
            val result = server.testConnection(current.serverUrl, current.token)
            _state.value = _state.value.copy(
                testing = false,
                connected = result.error == null,
                serverInfo = result.info,
                error = result.error,
            )
        }
    }

    fun tokenFromClipboard(text: String?) {
        if (!text.isNullOrBlank()) setToken(text.trim())
    }
}

data class ConnectActions(
    val onUrlChange: (String) -> Unit,
    val onTokenChange: (String) -> Unit,
    val onConnect: () -> Unit,
)

@Composable
fun ConnectRoute(
    viewModel: ConnectViewModel,
    onConnected: () -> Unit,
) {
    val state by viewModel.state.collectAsState()
    ConnectScreen(
        state = state,
        actions = ConnectActions(viewModel::setUrl, viewModel::setToken, viewModel::connect),
        onConnected = onConnected,
    )
}

@Composable
fun ConnectScreen(
    state: ConnectUiState,
    actions: ConnectActions,
    onConnected: () -> Unit = {},
) {
    var tokenVisible by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Column(Modifier.widthIn(max = 520.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                SayonaraAppIcon(size = 44.dp)
                Text("Sayonara", style = MaterialTheme.typography.displayMedium)
            }
            Text(
                "Point this app at your Sayonara server on the NAS.",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = state.serverUrl,
                onValueChange = actions.onUrlChange,
                label = { Text("Server URL") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            )
            OutlinedTextField(
                value = state.token,
                onValueChange = actions.onTokenChange,
                label = { Text("API token") },
                singleLine = true,
                visualTransformation = if (tokenVisible) androidx.compose.ui.text.input.VisualTransformation.None
                else PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { actions.onConnect() }),
            )
            TextButton(onClick = { tokenVisible = !tokenVisible }) {
                Text(if (tokenVisible) "Hide token" else "Show token")
            }
            if (state.isWeb) {
                Text(
                    "This browser stores the token in localStorage for this origin. " +
                        "Use the server directly over your LAN or Tailscale.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (state.error != null) {
                ErrorBanner(state.error!!)
            }
            Button(
                onClick = actions.onConnect,
                enabled = !state.testing,
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Test connection" },
            ) {
                if (state.testing) {
                    CircularProgressIndicator(Modifier.height(18.dp), strokeWidth = 2.dp)
                } else {
                    Text("Test connection")
                }
            }
            if (state.connected && state.serverInfo != null) {
                SurfaceCard {
                    val info = state.serverInfo!!
                    Text("Connected", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                    InfoRow("Server version", info.version)
                    InfoRow("yt-dlp", info.ytDlp.version ?: "unknown")
                    info.warnings.forEach { warning ->
                        Text(
                            warning,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = onConnected, modifier = Modifier.fillMaxWidth()) {
                        Text("Continue")
                    }
                }
            }
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodySmall)
    }
}
