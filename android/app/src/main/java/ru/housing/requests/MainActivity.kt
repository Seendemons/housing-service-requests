package ru.housing.requests

import android.os.Build
import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.activity.viewModels
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp

class MainActivity : ComponentActivity() {
    private val account by viewModels<AccountViewModel>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(false)
        setContent {
            HousingTheme { HousingApp(account) }
        }
    }

    override fun onResume() {
        super.onResume()
        account.resume()
    }
}

@Composable
private fun HousingApp(account: AccountViewModel) {
    val screen = account.screen
    val fromDetail = screen is Screen.Detail || (screen is Screen.Failure && screen.requestId != null)
    BackHandler(fromDetail || screen is Screen.Login || screen is Screen.Cabinet || screen is Screen.DraftForm) {
        when (screen) {
            is Screen.DraftForm -> account.cancelDraftForm(screen.draftId)
            else -> if (fromDetail) account.showRequests() else account.checkConnection()
        }
    }
    if (screen is Screen.Cabinet || screen is Screen.Detail || screen is Screen.DraftForm) {
        RequestsScreen(screen, account)
        return
    }
    Scaffold { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().imePadding()
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Header()
            Box(Modifier.widthIn(max = 520.dp).fillMaxWidth().padding(16.dp)) {
                Skyline {
                    when (screen) {
                        Screen.Loading -> {
                            Text(stringResource(account.loadingMessage), style = MaterialTheme.typography.headlineSmall)
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                        }
                        Screen.Home -> {
                            Title(stringResource(R.string.service_title))
                            Text(stringResource(R.string.connected_details), color = colors.onSurfaceVariant)
                            PrimaryButton(R.string.open_cabinet, { account.openCabinet() })
                            FlowRow(
                                Modifier.fillMaxWidth(),
                                itemVerticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Caption(stringResource(R.string.connected))
                                TextButton(account::checkConnection) { Text(stringResource(R.string.check_again)) }
                            }
                        }
                        is Screen.Login -> LoginForm(screen.error, account::login)
                        is Screen.Failure -> {
                            Text(stringResource(screen.message), style = MaterialTheme.typography.headlineMedium, color = colors.error)
                            val details = when (screen.message) {
                                R.string.request_missing -> R.string.missing_details
                                R.string.submit_conflict -> R.string.reload_detail
                                R.string.offline -> R.string.offline_details
                                R.string.server_error -> R.string.server_details
                                else -> R.string.unexpected_details
                            }
                            Text(stringResource(details), color = colors.onSurfaceVariant)
                            if (screen.message != R.string.request_missing) {
                                PrimaryButton(R.string.retry, {
                                    if (account.signedIn) account.openCabinet(screen.requestId)
                                    else account.checkConnection()
                                })
                            }
                            if (fromDetail) {
                                TextButton({ account.showRequests() }, Modifier.fillMaxWidth()) {
                                    Text(stringResource(R.string.back_to_list))
                                }
                            }
                        }
                        else -> Unit
                    }
                    if (screen != Screen.Loading && account.signedIn) {
                        OutlinedButton(account::logout, Modifier.fillMaxWidth().heightIn(min = 52.dp),
                            shape = MaterialTheme.shapes.medium) {
                            Text(stringResource(R.string.logout))
                        }
                    }
                    if (screen is Screen.Login) {
                        TextButton(account::checkConnection, Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.home))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LoginForm(error: Int?, submit: (String, String) -> Unit) {
    var login by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    val ready = login.isNotBlank() && password.isNotEmpty()
    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedContainerColor = Color.White, unfocusedContainerColor = Color.White,
    )
    Title(stringResource(R.string.sign_in))
    if (error != null) {
        Text(
            stringResource(error), color = colors.error,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
    OutlinedTextField(
        shape = MaterialTheme.shapes.medium,
        colors = fieldColors,
        value = login, onValueChange = { login = it },
        label = { Text(stringResource(R.string.login)) },
        modifier = Modifier.fillMaxWidth(), singleLine = true,
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Next),
    )
    OutlinedTextField(
        shape = MaterialTheme.shapes.medium,
        colors = fieldColors,
        value = password, onValueChange = { password = it },
        label = { Text(stringResource(R.string.password)) },
        modifier = Modifier.fillMaxWidth(), singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { if (ready) submit(login, password) }),
    )
    PrimaryButton(R.string.login_action, { submit(login, password) }, ready)
}

@Composable
private fun PrimaryButton(label: Int, onClick: () -> Unit, enabled: Boolean = true) {
    Button(
        onClick = onClick, enabled = enabled,
        colors = ButtonDefaults.buttonColors(
            disabledContainerColor = Color(0xFFD0DDF4), disabledContentColor = Color(0xFF516588),
        ),
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
        shape = MaterialTheme.shapes.medium,
    ) {
        Text(stringResource(label))
    }
}
