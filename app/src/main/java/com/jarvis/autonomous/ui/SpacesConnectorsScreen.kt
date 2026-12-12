package com.jarvis.autonomous.ui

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
import com.jarvis.autonomous.data.SpacesConnectors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 1.89.0-PRO (vc154) — Spaces & Connectors (section 26).
 * Template gallery pehle, describe-to-space, live update;
 * custom connector generator (OpenAPI/MCP -> sandbox test
 * -> user approve, domain allowlist, unreviewed write band);
 * sandboxed code transform hub par (approve lazmi, personal
 * data kabhi nahi).
 */
@Composable
fun SpacesConnectorsScreen(onSendTextCommand: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf("Load ho raha hai…") }
    var spaces by remember { mutableStateOf<List<SpacesConnectors.Space>>(emptyList()) }
    var describe by remember { mutableStateOf("") }
    var updateField by remember { mutableStateOf("status") }
    var updateValue by remember { mutableStateOf("") }
    var allowlistText by remember { mutableStateOf("") }
    var specText by remember { mutableStateOf("") }
    var mcpUrl by remember { mutableStateOf("") }
    var connectors by remember {
        mutableStateOf<List<SpacesConnectors.Connector>>(emptyList())
    }
    var testLines by remember { mutableStateOf<List<String>>(emptyList()) }
    var codeInput by remember { mutableStateOf("") }
    var codeOp by remember { mutableStateOf("lines_sort") }
    var codeArg1 by remember { mutableStateOf("") }
    var codeArg2 by remember { mutableStateOf("") }
    var codeApproved by remember { mutableStateOf(false) }
    var codeOutput by remember { mutableStateOf("") }

    fun allowlist(): List<String> =
        allowlistText.split(Regex("[,\\s]+")).map { it.trim() }
            .filter { it.isNotEmpty() }

    fun refresh() {
        scope.launch(Dispatchers.IO) {
            val sp = SpacesConnectors.loadSpaces(context)
            val cn = SpacesConnectors.loadConnectors(context)
            val al = SpacesConnectors.loadAllowlist(context)
            withContext(Dispatchers.Main) {
                spaces = sp
                connectors = cn
                if (allowlistText.isEmpty()) allowlistText = al.joinToString(", ")
                status = "Spaces & Connectors taiyaar hai."
            }
        }
    }
    LaunchedEffect(Unit) { refresh() }

    fun persistSpaces(list: List<SpacesConnectors.Space>) {
        spaces = list
        scope.launch(Dispatchers.IO) { SpacesConnectors.saveSpaces(context, list) }
    }

    fun persistConnectors(list: List<SpacesConnectors.Connector>) {
        connectors = list
        scope.launch(Dispatchers.IO) {
            SpacesConnectors.saveConnectors(context, list)
            SpacesConnectors.saveAllowlist(context, allowlist())
        }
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
                Text(title, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                    color = JarvisTheme.Ink)
                content()
            }
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth()
            .verticalScroll(rememberScrollState()).padding(14.dp)
    ) {
        Text("Spaces & Connectors", fontSize = 22.sp,
            fontWeight = FontWeight.Bold, color = JarvisTheme.Ink)
        Text(status, fontSize = 13.sp, color = JarvisTheme.Muted)

        SectionCard("Spaces — template gallery (pehle ye)") {
            Text(
                "Ek tap me pinned space banta hai. Data phone par hi rehta hai.",
                fontSize = 13.sp, color = JarvisTheme.Muted
            )
            SpacesConnectors.TEMPLATES.forEach { tpl ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        if (spaces.size >= SpacesConnectors.MAX_SPACES) {
                            status = "Space full ho gaye (${SpacesConnectors.MAX_SPACES}). Pehle ek hatao."
                        } else {
                            val sp = SpacesConnectors.spaceFromTemplate(
                                tpl.id, "", System.currentTimeMillis()
                            )
                            if (sp != null) {
                                persistSpaces(spaces + sp)
                                status = "${sp.title} space ban gaya, pinned hai."
                            }
                        }
                    }) { Text(tpl.title) }
                    Text(tpl.hint, fontSize = 12.sp, color = JarvisTheme.Muted)
                }
            }
        }

        SectionCard("Describe karke space banao") {
            OutlinedTextField(
                value = describe, onValueChange = { describe = it },
                label = { Text("Jaise: mere order ka tracker banao") },
                modifier = Modifier.fillMaxWidth()
            )
            Button(onClick = {
                if (spaces.size >= SpacesConnectors.MAX_SPACES) {
                    status = "Space full ho gaye. Pehle ek hatao."
                } else {
                    val sp = SpacesConnectors.describeToSpace(
                        describe, System.currentTimeMillis()
                    )
                    if (sp == null) {
                        status = "Thoda saaf likho — kya track karna hai?"
                    } else {
                        persistSpaces(spaces + sp)
                        status = "${sp.title} space ban gaya (${sp.templateId})."
                    }
                }
            }) { Text("Space banao") }
            if (spaces.isNotEmpty()) {
                Text("Mere spaces (live):", fontWeight = FontWeight.Bold,
                    color = JarvisTheme.Ink)
                spaces.forEach { sp ->
                    Text("• " + SpacesConnectors.spaceLine(sp, System.currentTimeMillis()),
                        fontSize = 13.sp, color = JarvisTheme.Muted)
                }
                OutlinedTextField(
                    value = updateField, onValueChange = { updateField = it },
                    label = { Text("Field (jaise status)") },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = updateValue, onValueChange = { updateValue = it },
                    label = { Text("Nayi value (jaise Out for delivery)") },
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        val first = spaces.firstOrNull()
                        if (first == null) {
                            status = "Pehle ek space banao."
                        } else {
                            val res = SpacesConnectors.applyLiveUpdate(
                                first,
                                mapOf(updateField.trim() to updateValue),
                                System.currentTimeMillis()
                            )
                            persistSpaces(
                                spaces.map { if (it.id == first.id) res.space else it }
                            )
                            status = if (res.summary.isEmpty()) {
                                "Koi badlav nahi — wahi purani value hai."
                            } else {
                                "Live update: ${res.summary}"
                            }
                        }
                    }) { Text("Pehle space me live update") }
                    OutlinedButton(onClick = {
                        persistSpaces(spaces.drop(1))
                        status = "Pehla space hata diya."
                    }) { Text("Pehla hatao") }
                }
            }
        }

        SectionCard("Custom connector generator") {
            Text(
                "OpenAPI JSON ya MCP URL do. Pehle sandbox test " +
                    "(network nahi), phir tum approve karo — tabhi " +
                    "chalega. Bina approve write kabhi nahi.",
                fontSize = 13.sp, color = JarvisTheme.Muted
            )
            OutlinedTextField(
                value = allowlistText, onValueChange = { allowlistText = it },
                label = { Text("Domain allowlist (comma se, jaise api.example.com)") },
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = specText, onValueChange = { specText = it },
                label = { Text("OpenAPI JSON paste karo") },
                modifier = Modifier.fillMaxWidth()
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    val cn = SpacesConnectors.connectorFromOpenApi(
                        specText, allowlist(), System.currentTimeMillis()
                    )
                    if (cn == null) {
                        status = "Connector nahi bana — JSON sahi hai? " +
                            "Domain allowlist me hai? Server https hai?"
                    } else {
                        persistConnectors(connectors + cn)
                        status = "${cn.name}: ${cn.tools.size} tool bane. " +
                            "Ab sandbox test karo."
                    }
                }) { Text("OpenAPI se banao") }
            }
            OutlinedTextField(
                value = mcpUrl, onValueChange = { mcpUrl = it },
                label = { Text("Ya MCP URL (https://…)") },
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedButton(onClick = {
                val cn = SpacesConnectors.connectorFromMcpUrl(
                    mcpUrl, allowlist(), System.currentTimeMillis()
                )
                if (cn == null) {
                    status = "MCP connector nahi bana — https URL aur " +
                        "allowlist domain check karo."
                } else {
                    persistConnectors(connectors + cn)
                    status = "${cn.name} draft ban gaya. Ab sandbox test karo."
                }
            }) { Text("MCP URL se banao") }

            connectors.forEach { cn ->
                Text("• " + SpacesConnectors.connectorLine(cn),
                    fontSize = 13.sp, color = JarvisTheme.Muted)
                cn.tools.take(8).forEach { tool ->
                    Text(
                        "   ${tool.method} ${tool.path} — ${tool.name} (${tool.kind})",
                        fontSize = 12.sp, color = JarvisTheme.Muted
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        val res = SpacesConnectors.sandboxTestConnector(cn, allowlist())
                        testLines = res.lines
                        persistConnectors(connectors.map {
                            if (it.id == cn.id) SpacesConnectors.markTested(it, res) else it
                        })
                        status = if (res.ok) {
                            "Sandbox test pass. Ab approve kar sakte ho."
                        } else {
                            "Sandbox test fail — neeche wajah hai."
                        }
                    }) { Text("Sandbox test") }
                    Button(onClick = {
                        val approved = SpacesConnectors.approveConnector(cn, true)
                        persistConnectors(connectors.map {
                            if (it.id == cn.id) approved else it
                        })
                        status = if (approved.state ==
                            SpacesConnectors.ConnectorState.APPROVED
                        ) {
                            "${cn.name} approve ho gaya. Write par phir bhi " +
                                "har baar tumse poochunga."
                        } else {
                            "Pehle sandbox test pass karo, tab approve hoga."
                        }
                    }) { Text("Approve karo") }
                }
            }
            testLines.forEach {
                Text("• $it", fontSize = 12.sp, color = JarvisTheme.Muted)
            }
        }

        SectionCard("Sandboxed code transform (hub par)") {
            Text(
                "Chhota transform hub ke sandbox me chalta hai — " +
                    "timeout aur size cap ke saath. Personal data " +
                    "(phone/email/Aadhaar/PAN/OTP) wala input phone " +
                    "se bahar jata hi nahi. Ops: " +
                    SpacesConnectors.ALLOWED_OPS.sorted().joinToString(", "),
                fontSize = 13.sp, color = JarvisTheme.Muted
            )
            OutlinedTextField(
                value = codeInput, onValueChange = { codeInput = it },
                label = { Text("Input text") },
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = codeOp, onValueChange = { codeOp = it },
                label = { Text("Op (jaise lines_sort, sum_numbers, replace)") },
                modifier = Modifier.fillMaxWidth()
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = codeArg1, onValueChange = { codeArg1 = it },
                    label = { Text("Arg1") },
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = codeArg2, onValueChange = { codeArg2 = it },
                    label = { Text("Arg2") },
                    modifier = Modifier.weight(1f)
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Checkbox(checked = codeApproved,
                    onCheckedChange = { codeApproved = it })
                Text(
                    "Main approve karta hun — ye input hub sandbox ko jaye",
                    fontSize = 13.sp, color = JarvisTheme.Ink
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    val req = SpacesConnectors.TransformRequest(
                        ops = listOf(
                            SpacesConnectors.TransformOp(
                                codeOp.trim(), codeArg1, codeArg2
                            )
                        ),
                        input = codeInput,
                        userApproved = codeApproved
                    )
                    scope.launch {
                        status = "Hub sandbox me chal raha hai…"
                        when (val res =
                            SpacesConnectors.runTransformOnHub(context, req)) {
                            is SpacesConnectors.HubResult.Ok -> {
                                codeOutput = res.output
                                status = "Ho gaya — hub sandbox se result aaya."
                            }
                            is SpacesConnectors.HubResult.Failed -> {
                                codeOutput = ""
                                status = when (res.reason) {
                                    "blocked_no_approval" ->
                                        "Approve tick karo pehle — bina approve nahi chalega."
                                    "blocked_personal_data" ->
                                        "Input me personal data dikha — ye bahar nahi jayega."
                                    "blocked_bad_op" ->
                                        "Ye op allowed nahi hai. Upar wali list se chuno."
                                    "blocked_too_big" -> "Input bahut bada hai."
                                    "blocked_empty" -> "Input aur op dono chahiye."
                                    "not_paired" ->
                                        "Hub se pairing nahi hai — pehle pair karo."
                                    else -> "Hub sandbox nahi chala (${res.reason}). " +
                                        "Phone preview try karo."
                                }
                            }
                        }
                    }
                }) { Text("Hub sandbox me chalao") }
                OutlinedButton(onClick = {
                    val req = SpacesConnectors.TransformRequest(
                        ops = listOf(
                            SpacesConnectors.TransformOp(
                                codeOp.trim(), codeArg1, codeArg2
                            )
                        ),
                        input = codeInput,
                        userApproved = codeApproved
                    )
                    val out = SpacesConnectors.runTransformLocal(req)
                    codeOutput = out ?: ""
                    status = if (out == null) {
                        "Preview nahi chala — approve/op/input check karo."
                    } else {
                        "Phone preview taiyaar hai (hub wala hi asal hoga)."
                    }
                }) { Text("Phone preview") }
            }
            if (codeOutput.isNotEmpty()) {
                Text("Result:", fontWeight = FontWeight.Bold, color = JarvisTheme.Ink)
                Text(codeOutput, fontSize = 13.sp, color = JarvisTheme.Muted)
            }
            OutlinedButton(onClick = {
                onSendTextCommand(
                    "Mere order ka tracker space banao aur status batao"
                )
                status = "Command bhej diya."
            }) { Text("Bol ke space banwao") }
        }
    }
}
