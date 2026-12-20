package com.jarvis.autonomous.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * 1.30.0 (S1/S4) — the installed CATALOG skills, as the planner
 * consumes them.
 *
 * This is the contract the parent's planner work (S2 prompt
 * injection) reads: [InstalledSkill] is exactly what the planner
 * needs to know about an installed skill — its id, name, trigger
 * phrase, description, the instruction playbook, the tools it may
 * use, and the gate it must clear before running. Nothing else.
 *
 * Source of truth: the manifests [SkillsClient.syncInstalled] pulls
 * from GET /api/skills/catalog (the list endpoint already returns
 * every row with its FULL manifest) and persists in the JarvisStore
 * section [JarvisStore.SEC_INSTALLED_SKILLS] — with a
 * SharedPreferences fallback when the Store is not migrated yet
 * (same dual-path pattern as LearnedRoutineStore). Storage is
 * LOCAL only: manifests never leave the phone from here.
 *
 * Failure posture (fail-closed, never crash): 2.4.4 G5 — ajnabee/
 * fail skill ka gate sabse sakht ("approval") aur [isEnabled]
 * false hai; purana gate-"none"/enabled-true fail-open band.
 * Asal skill ka likha gate waisa hi rehta hai (explicit "none"
 * bhi), snapshot wahi gate deta hai jise engine enforce karta
 * hai. A sync that fails leaves the last good local copy in
 * place; the planner keeps working offline on stale manifests
 * rather than on nothing.
 *
 * Lifecycle: [persist] replaces the whole list on a sync (an
 * installed skill the hub no longer lists disappears locally —
 * that IS the downgrade/removed signal); [persistOne] upserts one
 * skill right after a seed install so the snapshot includes it
 * without waiting for a sync; [setEnabled] is the ONLY user
 * control (zero-install: no uninstall UI).
 *
 * Threading: reads/writes go through the Store lock (setSection) or
 * a single SharedPreferences apply; callers may call from any
 * thread. [init] must be called once with an application context
 * (MainActivity / FGS start) before the no-arg reads return data;
 * before that they return the empty defaults above.
 */
data class InstalledSkill(
    val id: String,
    val name: String,
    val trigger: String,
    val description: String,
    val instructions: String,
    val allowedTools: List<String>,
    val gate: String,
    /** The persisted manifest version — the version actually installed, not the catalog's. */
    val version: String = "1.0.0",
    /**
     * 1.31.0 (S6) field, legacy since Samajhdar P7: sync now
     * auto-applies a newer catalog manifest, so a fresh sync
     * never sets this. Kept for stored-JSON compatibility — an
     * old snapshot may still carry it until the next sync.
     */
    val updateAvailable: Boolean = false,
    /** The newer catalog version seen at the last sync ("" when no update is pending). */
    val latestVersion: String = "",
    /**
     * 1.36.16 (Audit 1 D1 / Audit 3 S3-2): the manifest step ACTION
     * names in order (e.g. ["follow-skill-instructions"]). The
     * stored form already persisted them (storedSkillToJson /
     * storedSkillFromJson) but snapshot() dropped them, so the
     * runtime view of a skill had no steps to run — the generic
     * executor (SkillStepExecutor) reads them from here.
     */
    val steps: List<String> = emptyList(),
    /** Catalog tier ("free"/"pro"/…) — downgrade detection + tab display. */
    val tier: String = "free",
    /** Catalog category — tab display when the hub list is unreachable. */
    val category: String = ""
)


/**
 * 2.4.4 G5 pure faisla: skill gate/enabled fail-closed.
 * Ajnabi skill (known=false) ya khaali/garbage gate =
 * "approval" (sabse sakht) — purana "none" fail-open tha,
 * aur gateForSkill caller-dead tha isliye hata diya; asal
 * enforcement engine snapshot().gate par karta hai, aur
 * snapshot gate yahi se guzarta hai. Explicit "none" asal
 * skill par waisa hi (maujooda sahi skill nahi tootta).
 */
internal object SkillGate244 {
    fun faisla(storedGate: String?, known: Boolean): String {
        if (!known) return "approval"
        return when (storedGate?.trim()?.lowercase()) {
            "none", "confirm", "approval" ->
                storedGate.trim().lowercase()
            else -> "approval"
        }
    }

    fun enabledFaisla(known: Boolean, storedEnabled: Boolean?): Boolean =
        known && storedEnabled == true
}

object InstalledSkills {

    /** One stored entry: the full catalog skill + its local toggle. */
    internal data class StoredInstalledSkill(
        val skill: SkillsClient.CatalogSkill,
        val enabled: Boolean,
        /** Legacy pending-update flag (pre-P7 snapshots only; sync auto-applies now). */
        val updateAvailable: Boolean = false,
        /** The newer catalog version the update would bring ("" when none pending). */
        val latestVersion: String = ""
    )

    @Volatile
    private var appContext: Context? = null

    /** Call once at app / FGS start with an application context. Idempotent. */
    fun init(context: Context) {
        if (appContext == null) {
            appContext = context.applicationContext
        }
    }

    /** Test-only: drop the stored context so a test can re-init. Production never calls this. */
    internal fun resetForTests() {
        appContext = null
    }

    /**
     * The installed skills, in hub order. Empty when nothing has
     * been synced yet (or init was never called) — never null, never
     * a throw. The planner (S2) feeds this straight into its prompt.
     * Includes locally DISABLED skills: the planner must check
     * [isEnabled] before offering one — a disabled skill is stored,
     * not hidden, so the UI can show its state.
     */
    fun snapshot(): List<InstalledSkill> = runCatching {
        loadStored().first.map { stored ->
            val s = stored.skill
            InstalledSkill(
                id = s.id,
                name = s.name,
                trigger = s.trigger,
                description = s.description,
                instructions = s.instructions,
                allowedTools = s.allowedTools,
                gate = SkillGate244.faisla(s.gate, known = true),
                version = s.version,
                updateAvailable = stored.updateAvailable,
                latestVersion = stored.latestVersion,
                // 1.36.16 (D1/S3-2): the stored form already had
                // the steps — snapshot() dropped them. Copy them
                // so the generic executor can run the skill.
                steps = s.steps,
                tier = s.tier,
                category = s.category
            )
        }
    }.getOrDefault(emptyList())

    /** 1.31.0 (S6): true when the last sync saw a newer catalog version for this skill. */
    fun isUpdateAvailable(skillId: String): Boolean = runCatching {
        loadStored().first.firstOrNull { it.skill.id == skillId }?.updateAvailable ?: false
    }.getOrDefault(false)

    /** 1.31.0 (S6): the newer catalog version, or "" when no update is pending. */
    fun latestVersionFor(skillId: String): String = runCatching {
        loadStored().first.firstOrNull { it.skill.id == skillId }?.latestVersion ?: ""
    }.getOrDefault("")

    // 2.4.4 G5: gateForSkill hata diya — main me asal caller
    // 0 tha (caller-dead), aur ajnabee par "none" fail-open
    // tha. Gate snapshot().gate se aata hai (SkillGate244
    // fail-closed), engine wahi enforce karta hai.

    /** Local disable toggle. 2.4.4 G5 fail-closed: ajnabee
     * skill / store-fail = false (purana true fail-open band).
     * Asal caller snapshot ke id hi dete hain, wo nahi tootte. */
    fun isEnabled(skillId: String): Boolean = runCatching {
        val stored = loadStored().first
            .firstOrNull { it.skill.id == skillId }
        SkillGate244.enabledFaisla(stored != null, stored?.enabled)
    }.getOrDefault(false)

    /** Local disable/enable for one installed skill. No-op when unknown. */
    fun setEnabled(skillId: String, enabled: Boolean) {
        runCatching {
            val (stored, syncedAtMs) = loadStored()
            val idx = stored.indexOfFirst { it.skill.id == skillId }
            if (idx < 0) return
            val updated = stored.toMutableList()
            updated[idx] = updated[idx].copy(enabled = enabled)
            saveStored(updated, syncedAtMs)
        }
    }

    /**
     * 1.30.0 (S5) — local-only uninstall: drops the skill from the
     * persisted list. Returns true when an entry was actually
     * removed. This does NOT touch the hub — no uninstall route
     * exists there yet — so the hub's install row (and a Free plan's
     * burned slot) survives; the UI must say so honestly.
     */
    fun remove(skillId: String): Boolean = runCatching {
        val (stored, syncedAtMs) = loadStored()
        if (stored.none { it.skill.id == skillId }) return false
        saveStored(stored.filterNot { it.skill.id == skillId }, syncedAtMs)
        true
    }.getOrDefault(false)

    /** Epoch ms of the last successful sync, or 0 when never synced. */
    fun syncedAtMs(): Long = runCatching { loadStored().second }.getOrDefault(0L)

    /** Result of one sync merge (zero-install A1/A2). */
    internal data class MergeResult(
        val stored: List<StoredInstalledSkill>,
        /** Ids whose newer catalog manifest was auto-applied. */
        val updatedIds: List<String>,
        /** Ids present before, absent from the new catalog list. */
        val droppedIds: List<String>,
        /** Dropped ids that were disabled (preserve across re-upgrade). */
        val droppedDisabledIds: List<String>
    )

    /**
     * Zero-install merge (pure, JVM test seam): the catalog list
     * is authoritative. A newer catalog version AUTO-APPLIES
     * (manifest replaced, enabled preserved, update flag
     * cleared); a catalog version OLDER than the local one never
     * downgrades the local manifest (no-downgrade guard — hub
     * rollback is a re-edit with a bumped version). A skill
     * absent from the list drops locally (downgrade / removed /
     * hub-disabled); a reappearing skill restores, honouring
     * [preservedDisabledIds] so a disabled skill dropped by a
     * downgrade is still disabled after re-upgrade.
     * EXCEPTION (samajhdar P5, kept at rebase): locally learned
     * skills (id prefix `browser-flow-` / category
     * `local-learned`) are never listed by the hub, so a sync
     * must not erase or report them dropped.
     */
    internal fun mergeForSync(
        previous: List<StoredInstalledSkill>,
        catalogInstalled: List<SkillsClient.CatalogSkill>,
        preservedDisabledIds: Set<String> = emptySet()
    ): MergeResult {
        val previousById = previous.associateBy { it.skill.id }
        val updated = ArrayList<String>()
        val stored = catalogInstalled.map { skill ->
            val prev = previousById[skill.id]
            val enabled = prev?.enabled ?: (skill.id !in preservedDisabledIds)
            when {
                prev != null && SkillsClient.isNewerVersion(skill.version, prev.skill.version) -> {
                    updated += skill.id
                    StoredInstalledSkill(skill, enabled)
                }
                prev != null && SkillsClient.isNewerVersion(prev.skill.version, skill.version) ->
                    // No-downgrade guard: keep the newer local manifest.
                    StoredInstalledSkill(prev.skill, enabled)
                else -> StoredInstalledSkill(skill, enabled)
            }
        }
        val newIds = catalogInstalled.map { it.id }.toSet()
        val localLearned = previous.filter {
            it.skill.id !in newIds &&
                (it.skill.id.startsWith("browser-flow-") ||
                    it.skill.category == "local-learned")
        }
        val localLearnedIds = localLearned.map { it.skill.id }.toSet()
        val dropped = previous.filter {
            it.skill.id !in newIds && it.skill.id !in localLearnedIds
        }
        return MergeResult(
            stored = stored + localLearned,
            updatedIds = updated.sorted(),
            droppedIds = dropped.map { it.skill.id }.sorted(),
            droppedDisabledIds = dropped.filter { !it.enabled }.map { it.skill.id }.sorted()
        )
    }

    /**
     * Replace the whole installed list with a fresh sync result
     * (zero-install: auto-update applied here, flag always
     * cleared — the updateAvailable/latestVersion fields remain
     * only for backward-compatible reads of old snapshots).
     * Returns the merge result so the caller can report
     * updated/dropped honestly.
     */
    internal fun persist(
        context: Context,
        skills: List<SkillsClient.CatalogSkill>,
        syncedAtMs: Long
    ): MergeResult {
        init(context)
        val prefs = runCatching { JarvisPreferences(context) }.getOrNull()
        val preservedDisabled = runCatching {
            prefs?.skillsDisabledDroppedIds ?: emptySet()
        }.getOrDefault(emptySet())
        val (previous, _) = loadStored()
        val result = mergeForSync(previous, skills, preservedDisabled)
        runCatching {
            saveStored(result.stored, syncedAtMs)
            // Disabled state of dropped skills survives until they
            // reappear; reappearing ids leave the preserved set.
            val stillPreserved = (preservedDisabled - skills.map { it.id }.toSet()) +
                result.droppedDisabledIds.toSet()
            prefs?.skillsDisabledDroppedIds = stillPreserved
        }
        return result
    }

    /**
     * Upsert ONE skill right after a successful install, so the
     * snapshot includes it without waiting for the next sync. The
     * `enabled` flag of a re-installed skill is preserved.
     *
     * Zero-install: an install IS the update — the new manifest
     * replaces the old one and any pending update flag is
     * cleared, with the same no-downgrade guard as [mergeForSync].
     */
    internal fun persistOne(context: Context, skill: SkillsClient.CatalogSkill) {
        init(context)
        runCatching {
            val (stored, syncedAtMs) = loadStored()
            val prev = stored.firstOrNull { it.skill.id == skill.id }
            val enabled = prev?.enabled ?: true
            val effective = if (prev != null &&
                SkillsClient.isNewerVersion(prev.skill.version, skill.version)
            ) prev.skill else skill
            val updated = stored.filterNot { it.skill.id == skill.id }.toMutableList()
            updated.add(StoredInstalledSkill(effective, enabled))
            saveStored(updated, if (syncedAtMs > 0) syncedAtMs else System.currentTimeMillis())
        }
    }

    // ------------------------------------------------------------------
    // Storage: JarvisStore section when migrated, else prefs fallback
    // ------------------------------------------------------------------

    private fun loadStored(): Pair<List<StoredInstalledSkill>, Long> {
        val ctx = appContext ?: return emptyList<StoredInstalledSkill>() to 0L
        return runCatching {
            if (JarvisStore.isMigrated()) {
                val section = JarvisStore.getSection(JarvisStore.SEC_INSTALLED_SKILLS) as? JSONObject
                parseSectionJson(section)
            } else {
                val raw = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getString(KEY_JSON, null) ?: return emptyList<StoredInstalledSkill>() to 0L
                parseSectionJson(runCatching { JSONObject(raw) }.getOrNull())
            }
        }.getOrDefault(emptyList<StoredInstalledSkill>() to 0L)
    }

    private fun saveStored(stored: List<StoredInstalledSkill>, syncedAtMs: Long): Boolean {
        val ctx = appContext ?: return false
        return runCatching {
            val json = sectionJson(stored, syncedAtMs)
            if (JarvisStore.isMigrated()) {
                JarvisStore.setSection(JarvisStore.SEC_INSTALLED_SKILLS, json)
            } else {
                ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit().putString(KEY_JSON, json.toString()).apply()
                true
            }
        }.getOrDefault(false)
    }

    // ------------------------------------------------------------------
    // Pure JSON seam (JVM unit test seam — no Android, no Store)
    // ------------------------------------------------------------------

    /** Build the section JSON for a stored list. */
    internal fun sectionJson(stored: List<StoredInstalledSkill>, syncedAtMs: Long): JSONObject {
        val arr = JSONArray()
        for (entry in stored) arr.put(storedSkillToJson(entry))
        return JSONObject().put("syncedAtMs", syncedAtMs).put("skills", arr)
    }

    /** Parse a section JSON back. Unknown/malformed rows are skipped, never fatal. */
    internal fun parseSectionJson(section: JSONObject?): Pair<List<StoredInstalledSkill>, Long> {
        if (section == null) return emptyList<StoredInstalledSkill>() to 0L
        val syncedAtMs = section.optLong("syncedAtMs", 0L)
        val arr = section.optJSONArray("skills") ?: return emptyList<StoredInstalledSkill>() to syncedAtMs
        val out = ArrayList<StoredInstalledSkill>()
        for (i in 0 until arr.length()) {
            storedSkillFromJson(arr.optJSONObject(i))?.let { out.add(it) }
        }
        return out to syncedAtMs
    }

    private fun storedSkillToJson(entry: StoredInstalledSkill): JSONObject {
        val s = entry.skill
        val obj = JSONObject()
        obj.put("id", s.id)
        obj.put("name", s.name)
        obj.put("description", s.description)
        obj.put("category", s.category)
        obj.put("tier", s.tier)
        obj.put("installed", true)
        obj.put("trigger", s.trigger)
        obj.put("instructions", s.instructions)
        val toolsArr = JSONArray()
        for (tool in s.allowedTools) toolsArr.put(tool)
        obj.put("allowedTools", toolsArr)
        val stepsArr = JSONArray()
        for (step in s.steps) stepsArr.put(step)
        obj.put("steps", stepsArr)
        obj.put("gate", s.gate)
        obj.put("argsJson", s.argsJson)
        obj.put("version", s.version)
        obj.put("enabled", entry.enabled)
        // 1.31.0 (S6): pending-update flag + the newer catalog version.
        obj.put("updateAvailable", entry.updateAvailable)
        obj.put("latestVersion", entry.latestVersion)
        return obj
    }

    private fun storedSkillFromJson(obj: JSONObject?): StoredInstalledSkill? {
        if (obj == null) return null
        val id = obj.optString("id", "")
        if (id.isBlank()) return null
        val allowedTools = ArrayList<String>()
        val toolsArr = obj.optJSONArray("allowedTools")
        if (toolsArr != null) {
            for (i in 0 until toolsArr.length()) {
                val tool = toolsArr.optString(i, "")
                if (tool.isNotBlank()) allowedTools.add(tool)
            }
        }
        val steps = ArrayList<String>()
        val stepsArr = obj.optJSONArray("steps")
        if (stepsArr != null) {
            for (i in 0 until stepsArr.length()) {
                val step = stepsArr.optString(i, "")
                if (step.isNotBlank()) steps.add(step)
            }
        }
        val skill = SkillsClient.CatalogSkill(
            id = id,
            name = obj.optString("name", ""),
            description = obj.optString("description", ""),
            category = obj.optString("category", ""),
            tier = obj.optString("tier", "free").ifBlank { "free" },
            installed = true,
            trigger = obj.optString("trigger", ""),
            instructions = obj.optString("instructions", ""),
            allowedTools = allowedTools,
            steps = steps,
            // 2.4.4 G5: raw gate rakho — khaali/garbage ko
            // normalizeGate "none" bana deta tha (fail-open);
            // snapshot me SkillGate244 use approval karega.
            gate = obj.optString("gate", ""),
            argsJson = obj.optString("argsJson", ""),
            version = obj.optString("version", "1.0.0").ifBlank { "1.0.0" }
        )
        return StoredInstalledSkill(
            skill,
            obj.optBoolean("enabled", true),
            updateAvailable = obj.optBoolean("updateAvailable", false),
            latestVersion = obj.optString("latestVersion", "")
        )
    }

    private const val PREFS_NAME = "jarvis_installed_skills"
    private const val KEY_JSON = "installed_skills_json_v1"
}
