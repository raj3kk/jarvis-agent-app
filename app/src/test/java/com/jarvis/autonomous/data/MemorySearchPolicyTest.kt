package com.jarvis.autonomous.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * M4 (1.47.0-PRO) — pure tests for the search-screen merge + provider seams.
 */
class MemorySearchPolicyTest {

    private fun keywordHit(docId: String) = DocumentHit(
        docId = docId,
        title = "Title $docId",
        source = "pasted",
        snippet = "snippet",
        score = 3,
        matchedKeywords = listOf("test"),
        titleMatched = false,
        updatedAtMs = 1000L
    )

    private fun semanticHit(docId: String) =
        SemanticDocHit(docId = docId, chunkIndex = 0, similarity = 0.87, source = "pasted")

    @Test
    fun noopProvidersReturnEmpty() {
        assertTrue(NoopSemanticSearchProvider.semanticDocHits("dentist", 5).isEmpty())
        assertTrue(NoopFieldSearchProvider.searchFields("PAN").isEmpty())
    }

    @Test
    fun mergeDedupesSemanticHitsAlreadyMatchedByKeyword() {
        val merged = MemorySearchPolicy.merge(
            keywordHits = listOf(keywordHit("a")),
            semanticHits = listOf(semanticHit("a"), semanticHit("b")),
            fieldHits = emptyList(),
            archivedHits = emptyList()
        )
        assertEquals(1, merged.keywordHits.size)
        // "a" was already a keyword hit — only "b" survives as semantic.
        assertEquals(listOf("b"), merged.semanticHits.map { it.docId })
    }

    @Test
    fun mergeKeepsFieldsAndArchivedUntouched() {
        val field = FieldHit("PAN", "ABCDE1234F", "doc se")
        val archived = ArchivedDoc("x", "Purana bill", "pdf", 1L, 2L, 10, true)
        val merged = MemorySearchPolicy.merge(
            keywordHits = emptyList(),
            semanticHits = emptyList(),
            fieldHits = listOf(field),
            archivedHits = listOf(archived)
        )
        assertEquals(listOf(field), merged.fieldHits)
        assertEquals(listOf(archived), merged.archivedHits)
    }

    @Test
    fun filterArchivedMatchesTitleCaseInsensitive() {
        val entries = listOf(
            ArchivedDoc("a", "Bijli ka bill", "pdf", 1L, 2L, 10, false),
            ArchivedDoc("b", "Dentist appointment", "pasted", 1L, 2L, 10, false)
        )
        assertEquals(listOf("a"), MemorySearchPolicy.filterArchived(entries, "BIJLI").map { it.id })
        assertEquals(listOf("b"), MemorySearchPolicy.filterArchived(entries, "dentist").map { it.id })
        assertTrue(MemorySearchPolicy.filterArchived(entries, "kuch nahi").isEmpty())
    }

    @Test
    fun filterArchivedBlankQueryIsEmptyNeverADump() {
        val entries = listOf(ArchivedDoc("a", "Bijli ka bill", "pdf", 1L, 2L, 10, false))
        assertTrue(MemorySearchPolicy.filterArchived(entries, "").isEmpty())
        assertTrue(MemorySearchPolicy.filterArchived(entries, "   ").isEmpty())
    }

    @Test
    fun similarityPercent() {
        assertEquals(87, MemorySearchPolicy.similarityPercent(0.87))
        assertEquals(100, MemorySearchPolicy.similarityPercent(1.5)) // clamped
        assertEquals(0, MemorySearchPolicy.similarityPercent(-0.2)) // clamped
    }

    @Test
    fun searchTopKIsBiggerThanRecallTopK() {
        assertTrue(MemorySearchPolicy.SEARCH_TOP_K > DocumentMemoryStore.TOP_K)
    }

    // 1.67.0-PRO (vc 132) — S9: provider resolution — an explicit
    // provider wins; null falls back to the real M1 adapter the
    // screen builds from LocalContext (the 1.40.0 default, not Noop).
    @Test
    fun resolveSemanticProviderNullFallsBackToReal() {
        assertEquals(
            NoopSemanticSearchProvider,
            MemorySearchPolicy.resolveSemanticProvider(null, NoopSemanticSearchProvider)
        )
    }

    @Test
    fun resolveSemanticProviderExplicitWinsOverReal() {
        val explicit = object : SemanticSearchProvider {
            override fun semanticDocHits(query: String, topK: Int): List<SemanticDocHit> = emptyList()
        }
        assertEquals(
            explicit,
            MemorySearchPolicy.resolveSemanticProvider(explicit, NoopSemanticSearchProvider)
        )
    }

    @Test
    fun resolveFieldProviderNullFallsBackToReal() {
        assertEquals(
            NoopFieldSearchProvider,
            MemorySearchPolicy.resolveFieldProvider(null, NoopFieldSearchProvider)
        )
    }

    @Test
    fun resolveFieldProviderExplicitWinsOverReal() {
        val explicit = object : FieldSearchProvider {
            override fun searchFields(query: String): List<FieldHit> = emptyList()
        }
        assertEquals(
            explicit,
            MemorySearchPolicy.resolveFieldProvider(explicit, NoopFieldSearchProvider)
        )
    }
}
