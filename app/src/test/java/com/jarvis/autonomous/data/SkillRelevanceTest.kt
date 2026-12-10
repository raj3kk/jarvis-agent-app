package com.jarvis.autonomous.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.56.0-PRO (vc 121) — unit tests for the relevance pre-filter
 * (superpowers Phase 3): IDF-weighted keyword ranking + Hinglish
 * synonyms + instructions haystack + embedding fusion.
 * Pure JVM tests: the ranker is a pure function on InstalledSkill
 * lists (+ an optional embedding-scores map) — no Android, no
 * network, no model.
 */
class SkillRelevanceTest {

    private fun skill(
        id: String,
        name: String,
        trigger: String,
        description: String,
        instructions: String = ""
    ) = InstalledSkill(
        id = id,
        name = name,
        trigger = trigger,
        description = description,
        instructions = instructions,
        allowedTools = emptyList(),
        gate = "none"
    )

    private val weather = skill(
        id = "cat-weather-news",
        name = "Weather News",
        trigger = "weather forecast",
        description = "Current weather and forecast",
        instructions = "Fetch Open-Meteo, then speak the temperature."
    )

    private val music = skill(
        id = "cat-music-media",
        name = "Music Media",
        trigger = "play music song",
        description = "Play music on the phone",
        instructions = "Use the media session to start playback."
    )

    private val reminders = skill(
        id = "cat-reminders",
        name = "Reminders",
        trigger = "yaad dilao reminder lagao",
        description = "Set a reminder for a time",
        instructions = "Ask the time, then schedule."
    )

    private val briefing = skill(
        id = "cat-morning-briefing",
        name = "Morning Briefing",
        trigger = "subah ki khabar briefing",
        description = "Morning news and weather briefing",
        instructions = "Read the news, then speak it."
    )

    @Test
    fun `hinglish synonym matches the english trigger`() {
        // "mausam" expands to "weather" — the skill whose trigger
        // says "weather forecast" matches a Hinglish goal.
        val ranked = SkillRelevance.rankSkillsForGoal(
            "mausam kaisa hai",
            listOf(music, reminders, weather)
        )
        assertEquals(listOf(weather), ranked)
    }

    @Test
    fun `instructions join the haystack`() {
        // No goal word appears in the trigger/name/description —
        // only the playbook ("temperature") matches.
        val ranked = SkillRelevance.rankSkillsForGoal(
            "temperature batao",
            listOf(music, reminders, weather)
        )
        assertEquals(listOf(weather), ranked)
    }

    @Test
    fun `higher overlap still wins over single-word match`() {
        // Same contract as SkillsPromptContextTest (keyword leg
        // preserved): "yaad" + "dilao" hit Reminders (2);
        // "subah" hits Briefing (1).
        val ranked = SkillRelevance.rankSkillsForGoal(
            "kal subah yaad dilao",
            listOf(briefing, reminders, weather)
        )
        assertEquals(reminders, ranked.first())
        assertEquals(briefing, ranked[1])
    }

    @Test
    fun `idf breaks ties toward the rarer word`() {
        // All three skills match exactly one goal word, but
        // "beta" appears in one haystack while "alpha" appears
        // in two — the rarer word's skill ranks first, and the
        // two "alpha" skills keep hub order after it.
        val alphaOne = skill("s-alpha-1", "Alpha One", "alpha", "first alpha skill")
        val beta = skill("s-beta", "Beta", "beta", "only beta skill")
        val alphaTwo = skill("s-alpha-2", "Alpha Two", "alpha extra", "second alpha skill")
        val ranked = SkillRelevance.rankSkillsForGoal(
            "alpha beta",
            listOf(alphaOne, beta, alphaTwo)
        )
        assertEquals(beta, ranked.first())
        assertEquals(listOf(beta, alphaOne, alphaTwo), ranked)
    }

    @Test
    fun `no match returns empty`() {
        val ranked = SkillRelevance.rankSkillsForGoal(
            "ek website banao",
            listOf(briefing, reminders, weather)
        )
        assertTrue(ranked.isEmpty())
    }

    @Test
    fun `empty goal returns all in hub order`() {
        val ranked = SkillRelevance.rankSkillsForGoal(
            "",
            listOf(weather, reminders, briefing)
        )
        assertEquals(listOf(weather, reminders, briefing), ranked)
    }

    @Test
    fun `short goal words are ignored`() {
        val ranked = SkillRelevance.rankSkillsForGoal(
            "do ek",
            listOf(briefing, reminders, weather)
        )
        assertTrue(ranked.isEmpty())
    }

    @Test
    fun `embedding-only match appends after keyword matches`() {
        // "forecast" is a keyword hit for weather; music has no
        // keyword hit but a high cosine — it appends AFTER the
        // keyword match, never before it (fusion order D3).
        val ranked = SkillRelevance.rankSkillsForGoal(
            "forecast batao",
            listOf(music, weather),
            embeddingScores = mapOf("cat-music-media" to 0.81, "cat-weather-news" to 0.62)
        )
        assertEquals(listOf(weather, music), ranked)
    }

    @Test
    fun `embedding below threshold is not admitted`() {
        // Cosine 0.40 < 0.55 — the skill stays out even though a
        // score exists for it.
        val ranked = SkillRelevance.rankSkillsForGoal(
            "forecast batao",
            listOf(music, weather),
            embeddingScores = mapOf("cat-music-media" to 0.40)
        )
        assertEquals(listOf(weather), ranked)
    }

    @Test
    fun `embedding-only match is admitted when keywords miss entirely`() {
        // No goal word matches any haystack; the semantic leg
        // still finds the music skill (cosine 0.78).
        val ranked = SkillRelevance.rankSkillsForGoal(
            "kuch sunao",
            listOf(music, weather),
            embeddingScores = mapOf("cat-music-media" to 0.78, "cat-weather-news" to 0.21)
        )
        assertEquals(listOf(music), ranked)
    }

    @Test
    fun `null embedding scores mean keyword-only`() {
        val ranked = SkillRelevance.rankSkillsForGoal(
            "forecast batao",
            listOf(music, weather),
            embeddingScores = null
        )
        assertEquals(listOf(weather), ranked)
    }

    @Test
    fun `embedding scores use cosine similarity`() {
        // Identical vectors score 1.0; an orthogonal vector
        // scores 0.0; a mismatched-length vector scores 0.0.
        val goal = floatArrayOf(1f, 0f, 0f)
        val scores = SkillRelevance.embeddingScoresFor(
            goal,
            mapOf(
                "a" to floatArrayOf(1f, 0f, 0f),
                "b" to floatArrayOf(0f, 1f, 0f),
                "c" to floatArrayOf(1f, 0f)
            )
        )
        assertEquals(1.0, scores["a"]!!, 1e-9)
        assertEquals(0.0, scores["b"]!!, 1e-9)
        assertEquals(0.0, scores["c"]!!, 1e-9)
    }

    @Test
    fun `cache text is trigger plus name plus description`() {
        val text = SkillEmbeddingCache.textForSkill(weather)
        assertTrue(text.contains("weather forecast"))
        assertTrue(text.contains("Weather News"))
        assertTrue(text.contains("Current weather and forecast"))
    }
}
