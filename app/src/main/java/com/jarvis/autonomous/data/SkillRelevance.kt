package com.jarvis.autonomous.data

import kotlin.math.ln

/**
 * 1.66.0-PRO (vc 131) — the relevance pre-filter, superpowers
 * Phase 3 (obra/superpowers v7.0.2, adapted).
 *
 * Pure Kotlin — zero Android imports — so it unit-tests on a
 * plain JVM, exactly like SkillAttribution / SkillStepExecutor.
 *
 * THE GAP: the 1.36.18 P0 pre-filter was keyword-only
 * (substring-count overlap on trigger + name + description) and
 * its own comment said embedding relevance was "a later release
 * (M1, 1.40.0) — no on-device embedder exists yet". M1 HAS
 * landed since (bge-small-en-v1.5 via [SemanticMemoryCoordinator],
 * [Embedder], [SemanticMemoryPolicy.MIN_COSINE_SIMILARITY] =
 * 0.55), so the pre-filter now has BOTH legs:
 *  - KEYWORD (live always): IDF-weighted overlap over trigger +
 *    name + description + instructions, with a small curated
 *    Hinglish synonym expansion (the user speaks Hinglish; a
 *    skill whose trigger says "weather" must match "mausam").
 *  - EMBEDDING (live when the model is ready): cosine similarity
 *    between the goal embedding and each skill's cached vector
 *    ([SkillEmbeddingCache]) — admitted only at/above 0.55.
 *
 * FUSION ORDER (deliberate, see POINTS_1660 D3): keyword matches
 * first (match-count desc, IDF-sum desc), embedding-only matches
 * after (cosine desc). Keyword is the precision signal — an exact
 * keyword match must never be demoted below a semantic near-miss
 * in a 5-slot prompt. When the model is not ready (or the cache
 * is empty) the embedding leg contributes nothing and the ranking
 * is exactly the keyword ranking — keyword recall never waits on
 * the model and never breaks because of it (same fail-closed
 * contract as M1 semantic recall).
 *
 * CONTRACTS (preserved from SkillsClient.rankSkillsForGoal):
 * blank goal = all skills, hub order; a non-blank goal with no
 * 3+ char word matches nothing — it must NOT fall back to the
 * full catalog.
 */
object SkillRelevance {

    /**
     * Curated Hinglish → canonical-English expansions, applied to
     * the GOAL words before matching. Deliberately small and
     * hand-checked: each entry is a word the user actually says
     * mapped to the English words the catalogue triggers use.
     * NOT a translation layer — unknown words pass through
     * unchanged, and an expansion can only ADD matches, never
     * remove the literal word itself.
     */
    val SYNONYM_EXPANSIONS: Map<String, List<String>> = mapOf(
        "mausam" to listOf("weather"),
        "gaana" to listOf("music", "song"),
        "gana" to listOf("music", "song"),
        "geet" to listOf("music", "song"),
        "bajao" to listOf("play", "music"),
        "chalao" to listOf("play"),
        "yaad" to listOf("reminder", "remind"),
        "paise" to listOf("money", "payment", "upi"),
        "kharcha" to listOf("expense", "spending", "money"),
        "tasveer" to listOf("photo", "image"),
        "photo" to listOf("image"),
        "kitaab" to listOf("book"),
        "samay" to listOf("time"),
        "subah" to listOf("morning"),
        "khabar" to listOf("news"),
        "khana" to listOf("food"),
        "gaadi" to listOf("car", "vehicle"),
        "rasta" to listOf("route", "navigation", "direction"),
        "dost" to listOf("contact", "friend"),
        "parivar" to listOf("family", "contact"),
        "seekho" to listOf("learn"),
        "sikhao" to listOf("learn", "teach"),
        "batao" to listOf("tell", "answer"),
        "dikhao" to listOf("show", "screen"),
        "khol" to listOf("open"),
        "band" to listOf("close", "off"),
        "chalu" to listOf("on", "start"),
        "roko" to listOf("stop", "pause")
    )

    /** Goal words (3+ chars, lowercased) + their synonym expansions. */
    fun goalWords(goal: String): Set<String> {
        val base = goal.lowercase()
            .split(Regex("[^a-z0-9]+"))
            .filter { it.length >= 3 }
            .toSet()
        if (base.isEmpty()) return emptySet()
        val expanded = base.toMutableSet()
        for (word in base) {
            SYNONYM_EXPANSIONS[word]?.let { expanded.addAll(it) }
        }
        return expanded
    }

    /**
     * The text a skill is matched against: trigger + name +
     * description + instructions. Instructions join the haystack
     * in 1.66.0 (they were excluded before): a skill whose
     * playbook names the user's words ("confirm the recipient,
     * then send") should match even when its trigger does not.
     * The prompt line still caps instructions at 200 chars —
     * the haystack is the matching surface, not the prompt text.
     */
    fun haystackFor(skill: InstalledSkill): String =
        "${skill.trigger} ${skill.name} ${skill.description} ${skill.instructions}".lowercase()

    /**
     * IDF weight of [word] over [skills]: ln((N+1)/(df+1)) + 1.
     * A word every skill mentions scores ~1.0; a word one skill
     * mentions scores ln(N+1)+~1. Rare words discriminate; common
     * words still count (the +1 floor keeps them from vanishing).
     */
    fun idf(word: String, haystacks: List<String>): Double {
        val df = haystacks.count { it.contains(word) }
        return ln((haystacks.size + 1).toDouble() / (df + 1).toDouble()) + 1.0
    }

    /** One skill's keyword score: matched-word count + IDF sum. */
    data class KeywordScore(val matchCount: Int, val idfSum: Double)

    fun keywordScore(goalWords: Set<String>, haystack: String, haystacks: List<String>): KeywordScore {
        var count = 0
        var sum = 0.0
        for (word in goalWords) {
            if (haystack.contains(word)) {
                count++
                sum += idf(word, haystacks)
            }
        }
        return KeywordScore(count, sum)
    }

    /**
     * Cosine similarity of the goal embedding against each cached
     * skill vector ([SkillEmbeddingCache.load] shape: skill id ->
     * 384-dim vector). A skill with no cached vector scores
     * nothing (never an error). [SemanticMemoryPolicy.cosineSimilarity]
     * returns 0.0 for mismatched lengths — a stale/corrupt cache
     * entry degrades to "no signal", never a crash.
     */
    fun embeddingScoresFor(
        goalEmbedding: FloatArray,
        cachedSkillVectors: Map<String, FloatArray>
    ): Map<String, Double> {
        if (cachedSkillVectors.isEmpty()) return emptyMap()
        return cachedSkillVectors.mapValues { (_, vec) ->
            SemanticMemoryPolicy.cosineSimilarity(goalEmbedding, vec)
        }
    }

    /**
     * The ranked skills for [goal]: keyword matches first
     * (match-count desc, IDF-sum desc), then embedding-only
     * matches at/above [SemanticMemoryPolicy.MIN_COSINE_SIMILARITY]
     * (cosine desc). [embeddingScores] null = keyword-only.
     * Blank goal = all skills, hub order. A goal with no 3+ char
     * word = empty (no fallback to the full catalog).
     */
    fun rankSkillsForGoal(
        goal: String,
        skills: List<InstalledSkill>,
        embeddingScores: Map<String, Double>? = null
    ): List<InstalledSkill> {
        if (goal.isBlank()) return skills
        val words = goalWords(goal)
        if (words.isEmpty()) return emptyList()
        val haystacks = skills.map { haystackFor(it) }
        val keywordRanked = skills.mapIndexedNotNull { index, skill ->
            val score = keywordScore(words, haystacks[index], haystacks)
            if (score.matchCount > 0) Triple(skill, score.matchCount, score.idfSum) else null
        }.sortedWith(
            compareByDescending<Triple<InstalledSkill, Int, Double>> { it.second }
                .thenByDescending { it.third }
        ).map { it.first }
        if (embeddingScores == null) return keywordRanked
        val keywordIds = keywordRanked.map { it.id }.toSet()
        val semanticOnly = skills.mapNotNull { skill ->
            if (skill.id in keywordIds) return@mapNotNull null
            val sim = embeddingScores[skill.id] ?: return@mapNotNull null
            if (sim >= SemanticMemoryPolicy.MIN_COSINE_SIMILARITY) skill to sim else null
        }.sortedByDescending { it.second }.map { it.first }
        return keywordRanked + semanticOnly
    }
}
