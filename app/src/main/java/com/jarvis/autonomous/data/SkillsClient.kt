package com.jarvis.autonomous.data

import android.content.Context
import android.util.Base64
import com.jarvis.autonomous.agent.SkillStepExecutor
import java.security.SecureRandom
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

/**
 * SkillsClient (1.21.0-PRO) — the phone's client for the hub's
 * skills-library catalog routes (hub v22, migration 0018, live).
 *
 * Auth mirrors CronJobClient / MemoryClient: device-signed headers
 * x-device-id / x-nonce / x-ts / x-signature over the canonical
 * `device_id\nnonce\nts\npayloadRaw`. The catalog routes use FROZEN
 * payload strings (hub.ts):
 * - GET /api/skills/catalog?tenant_id=<id> signs `catalog:<tenant_id>`
 * - POST /api/skills/catalog/install signs
 *   `catalog-install:<tenant_id>:<skill_id>`
 *
 * The phone does NOT store its tenant id at pairing time (before
 * 1.21.0 it was never persisted). The catalog GET sends an empty
 * tenant_id and the server resolves it from the paired device (same
 * as /api/memory/list and /api/billing/cron-jobs). The install route
 * REQUIRES a non-empty tenant_id in the body (hub 400s otherwise),
 * so install resolves it first via [ensureTenantId]: the stored
 * value (JarvisPreferences.pairingTenantId, saved at pairing from
 * 1.21.0 on), else one idempotent /api/pairing/auto call (the hub
 * comment says re-pairing an already-paired device upserts, no cap
 * hit) using the stored licence key + device id — then it is stored
 * so later opens need no network call for it.
 *
 * The install result is reported honestly: tier 403 and cap 403 are
 * surfaced verbatim (never a fake success), and an idempotent repeat
 * is "already installed" (deduped:true), not an error. No new
 * permission, no secret on the phone (device-signed only).
 *
 * 1.30.0 (S1/S3/S4): the catalog list already returns FULL manifests
 * (nested `manifest` per row) — [CatalogSkill] now parses them whole
 * (instructions, allowed_tools, steps, gate, trigger, args, version)
 * instead of dropping them, and [syncInstalled] persists the
 * installed manifests locally (JarvisStore SEC_INSTALLED_SKILLS via
 * [InstalledSkills]) after install + on FGS start, so the planner
 * can read them offline. Hub uninstall does NOT exist yet — see
 * [HUB_UNINSTALL_AVAILABLE].
 */
object SkillsClient {

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(25, TimeUnit.SECONDS)
        .build()

    /**
     * One catalog row. The hub list endpoint returns each row with
     * its FULL manifest nested under `manifest` (hub
     * listCatalogSkills, skills-catalog.ts) — name, description,
     * version, trigger, steps, allowed_tools, instructions, args
     * and gate. 1.30.0 (S3): all of those are parsed here now; before
     * 1.30.0 only the six flat fields below survived and the rest was
     * silently dropped at parse time, so an installed skill could
     * never be shown or run from its manifest.
     *
     * `argsJson` is the raw `args` JSON-schema object as a string
     * ("" when the manifest carries none) — kept as text so this
     * data class stays free of org.json in its equals/hashCode.
     * `gate` is normalised to "none" | "confirm" | "approval"
     * (2.4.4: khaali/garbage "approval" fail-closed — see
     * [normalizeGate]; explicit "none" hi none hai).
     * `steps` holds the step ACTION names in order
     * (e.g. ["follow-skill-instructions"]).
     */
    data class CatalogSkill(
        val id: String,
        val name: String,
        val description: String,
        val category: String,
        val tier: String,
        val installed: Boolean,
        val trigger: String = "",
        val instructions: String = "",
        val allowedTools: List<String> = emptyList(),
        val steps: List<String> = emptyList(),
        val gate: String = "approval",
        val argsJson: String = "",
        val version: String = "1.0.0"
    )

    data class CatalogResult(
        val skills: List<CatalogSkill>,
        val planTier: String,
        val count: Int
    )

    sealed interface CatalogOutcome {
        data class Ok(val result: CatalogResult) : CatalogOutcome
        data class Err(val message: String) : CatalogOutcome
    }

    sealed interface InstallOutcome {
        data class Ok(val deduped: Boolean, val skill: CatalogSkill) : InstallOutcome
        data class TierRequired(val requiredTier: String, val planTier: String) : InstallOutcome
        data class CapReached(val planTier: String, val installed: Int, val cap: Int) : InstallOutcome
        /**
         * 1.36.9 — hub 403 `forbidden`: the tenant id sent in the body
         * does not match the tenant the hub resolves for this device
         * (stale stored pairingTenantId after a server-side rebind —
         * the device row was rebound to the real tenant while the
         * phone still holds the pairing-time derived label). Retryable
         * after a tenant refresh; never a fake success.
         */
        data object Forbidden : InstallOutcome
        /** Zero-install: hub 429 — typed, retryable, never "Fail: rate_limited". */
        data object RateLimited : InstallOutcome
        data class Err(val message: String) : InstallOutcome
    }

    /**
     * 1.36.9 — the user-facing line for a Forbidden install/uninstall.
     * Plain Hinglish, actionable: the fix is a re-pair (Pairing card),
     * after which the stored tenant is fresh and the install goes
     * through. Never "Fail: forbidden".
     */
    const val FORBIDDEN_MESSAGE =
        "Tenant badal gaya hai — Pairing card se dobara pair karo, phir skills automatic aa jayengi."

    // ---- Pure helpers (JVM unit test seam — no Android, no network) ----

    /** Frozen payload for GET /api/skills/catalog (hub.ts). */
    fun catalogPayloadRaw(tenantId: String): String = "catalog:$tenantId"

    /** Frozen payload for POST /api/skills/catalog/install (hub.ts). */
    fun installPayloadRaw(tenantId: String, skillId: String): String =
        "catalog-install:$tenantId:$skillId"

    /** Frozen payload for POST /api/skills/catalog/install-all (zero-install bulk). */
    fun installAllPayloadRaw(tenantId: String): String =
        "catalog-install-all:$tenantId"

    /** Gate values the hub may send (skills-catalog.ts
     *  SkillGate). 2.4.4 jad fix: garbage/khaali gate
     *  "none" fail-open tha — ab raw gate SkillGate244
     *  faisle tak jata hai aur approval banta hai;
     *  explicit none/confirm/approval waisa hi. Asal
     *  caller parseCatalogSkill (catalog/install) hai,
     *  wahan se snapshot/UI/engine sab approval dekhenge. */
    fun normalizeGate(raw: String): String =
        SkillGate244.faisla(raw, known = true)

    /**
     * The `args` schema's top-level property names, sorted — what
     * the Skills UI shows as "Args: action, query, …". Sorted (not
     * schema order) because org.json does not preserve key order.
     * Empty when the skill carries no args schema.
     */
    fun argNames(skill: CatalogSkill): List<String> {
        if (skill.argsJson.isBlank()) return emptyList()
        return runCatching {
            val args = JSONObject(skill.argsJson)
            val props = args.optJSONObject("properties") ?: return emptyList()
            val names = ArrayList<String>()
            val keys = props.keys()
            while (keys.hasNext()) names.add(keys.next())
            names.sorted()
        }.getOrDefault(emptyList())
    }

    /**
     * 1.36.9 — one arg of a skill's `args` schema: name, JSON type,
     * and the enum values when the schema lists them. What the skill
     * detail dialog shows ("action: string — search, draft, send,
     * summarize"). Sorted by name (org.json does not preserve key
     * order). Pure, no network, never throws.
     */
    data class SkillArgDetail(
        val name: String,
        val type: String,
        val enumValues: List<String> = emptyList()
    )

    fun argDetails(skill: CatalogSkill): List<SkillArgDetail> {
        if (skill.argsJson.isBlank()) return emptyList()
        return runCatching {
            val args = JSONObject(skill.argsJson)
            val props = args.optJSONObject("properties") ?: return emptyList()
            val out = ArrayList<SkillArgDetail>()
            val keys = props.keys()
            while (keys.hasNext()) {
                val name = keys.next()
                val prop = props.optJSONObject(name) ?: continue
                val type = prop.optString("type", "").ifBlank { "string" }
                val enumArr = prop.optJSONArray("enum")
                val enums = ArrayList<String>()
                if (enumArr != null) {
                    for (i in 0 until enumArr.length()) {
                        val v = enumArr.optString(i, "")
                        if (v.isNotBlank()) enums.add(v)
                    }
                }
                out.add(SkillArgDetail(name, type, enums))
            }
            out.sortedBy { it.name }
        }.getOrDefault(emptyList())
    }

    /**
     * 1.31.0 (S6) — compare two version strings, numeric per
     * segment: negative when [a] < [b], 0 when equal, positive
     * when [a] > [b]. Tolerant by design: a leading "v" is
     * stripped, missing segments count as 0 ("1.0" == "1.0.0"),
     * numeric segments compare numerically ("1.10.0" > "1.9.0"),
     * a numeric segment beats a non-numeric one ("1.0.0" >
     * "1.0.0-beta"), two non-numeric segments compare
     * lexicographically, and a blank version reads as "0".
     * Never throws.
     */
    fun compareVersions(a: String, b: String): Int {
        fun segments(raw: String): List<String> {
            val cleaned = raw.trim().removePrefix("v").removePrefix("V").ifBlank { "0" }
            return cleaned.split(Regex("[.\\-]")).map { it.trim() }.filter { it.isNotEmpty() }
        }
        val left = segments(a)
        val right = segments(b)
        val size = maxOf(left.size, right.size)
        for (i in 0 until size) {
            val l = left.getOrElse(i) { "0" }
            val r = right.getOrElse(i) { "0" }
            if (l == r) continue
            val lNum = l.toLongOrNull()
            val rNum = r.toLongOrNull()
            if (lNum != null && rNum != null) return lNum.compareTo(rNum)
            // A release segment beats a pre-release label.
            if (lNum != null) return 1
            if (rNum != null) return -1
            return l.compareTo(r)
        }
        return 0
    }

    /** True when the catalog version is strictly newer than the installed one. */
    fun isNewerVersion(catalogVersion: String, installedVersion: String): Boolean =
        compareVersions(catalogVersion, installedVersion) > 0

    /**
     * 1.31.0 (S6) — which installed skills have an update in the
     * catalog: skill id -> true, for every installed skill whose
     * catalog version is newer than its persisted version. A
     * skill with no persisted entry (never synced — a fresh
     * install, not an update) is NOT flagged. Pure, no network.
     */
    fun computeUpdateAvailable(
        installed: List<InstalledSkill>,
        catalog: List<CatalogSkill>
    ): Map<String, Boolean> {
        val catalogById = catalog.associateBy { it.id }
        val out = HashMap<String, Boolean>()
        for (skill in installed) {
            val catalogSkill = catalogById[skill.id] ?: continue
            if (isNewerVersion(catalogSkill.version, skill.version)) {
                out[skill.id] = true
            }
        }
        return out
    }

    /**
     * Parse one catalog row (list endpoint) or one `skill` object
     * (install endpoint) into a [CatalogSkill], reading the full
     * manifest when present. Manifest fields live under the nested
     * `manifest` object; a flat row (old shape / defensive) is also
     * accepted. Tolerates missing fields throughout.
     */
    fun parseCatalogSkill(row: JSONObject, installedFallback: Boolean = false): CatalogSkill? {
        val id = row.optString("id", "")
        if (id.isBlank()) return null
        val manifest = row.optJSONObject("manifest")
        // Manifest-first, row-flat as fallback (name/description/
        // category/tier also ride top-level on the list rows).
        fun str(vararg keys: String): String {
            for (key in keys) {
                val fromManifest = manifest?.optString(key, "") ?: ""
                if (fromManifest.isNotBlank()) return fromManifest
                val fromRow = row.optString(key, "")
                if (fromRow.isNotBlank()) return fromRow
            }
            return ""
        }
        val allowedTools = ArrayList<String>()
        val toolsArr = manifest?.optJSONArray("allowed_tools")
            ?: row.optJSONArray("allowed_tools")
        if (toolsArr != null) {
            for (i in 0 until toolsArr.length()) {
                val tool = toolsArr.optString(i, "")
                if (tool.isNotBlank()) allowedTools.add(tool)
            }
        }
        val steps = ArrayList<String>()
        val stepsArr = manifest?.optJSONArray("steps") ?: row.optJSONArray("steps")
        if (stepsArr != null) {
            for (i in 0 until stepsArr.length()) {
                val stepObj = stepsArr.optJSONObject(i)
                val action = stepObj?.optString("action", "")
                    ?: stepsArr.optString(i, "")
                if (!action.isNullOrBlank()) steps.add(action)
            }
        }
        val argsObj = manifest?.optJSONObject("args") ?: row.optJSONObject("args")
        return CatalogSkill(
            id = id,
            name = str("name"),
            description = str("description"),
            category = row.optString("category", ""),
            tier = row.optString("tier", "free").ifBlank { "free" },
            installed = row.optBoolean("installed", installedFallback),
            trigger = str("trigger"),
            instructions = str("instructions"),
            allowedTools = allowedTools,
            steps = steps,
            gate = normalizeGate(str("gate")),
            argsJson = argsObj?.toString() ?: "",
            version = str("version").ifBlank { "1.0.0" }
        )
    }

    /** Parse the GET /api/skills/catalog body. Tolerates missing fields. */
    fun parseCatalogJson(json: JSONObject): CatalogResult {
        val planTier = json.optString("plan_tier", "")
        val skills = ArrayList<CatalogSkill>()
        val arr = json.optJSONArray("skills")
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                parseCatalogSkill(o)?.let { skills.add(it) }
            }
        }
        return CatalogResult(skills, planTier, json.optInt("count", skills.size))
    }

    /** Parse the POST /api/skills/catalog/install body (any HTTP code — the
     * caller passes the parsed JSON; the error field decides the outcome). */
    fun parseInstallJson(json: JSONObject): InstallOutcome {
        if (json.optBoolean("ok", false)) {
            val skillObj = json.optJSONObject("skill")
            // 1.30.0 (S3): the install response carries the full
            // skill item WITH its manifest — parse it whole so the
            // caller can persist the manifest immediately (S1).
            val skill = if (skillObj != null) {
                parseCatalogSkill(skillObj, installedFallback = true)
                    ?: CatalogSkill(
                        id = skillObj.optString("id", json.optString("skill_id", "")),
                        name = skillObj.optString("name", ""),
                        description = skillObj.optString("description", ""),
                        category = skillObj.optString("category", ""),
                        tier = skillObj.optString("tier", "free"),
                        installed = true
                    )
            } else {
                CatalogSkill(
                    id = json.optString("skill_id", ""),
                    name = "",
                    description = "",
                    category = "",
                    tier = "free",
                    installed = true
                )
            }
            return InstallOutcome.Ok(json.optBoolean("deduped", false), skill)
        }
        return when (json.optString("error", "")) {
            "forbidden" -> InstallOutcome.Forbidden
            "rate_limited" -> InstallOutcome.RateLimited
            "skill_tier_required" -> InstallOutcome.TierRequired(
                requiredTier = json.optString("required_tier", ""),
                planTier = json.optString("plan_tier", "")
            )
            "skills_install_cap" -> InstallOutcome.CapReached(
                planTier = json.optString("plan_tier", ""),
                installed = json.optInt("installed", 0),
                cap = json.optInt("cap", 0)
            )
            else -> InstallOutcome.Err(mapError(json))
        }
    }

    /** Frozen payload for POST /api/skills/catalog/uninstall (hub.ts, HUB-5, hub v36). */
    fun uninstallPayloadRaw(tenantId: String, skillId: String): String =
        "catalog-uninstall:$tenantId:$skillId"

    sealed interface UninstallOutcome {
        data class Ok(val removed: Boolean, val deduped: Boolean) : UninstallOutcome
        /** 1.36.9 — same stale-tenant 403 as install (see InstallOutcome.Forbidden). */
        data object Forbidden : UninstallOutcome
        data class Err(val message: String) : UninstallOutcome
    }

    /** Parse the POST /api/skills/catalog/uninstall body (any HTTP code — the
     * caller passes the parsed JSON; the error field decides the outcome). */
    fun parseUninstallJson(json: JSONObject): UninstallOutcome {
        if (json.optBoolean("ok", false)) {
            return UninstallOutcome.Ok(
                removed = json.optBoolean("removed", false),
                deduped = json.optBoolean("deduped", false)
            )
        }
        return when (json.optString("error", "")) {
            "forbidden" -> UninstallOutcome.Forbidden
            else -> UninstallOutcome.Err(mapError(json))
        }
    }

    // ---- Signing (same canonical string as CronJobClient/MemoryClient) ----

    /**
     * 1.32.0 (PAIR-10): a signed hub call's outcome — a local
     * sign failure (the device key could not sign) is a DIFFERENT
     * failure from a transport failure (the hub never answered).
     * The old code returned null for both, so a key error was
     * misattributed to the hub ("Hub se jawab nahi mila").
     */
    private sealed interface SignedResult {
        data class Ok(val json: JSONObject, val httpCode: Int = 200) : SignedResult
        data object SignFailed : SignedResult
        data object TransportFailed : SignedResult
    }

    private fun signedHeaders(context: Context, payloadRaw: String): Map<String, String>? {
        val deviceId = runCatching { PairingManager.deviceId(context) }.getOrNull()
            ?.takeIf { it.isNotBlank() } ?: return null
        val nonceBytes = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val nonce = nonceBytes.joinToString("") { "%02x".format(it) }
        val ts = System.currentTimeMillis()
        val canonical = "$deviceId\n$nonce\n$ts\n$payloadRaw"
        val sig = runCatching {
            Base64.encodeToString(
                PairingManager.sign(context, canonical.toByteArray(Charsets.UTF_8)),
                Base64.NO_WRAP
            )
        }.getOrNull() ?: return null
        return mapOf(
            "x-device-id" to deviceId,
            "x-nonce" to nonce,
            "x-ts" to ts.toString(),
            "x-signature" to sig
        )
    }

    private suspend fun getSigned(context: Context, path: String, payloadRaw: String): SignedResult {
        val headers = signedHeaders(context, payloadRaw) ?: return SignedResult.SignFailed
        val request = Request.Builder()
            .url("${PairingManager.HUB_URL}$path")
            .apply { headers.forEach { (k, v) -> addHeader(k, v) } }
            .get()
            .build()
        val (json, code) = execute(request) ?: return SignedResult.TransportFailed
        return SignedResult.Ok(json, code)
    }

    private suspend fun postSignedRaw(
        context: Context,
        path: String,
        body: JSONObject,
        payloadRaw: String
    ): SignedResult {
        val headers = signedHeaders(context, payloadRaw) ?: return SignedResult.SignFailed
        val request = Request.Builder()
            .url("${PairingManager.HUB_URL}$path")
            .apply { headers.forEach { (k, v) -> addHeader(k, v) } }
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        val (json, code) = execute(request) ?: return SignedResult.TransportFailed
        return SignedResult.Ok(json, code)
    }

    /** Body JSON + HTTP status (zero-install: 404 on install-all = fall back). */
    private suspend fun execute(request: Request): Pair<JSONObject, Int>? =
        withContext(Dispatchers.IO) {
            runCatching {
                httpClient.newCall(request).execute().use { resp ->
                    val text = runCatching { resp.body?.string() ?: "" }.getOrDefault("")
                    val json = runCatching { JSONObject(text) }.getOrNull()
                        ?: JSONObject()
                    json to resp.code
                }
            }.getOrNull()
        }

    // ---- Tenant id (install needs it in the body; the hub 400s on empty) ----

    /**
     * The tenant id for the install body. Stored value first
     * (JarvisPreferences.pairingTenantId, saved at pairing from
     * 1.21.0 on). Otherwise one idempotent /api/pairing/auto call
     * (re-pairing an already-paired device upserts — hub comment)
     * with the stored licence key + device id; on success the
     * tenant id is stored so later opens need no call. Returns null
     * when the device is not paired or the licence key is missing.
     * Runs on Dispatchers.IO (autoPairing is a blocking call).
     */
    suspend fun ensureTenantId(context: Context): String? = withContext(Dispatchers.IO) {
        val prefs = JarvisPreferences(context)
        val stored = prefs.pairingTenantId
        if (stored.isNotBlank()) return@withContext stored
        val deviceId = runCatching { PairingManager.deviceId(context) }.getOrNull()
            ?.takeIf { it.isNotBlank() } ?: return@withContext null
        val licenceKey = runCatching { LicenceKeyStore.get(context) }.getOrNull()
            ?.takeIf { it.isNotBlank() } ?: return@withContext null
        val result = runCatching { PairingManager.autoPairing(context, deviceId, licenceKey) }
            .getOrNull() ?: return@withContext null
        if (result is PairingManager.AutoResult.Ok && result.tenantId.isNotBlank()) {
            prefs.pairingTenantId = result.tenantId
            return@withContext result.tenantId
        }
        null
    }

    // ---- Hub calls ----

    /** List the catalog (tenant resolved server-side from the device). */
    suspend fun listCatalog(context: Context): CatalogOutcome {
        // 1.32.0 (PAIR-10): a local sign failure surfaces the
        // key error — a transport failure the hub/network line.
        val result = getSigned(context, "/api/skills/catalog?tenant_id=", catalogPayloadRaw(""))
        val json = when (result) {
            is SignedResult.Ok -> result.json
            SignedResult.SignFailed ->
                return CatalogOutcome.Err("Device key se sign nahi ho paya — Pairing card check karo.")
            SignedResult.TransportFailed ->
                return CatalogOutcome.Err("Hub se jawab nahi mila — pairing ya network check karo.")
        }
        if (json.optBoolean("ok", false)) return CatalogOutcome.Ok(parseCatalogJson(json))
        return CatalogOutcome.Err(mapError(json))
    }

    /**
     * Install one catalog skill. Tier/cap 403s are honest outcomes, not errors.
     *
     * 1.36.9 — stale-tenant self-heal: a 403 `forbidden` means the stored
     * pairingTenantId no longer matches the tenant the hub resolves for
     * this device (server-side rebind). The stored value is cleared,
     * re-resolved via one idempotent /api/pairing/auto call, and the
     * install is retried ONCE. The retry succeeds only when the hub
     * returns the device's CURRENT tenant (hub pairing fix); on hub v37
     * the re-resolve returns the same derived label and the retry fails
     * again — honestly, as Forbidden, never as a fake success. Exactly
     * one retry: a second Forbidden is returned as-is, never looped.
     */
    suspend fun installSkill(context: Context, skillId: String): InstallOutcome {
        val first = installSkillOnce(context, skillId)
        if (first !is InstallOutcome.Forbidden) return first
        JarvisPreferences(context).pairingTenantId = ""
        return installSkillOnce(context, skillId)
    }

    /** One install attempt with the currently resolved tenant id. */
    private suspend fun installSkillOnce(context: Context, skillId: String): InstallOutcome {
        val tenantId = ensureTenantId(context)
            ?: return InstallOutcome.Err("Tenant nahi mila — pairing check karo.")
        val body = JSONObject()
            .put("tenant_id", tenantId)
            .put("skill_id", skillId)
        val result = postSignedRaw(
            context,
            "/api/skills/catalog/install",
            body,
            installPayloadRaw(tenantId, skillId)
        )
        val json = when (result) {
            is SignedResult.Ok -> result.json
            SignedResult.SignFailed ->
                return InstallOutcome.Err("Device key se sign nahi ho paya — Pairing card check karo.")
            SignedResult.TransportFailed ->
                return InstallOutcome.Err("Hub se jawab nahi mila — pairing ya network check karo.")
        }
        return parseInstallJson(json)
    }

    /**
     * 1.36.9 — the hub HAS an uninstall route since hub v36 (HUB-5:
     * POST /api/skills/catalog/uninstall, hub.ts). The 1.30.0 comment
     * below said it did not exist (true on 2026-12-05, stale now) —
     * the app's uninstall was local-only while the hub kept the install
     * row and a Free plan's slot stayed burned. The route is live on
     * the hub AND this client call exists, so the flag is true.
     */
    const val HUB_UNINSTALL_AVAILABLE = true

    /**
     * Uninstall one catalog skill on the hub (HUB-5, hub v36+), then
     * the caller removes it locally (InstalledSkills.remove) so the
     * card flips back to Install. Same stale-tenant self-heal as
     * install: one re-resolve + one retry on Forbidden.
     */
    suspend fun uninstallSkill(context: Context, skillId: String): UninstallOutcome {
        val first = uninstallSkillOnce(context, skillId)
        if (first !is UninstallOutcome.Forbidden) return first
        JarvisPreferences(context).pairingTenantId = ""
        return uninstallSkillOnce(context, skillId)
    }

    /** One uninstall attempt with the currently resolved tenant id. */
    private suspend fun uninstallSkillOnce(context: Context, skillId: String): UninstallOutcome {
        val tenantId = ensureTenantId(context)
            ?: return UninstallOutcome.Err("Tenant nahi mila — pairing check karo.")
        val body = JSONObject()
            .put("tenant_id", tenantId)
            .put("skill_id", skillId)
        val result = postSignedRaw(
            context,
            "/api/skills/catalog/uninstall",
            body,
            uninstallPayloadRaw(tenantId, skillId)
        )
        val json = when (result) {
            is SignedResult.Ok -> result.json
            SignedResult.SignFailed ->
                return UninstallOutcome.Err("Device key se sign nahi ho paya — Pairing card check karo.")
            SignedResult.TransportFailed ->
                return UninstallOutcome.Err("Hub se jawab nahi mila — pairing ya network check karo.")
        }
        return parseUninstallJson(json)
    }

    sealed interface SyncOutcome {
        data class Ok(
            /** Post-seed installed rows (full catalog rows). */
            val installed: List<CatalogSkill>,
            val syncedAtMs: Long,
            /** Full catalog with post-seed installed flags (tab display). */
            val catalog: List<CatalogSkill> = emptyList(),
            val planTier: String = "",
            /** Eligible in-tier total (24 free / 61 pro today) — honest denominator. */
            val catalogTotal: Int = 0,
            /** Ids auto-updated this sync (zero-install A1). */
            val updated: List<String> = emptyList(),
            /** Ids the seed installed this sync. */
            val seeded: List<String> = emptyList(),
            /** Eligible skills still missing after this sync. */
            val remaining: Int = 0,
            /** Tier-refused ids (skipped, rest still tried). */
            val refused: List<String> = emptyList(),
            /** Non-null when seeding stopped early (cap/429/transport/…). */
            val stoppedEarly: String? = null,
            /** Ids dropped locally this sync (downgrade/removed/hub-disabled). */
            val dropped: List<String> = emptyList(),
            /** Dropped ids that were above the new plan tier (ZM-9 notice). */
            val downgradeDropped: List<String> = emptyList()
        ) : SyncOutcome
        data class Err(val message: String) : SyncOutcome
    }

    /**
     * Zero-install single-flight (A4): concurrent sync triggers
     * (FGS + pairing + tab + backstop) coalesce onto ONE run and
     * share its outcome — never parallel-seed, never double-burn
     * the hub rate bucket. Pure seam, JVM-tested.
     */
    internal class SingleFlight<T>(
        private val scope: CoroutineScope =
            CoroutineScope(SupervisorJob() + Dispatchers.IO)
    ) {
        private val lock = Any()
        private var inFlight: Deferred<T>? = null

        suspend fun run(block: suspend () -> T): T {
            val deferred = synchronized(lock) {
                inFlight?.takeIf { it.isActive } ?: scope.async { block() }
                    .also { inFlight = it }
            }
            return deferred.await()
        }
    }

    private val syncFlight = SingleFlight<SyncOutcome>()

    /** Backstop rule (A5): sync when pending or last success > 6h ago. Pure. */
    fun shouldSyncSkills(pending: Boolean, lastSyncMs: Long, nowMs: Long): Boolean =
        pending || lastSyncMs <= 0L || nowMs - lastSyncMs > 6L * 60 * 60 * 1000

    /**
     * Legacy-blocklist migration (A8, pure): the first zero-install
     * sync clears the deliberate-uninstall blocklist exactly once
     * so those skills seed again; afterwards it is left as-is.
     * Returns (effectiveBlocked, clearedNow).
     */
    fun migrateBlocklist(blocked: Set<String>, alreadyCleared: Boolean):
        Pair<Set<String>, Boolean> =
        if (alreadyCleared) blocked to false else emptySet<String>() to true

    /**
     * Zero-install sync (A1-A5): pull the tier-filtered catalog
     * (full manifests), auto-apply newer manifests, drop
     * above-tier/removed skills (downgrade notice persisted),
     * seed every missing in-tier skill (bulk install-all when the
     * hub offers it, paced one-by-one fallback), warm the
     * embedding cache, and report seeded/updated/remaining/
     * stoppedEarly honestly. Single-flight. Never throws: a
     * failed sync returns Err, sets skillsSyncPending for the
     * backstop, and the last good local copy stays usable offline.
     */
    suspend fun syncInstalled(context: Context): SyncOutcome =
        syncFlight.run { syncInstalledLocked(context.applicationContext) }

    private suspend fun syncInstalledLocked(context: Context): SyncOutcome {
        return runCatching {
            when (val result = listCatalog(context)) {
                is CatalogOutcome.Ok -> {
                    val catalog = result.result.skills
                    val planTier = result.result.planTier
                    val eligible = eligibleForTier(planTier, catalog)
                    val nowMs = System.currentTimeMillis()
                    InstalledSkills.init(context)
                    val previous = InstalledSkills.snapshot()
                    val previousTierById = previous.associate { it.id to it.tier }
                    val installedRows = catalog.filter { it.installed }
                    val merge = InstalledSkills.persist(context, installedRows, nowMs)
                    // ZM-9: dropped above-tier skills = downgrade.
                    val fullTier = planTier.trim().lowercase() in setOf("pro", "business")
                    val downgradeDropped = if (fullTier) emptyList() else
                        merge.droppedIds.filter {
                            (previousTierById[it] ?: "free").trim().lowercase() != "free"
                        }
                    val prefs = JarvisPreferences(context)
                    if (downgradeDropped.isNotEmpty()) {
                        runCatching {
                            prefs.skillsDowngradeNoticeIds =
                                prefs.skillsDowngradeNoticeIds + downgradeDropped.toSet()
                        }
                    }
                    val seed = runCatching {
                        seedMissingSkills(context, catalog, planTier)
                    }.getOrElse {
                        SeedResult(emptyList(), emptyList(), "seed fail (${it.javaClass.simpleName})",
                            remaining = eligible.count { e ->
                                InstalledSkills.snapshot().none { it.id == e.id }
                            })
                    }
                    val snapshotIds = InstalledSkills.snapshot().map { it.id }.toSet()
                    val postCatalog = catalog.map {
                        it.copy(installed = it.id in snapshotIds)
                    }
                    val postInstalled = postCatalog.filter { it.installed }
                    runCatching {
                        prefs.lastSkillsSyncMs = nowMs
                        prefs.skillsSyncPending = seed.syncPending
                    }
                    // A5: embedding warm-up inside sync so no
                    // trigger can forget it.
                    runCatching {
                        SkillEmbeddingCache.refreshAsync(InstalledSkills.snapshot()) { text ->
                            SemanticMemoryCoordinator.getInstance(context).encodeQuery(text)
                        }
                    }
                    SyncOutcome.Ok(
                        installed = postInstalled,
                        syncedAtMs = nowMs,
                        catalog = postCatalog,
                        planTier = planTier,
                        catalogTotal = eligible.size,
                        updated = merge.updatedIds,
                        seeded = seed.installed,
                        remaining = seed.remaining,
                        refused = seed.refused,
                        stoppedEarly = seed.stoppedEarly,
                        dropped = merge.droppedIds,
                        downgradeDropped = downgradeDropped
                    )
                }
                is CatalogOutcome.Err -> {
                    runCatching { JarvisPreferences(context).skillsSyncPending = true }
                    SyncOutcome.Err(result.message)
                }
            }
        }.getOrElse { e ->
            runCatching { JarvisPreferences(context).skillsSyncPending = true }
            SyncOutcome.Err("Sync nahi hua (${e.javaClass.simpleName}) — purani list hi rahegi, automatic dobara try hoga.")
        }
    }

    /** FGS-start entry point (same single-flight sync). */
    suspend fun syncInstalledOnServiceStart(context: Context): SyncOutcome =
        syncInstalled(context)

    private fun mapError(json: JSONObject): String {
        val error = json.optString("error", "")
        val detail = json.optString("detail", "")
        val base = when (error) {
            "device_not_paired" -> "Device pair nahi hai — pehle Pairing se pair karo."
            "tenant_not_found" -> "Tenant nahi mila — pairing check karo."
            "skill_not_found" -> "Skill nahi mili — list refresh karo."
            "unauthorized" -> "Hub ne mana kar diya — pairing check karo."
            // 1.36.9: the hub 403 on a tenant mismatch — never "Fail: forbidden".
            "forbidden" -> FORBIDDEN_MESSAGE
            "rate_limited" -> "Hub busy hai (rate limit) — skills thodi der me automatic taiyaar ho jayengi."
            "" -> "Hub se jawab nahi mila — pairing ya network check karo."
            else -> "Fail: $error"
        }
        return if (detail.isNotBlank() && base.startsWith("Fail:")) "$base — ${detail.take(120)}" else base
    }

    // ---- 1.30.0 (S2): planner prompt context (pure, no network) ----
    //
    // The install→run path's last link: the planner prompt must
    // contain the installed skills' text, or the 42 hub skills stay
    // decorative on the phone (FULL_FUNCTIONAL_AUDIT S1–S3). These
    // functions are PURE — they read only the local
    // InstalledSkills snapshot (synced by syncInstalled, persisted
    // in the JarvisStore) — no network, no LLM, never throw (empty
    // string when nothing is installed / nothing matches).

    /** Max prompt chars the skills section may add. */
    const val PROMPT_CONTEXT_MAX_CHARS = 2000

    /**
     * 1.36.18 (P0, relevance pre-filter): max SKILLS in the
     * planner prompt per turn. The keyword ranking already
     * existed (rankSkillsForGoal) and was already wired per-turn
     * (planSkillsContext) — but the 2000-char cap alone could
     * admit 9+ short skill lines once all 52 skills are
     * pre-installed, bloating every turn and worsening the
     * 21.8s chain. Top ~5 (plan §4.1.7) is the bound; the char
     * cap stays as the second bound.
     *
     * 1.66.0 (superpowers Phase 3): the embedding leg lands —
     * the M1 embedder the 1.36.18 comment said did not exist yet
     * is live (bge-small-en-v1.5, data/SemanticMemoryCoordinator),
     * so the ranker is now keyword + embedding
     * (data/SkillRelevance): keyword matches first, embedding-only
     * matches (cosine >= 0.55) after. The top-5 cap is unchanged.
     */
    const val PROMPT_CONTEXT_MAX_SKILLS = 5

    /** One installed skill as one prompt line:
     *  `- <name>: <when-to-use>. Instructions: <playbook>.
     *  Tools: <a, b>. Gate: <gate>.` */
    fun promptLineForSkill(skill: InstalledSkill): String {
        val whenToUse = skill.trigger.ifBlank { skill.description }.take(120)
        val playbook = skill.instructions.take(200)
        val tools = if (skill.allowedTools.isEmpty()) "any" else skill.allowedTools.joinToString(", ")
        // 1.36.14 (F4): when the skill has a dedicated planner
        // action (SkillAttribution), name it — the LLM gets an
        // unambiguous action to emit for this skill instead of
        // improvising with a generic one.
        //
        // 1.36.16 (Audit 1 D1 / Audit 3 S3-2): a skill with NO
        // dedicated action is no longer prompt-only — the generic
        // executor runs it via EXECUTE_SKILL when it has manifest
        // steps or an instruction playbook
        // (SkillStepExecutor.executionAction). A skill with
        // neither steps nor instructions keeps the old line
        // (prompt guidance only — there is nothing to run).
        val action = SkillStepExecutor.executionAction(skill.id, skill.steps, skill.instructions)
        val line = buildString {
            // 1.65.0 (§4.2): the skill INDEX carries the id + name
            // + short description (the model reads full skill text
            // on demand via skill_read — the index itself stays
            // small, bounded by PROMPT_CONTEXT_MAX_CHARS).
            append("- ${skill.id} (${skill.name}): $whenToUse.")
            if (playbook.isNotBlank()) append(" Instructions: $playbook")
            append(" Tools: $tools. Gate: " +
                "${SkillGate244.faisla(skill.gate, known = true)}.")
            if (action != null) {
                if (action == "EXECUTE_SKILL") {
                    append(" Action: EXECUTE_SKILL (run this skill's steps with skillId \"${skill.id}\").")
                } else {
                    append(" Action: $action (use this planner action for this skill).")
                }
            }
        }
        return line
    }

    /** The installed-skills prompt context for ONE goal.
     *  Relevance pre-filter (1.36.18 keyword + 1.66.0 embedding):
     *  keyword matches first (IDF-weighted overlap, Hinglish
     *  synonyms — see [SkillRelevance]), embedding-only matches
     *  (cosine >= 0.55 against the cached skill vectors) after,
     *  one line each, capped at [PROMPT_CONTEXT_MAX_SKILLS] and
     *  [PROMPT_CONTEXT_MAX_CHARS]. [embeddingScores] null =
     *  keyword-only (model not ready / cache empty). Empty when
     *  no skill matches or nothing is installed. Locally disabled
     *  skills are excluded — the planner must never offer one. */
    fun promptContextForInstalled(
        context: Context,
        goal: String,
        // 1.65.0 (Mika §11): archived (trial-failed) skills are
        // not offered — the engine passes the lifecycle store's
        // archived ids; the default keeps every existing caller
        // (including the harness tests) working unchanged.
        archivedIds: Set<String> = emptySet(),
        embeddingScores: Map<String, Double>? = null
    ): String {
        InstalledSkills.init(context)
        val installed = InstalledSkills.snapshot()
            .filter { InstalledSkills.isEnabled(it.id) }
            .filterNot { it.id in archivedIds }
        if (installed.isEmpty()) return ""
        if (goal.isBlank()) return promptContextAllInstalled(context, archivedIds)
        return buildPromptContext(rankSkillsForGoal(goal, installed, embeddingScores))
    }

    /** Pure matcher (JVM unit-test seam — no Android, no
     *  network): the goal's words (3+ chars) vs each skill's
     *  trigger + name + description + instructions (see
     *  [SkillRelevance]); matches sort by overlap (best first).
     *  Blank goal = all skills, hub order. A non-blank goal with
     *  no 3+ char word matches nothing — it must NOT fall back
     *  to the full catalog. [embeddingScores] (skill id -> cosine
     *  vs the goal embedding, null = keyword-only) admits
     *  embedding-only matches at/above 0.55 AFTER the keyword
     *  matches — see [SkillRelevance.rankSkillsForGoal]. */
    internal fun rankSkillsForGoal(
        goal: String,
        skills: List<InstalledSkill>,
        embeddingScores: Map<String, Double>? = null
    ): List<InstalledSkill> =
        SkillRelevance.rankSkillsForGoal(goal, skills, embeddingScores)

    /** Every installed skill, one line each, same cap — the
     *  no-goal form (chat path / "mere kaam" debugging). */
    fun promptContextAllInstalled(context: Context, archivedIds: Set<String> = emptySet()): String {
        InstalledSkills.init(context)
        val installed = InstalledSkills.snapshot()
            .filter { InstalledSkills.isEnabled(it.id) }
            .filterNot { it.id in archivedIds }
        return buildPromptContext(installed)
    }

    internal fun buildPromptContext(skills: List<InstalledSkill>): String {
        if (skills.isEmpty()) return ""
        val lines = ArrayList<String>()
        var used = 0
        // 1.36.18 (P0): top-N cap (see PROMPT_CONTEXT_MAX_SKILLS)
        // — the char cap alone is not a skill count.
        for (skill in skills.take(PROMPT_CONTEXT_MAX_SKILLS)) {
            val line = promptLineForSkill(skill)
            if (used + line.length + 1 > PROMPT_CONTEXT_MAX_CHARS) break
            lines.add(line)
            used += line.length + 1
        }
        return lines.joinToString("\n")
    }

    // ---- 1.36.18 (P0): pre-installed skills — the seed ----
    // ---- Samajhdar P7: pacing + free-slot interim guard ----

    /**
     * Samajhdar P7: max seed installs per sync run. The hub's
     * catalog bucket is 30 req/min/tenant shared by list +
     * install; 20 installs + 1 list leaves headroom for a manual
     * action in the same minute. The remainder rides
     * skillsSyncPending to the next backstop tick (~15 min), so
     * a fresh 61-skill pro seed completes in ~3 ticks worst case
     * instead of dying silently on a 429.
     */
    const val SEED_MAX_INSTALLS_PER_RUN = 20

    /**
     * The tier rule for the seed (pure, JVM test seam): which
     * catalog skills a plan tier may seed. Free seeds the free
     * skills only; Pro/Business seed everything; a blank or
     * unknown plan tier seeds free only (fail-closed — a Free
     * tenant must never burn a hub slot on a pro skill).
     */
    fun eligibleForTier(planTier: String, skills: List<CatalogSkill>): List<CatalogSkill> {
        val full = planTier.trim().lowercase() in setOf("pro", "business")
        return if (full) skills else skills.filter { it.tier.trim().lowercase() == "free" }
    }

    /** True when the tier seeds everything (pro/business) — no cap concern. */
    fun isFullTier(planTier: String): Boolean =
        planTier.trim().lowercase() in setOf("pro", "business")

    /**
     * One paced seed run's plan (pure, JVM test seam).
     * [toInstall] is this run's batch (≤ [SEED_MAX_INSTALLS_PER_RUN]);
     * [remaining] counts eligible-missing skills NOT in the batch;
     * [skippedFreeTierGuard] is kept false (guard removed in 1.72.0 zero-install).
     */
    data class SeedPlan(
        val toInstall: List<CatalogSkill>,
        val remaining: Int,
        val skippedFreeTierGuard: Boolean
    )

    /**
     * Seed planning (pure): eligible - installed - blocklisted,
     * paced to one batch. Zero-install (1.72.0): the samajhdar
     * free-slot interim guard is REMOVED — the hub free cap is
     * raised to cover all free skills (server slice deploys
     * before this app merges), so free tenants seed their 24
     * automatically like Pro seeds 61. Blank/unknown tier still
     * fails closed to free-only eligibility.
     */
    fun seedPlan(
        planTier: String,
        catalog: List<CatalogSkill>,
        installedIds: Set<String>,
        blockedIds: Set<String>,
        limit: Int = SEED_MAX_INSTALLS_PER_RUN
    ): SeedPlan {
        val missing = eligibleForTier(planTier, catalog)
            .filter { it.id !in installedIds && it.id !in blockedIds }
        if (missing.isEmpty()) return SeedPlan(emptyList(), 0, false)
        val batch = missing.take(limit.coerceAtLeast(0))
        return SeedPlan(batch, missing.size - batch.size, skippedFreeTierGuard = false)
    }

    data class SeedResult(
        /** Skill ids the seed installed this run. */
        val installed: List<String>,
        /** Skill ids the hub refused for tier reasons (skipped, the rest still tried). */
        val refused: List<String>,
        /** Non-null when the loop stopped early — the rest retries on the next sync. */
        val stoppedEarly: String?,
        /** Eligible skills still missing after this run (honest progress). */
        val remaining: Int = 0,
        /** True when stoppedEarly is a retryable hub limit (429). */
        val retryable: Boolean = false,
        /** Kept for samajhdar P7 callers/tests; always false since 1.72.0. */
        val skippedFreeTierGuard: Boolean = false
    ) {
        /**
         * True when another sync should retry soon (backstop
         * pending flag): a paced/429/transport remainder.
         * Cap/forbidden remainders do NOT pend — they need a
         * user/server change; the 6h sync catches them.
         */
        val syncPending: Boolean
            get() = remaining > 0 && !skippedFreeTierGuard &&
                (stoppedEarly == null ||
                    (!stoppedEarly.startsWith("cap reached") &&
                        !stoppedEarly.startsWith("forbidden")))
    }

    /** One-by-one fallback pacing: under the hub 30/min bucket. */
    const val SEED_MAX_PER_RUN = 20

    /** Pacing plan (pure): ids to try this run vs left for later. */
    fun planSeed(missingIds: List<String>, maxPerRun: Int = SEED_MAX_PER_RUN):
        Pair<List<String>, List<String>> =
        missingIds.take(maxPerRun) to missingIds.drop(maxPerRun)

    /** Remaining after a seed run (pure): missing minus done minus refused. */
    fun seedRemaining(missing: List<String>, done: List<String>, refused: List<String>): Int =
        missing.count { it !in done.toSet() && it !in refused.toSet() }

    sealed interface BulkOutcome {
        data class Ok(val installedIds: List<String>) : BulkOutcome
        /** Endpoint not on this hub yet (404/unknown route) — use one-by-one. */
        data object Unavailable : BulkOutcome
        data object Forbidden : BulkOutcome
        data object RateLimited : BulkOutcome
        data class Err(val message: String) : BulkOutcome
    }

    /**
     * Parse POST /api/skills/catalog/install-all (pure). Tolerant
     * of the id list shape: `installed_ids` / `installed` (ids or
     * row objects) / `skills`. A 404 or an unknown-route error is
     * [BulkOutcome.Unavailable] so older hubs fall back cleanly.
     */
    fun parseInstallAllJson(json: JSONObject, httpCode: Int): BulkOutcome {
        if (httpCode == 404) return BulkOutcome.Unavailable
        if (json.optBoolean("ok", false)) {
            val ids = ArrayList<String>()
            for (key in listOf("installed_ids", "installed", "skills", "ids")) {
                val arr = json.optJSONArray(key) ?: continue
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i)
                    val id = obj?.optString("id", "") ?: arr.optString(i, "")
                    if (id.isNotBlank()) ids.add(id)
                }
                if (ids.isNotEmpty()) break
            }
            return BulkOutcome.Ok(ids.distinct())
        }
        return when (json.optString("error", "")) {
            "forbidden" -> BulkOutcome.Forbidden
            "rate_limited" -> BulkOutcome.RateLimited
            "not_found", "route_not_found", "unknown_route", "" ->
                if (httpCode >= 400) BulkOutcome.Unavailable
                else BulkOutcome.Err(mapError(json))
            else -> BulkOutcome.Err(mapError(json))
        }
    }

    /**
     * Bulk install-all (zero-install): one request installs every
     * missing in-tier skill hub-side. Same stale-tenant self-heal
     * as [installSkill]: one re-resolve + one retry on Forbidden.
     */
    suspend fun installAllSkills(
        context: Context,
        excludeIds: Set<String>
    ): BulkOutcome {
        val first = installAllSkillsOnce(context, excludeIds)
        if (first !is BulkOutcome.Forbidden) return first
        JarvisPreferences(context).pairingTenantId = ""
        return installAllSkillsOnce(context, excludeIds)
    }

    private suspend fun installAllSkillsOnce(
        context: Context,
        excludeIds: Set<String>
    ): BulkOutcome {
        val tenantId = ensureTenantId(context)
            ?: return BulkOutcome.Err("Tenant nahi mila — pairing check karo.")
        val body = JSONObject()
            .put("tenant_id", tenantId)
            .put("exclude_ids", org.json.JSONArray(excludeIds.sorted()))
        val result = postSignedRaw(
            context,
            "/api/skills/catalog/install-all",
            body,
            installAllPayloadRaw(tenantId)
        )
        return when (result) {
            is SignedResult.Ok -> parseInstallAllJson(result.json, result.httpCode)
            SignedResult.SignFailed ->
                BulkOutcome.Err("Device key se sign nahi ho paya — Pairing card check karo.")
            SignedResult.TransportFailed ->
                BulkOutcome.Err("Hub se jawab nahi mila — pairing ya network check karo.")
        }
    }

    /**
     * Zero-install seed (A3): install every tier-allowed catalog
     * skill missing locally. Bulk install-all first (2 requests
     * for a fresh Pro user); when the hub has no bulk route yet,
     * paced one-by-one ([SEED_MAX_PER_RUN]/run under the 30/min
     * bucket). Legacy blocklist cleared once (A8) before seeding.
     * Tier refusals skip; cap/forbidden/429/transport stop early
     * with an honest remaining count. Never throws.
     */
    suspend fun seedMissingSkills(
        context: Context,
        catalog: List<CatalogSkill>,
        planTier: String
    ): SeedResult {
        InstalledSkills.init(context)
        val prefs = JarvisPreferences(context)
        val (blocked, clearedNow) = migrateBlocklist(
            runCatching { prefs.skillsSeedBlockedIds }.getOrDefault(emptySet()),
            runCatching { prefs.skillsBlocklistCleared }.getOrDefault(false)
        )
        if (clearedNow) {
            runCatching {
                prefs.skillsSeedBlockedIds = emptySet()
                prefs.skillsBlocklistCleared = true
            }
        }
        val installedIds = InstalledSkills.snapshot().map { it.id }.toSet()
        val missing = eligibleForTier(planTier, catalog)
            .filter { it.id !in installedIds && it.id !in blocked }
        if (missing.isEmpty()) return SeedResult(emptyList(), emptyList(), null, remaining = 0)
        val missingIds = missing.map { it.id }
        val byId = missing.associateBy { it.id }

        // Bulk first.
        when (val bulk = runCatching { installAllSkills(context, blocked) }.getOrNull()) {
            is BulkOutcome.Ok -> {
                val done = bulk.installedIds.filter { it in byId }
                for (id in done) {
                    InstalledSkills.persistOne(context, byId.getValue(id).copy(installed = true))
                }
                val remaining = seedRemaining(missingIds, done, emptyList())
                return SeedResult(
                    done, emptyList(),
                    if (remaining > 0) "bulk partial ($remaining baaki)" else null,
                    remaining = remaining
                )
            }
            BulkOutcome.RateLimited -> return SeedResult(
                emptyList(), emptyList(), "rate_limited",
                remaining = missingIds.size, retryable = true
            )
            BulkOutcome.Forbidden -> return SeedResult(
                emptyList(), emptyList(), "forbidden (tenant mismatch)",
                remaining = missingIds.size
            )
            else -> Unit // Unavailable / Err / null: one-by-one fallback below.
        }

        val (toTry, _) = planSeed(missingIds)
        val done = ArrayList<String>()
        val refused = ArrayList<String>()
        for (id in toTry) {
            when (val result = installSkill(context, id)) {
                is InstallOutcome.Ok -> {
                    InstalledSkills.persistOne(context, result.skill)
                    done += id
                }
                is InstallOutcome.TierRequired -> refused += id
                is InstallOutcome.CapReached -> return SeedResult(
                    done, refused, "cap reached (${result.installed}/${result.cap})",
                    remaining = seedRemaining(missingIds, done, refused)
                )
                is InstallOutcome.Forbidden -> return SeedResult(
                    done, refused, "forbidden (tenant mismatch)",
                    remaining = seedRemaining(missingIds, done, refused)
                )
                InstallOutcome.RateLimited -> return SeedResult(
                    done, refused, "rate_limited",
                    remaining = seedRemaining(missingIds, done, refused),
                    retryable = true
                )
                is InstallOutcome.Err -> return SeedResult(
                    done, refused, result.message.take(80),
                    remaining = seedRemaining(missingIds, done, refused)
                )
            }
        }
        val remaining = seedRemaining(missingIds, done, refused)
        return SeedResult(
            done, refused,
            if (remaining > 0) "pacing ($remaining baaki, agli sync me)" else null,
            remaining = remaining
        )
    }
}
