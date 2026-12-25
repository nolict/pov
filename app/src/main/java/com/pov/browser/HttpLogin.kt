package com.pov.browser

import android.webkit.HttpAuthHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp

/** A server that asks for a name and password before it sends the page. */
class HttpLogin(
    val tabId: Long,
    val host: String,
    /** The server did not accept the last answer. */
    val refused: Boolean,
    val handler: HttpAuthHandler,
)

/** Sites that wait for a name and a password. */
class HttpLogins(private val activeTab: () -> Long) {
    private val logins = mutableStateListOf<HttpLogin>()
    val current: HttpLogin? get() = logins.firstOrNull { it.tabId == activeTab() }

    fun add(login: HttpLogin) {
        logins += login
    }

    fun answer(login: HttpLogin, name: String, password: String) {
        if (logins.remove(login)) login.handler.proceed(name, password)
    }

    fun cancel(login: HttpLogin) {
        if (logins.remove(login)) login.handler.cancel()
    }

    fun cancelAll(tabId: Long) = logins.filter { it.tabId == tabId }.forEach(::cancel)
}

/** What the server says about itself is left out: it could be made to look like a message from Pov. */
@Composable
internal fun HttpLoginDialog(controller: BrowserController, login: HttpLogin) {
    var name by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    fun send() = controller.httpLogins.answer(login, name, password)
    AlertDialog(
        onDismissRequest = { controller.httpLogins.cancel(login) },
        title = { Text(stringResource(R.string.login_title, login.host)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (login.refused) {
                    Text(stringResource(R.string.login_refused), color = MaterialTheme.colorScheme.error)
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.login_name)) },
                    singleLine = true,
                    shape = SmallShape,
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Next),
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.login_password)) },
                    singleLine = true,
                    shape = SmallShape,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { send() }),
                )
            }
        },
        confirmButton = { TextButton(onClick = ::send) { Text(stringResource(R.string.login_confirm)) } },
        dismissButton = {
            TextButton(onClick = { controller.httpLogins.cancel(login) }) { Text(stringResource(R.string.cancel)) }
        },
    )
}
