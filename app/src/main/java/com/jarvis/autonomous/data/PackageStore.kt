package com.jarvis.autonomous.data

import android.content.Context
import android.content.SharedPreferences
import com.jarvis.autonomous.skills.tracking.PackageTrackingPolicy
import org.json.JSONArray
import org.json.JSONObject

/**
 * 1.49.0 (P3, N11 package-tracking) — on-device tracked parcels.
 *
 * A tracked parcel is an AWB the user asked about (or that a
 * shipment SMS named), plus the last status SMS text. Local only
 * (dedicated SharedPreferences file, JSON array) — no network
 * call ever touches it. AWB + carrier + status only; SMS bodies
 * are never stored (only the 120-char status phrase the policy
 * already trimmed).
 *
 * CI-gated (needs a Context) — NOT in the JVM harness. The
 * parsing itself lives in the pure [PackageTrackingPolicy].
 */
class PackageStore(context: Context) {

    private val prefs: SharedPreferences = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    data class TrackedParcel(
        val awb: String,
        val carrierId: String,
        val carrierName: String,
        val mediumConfidence: Boolean,
        val status: PackageTrackingPolicy.ParcelStatus,
        val statusText: String,
        val lastSeenMs: Long,
        /** "sms" (a shipment SMS named it) or "manual" (the user typed the AWB). */
        val source: String
    )

    /** Insert or refresh one parcel (one AWB, one row — newest status wins). */
    fun upsert(parcel: TrackedParcel) {
        val all = load().filterNot { it.awb == parcel.awb }.toMutableList()
        all.add(0, parcel)
        save(all.take(MAX_PARCELS))
    }

    /** All tracked parcels, newest first. */
    fun load(): List<TrackedParcel> {
        val raw = prefs.getString(KEY_JSON, "[]") ?: "[]"
        return runCatching {
            val arr = JSONArray(raw)
            val out = ArrayList<TrackedParcel>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val awb = obj.optString("awb", "")
                if (awb.isBlank()) continue
                val statusRaw = obj.optString("status", "UNKNOWN")
                val status = runCatching {
                    PackageTrackingPolicy.ParcelStatus.valueOf(statusRaw)
                }.getOrDefault(PackageTrackingPolicy.ParcelStatus.UNKNOWN)
                out += TrackedParcel(
                    awb = awb,
                    carrierId = obj.optString("carrierId", ""),
                    carrierName = obj.optString("carrierName", ""),
                    mediumConfidence = obj.optBoolean("mediumConfidence", false),
                    status = status,
                    statusText = obj.optString("statusText", "").take(120),
                    lastSeenMs = obj.optLong("lastSeenMs", 0L),
                    source = obj.optString("source", "sms")
                )
            }
            out.sortedByDescending { it.lastSeenMs }
        }.getOrDefault(emptyList())
    }

    fun remove(awb: String) {
        save(load().filterNot { it.awb == awb })
    }

    private fun save(parcels: List<TrackedParcel>) {
        val arr = JSONArray()
        for (p in parcels) {
            arr.put(JSONObject().apply {
                put("awb", p.awb)
                put("carrierId", p.carrierId)
                put("carrierName", p.carrierName)
                put("mediumConfidence", p.mediumConfidence)
                put("status", p.status.name)
                put("statusText", p.statusText)
                put("lastSeenMs", p.lastSeenMs)
                put("source", p.source)
            })
        }
        prefs.edit().putString(KEY_JSON, arr.toString()).apply()
    }

    companion object {
        private const val PREFS_NAME = "jarvis_tracked_parcels"
        private const val KEY_JSON = "tracked_parcels_json_v1"
        const val MAX_PARCELS = 50
    }
}
