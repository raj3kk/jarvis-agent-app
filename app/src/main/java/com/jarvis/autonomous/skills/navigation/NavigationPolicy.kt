package com.jarvis.autonomous.skills.navigation

import java.net.URLEncoder

/**
 * 1.42.0 (N3 navigation — cat-navigation): the pure half of
 * directions. Builds the Google Maps intent / URL and the
 * OpenStreetMap fallback URL for a destination + travel mode,
 * and validates both. Pure Kotlin — zero Android imports — so it
 * unit-tests on a plain JVM.
 *
 * The engine owns the launch: Google Maps app when it is
 * installed (the `google.navigation:` intent, or the Maps
 * `dir/?api=1` URL for transit, which has no navigation-intent
 * mode), else the OSM directions URL in the browser. Jarvis
 * never invents an ETA or a distance — Maps shows them.
 */
object NavigationPolicy {

    /** Modes the planner may emit (lowercase; the parser uppercases). */
    val MODES: Set<String> = setOf("driving", "walking", "transit", "bicycling")

    /** The google.navigation mode letter for a mode (transit has none — null). */
    fun navigationModeLetter(mode: String): String? = when (mode.lowercase()) {
        "driving" -> "d"
        "walking" -> "w"
        "bicycling" -> "b"
        else -> null
    }

    /** Normalise a mode string: lowercase, unknown -> "driving" (never a crash, never a guess beyond the default). */
    fun normalizeMode(mode: String): String =
        mode.trim().lowercase().takeIf { it in MODES } ?: "driving"

    /** True when the destination is usable: non-blank and short enough to be a place, not a paragraph. */
    fun isValidDestination(destination: String): Boolean =
        destination.isNotBlank() && destination.trim().length <= 200

    /** True when the mode is one of [MODES]. */
    fun isValidMode(mode: String): Boolean = mode.trim().lowercase() in MODES

    private fun encode(value: String): String =
        URLEncoder.encode(value.trim(), Charsets.UTF_8.name()).replace("+", "%20")

    /**
     * The `google.navigation:` intent URI for driving / walking /
     * bicycling. Null for transit (no navigation-intent mode —
     * use [googleMapsDirectionsUrl] instead).
     */
    fun googleNavigationUri(destination: String, mode: String): String? {
        val letter = navigationModeLetter(mode) ?: return null
        return "google.navigation:q=${encode(destination)}&mode=$letter"
    }

    /** The Maps `dir/?api=1` URL — the only Maps path that carries a transit mode. */
    fun googleMapsDirectionsUrl(destination: String, mode: String): String =
        "https://www.google.com/maps/dir/?api=1&destination=${encode(destination)}" +
            "&travelmode=${normalizeMode(mode)}"

    /** The Maps search URL (no route — used when the destination is vague). */
    fun googleMapsSearchUrl(destination: String): String =
        "https://www.google.com/maps/search/?api=1&query=${encode(destination)}"

    /**
     * The OpenStreetMap fallback URL (browser): the directions
     * page with the destination filled; the origin defaults to
     * the browser's location. Used only when Google Maps is not
     * installed — OSM is the fallback data source (plan §3.3),
     * never the first choice.
     */
    fun osmDirectionsUrl(destination: String): String =
        "https://www.openstreetmap.org/directions?to=${encode(destination)}"

    /** What the engine should open: the Maps target when Maps is installed, else the OSM fallback. */
    sealed interface OpenTarget {
        /** A `google.navigation:` intent URI (driving/walking/bicycling). */
        data class MapsNavigation(val uri: String) : OpenTarget
        /** A Maps https URL (transit — opened as an intent, Maps handles it). */
        data class MapsDirections(val url: String) : OpenTarget
        /** The OSM fallback URL, opened in the browser. */
        data class OsmFallback(val url: String) : OpenTarget
    }

    /** Pick the open target for a destination + mode, given whether Google Maps is installed. */
    fun openTarget(destination: String, mode: String, mapsInstalled: Boolean): OpenTarget {
        val cleanMode = normalizeMode(mode)
        if (!mapsInstalled) return OpenTarget.OsmFallback(osmDirectionsUrl(destination))
        val navUri = googleNavigationUri(destination, cleanMode)
        return if (navUri != null) OpenTarget.MapsNavigation(navUri)
        else OpenTarget.MapsDirections(googleMapsDirectionsUrl(destination, cleanMode))
    }

    /** The chat line for a launched navigation (names the place + mode, never an ETA). */
    fun launchedLine(destination: String, mode: String, mapsInstalled: Boolean): String {
        val place = destination.trim()
        return if (mapsInstalled) {
            "Google Maps khol diya — $place (${normalizeMode(mode)}) ka rasta dikha raha hai. ETA aur traffic Maps me dikhega."
        } else {
            "Google Maps phone me nahi mila — browser me OpenStreetMap khol diya, $place ka rasta wahan dikhega."
        }
    }
}
