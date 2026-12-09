package com.jarvis.autonomous.skills.smarthome

/**
 * 1.42.0 (N4 smart-home — cat-smart-home): the pure half of the
 * Home Assistant client. Entity/service validation, URL checks,
 * entity resolution against a fetched state list, and the
 * routine-safety rule. Pure Kotlin — zero Android imports — so
 * it unit-tests on a plain JVM.
 *
 * The skill is DORMANT until the user connects a Home Assistant
 * instance (URL + long-lived token, stored encrypted via
 * AgentSecrets) — [isConfigured] is the gate, and the engine
 * answers "connect first" when it is false, never inventing a
 * device or a state. Google Home is browser-only (no Home API
 * path in this release) and is not represented here.
 */
object SmartHomePolicy {

    /** Services the planner may emit. */
    val SERVICES: Set<String> = setOf("turn_on", "turn_off", "toggle", "set_temperature")

    /** A Home Assistant entity id looks like "domain.name" (lowercase, dots + underscores). */
    private val ENTITY_ID_REGEX = Regex("^[a-z][a-z0-9_]*\\.[a-z0-9_]+$")

    /** True when the service is one of [SERVICES]. */
    fun isValidService(service: String): Boolean =
        service.trim().lowercase() in SERVICES

    /** Normalise a service name (lowercase, trim). */
    fun normalizeService(service: String): String = service.trim().lowercase()

    /** True when the entity string is usable: a valid entity id, or a non-blank friendly name to resolve. */
    fun isValidEntity(entity: String): Boolean = entity.isNotBlank() && entity.trim().length <= 120

    /** True when the string is a well-formed Home Assistant entity id ("light.living_room"). */
    fun isEntityId(entity: String): Boolean = ENTITY_ID_REGEX.matches(entity.trim().lowercase())

    /** The domain of an entity id ("light.living_room" -> "light"), or null for a friendly name. */
    fun domainOf(entity: String): String? {
        val clean = entity.trim().lowercase()
        if (!isEntityId(clean)) return null
        return clean.substringBefore(".")
    }

    /** The REST path for a service call on a domain ("/api/services/light/turn_on"). */
    fun servicePath(domain: String, service: String): String =
        "/api/services/${domain.trim().lowercase()}/${normalizeService(service)}"

    /**
     * Resolve a user's device words to an entity id against the
     * fetched state list (each entry: entity id + friendly name).
     * Exact entity-id match first, then a case-insensitive
     * friendly-name contains-match, then an entity-id
     * contains-match. Null when nothing matches — the engine
     * asks the user to name the device instead of guessing.
     */
    fun resolveEntity(query: String, states: List<Pair<String, String>>): String? {
        val clean = query.trim().lowercase()
        if (clean.isEmpty()) return null
        if (isEntityId(clean)) {
            states.firstOrNull { it.first.lowercase() == clean }?.let { return it.first }
            return null
        }
        states.firstOrNull { it.second.lowercase() == clean }?.let { return it.first }
        states.firstOrNull { it.second.lowercase().contains(clean) }?.let { return it.first }
        states.firstOrNull { it.first.lowercase().contains(clean) }?.let { return it.first }
        return null
    }

    /** True when the URL is a usable Home Assistant base URL (http/https, host present). */
    fun isValidUrl(url: String): Boolean {
        val clean = url.trim()
        if (clean.isEmpty()) return false
        if (!clean.startsWith("http://") && !clean.startsWith("https://")) return false
        val afterScheme = clean.substringAfter("://")
        if (afterScheme.isBlank()) return false
        return afterScheme.substringBefore("/").contains(".") || afterScheme.substringBefore("/").contains(":")
    }

    /** Normalise a base URL (trim, drop a trailing slash — the client appends "/api/..." itself). */
    fun normalizeUrl(url: String): String = url.trim().removeSuffix("/")

    /** True when the skill is configured: a valid URL + a non-blank token. */
    fun isConfigured(url: String, token: String): Boolean =
        isValidUrl(url) && token.isNotBlank()

    /** The chat line for an unconfigured skill (names what is missing, never a device). */
    fun notConfiguredLine(): String =
        "Smart home abhi connect nahi hai — Home Assistant ka URL aur long-lived token chahiye (Settings me ek baar daalo), ya Google Home browser se kholo. Tab tak koi device nahi chala sakta, andaza nahi lagata."

    /** The chat line for an unknown device (names what was asked, asks for the exact device). */
    fun unknownDeviceLine(query: String): String =
        "'${query.trim().take(60)}' naam ka koi device nahi mila — Home Assistant me device ka sahi naam (jaise light.living_room) batao."

    /** The chat line for a successful service call (names the device + service + the state Home Assistant reported). */
    fun doneLine(entity: String, service: String, state: String): String =
        "$entity — ${normalizeService(service)} ho gaya (state: $state)."
}
