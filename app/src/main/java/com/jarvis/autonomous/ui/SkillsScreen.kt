package com.jarvis.autonomous.ui

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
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
import com.jarvis.autonomous.data.InstalledSkills
import com.jarvis.autonomous.data.JarvisPreferences
import com.jarvis.autonomous.data.LearnedRoutineStore
import com.jarvis.autonomous.data.LocalSkillManifest
import com.jarvis.autonomous.data.SkillsClient
import com.jarvis.autonomous.data.SkillsTabPolicy
import kotlinx.coroutines.launch

/**
 * Zero-install Skills tab: every in-tier catalog skill installs
 * and updates AUTOMATICALLY (free 24, Pro/Business 61) — there is
 * no Install, Update or Uninstall tap anywhere. Opening the tab
 * syncs first (self-heal), then shows honest status: taiyaar
 * X/total, pending skills as "taiyaar ho rahi hain", prerequisite
 * "setup chahiye" badges (ZM-11), and a one-time downgrade notice
 * (ZM-9). The only user control is Chalu/Band (enable/disable).
 * Learned (phone) skills keep their own section + controls.
 */
@Composable
fun SkillsScreen() {
    val context = LocalContext.current
    val routineStore = remember { LearnedRoutineStore(context) }
    val scope = rememberCoroutineScope()

    var skills by remember { mutableStateOf<List<SkillsClient.CatalogSkill>>(emptyList()) }
    var planTier by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var loaded by remember { mutableStateOf(false) }
    var localSkills by remember { mutableStateOf<List<LocalSkillManifest>>(emptyList()) }
    var disabledCatalogIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var downgradeNotice by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("") }
    var selectedTier by remember { mutableStateOf("") }
    var detailSkill by remember { mutableStateOf<SkillsClient.CatalogSkill?>(null) }

    fun refreshLocal() {
        InstalledSkills.init(context.applicationContext)
        localSkills = routineStore.loadSkillManifests()
        disabledCatalogIds = InstalledSkills.snapshot()
            .filter { !InstalledSkills.isEnabled(it.id) }
            .map { it.id }.toSet()
    }

    fun snapshotAsCatalog(): List<SkillsClient.CatalogSkill> =
        InstalledSkills.snapshot().map {
            SkillsClient.CatalogSkill(
                id = it.id, name = it.name, description = it.description,
                category = it.category, tier = it.tier, installed = true,
                trigger = it.trigger, instructions = it.instructions,
                allowedTools = it.allowedTools, steps = it.steps,
                gate = it.gate, version = it.version
            )
        }

    fun refresh() {
        scope.launch {
            busy = true
            try {
            status = "Skills check kar raha hoon — sab automatic hai…"
            // ZM-9: one-time downgrade notice (read, show, clear).
            runCatching {
                val prefs = JarvisPreferences(context.applicationContext)
                val noticeIds = prefs.skillsDowngradeNoticeIds
                if (noticeIds.isNotEmpty()) {
                    downgradeNotice =
                        "Pro skills band ho gayi hain (plan change) — ${noticeIds.size} skills ab is plan me nahi hain. " +
                            "Plan wapas Pro hote hi wo automatic aa jayengi."
                    prefs.skillsDowngradeNoticeIds = emptySet()
                }
            }
            when (val result = SkillsClient.syncInstalled(context.applicationContext)) {
                is SkillsClient.SyncOutcome.Ok -> {
                    skills = result.catalog
                    planTier = result.planTier
                    val installedCount = result.installed.size
                    status = SkillsTabPolicy.statusLine(
                        installedCount, result.catalogTotal, result.remaining
                    ) + when {
                        result.updated.isNotEmpty() ->
                            " ${result.updated.size} skills auto-update ho gayi."
                        result.stoppedEarly != null ->
                            " (${result.stoppedEarly} — baaki automatic dobara try hoga.)"
                        else -> ""
                    }
                    if (result.downgradeDropped.isNotEmpty() && downgradeNotice.isBlank()) {
                        downgradeNotice =
                            "Pro skills band ho gayi hain (plan change) — ${result.downgradeDropped.size} skills ab is plan me nahi hain."
                    }
                }
                is SkillsClient.SyncOutcome.Err -> {
                    // Honest offline/unpaired state: show the local
                    // snapshot, never fake a fresh list.
                    skills = snapshotAsCatalog()
                    status = result.message +
                        " Jo skills phone par hain wo chalti rahengi; baaki pairing/network theek hote hi automatic aa jayengi."
                }
            }
            loaded = true
            refreshLocal()
            } finally {
                busy = false
            }
        }
    }

    LaunchedEffect(Unit) { refresh() }

    fun toggleCatalogEnabled(skill: SkillsClient.CatalogSkill, enabled: Boolean) {
        InstalledSkills.setEnabled(skill.id, enabled)
        disabledCatalogIds = if (enabled) {
            disabledCatalogIds - skill.id
        } else {
            disabledCatalogIds + skill.id
        }
        status = if (enabled) {
            "✓ '${skill.name}' dobara chalu kar diya."
        } else {
            "'${skill.name}' band kar diya — ab ye skill nahi chalegi, delete nahi hui."
        }
    }

    @Composable
    fun PrerequisiteBadge(skill: SkillsClient.CatalogSkill) {
        val prereq = SkillsTabPolicy.prerequisiteFor(skill) ?: return
        Text(
            text = "setup chahiye: ${prereq.label} — ${prereq.where}.",
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = JarvisTheme.Primary
        )
        if (prereq == SkillsTabPolicy.Prerequisite.ACCESSIBILITY) {
            OutlinedButton(onClick = {
                runCatching {
                    context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                }
            }) { Text("Accessibility settings kholo") }
        }
    }

    @Composable
    fun SkillCard(skill: SkillsClient.CatalogSkill) {
        val disabled = skill.id in disabledCatalogIds
        Card(
            colors = CardDefaults.cardColors(containerColor = JarvisTheme.Cream),
            modifier = Modifier
                .fillMaxWidth()
                .clickable { detailSkill = skill }
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = skill.name,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = skill.tier.replaceFirstChar { it.uppercaseChar() },
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (skill.tier.equals("free", ignoreCase = true)) {
                            JarvisTheme.Success
                        } else {
                            JarvisTheme.Primary
                        }
                    )
                }
                if (skill.description.isNotBlank()) {
                    Text(text = skill.description, fontSize = 13.sp, color = JarvisTheme.Ink)
                }
                if (skill.category.isNotBlank()) {
                    Text(text = skill.category, fontSize = 12.sp, color = JarvisTheme.Muted)
                }
                if (skill.installed) {
                    if (skill.trigger.isNotBlank()) {
                        Text(
                            text = "Say: \"${skill.trigger}\"",
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            color = JarvisTheme.Primary
                        )
                    }
                    val argNames = SkillsClient.argNames(skill)
                    if (argNames.isNotEmpty()) {
                        Text(
                            text = "Args: ${argNames.joinToString(", ")}",
                            fontSize = 12.sp,
                            color = JarvisTheme.Muted
                        )
                    }
                    Text(
                        text = when (skill.gate) {
                            "approval" -> "Gate: approval — bhejne se pehle approval card aayega."
                            "confirm" -> "Gate: confirm — pehle dikha kar poochhega."
                            else -> "Gate: none — seedha chalegi (read-only)."
                        },
                        fontSize = 12.sp,
                        color = JarvisTheme.Muted
                    )
                    if (skill.allowedTools.isNotEmpty()) {
                        Text(
                            text = "Tools: ${skill.allowedTools.joinToString(", ")}",
                            fontSize = 12.sp,
                            color = JarvisTheme.Muted
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = if (disabled) "Band hai" else "Taiyaar ✓",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (disabled) JarvisTheme.Muted else JarvisTheme.Success
                        )
                        Text(
                            text = "v${skill.version} · auto-updated",
                            fontSize = 13.sp,
                            color = JarvisTheme.Muted
                        )
                    }
                    PrerequisiteBadge(skill)
                    OutlinedButton(
                        onClick = { toggleCatalogEnabled(skill, disabled) },
                        enabled = !busy
                    ) {
                        Text(if (disabled) "Chalu karo" else "Band karo")
                    }
                } else {
                    Text(
                        text = "Taiyaar ho rahi hai — automatic aa jayegi, kuch karna nahi hai.",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = JarvisTheme.Primary
                    )
                    PrerequisiteBadge(skill)
                }
                Text(
                    text = "Detail ke liye card dabao",
                    fontSize = 11.sp,
                    color = JarvisTheme.Muted
                )
            }
        }
    }

    val filter = SkillsTabPolicy.Filter(
        query = query,
        category = selectedCategory,
        tier = selectedTier
    )
    val installedShown = SkillsTabPolicy.applyFilter(
        SkillsTabPolicy.installedSection(skills, disabledCatalogIds), filter
    )
    val pendingShown = SkillsTabPolicy.applyFilter(
        SkillsTabPolicy.pendingSection(skills), filter
    )
    val categories = SkillsTabPolicy.categories(skills)
    val installedTotal = skills.count { it.installed }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        SectionTitle("Skills")
        Text(
            text = "Sab skills automatic hain — install/update kuch nahi karna. " +
                "Jo skill nahi chahiye, use Band kar do; baaki Jarvis khud sambhalta hai.",
            fontSize = 13.sp,
            color = JarvisTheme.Muted
        )
        if (planTier.isNotBlank()) {
            Text(
                text = "Aapka plan: ${planTier.replaceFirstChar { it.uppercaseChar() }} · " +
                    "$installedTotal/${skills.size} taiyaar",
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold
            )
        }
        if (downgradeNotice.isNotBlank()) {
            Text(
                text = downgradeNotice,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = JarvisTheme.Primary
            )
        }
        if (busy && !loaded) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CircularProgressIndicator()
                Text(text = "Skills taiyaar kar raha hoon…", fontSize = 13.sp)
            }
        }
        if (status.isNotBlank()) {
            Text(text = status, fontSize = 13.sp, color = JarvisTheme.Ink)
        }

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text("Search — naam, kaam, category…", fontSize = 12.sp) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            FilterChip(
                selected = selectedCategory.isEmpty(),
                onClick = { selectedCategory = "" },
                label = { Text("Sabhi categories", fontSize = 11.sp) }
            )
            categories.forEach { cat ->
                FilterChip(
                    selected = selectedCategory == cat,
                    onClick = { selectedCategory = if (selectedCategory == cat) "" else cat },
                    label = { Text(cat, fontSize = 11.sp) }
                )
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            FilterChip(
                selected = selectedTier.isEmpty(),
                onClick = { selectedTier = "" },
                label = { Text("Sabhi tiers", fontSize = 11.sp) }
            )
            FilterChip(
                selected = selectedTier == "free",
                onClick = { selectedTier = if (selectedTier == "free") "" else "free" },
                label = { Text("Free", fontSize = 11.sp) }
            )
            FilterChip(
                selected = selectedTier == "pro",
                onClick = { selectedTier = if (selectedTier == "pro") "" else "pro" },
                label = { Text("Pro", fontSize = 11.sp) }
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { refresh() }, enabled = !busy) {
                Text("Dobara check karo")
            }
            if (SkillsTabPolicy.isActive(filter)) {
                OutlinedButton(
                    onClick = { query = ""; selectedCategory = ""; selectedTier = "" }
                ) { Text("Filter hatao") }
            }
        }

        if (loaded && skills.isEmpty() && !busy) {
            Text(
                text = "Abhi koi skill nahi dikhi — pairing pehle chahiye; pair hote hi skills automatic aa jayengi.",
                fontSize = 13.sp,
                color = JarvisTheme.Muted
            )
        }

        Text(
            text = "Taiyaar ✓ (${installedShown.size})",
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = JarvisTheme.DisplayFont,
            color = JarvisTheme.Primary
        )
        if (loaded && installedShown.isEmpty()) {
            Text(
                text = if (SkillsTabPolicy.isActive(filter)) {
                    "Is section me kuch nahi mila — filter badlo."
                } else {
                    "Skills taiyaar ho rahi hain — automatic aa jayengi."
                },
                fontSize = 13.sp,
                color = JarvisTheme.Muted
            )
        }
        for (skill in installedShown) {
            SkillCard(skill)
        }

        if (pendingShown.isNotEmpty()) {
            Text(
                text = "Taiyaar ho rahi hain (${pendingShown.size})",
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = JarvisTheme.DisplayFont,
                color = JarvisTheme.Primary
            )
            Text(
                text = "Ye skills automatic aa rahi hain — koi button nahi dabana hai.",
                fontSize = 12.sp,
                color = JarvisTheme.Muted
            )
            for (skill in pendingShown) {
                SkillCard(skill)
            }
        }

        Text(
            text = "Phone par seekhi hui skills",
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            color = JarvisTheme.Primary
        )
        Text(
            text = "Ye skills sirf is phone par rehti hain — kahin upload nahi hoti. " +
                "Yehi list Memory & Logs tab me bhi hai — dono jagah se band/delete kar sakte ho.",
            fontSize = 12.sp,
            color = JarvisTheme.Muted
        )
        if (localSkills.isEmpty()) {
            Text(
                text = "Abhi koi skill seekhi nahi — koi kaam dobara karne par Jarvis use seekh lega.",
                fontSize = 13.sp,
                color = JarvisTheme.Muted
            )
        }
        for (local in localSkills) {
            Card(
                colors = CardDefaults.cardColors(containerColor = JarvisTheme.Cream),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "Say: \"${local.displayName}\"",
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            color = JarvisTheme.Primary
                        )
                        if (local.origin == "self_extended") {
                            Text(
                                text = "Jarvis ne khud joda",
                                fontSize = 11.sp,
                                color = JarvisTheme.Success
                            )
                        }
                        Text(
                            text = "Used ${local.useCount} times",
                            fontSize = 11.sp,
                            color = JarvisTheme.Muted
                        )
                    }
                    Switch(
                        checked = local.enabled,
                        onCheckedChange = { checked ->
                            routineStore.setSkillEnabled(local.id, checked)
                            localSkills = routineStore.loadSkillManifests()
                        }
                    )
                    IconButton(onClick = {
                        routineStore.deleteSkill(local.id)
                        localSkills = routineStore.loadSkillManifests()
                    }) {
                        Icon(Icons.Default.Delete, contentDescription = "Delete", tint = JarvisTheme.Error)
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
    }

    val detail = detailSkill
    if (detail != null) {
        val detailDisabled = detail.id in disabledCatalogIds
        AlertDialog(
            onDismissRequest = { detailSkill = null },
            title = { Text(detail.name, fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "${detail.tier.replaceFirstChar { it.uppercaseChar() }} · ${detail.category} · v${detail.version} · auto-updated",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = JarvisTheme.Primary
                    )
                    if (detail.description.isNotBlank()) {
                        Text(text = detail.description, fontSize = 13.sp, color = JarvisTheme.Ink)
                    }
                    Text(
                        text = when {
                            detail.installed && detailDisabled -> "Status: Taiyaar hai, band hai"
                            detail.installed -> "Status: Taiyaar ✓ (automatic)"
                            else -> "Status: Taiyaar ho rahi hai — automatic aa jayegi"
                        },
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (detail.installed && !detailDisabled) {
                            JarvisTheme.Success
                        } else {
                            JarvisTheme.Ink
                        }
                    )
                    if (detail.trigger.isNotBlank()) {
                        Text(
                            text = "Say: \"${detail.trigger}\"",
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            color = JarvisTheme.Primary
                        )
                    }
                    if (detail.instructions.isNotBlank()) {
                        Text(text = "Kya karta hai:", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        Text(text = detail.instructions, fontSize = 13.sp, color = JarvisTheme.Ink)
                    }
                    if (detail.allowedTools.isNotEmpty()) {
                        Text(text = "Tools:", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        Text(
                            text = detail.allowedTools.joinToString(", "),
                            fontSize = 13.sp,
                            color = JarvisTheme.Ink
                        )
                    }
                    if (detail.steps.isNotEmpty()) {
                        Text(text = "Steps:", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        Text(
                            text = detail.steps.joinToString(" → "),
                            fontSize = 13.sp,
                            color = JarvisTheme.Ink
                        )
                    }
                    Text(
                        text = when (detail.gate) {
                            "approval" -> "Gate: approval — bhejne se pehle approval card aayega."
                            "confirm" -> "Gate: confirm — pehle dikha kar poochhega."
                            else -> "Gate: none — seedha chalegi (read-only)."
                        },
                        fontSize = 13.sp,
                        color = JarvisTheme.Muted
                    )
                    val args = SkillsClient.argDetails(detail)
                    if (args.isNotEmpty()) {
                        Text(text = "Args:", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        for (arg in args) {
                            val enumPart = if (arg.enumValues.isNotEmpty()) {
                                " — ${arg.enumValues.joinToString(", ")}"
                            } else {
                                ""
                            }
                            Text(
                                text = "${arg.name}: ${arg.type}$enumPart",
                                fontSize = 13.sp,
                                color = JarvisTheme.Ink
                            )
                        }
                    }
                    PrerequisiteBadge(detail)
                    if (detail.installed) {
                        OutlinedButton(
                            onClick = {
                                detailSkill = null
                                toggleCatalogEnabled(detail, detailDisabled)
                            },
                            enabled = !busy
                        ) {
                            Text(if (detailDisabled) "Chalu karo" else "Band karo")
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { detailSkill = null }) { Text("Band karo") }
            }
        )
    }
}
