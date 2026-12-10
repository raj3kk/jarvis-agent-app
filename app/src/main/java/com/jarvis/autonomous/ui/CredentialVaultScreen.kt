package com.jarvis.autonomous.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.autonomous.browser.AutoLoginRunner
import com.jarvis.autonomous.browser.BrowserLoginCapture
import com.jarvis.autonomous.browser.CredentialVaultPolicy
import com.jarvis.autonomous.data.CredentialVault

/**
 * 1.51.0 (P1-1/P1-2) — the "Saved logins" vault dialog + the
 * login-save offer dialog. Shown from the Browser tab (next to
 * the Cookies dialog). NEVER displays a username or password:
 * the list shows host + saved date + the auto-login flag only,
 * and the add/offer forms keep the password masked
 * (PasswordVisualTransformation) and drop the typed values on
 * dismiss. Values travel only to [onSave], which writes them
 * encrypted via [CredentialVault.save] — never to a log, a chat
 * message, or the hub.
 *
 * @param onSave writes one login to the vault; returns true when
 *   the encrypted save stuck (BrowserScreen implements it, and
 *   reports the outcome on the status line).
 */
@Composable
fun CredentialVaultDialog(
    onSave: (host: String, username: String, password: String, autoLogin: Boolean) -> Boolean,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    var sites by remember { mutableStateOf(CredentialVault.listSites(context)) }
    var newHost by remember { mutableStateOf("") }
    var newUsername by remember { mutableStateOf("") }
    var newPassword by remember { mutableStateOf("") }
    var newAutoLogin by remember { mutableStateOf(true) }
    var deleteConfirmHost by remember { mutableStateOf<String?>(null) }
    var statusLine by remember { mutableStateOf("") }

    fun refresh() {
        sites = CredentialVault.listSites(context)
    }

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Saved logins") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    "Login sirf is phone me encrypted save hote hain — kabhi sync/upload nahi hote, kabhi bole ya log nahi hote. Username/password kabhi dikhaye nahi jate.",
                    fontSize = 11.sp
                )
                if (sites.isEmpty()) {
                    Text("Abhi koi login save nahi hai.", fontSize = 12.sp)
                } else {
                    Text("${sites.size} site${if (sites.size == 1) "" else "s"} save hain.", fontSize = 12.sp)
                    for (site in sites) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(site.host, fontSize = 13.sp)
                                    Text(
                                        CredentialVaultPolicy.describeSite(site),
                                        fontSize = 11.sp
                                    )
                                }
                                Switch(
                                    checked = site.autoLogin,
                                    onCheckedChange = { enabled ->
                                        if (CredentialVault.setAutoLogin(context, site.host, enabled)) {
                                            refresh()
                                        } else {
                                            statusLine = "Auto-login badal nahi paya — vault khul nahi paya."
                                        }
                                    }
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    if (site.autoLogin) "Auto-login ON" else "Auto-login OFF",
                                    fontSize = 11.sp
                                )
                                TextButton(
                                    onClick = {
                                        if (deleteConfirmHost == site.host) {
                                            if (CredentialVault.delete(context, site.host)) {
                                                BrowserLoginCapture.clearOffered(site.host)
                                                AutoLoginRunner.clearAttempted(site.host)
                                                deleteConfirmHost = null
                                                refresh()
                                                statusLine = "${site.host} ka login hata diya."
                                            } else {
                                                statusLine = "Delete nahi hua — vault khul nahi paya."
                                            }
                                        } else {
                                            deleteConfirmHost = site.host
                                        }
                                    }
                                ) {
                                    Text(
                                        if (deleteConfirmHost == site.host) "Pakka hata dun?" else "Delete",
                                        fontSize = 12.sp
                                    )
                                }
                            }
                        }
                    }
                }
                Text("Naya login save karo:", fontSize = 12.sp)
                OutlinedTextField(
                    value = newHost,
                    onValueChange = { newHost = it },
                    label = { Text("Site (example.com)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = newUsername,
                    onValueChange = { newUsername = it },
                    label = { Text("Username / email") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = newPassword,
                    onValueChange = { newPassword = it },
                    label = { Text("Password") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Checkbox(
                        checked = newAutoLogin,
                        onCheckedChange = { newAutoLogin = it }
                    )
                    Text("Agli baar khud login kare (auto-login)", fontSize = 12.sp)
                }
                TextButton(
                    onClick = {
                        if (newHost.isBlank() || newUsername.isBlank() || newPassword.isBlank()) {
                            statusLine = "Site, username aur password — teeno bharo."
                            return@TextButton
                        }
                        val ok = onSave(newHost.trim(), newUsername, newPassword, newAutoLogin)
                        if (ok) {
                            newHost = ""
                            newUsername = ""
                            newPassword = ""
                            refresh()
                            statusLine = "Login save ho gaya (encrypted)."
                        } else {
                            statusLine = "Save nahi hua — vault khul nahi paya, dobara try karo."
                        }
                    }
                ) {
                    Text("Save karo", fontSize = 12.sp)
                }
                if (statusLine.isNotBlank()) {
                    Text(statusLine, fontSize = 11.sp)
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onClose) {
                Text("Band karo", fontSize = 12.sp)
            }
        }
    )
}

/**
 * P1-2 offer: shown once per session when a login just landed
 * (F5c). The user types the credentials once, masked; on save
 * the dialog closes and the status line confirms. "Abhi nahi"
 * dismisses without nagging again this session.
 */
@Composable
fun SaveLoginOfferDialog(
    host: String,
    onSave: (host: String, username: String, password: String, autoLogin: Boolean) -> Boolean,
    onDismiss: () -> Unit
) {
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var autoLogin by remember { mutableStateOf(true) }
    var statusLine by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Login save karun?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "$host par login ho gaya. Is site ka login save karun? Agli baar Jarvis khud login karega.",
                    fontSize = 12.sp
                )
                Text(
                    "Password encrypted save hota hai — sirf is phone me, kabhi dikhaya/log/sync nahi hota.",
                    fontSize = 11.sp
                )
                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it },
                    label = { Text("Username / email") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Password") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Checkbox(
                        checked = autoLogin,
                        onCheckedChange = { autoLogin = it }
                    )
                    Text("Agli baar khud login kare (auto-login)", fontSize = 12.sp)
                }
                if (statusLine.isNotBlank()) {
                    Text(statusLine, fontSize = 11.sp)
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (username.isBlank() || password.isBlank()) {
                        statusLine = "Username aur password — dono bharo."
                        return@TextButton
                    }
                    val ok = onSave(host, username, password, autoLogin)
                    if (ok) {
                        onDismiss()
                    } else {
                        statusLine = "Save nahi hua — vault khul nahi paya, dobara try karo."
                    }
                }
            ) {
                Text("Save karo", fontSize = 12.sp)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Abhi nahi", fontSize = 12.sp)
            }
        }
    )
}
