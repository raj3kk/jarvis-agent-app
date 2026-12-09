package com.jarvis.autonomous.ui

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
import androidx.compose.material3.Button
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.autonomous.data.InstalledSkill
import com.jarvis.autonomous.data.InstalledSkills
import com.jarvis.autonomous.data.JarvisPreferences
import com.jarvis.autonomous.data.LearnedRoutineStore
import com.jarvis.autonomous.data.LocalSkillManifest
import com.jarvis.autonomous.data.SkillsClient
import com.jarvis.autonomous.data.SkillsTabPolicy
import kotlinx.coroutines.launch

/**
 * 1.21.0-PRO — Skills tab (tab 10). Browse + install the hub's
 * skills library (hub v22, migration 0018 — 12 starter skills).
 *
 * Browse: GET /api/skills/catalog (device-signed, tenant resolved
 * server-side). Install: POST /api/skills/catalog/install (same
 * auth; the tenant id is resolved by SkillsClient.ensureTenantId).
 * The tenant is Pro, so all 12 are installable. Tier/cap 403s are
 * shown honestly — never a fake success. An idempotent repeat
 * shows "pehle se installed tha" (deduped:true), not an error.
 * Installing a skill records it in D1 (skill_catalog_installs);
 * the skill itself runs through the hub — this screen is the
 * browse + install surface, not an executor.
 *
 * 1.31.0 (S6): an installed skill whose catalog version is newer
 * than the persisted manifest shows "Update available" + an Update
 * button on its card; Update re-runs install + sync, and only a
 * newer version from the hub actually replaces the manifest —
 * never auto-updated, never a faked update.
 *
 * 1.30.0 (S1/S5/S10): after a successful install the full manifest
 * is persisted locally (InstalledSkills.persistOne) and a sync
 * runs, so the planner can read installed skills offline. Each
 * installed card shows its trigger + args (S10) and its gate, with
 * a local disable toggle and a local-only uninstall (S5 — the hub
 * has NO uninstall route yet, so the hub install row survives and
 * the screen says so). The bottom section lists the phone's own
 * learned skills (same store as the Trained tab 9) with the same
 * enable/delete controls, so the two skills lists in the app are
 * one list seen from two tabs, cross-linked in text.
 *
 * 1.36.9 — install bug + tab rebuild (user order 2026-12-08
 * ~10:32 IST: Install tap shows "installing" and never installs):
 * root cause is a STALE stored pairingTenantId (pairing-time derived
 * label lic-ca5e… vs the rebound real tenant lic-2926…) → hub 403
 * `forbidden` on install, surfaced as cryptic "Fail: forbidden"
 * (see SkillsClient.FORBIDDEN_MESSAGE + the stale-tenant self-heal
 * retry). The tab now has Installed / Not-installed SECTIONS, a
 * search + category + tier FILTER, most-useful-on-top ordering
 * (Installed first — see SkillsTabPolicy), a full SKILL DETAIL
 * dialog (tap any card), per-card error lines (a failure is visible
 * where the user tapped, not only in the top status line), and
 * try/finally on every busy flag so the spinner ALWAYS clears.
 * Uninstall now goes through the hub route (HUB-5, hub v36+);
 * HUB_UNINSTALL_AVAILABLE is true.
 */
@Composable
fun SkillsScreen() {
    val context = LocalContext.current
    val skillsClient = remember { SkillsClient }
    val routineStore = remember { LearnedRoutineStore(context) }
    val scope = rememberCoroutineScope()

    var skills by remember { mutableStateOf<List<SkillsClient.CatalogSkill>>(emptyList()) }
    var planTier by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var installingId by remember { mutableStateOf<String?>(null) }
    var uninstallingId by remember { mutableStateOf<String?>(null) }
    var loaded by remember { mutableStateOf(false) }
    // 1.30.0 (S5/S10): the phone's own learned skills (same store
    // as Trained tab 9) + the locally-disabled catalog skill ids.
    var localSkills by remember { mutableStateOf<List<LocalSkillManifest>>(emptyList()) }
    var disabledCatalogIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    // 1.31.0 (S6): installed skills with a newer catalog version —
    // id -> snapshot entry (persisted flag, else live catalog-vs-
    // snapshot comparison). Never auto-updates; only the Update
    // button below applies one.
    var updateInfo by remember { mutableStateOf<Map<String, InstalledSkill>>(emptyMap()) }
    // 1.31.0 (S6): persisted manifest version per installed skill id (refreshLocal fills it).
    var installedVersions by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    // 1.36.9 — tab rebuild state: filter + detail dialog + per-card errors.
    var query by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("") }
    var selectedTier by remember { mutableStateOf("") }
    var detailSkill by remember { mutableStateOf<SkillsClient.CatalogSkill?>(null) }
    var cardErrors by remember { mutableStateOf<Map<String, String>>(emptyMap()) }

    fun refreshLocal() {
        InstalledSkills.init(context.applicationContext)
        localSkills = routineStore.loadSkillManifests()
        disabledCatalogIds = skills
            .filter { it.installed && !InstalledSkills.isEnabled(it.id) }
            .map { it.id }.toSet()
        val snap = InstalledSkills.snapshot().associateBy { it.id }
        installedVersions = snap.mapValues { it.value.version }
        val updates = HashMap<String, InstalledSkill>()
        for (entry in snap.values) {
            if (entry.updateAvailable) updates[entry.id] = entry
        }
        // Live check: a catalog row newer than the persisted
        // manifest counts even before the next sync flags it.
        for (catalogSkill in skills) {
            val persisted = snap[catalogSkill.id] ?: continue
            if (!updates.containsKey(catalogSkill.id) &&
                SkillsClient.isNewerVersion(catalogSkill.version, persisted.version)
            ) {
                updates[catalogSkill.id] = persisted.copy(
                    updateAvailable = true,
                    latestVersion = catalogSkill.version
                )
            }
        }
        updateInfo = updates
    }

    fun refresh() {
        scope.launch {
            busy = true
            status = "Skills ki list la raha hoon…"
            when (val result = skillsClient.listCatalog(context.applicationContext)) {
                is SkillsClient.CatalogOutcome.Ok -> {
                    skills = result.result.skills
                    planTier = result.result.planTier
                    status = if (result.result.skills.isEmpty()) {
                        "Abhi koi skill nahi mili — dobara try karo."
                    } else {
                        "${result.result.skills.size} skills — ${result.result.skills.count { it.installed }} installed hain."
                    }
                    loaded = true
                    refreshLocal()
                }
                is SkillsClient.CatalogOutcome.Err -> {
                    status = result.message
                    loaded = true
                    refreshLocal()
                }
            }
            busy = false
        }
    }

    LaunchedEffect(Unit) { refresh() }

    fun install(skill: SkillsClient.CatalogSkill) {
        scope.launch {
            installingId = skill.id
            status = "'${skill.name}' install kar raha hoon…"
            cardErrors = cardErrors - skill.id
            try {
                when (val result = skillsClient.installSkill(context.applicationContext, skill.id)) {
                    is SkillsClient.InstallOutcome.Ok -> {
                        skills = skills.map {
                            if (it.id == skill.id) it.copy(installed = true) else it
                        }
                        // 1.30.0 (S1): persist the full manifest locally
                        // right away, then sync — the planner must see
                        // the skill without waiting for the next sync.
                        InstalledSkills.persistOne(context.applicationContext, result.skill)
                        // 1.36.18 (P0, seed): a manual install lifts
                        // the seed blocklist entry for this skill —
                        // the user wants it back, so the seed must
                        // not treat it as deliberately removed.
                        runCatching {
                            val prefs = JarvisPreferences(context.applicationContext)
                            prefs.skillsSeedBlockedIds = prefs.skillsSeedBlockedIds - skill.id
                        }
                        scope.launch {
                            skillsClient.syncInstalled(context.applicationContext)
                            refreshLocal()
                        }
                        cardErrors = cardErrors - skill.id
                        status = if (result.deduped) {
                            "✓ '${skill.name}' pehle se installed tha."
                        } else {
                            "✓ '${skill.name}' install ho gaya."
                        }
                    }
                    is SkillsClient.InstallOutcome.TierRequired -> {
                        val msg = "'${skill.name}' ${result.requiredTier} plan me hai — " +
                            "aapka plan: ${result.planTier.ifBlank { "Free" }}. Upgrade ke bina install nahi hoga."
                        status = msg
                        cardErrors = cardErrors + (skill.id to msg)
                    }
                    is SkillsClient.InstallOutcome.CapReached -> {
                        val msg = "Install limit khatam (${result.installed}/${result.cap}) — " +
                            "purana hatao ya upgrade karo."
                        status = msg
                        cardErrors = cardErrors + (skill.id to msg)
                    }
                    is SkillsClient.InstallOutcome.Forbidden -> {
                        // 1.36.9: stale stored tenant — the message
                        // names the fix (re-pair), and the card shows
                        // it where the user tapped.
                        status = SkillsClient.FORBIDDEN_MESSAGE
                        cardErrors = cardErrors + (skill.id to SkillsClient.FORBIDDEN_MESSAGE)
                    }
                    is SkillsClient.InstallOutcome.Err -> {
                        status = result.message
                        cardErrors = cardErrors + (skill.id to result.message)
                    }
                }
            } finally {
                // 1.36.9: the spinner ALWAYS clears — an unexpected
                // throw must never leave "Install ho raha hai…"
                // stuck on the card.
                installingId = null
            }
        }
    }

    /**
     * 1.31.0 (S6) — apply a pending update. Re-runs installSkill
     * for the skill id, then syncInstalled — exactly the install
     * path, only ever on the user's tap. The new manifest is
     * persisted ONLY when the hub actually returns a newer
     * version: a deduped reply carrying the old version leaves
     * the flag (and the old manifest) in place and says so
     * honestly instead of faking an update.
     */
    fun updateSkill(skill: SkillsClient.CatalogSkill) {
        scope.launch {
            installingId = skill.id
            val beforeVersion = InstalledSkills.snapshot()
                .firstOrNull { it.id == skill.id }?.version ?: ""
            status = "'${skill.name}' update kar raha hoon…"
            cardErrors = cardErrors - skill.id
            try {
                when (val result = skillsClient.installSkill(context.applicationContext, skill.id)) {
                    is SkillsClient.InstallOutcome.Ok -> {
                        if (result.skill.id.isNotBlank() &&
                            SkillsClient.isNewerVersion(result.skill.version, beforeVersion)
                        ) {
                            InstalledSkills.persistOne(context.applicationContext, result.skill)
                            // 1.36.18 (P0, seed): an update is an
                            // install — it lifts the blocklist entry.
                            runCatching {
                                val prefs = JarvisPreferences(context.applicationContext)
                                prefs.skillsSeedBlockedIds = prefs.skillsSeedBlockedIds - skill.id
                            }
                            scope.launch {
                                skillsClient.syncInstalled(context.applicationContext)
                                refreshLocal()
                            }
                            cardErrors = cardErrors - skill.id
                            status = "✓ '${skill.name}' update ho gaya (v${result.skill.version})."
                        } else {
                            val msg = "'${skill.name}' ka update hub se nahi mila — purana version hi wapas aaya. " +
                                "Update abhi bhi pending hai, dobara try karo."
                            status = msg
                            cardErrors = cardErrors + (skill.id to msg)
                            scope.launch {
                                skillsClient.syncInstalled(context.applicationContext)
                                refreshLocal()
                            }
                        }
                    }
                    is SkillsClient.InstallOutcome.TierRequired -> {
                        val msg = "'${skill.name}' ${result.requiredTier} plan me hai — " +
                            "aapka plan: ${result.planTier.ifBlank { "Free" }}. Upgrade ke bina update nahi hoga."
                        status = msg
                        cardErrors = cardErrors + (skill.id to msg)
                    }
                    is SkillsClient.InstallOutcome.CapReached -> {
                        val msg = "Install limit khatam (${result.installed}/${result.cap}) — " +
                            "purana hatao ya upgrade karo."
                        status = msg
                        cardErrors = cardErrors + (skill.id to msg)
                    }
                    is SkillsClient.InstallOutcome.Forbidden -> {
                        status = SkillsClient.FORBIDDEN_MESSAGE
                        cardErrors = cardErrors + (skill.id to SkillsClient.FORBIDDEN_MESSAGE)
                    }
                    is SkillsClient.InstallOutcome.Err -> {
                        status = result.message
                        cardErrors = cardErrors + (skill.id to result.message)
                    }
                }
            } finally {
                installingId = null
            }
        }
    }

    /**
     * 1.36.9 — HUB uninstall (HUB-5, hub v36+). The hub route is live
     * AND the client call exists, so uninstall goes through the hub
     * first: the hub's install row is removed (a Free plan's slot is
     * freed at once), then the phone drops the local manifest and the
     * card flips back to Install. Only when the hub call itself is
     * unavailable does the old local-only path run, and the status
     * says so honestly.
     */
    fun uninstall(skill: SkillsClient.CatalogSkill) {
        if (!SkillsClient.HUB_UNINSTALL_AVAILABLE) {
            val removed = InstalledSkills.remove(skill.id)
            if (removed) {
                // 1.36.18 (P0, seed): same block as the hub path.
                runCatching {
                    val prefs = JarvisPreferences(context.applicationContext)
                    prefs.skillsSeedBlockedIds = prefs.skillsSeedBlockedIds + skill.id
                }
                skills = skills.map {
                    if (it.id == skill.id) it.copy(installed = false) else it
                }
                disabledCatalogIds = disabledCatalogIds - skill.id
                status = "✓ '${skill.name}' phone se hata diya. Hub par uninstall ka route abhi nahi hai, " +
                    "isliye hub par install record reh sakta hai — Free plan ka slot hub par bhara dikhega."
            } else {
                status = "'${skill.name}' phone par saved nahi tha — hub par install record ho sakta hai, " +
                    "use hatane ke liye hub uninstall route chahiye (abhi nahi hai)."
            }
            return
        }
        scope.launch {
            uninstallingId = skill.id
            status = "'${skill.name}' uninstall kar raha hoon…"
            cardErrors = cardErrors - skill.id
            try {
                when (val result = skillsClient.uninstallSkill(context.applicationContext, skill.id)) {
                    is SkillsClient.UninstallOutcome.Ok -> {
                        InstalledSkills.remove(skill.id)
                        // 1.36.18 (P0, seed): a deliberate uninstall
                        // blocks the seed from re-installing this
                        // skill on the next sync. The block lifts
                        // only when the user installs it again.
                        runCatching {
                            val prefs = JarvisPreferences(context.applicationContext)
                            prefs.skillsSeedBlockedIds = prefs.skillsSeedBlockedIds + skill.id
                        }
                        skills = skills.map {
                            if (it.id == skill.id) it.copy(installed = false) else it
                        }
                        disabledCatalogIds = disabledCatalogIds - skill.id
                        cardErrors = cardErrors - skill.id
                        status = if (result.deduped) {
                            "✓ '${skill.name}' pehle se uninstalled tha."
                        } else {
                            "✓ '${skill.name}' uninstall ho gaya (hub + phone)."
                        }
                        refreshLocal()
                    }
                    is SkillsClient.UninstallOutcome.Forbidden -> {
                        status = SkillsClient.FORBIDDEN_MESSAGE
                        cardErrors = cardErrors + (skill.id to SkillsClient.FORBIDDEN_MESSAGE)
                    }
                    is SkillsClient.UninstallOutcome.Err -> {
                        status = result.message
                        cardErrors = cardErrors + (skill.id to result.message)
                    }
                }
            } finally {
                uninstallingId = null
            }
        }
    }

    /** 1.30.0 (S5) — local disable/enable toggle for an installed catalog skill. */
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

    // 1.36.9 — one skill card, used by both sections. The whole card
    // is tappable: it opens the full skill detail dialog.
    @Composable
    fun SkillCard(skill: SkillsClient.CatalogSkill) {
        val installing = installingId == skill.id
        val uninstalling = uninstallingId == skill.id
        val disabled = skill.id in disabledCatalogIds
        val cardError = cardErrors[skill.id]
        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF8F0)),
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
                            Color(0xFF5C7A4A)
                        } else {
                            Color(0xFFB85C38)
                        }
                    )
                }
                if (skill.description.isNotBlank()) {
                    Text(
                        text = skill.description,
                        fontSize = 13.sp,
                        color = Color(0xFF5C4A3A)
                    )
                }
                if (skill.category.isNotBlank()) {
                    Text(
                        text = skill.category,
                        fontSize = 12.sp,
                        color = Color(0xFF8A7A70)
                    )
                }
                if (skill.installed) {
                    // 1.30.0 (S10): what to say to invoke it +
                    // what it takes — mirrors the Trained tab's
                    // "Say: ..." line. Shown once the full
                    // manifest is parsed (S3); blank before that.
                    if (skill.trigger.isNotBlank()) {
                        Text(
                            text = "Say: \"${skill.trigger}\"",
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            color = Color(0xFFB85C38)
                        )
                    }
                    val argNames = SkillsClient.argNames(skill)
                    if (argNames.isNotEmpty()) {
                        Text(
                            text = "Args: ${argNames.joinToString(", ")}",
                            fontSize = 12.sp,
                            color = Color(0xFF8A7A70)
                        )
                    }
                    Text(
                        text = when (skill.gate) {
                            "approval" -> "Gate: approval — bhejne se pehle approval card aayega."
                            "confirm" -> "Gate: confirm — pehle dikha kar poochhega."
                            else -> "Gate: none — seedha chalegi (read-only)."
                        },
                        fontSize = 12.sp,
                        color = Color(0xFF8A7A70)
                    )
                    if (skill.allowedTools.isNotEmpty()) {
                        Text(
                            text = "Tools: ${skill.allowedTools.joinToString(", ")}",
                            fontSize = 12.sp,
                            color = Color(0xFF8A7A70)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = if (disabled) "Band hai" else "Installed ✓",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (disabled) Color(0xFF8A7A70) else Color(0xFF5C7A4A)
                        )
                        // 1.31.0 (S6): the installed version is
                        // the persisted manifest's, not the
                        // catalog row's — they differ exactly
                        // when an update is pending.
                        Text(
                            text = "v${installedVersions[skill.id] ?: skill.version}",
                            fontSize = 13.sp,
                            color = Color(0xFF8A7A70)
                        )
                    }
                    // 1.31.0 (S6): update available — the new
                    // version applies ONLY on tap, never alone.
                    val pendingUpdate = updateInfo[skill.id]
                    if (pendingUpdate != null) {
                        Text(
                            text = "Update available — v${pendingUpdate.latestVersion.ifBlank { skill.version }}",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFFB85C38)
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { updateSkill(skill) },
                                enabled = !busy && installingId == null && uninstallingId == null
                            ) {
                                Text(if (installing) "Update ho raha hai…" else "Update")
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { toggleCatalogEnabled(skill, disabled) },
                            enabled = !busy && installingId == null && uninstallingId == null
                        ) {
                            Text(if (disabled) "Chalu karo" else "Band karo")
                        }
                        OutlinedButton(
                            onClick = { uninstall(skill) },
                            enabled = !busy && installingId == null && uninstallingId == null
                        ) {
                            Text(if (uninstalling) "Uninstall ho raha hai…" else "Uninstall")
                        }
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { install(skill) },
                            enabled = !busy && installingId == null && uninstallingId == null
                        ) {
                            Text(if (installing) "Install ho raha hai…" else "Install")
                        }
                    }
                }
                // 1.36.9 — a failed install/uninstall/update is
                // shown HERE, under the button that was tapped, so
                // the user never has to hunt for it in the status
                // line at the top of the list.
                if (!cardError.isNullOrBlank()) {
                    Text(
                        text = cardError,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFFB3261E)
                    )
                }
                Text(
                    text = "Detail ke liye card dabao",
                    fontSize = 11.sp,
                    color = Color(0xFF8A7A70)
                )
            }
        }
    }

    // 1.36.9 — display lists: sections + filter (SkillsTabPolicy).
    val filter = SkillsTabPolicy.Filter(
        query = query,
        category = selectedCategory,
        tier = selectedTier
    )
    val installedShown = SkillsTabPolicy.applyFilter(
        SkillsTabPolicy.installedSection(skills, disabledCatalogIds), filter
    )
    val notInstalledShown = SkillsTabPolicy.applyFilter(
        SkillsTabPolicy.notInstalledSection(skills), filter
    )
    val categories = SkillsTabPolicy.categories(skills)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = "Skills",
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            color = Color(0xFFB85C38)
        )
        Text(
            text = "Hub ki skills library — jo chahiye, install karo. Installed skill hub par record hoti hai.",
            fontSize = 13.sp,
            color = Color(0xFF8A7A70)
        )
        if (planTier.isNotBlank()) {
            Text(
                text = "Aapka plan: ${planTier.replaceFirstChar { it.uppercaseChar() }} · ${skills.size} skills",
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold
            )
        }

        if (busy && !loaded) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CircularProgressIndicator()
                Text(text = "Skills ki list la raha hoon…", fontSize = 13.sp)
            }
        }
        if (status.isNotBlank()) {
            Text(text = status, fontSize = 13.sp, color = Color(0xFF5C4A3A))
        }

        // 1.36.9 — filter: search + category chips + tier chips.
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
            OutlinedButton(
                onClick = { refresh() },
                enabled = !busy && installingId == null && uninstallingId == null
            ) { Text("Dobara lao") }
            if (SkillsTabPolicy.isActive(filter)) {
                OutlinedButton(
                    onClick = { query = ""; selectedCategory = ""; selectedTier = "" }
                ) { Text("Filter hatao") }
            }
        }

        if (loaded && skills.isEmpty() && !busy) {
            Text(
                text = "Abhi koi skill nahi dikhi — pairing ya network check karke 'Dobara lao' dabao.",
                fontSize = 13.sp,
                color = Color(0xFF8A7A70)
            )
        }

        // 1.36.9 — SECTION: Installed (most useful on top — these
        // are the skills the user already chose).
        Text(
            text = "Installed ✓ (${installedShown.size})",
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            color = Color(0xFFB85C38)
        )
        if (loaded && installedShown.isEmpty()) {
            Text(
                text = if (SkillsTabPolicy.isActive(filter)) {
                    "Is section me kuch nahi mila — filter badlo."
                } else {
                    "Abhi koi skill installed nahi — neeche se install karo."
                },
                fontSize = 13.sp,
                color = Color(0xFF8A7A70)
            )
        }
        for (skill in installedShown) {
            SkillCard(skill)
        }

        // 1.36.9 — SECTION: Not installed.
        Text(
            text = "Not installed (${notInstalledShown.size})",
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            color = Color(0xFFB85C38)
        )
        if (loaded && notInstalledShown.isEmpty()) {
            Text(
                text = if (SkillsTabPolicy.isActive(filter)) {
                    "Is section me kuch nahi mila — filter badlo."
                } else {
                    "Sabhi skills installed hain."
                },
                fontSize = 13.sp,
                color = Color(0xFF8A7A70)
            )
        }
        for (skill in notInstalledShown) {
            SkillCard(skill)
        }

        // 1.30.0 (S5) — the phone's OWN learned skills, same store as
        // the "Learned Skills" card on the Memory & Logs tab (3): one
        // list seen from two tabs. Same enable/delete controls here,
        // so the two lists can never drift apart again. (The other
        // side's header points back here via onOpenSkillsTab.)
        Text(
            text = "Phone par seekhi hui skills",
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            color = Color(0xFFB85C38)
        )
        Text(
            text = "Ye skills sirf is phone par rehti hain — kahin upload nahi hoti. " +
                "Yehi list Memory & Logs tab me bhi hai — dono jagah se band/delete kar sakte ho.",
            fontSize = 12.sp,
            color = Color(0xFF8A7A70)
        )
        if (localSkills.isEmpty()) {
            Text(
                text = "Abhi koi skill seekhi nahi — koi kaam dobara karne par Jarvis use seekh lega.",
                fontSize = 13.sp,
                color = Color(0xFF8A7A70)
            )
        }
        for (local in localSkills) {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF8F0)),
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
                            color = Color(0xFFB85C38)
                        )
                        if (local.origin == "self_extended") {
                            Text(
                                text = "Jarvis ne khud joda",
                                fontSize = 11.sp,
                                color = Color(0xFF2E7D5B)
                            )
                        }
                        Text(
                            text = "Used ${local.useCount} times",
                            fontSize = 11.sp,
                            color = Color(0xFF8A7A70)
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
                        Icon(Icons.Default.Delete, contentDescription = "Delete", tint = Color(0xFFFF5252))
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
    }

    // 1.36.9 — full skill detail dialog: EVERYTHING inside the skill.
    // Tap any card to open it. The catalog rows already carry the full
    // manifest, so this is UI work only — no new network call.
    val detail = detailSkill
    if (detail != null) {
        val detailDisabled = detail.id in disabledCatalogIds
        val detailInstalling = installingId == detail.id
        val detailUninstalling = uninstallingId == detail.id
        val detailError = cardErrors[detail.id]
        AlertDialog(
            onDismissRequest = { detailSkill = null },
            title = { Text(detail.name, fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "${detail.tier.replaceFirstChar { it.uppercaseChar() }} · ${detail.category} · v${installedVersions[detail.id] ?: detail.version}",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFFB85C38)
                    )
                    if (detail.description.isNotBlank()) {
                        Text(text = detail.description, fontSize = 13.sp, color = Color(0xFF5C4A3A))
                    }
                    Text(
                        text = if (detail.installed) {
                            if (detailDisabled) "Status: Installed, band hai" else "Status: Installed ✓"
                        } else {
                            "Status: Not installed"
                        },
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (detail.installed && !detailDisabled) Color(0xFF5C7A4A) else Color(0xFF5C4A3A)
                    )
                    if (detail.trigger.isNotBlank()) {
                        Text(
                            text = "Say: \"${detail.trigger}\"",
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            color = Color(0xFFB85C38)
                        )
                    }
                    if (detail.instructions.isNotBlank()) {
                        Text(text = "Kya karta hai:", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        Text(text = detail.instructions, fontSize = 13.sp, color = Color(0xFF5C4A3A))
                    }
                    if (detail.allowedTools.isNotEmpty()) {
                        Text(text = "Tools:", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        Text(
                            text = detail.allowedTools.joinToString(", "),
                            fontSize = 13.sp,
                            color = Color(0xFF5C4A3A)
                        )
                    }
                    if (detail.steps.isNotEmpty()) {
                        Text(text = "Steps:", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        Text(
                            text = detail.steps.joinToString(" → "),
                            fontSize = 13.sp,
                            color = Color(0xFF5C4A3A)
                        )
                    }
                    Text(
                        text = when (detail.gate) {
                            "approval" -> "Gate: approval — bhejne se pehle approval card aayega."
                            "confirm" -> "Gate: confirm — pehle dikha kar poochhega."
                            else -> "Gate: none — seedha chalegi (read-only)."
                        },
                        fontSize = 13.sp,
                        color = Color(0xFF8A7A70)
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
                                color = Color(0xFF5C4A3A)
                            )
                        }
                    }
                    val pendingUpdate = updateInfo[detail.id]
                    if (pendingUpdate != null) {
                        Text(
                            text = "Update available — v${pendingUpdate.latestVersion.ifBlank { detail.version }}",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFFB85C38)
                        )
                    }
                    if (!detailError.isNullOrBlank()) {
                        Text(
                            text = detailError,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFFB3261E)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (detail.installed) {
                            if (pendingUpdate != null) {
                                Button(
                                    onClick = { detailSkill = null; updateSkill(detail) },
                                    enabled = !busy && installingId == null && uninstallingId == null
                                ) {
                                    Text(if (detailInstalling) "Update ho raha hai…" else "Update")
                                }
                            }
                            OutlinedButton(
                                onClick = { detailSkill = null; toggleCatalogEnabled(detail, detailDisabled) },
                                enabled = !busy && installingId == null && uninstallingId == null
                            ) {
                                Text(if (detailDisabled) "Chalu karo" else "Band karo")
                            }
                            OutlinedButton(
                                onClick = { detailSkill = null; uninstall(detail) },
                                enabled = !busy && installingId == null && uninstallingId == null
                            ) {
                                Text(if (detailUninstalling) "Uninstall ho raha hai…" else "Uninstall")
                            }
                        } else {
                            Button(
                                onClick = { detailSkill = null; install(detail) },
                                enabled = !busy && installingId == null && uninstallingId == null
                            ) {
                                Text(if (detailInstalling) "Install ho raha hai…" else "Install")
                            }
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
