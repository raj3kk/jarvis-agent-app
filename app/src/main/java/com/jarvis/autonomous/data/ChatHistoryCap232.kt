package com.jarvis.autonomous.data

/**
 * 2.3.2 A-P0-5: section memory 80-cap se marti thi — cap GLOBAL
 * tha, do-teen lambe section ke baad purani baat-cheet UI se
 * gayab. Ab cap PER-SECTION hai: har section apni aakhri
 * [PER_SECTION] turn rakhe, dusra section use kha nahi sakta.
 * Kul suraksha ke liye [GLOBAL_MAX] ceiling bhi hai (sabse
 * purani turn pehle jaye). Dropped hamesha wapas — trim hook
 * (summary/memory) use pehle summarise kare, chup gayab nahi.
 * Pure Kotlin.
 */
object ChatHistoryCap232 {

    const val PER_SECTION = 80
    const val GLOBAL_MAX = 2000

    /**
     * [entries] purane-se-naye kram me. Wapas (kept, dropped),
     * dono asal kram me.
     */
    fun <T> trim(
        entries: List<T>,
        sectionOf: (T) -> String
    ): Pair<List<T>, List<T>> {
        if (entries.isEmpty()) return entries to emptyList()
        // Per-section: har section ki aakhri PER_SECTION.
        val counts = HashMap<String, Int>()
        val keep = BooleanArray(entries.size)
        for (i in entries.indices.reversed()) {
            val sec = sectionOf(entries[i])
            val c = (counts[sec] ?: 0) + 1
            counts[sec] = c
            keep[i] = c <= PER_SECTION
        }
        // Global ceiling: sabse purani kept turn pehle jaye.
        var keptCount = keep.count { it }
        var i = 0
        while (keptCount > GLOBAL_MAX && i < entries.size) {
            if (keep[i]) {
                keep[i] = false
                keptCount--
            }
            i++
        }
        val kept = ArrayList<T>()
        val dropped = ArrayList<T>()
        for (idx in entries.indices) {
            if (keep[idx]) kept.add(entries[idx]) else dropped.add(entries[idx])
        }
        return kept to dropped
    }
}
