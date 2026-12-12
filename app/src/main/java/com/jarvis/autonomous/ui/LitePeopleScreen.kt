package com.jarvis.autonomous.ui

import android.Manifest
import android.content.pm.PackageManager
import android.provider.ContactsContract
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.jarvis.autonomous.data.LitePeople
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 1.87.0-PRO (vc152) — Lite & People (section 24).
 * Lite/data-saver: text-first, image compression, Wi-Fi-only
 * background, per-task data andaza. People/groups: sirf
 * user-confirmed facts, encrypted phone par hi — hub par kabhi
 * nahi, inference kabhi nahi.
 */
@Composable
fun LitePeopleScreen(onSendTextCommand: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf("Load ho raha hai…") }
    var settings by remember { mutableStateOf(LitePeople.LiteSettings()) }
    var people by remember { mutableStateOf<List<LitePeople.PersonPage>>(emptyList()) }
    var groups by remember { mutableStateOf<List<LitePeople.GroupPage>>(emptyList()) }
    var newName by remember { mutableStateOf("") }
    var factName by remember { mutableStateOf("") }
    var factText by remember { mutableStateOf("") }
    var factConfirmed by remember { mutableStateOf(false) }
    var newGroup by remember { mutableStateOf("") }
    var estimateText by remember { mutableStateOf("") }

    fun refresh() {
        scope.launch(Dispatchers.IO) {
            val s = LitePeople.loadSettings(context)
            val p = LitePeople.loadPeople(context)
            val g = LitePeople.loadGroups(context)
            withContext(Dispatchers.Main) {
                settings = s; people = p; groups = g
                status = "Lite & People taiyaar hai."
            }
        }
    }
    LaunchedEffect(Unit) { refresh() }

    fun saveSettings(next: LitePeople.LiteSettings) {
        settings = next
        scope.launch(Dispatchers.IO) { LitePeople.saveSettings(context, next) }
    }

    @Composable
    fun SectionCard(title: String, content: @Composable () -> Unit) {
        Card(
            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
            colors = CardDefaults.cardColors(containerColor = JarvisTheme.Surface)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(title, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = JarvisTheme.Ink)
                content()
            }
        }
    }

    @Composable
    fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
        Row(modifier = Modifier.fillMaxWidth()) {
            Text(label, fontSize = 14.sp, color = JarvisTheme.Ink, modifier = Modifier.weight(1f))
            Switch(checked = checked, onCheckedChange = onChange)
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(14.dp)
    ) {
        Text("Lite & People", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = JarvisTheme.Ink)
        Text(status, fontSize = 13.sp, color = JarvisTheme.Muted)

        SectionCard("Lite / data-saver mode") {
            ToggleRow("Lite mode chalu", settings.enabled) {
                saveSettings(settings.copy(enabled = it))
            }
            ToggleRow("Text pehle (image tabhi jab tum kaho)", settings.textFirst) {
                saveSettings(settings.copy(textFirst = it))
            }
            ToggleRow("Background kaam sirf Wi-Fi par", settings.wifiOnlyBackground) {
                saveSettings(settings.copy(wifiOnlyBackground = it))
            }
            Text(
                "Lite me image ${settings.imageMaxDim}px tak chhota aur " +
                    "quality ${settings.imageQuality} par jayega. Tumhare saamne " +
                    "wala kaam mobile data par bhi kabhi nahi rukega — sirf " +
                    "background kaam Wi-Fi ka intezaar karega.",
                fontSize = 13.sp, color = JarvisTheme.Muted
            )
            Button(onClick = {
                val chat = LitePeople.estimateTaskData(
                    LitePeople.TaskKind.CHAT, 100, 0, 0, settings
                )
                val img = LitePeople.estimateTaskData(
                    LitePeople.TaskKind.IMAGE_ASK, 50, 1, 3_000_000, settings,
                    userAskedImage = true
                )
                val page = LitePeople.estimateTaskData(
                    LitePeople.TaskKind.PAGE_READ, 50, 0, 0, settings
                )
                estimateText = "Andaza data: baat-cheet ~${chat.kb} KB, " +
                    "photo wala sawal ~${img.kb} KB (${img.note}), " +
                    "page padhna ~${page.kb} KB."
            }) { Text("Data ka andaza dekho") }
            if (estimateText.isNotEmpty()) {
                Text(estimateText, fontSize = 13.sp, color = JarvisTheme.Ink)
            }
        }

        SectionCard("Logon ke page (sirf is phone par)") {
            Text(
                "Yahan sirf wahi baat save hogi jo tum khud confirm karo. " +
                    "Jarvis andaza lagakar kuch nahi likhega, aur ye data " +
                    "phone se bahar kabhi nahi jayega.",
                fontSize = 13.sp, color = JarvisTheme.Muted
            )
            OutlinedTextField(
                value = newName, onValueChange = { newName = it },
                label = { Text("Naya naam") }, modifier = Modifier.fillMaxWidth()
            )
            Button(onClick = {
                val person = LitePeople.newPerson(newName)
                if (person == null) {
                    status = "Naam likho pehle."
                } else if (people.any { it.name.equals(person.name, true) }) {
                    status = "Ye naam pehle se hai."
                } else {
                    val next = people + person
                    people = next; newName = ""
                    scope.launch(Dispatchers.IO) { LitePeople.savePeople(context, next) }
                    status = "${person.name} ka page ban gaya."
                }
            }) { Text("Page banao") }
            OutlinedButton(onClick = {
                if (ContextCompat.checkSelfPermission(
                        context, Manifest.permission.READ_CONTACTS
                    ) != PackageManager.PERMISSION_GRANTED
                ) {
                    status = "Contacts ki permission nahi hai — naam haath se likh lo."
                } else {
                    scope.launch(Dispatchers.IO) {
                        val names = mutableListOf<String>()
                        context.contentResolver.query(
                            ContactsContract.Contacts.CONTENT_URI,
                            arrayOf(ContactsContract.Contacts.DISPLAY_NAME),
                            null, null, null
                        )?.use { c ->
                            while (c.moveToNext()) {
                                c.getString(0)?.let { names.add(it) }
                            }
                        }
                        // Naam-only seed: number/email kuch nahi aata.
                        val next = LitePeople.seedFromContactNames(
                            LitePeople.loadPeople(context), names
                        )
                        LitePeople.savePeople(context, next)
                        withContext(Dispatchers.Main) {
                            people = next
                            status = "Contacts se sirf naam aaye, ${next.size} page hain."
                        }
                    }
                }
            }) { Text("Contacts se sirf naam lao") }

            for (person in people) {
                Text(
                    person.name, fontSize = 15.sp,
                    fontWeight = FontWeight.Bold, color = JarvisTheme.Ink
                )
                if (person.facts.isEmpty()) {
                    Text("Abhi koi confirmed baat nahi.", fontSize = 13.sp, color = JarvisTheme.Muted)
                }
                for (fact in person.facts) {
                    Text("• ${fact.text}", fontSize = 13.sp, color = JarvisTheme.Ink)
                }
                OutlinedButton(onClick = {
                    val next = people.filter { it.id != person.id }
                    people = next
                    scope.launch(Dispatchers.IO) { LitePeople.savePeople(context, next) }
                    status = "${person.name} ka page hata diya."
                }) { Text("${person.name} hatao") }
            }

            Text("Confirmed baat jodo", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = JarvisTheme.Ink)
            OutlinedTextField(
                value = factName, onValueChange = { factName = it },
                label = { Text("Kiske baare me") }, modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = factText, onValueChange = { factText = it },
                label = { Text("Baat") }, modifier = Modifier.fillMaxWidth()
            )
            Row(modifier = Modifier.fillMaxWidth()) {
                Checkbox(checked = factConfirmed, onCheckedChange = { factConfirmed = it })
                Text(
                    "Main khud confirm karta hun ye baat sahi hai",
                    fontSize = 13.sp, color = JarvisTheme.Ink,
                    modifier = Modifier.weight(1f)
                )
            }
            Button(onClick = {
                val idx = people.indexOfFirst { it.name.equals(factName.trim(), true) }
                if (idx < 0) {
                    status = "Pehle is naam ka page banao."
                } else {
                    val updated = LitePeople.addFact(
                        people[idx],
                        LitePeople.Fact(
                            text = factText,
                            confirmedByUser = factConfirmed,
                            source = "user",
                            addedAtMs = System.currentTimeMillis()
                        )
                    )
                    if (updated == null) {
                        status = "Bina tumhare confirm kiye kuch save nahi hoga."
                    } else {
                        val next = people.toMutableList().also { it[idx] = updated }
                        people = next; factText = ""; factConfirmed = false
                        scope.launch(Dispatchers.IO) { LitePeople.savePeople(context, next) }
                        status = "Baat save ho gayi, sirf is phone par."
                    }
                }
            }) { Text("Baat save karo") }
        }

        SectionCard("Groups") {
            OutlinedTextField(
                value = newGroup, onValueChange = { newGroup = it },
                label = { Text("Naya group naam") }, modifier = Modifier.fillMaxWidth()
            )
            Button(onClick = {
                val group = LitePeople.newGroup(newGroup)
                if (group == null) {
                    status = "Group ka naam likho pehle."
                } else if (groups.any { it.name.equals(group.name, true) }) {
                    status = "Ye group pehle se hai."
                } else {
                    val next = groups + group
                    groups = next; newGroup = ""
                    scope.launch(Dispatchers.IO) { LitePeople.saveGroups(context, next) }
                    status = "${group.name} group ban gaya."
                }
            }) { Text("Group banao") }
            for (group in groups) {
                Text(group.name, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = JarvisTheme.Ink)
                Text(
                    "${group.memberIds.size} member, ${group.facts.size} confirmed baat",
                    fontSize = 13.sp, color = JarvisTheme.Muted
                )
                OutlinedButton(onClick = {
                    val next = groups.filter { it.id != group.id }
                    groups = next
                    scope.launch(Dispatchers.IO) { LitePeople.saveGroups(context, next) }
                    status = "${group.name} group hata diya."
                }) { Text("${group.name} hatao") }
            }
            OutlinedButton(onClick = {
                people = emptyList(); groups = emptyList()
                scope.launch(Dispatchers.IO) { LitePeople.eraseAll(context) }
                status = "Logon aur groups ka saara data phone se saaf ho gaya."
            }) { Text("Saara people data saaf karo") }
        }
    }
}
