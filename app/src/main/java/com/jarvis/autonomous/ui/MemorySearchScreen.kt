package com.jarvis.autonomous.ui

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
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import com.jarvis.autonomous.data.DocumentMemoryStore
import com.jarvis.autonomous.data.DocumentMeta
import com.jarvis.autonomous.data.FieldHit
import com.jarvis.autonomous.data.FieldSearchProvider
import com.jarvis.autonomous.data.FieldStore
import com.jarvis.autonomous.data.FileFieldStorage
import com.jarvis.autonomous.data.MemoryClient
import com.jarvis.autonomous.data.MemorySearchPolicy
import com.jarvis.autonomous.data.MemorySearchResults
import com.jarvis.autonomous.data.NoopSemanticSearchProvider
import com.jarvis.autonomous.data.SemanticDocHit
import com.jarvis.autonomous.data.SemanticMemoryCoordinator
import com.jarvis.autonomous.data.SemanticSearchProvider
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * M4 (1.47.0-PRO) — memory search screen: "search karke yaad dilao"
 * made visible.
 *
 * Four legs, four sections (see [MemorySearchPolicy]):
 *  1. Exact milta — keyword hits from [DocumentMemoryStore.search].
 *  2. Milta-julta — semantic hits via [semanticProvider]. 1.67.0
 *     (S9): the default IS the real M1 adapter
 *     ([SemanticMemoryCoordinator]); the section is honestly
 *     empty only when a caller passes the Noop provider
 *     explicitly — never faked.
 *  3. Fields — structured fields via [fieldProvider]. 1.67.0
 *     (S9): the default IS the real M2 [FieldStore] adapter.
 *  4. Archive ho gaya — evicted docs whose title matches (local
 *     index only; the hub holds the redacted summary).
 *
 * Blank query = browse mode: pinned docs first, then the most recent
 * docs. Every doc hit can be opened (full text), pinned/unpinned,
 * or deleted (two-tap, F3: local first, then the hub copy, outcome
 * reported honestly). [onDocDeleted] is the M1 vector-prune hook —
 * TrainedJarvisScreen passes
 * `{ SemanticMemoryCoordinator.getInstance(ctx).deleteForRefAsync(it) }`.
 * Stale vectors are harmless: M1's recall skips + prunes hits whose
 * doc is gone.
 *
 * 1.67.0 (S9): [semanticProvider] / [fieldProvider] default to
 * null, meaning "use the real adapter" — a future call site that
 * omits them gets real search instead of an honestly-empty
 * section. Pass an explicit provider (or an explicit Noop, in a
 * test) to override.
 */
@Composable
fun MemorySearchScreen(
    documentMemory: DocumentMemoryStore,
    memoryClient: MemoryClient,
    semanticProvider: SemanticSearchProvider? = null,
    fieldProvider: FieldSearchProvider? = null,
    onDocDeleted: ((String) -> Unit)? = null,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    // 1.67.0 (S9): the real default adapters — M1 semantic via
    // SemanticMemoryCoordinator, M2 fields via FieldStore. Built
    // once per composition; an explicit provider passed by the
    // caller always wins (see MemorySearchPolicy.resolve*).
    val semanticMemory = remember { SemanticMemoryCoordinator.getInstance(context) }
    val fieldStore = remember { FieldStore(FileFieldStorage(context.applicationContext)) }
    val realSemanticProvider = remember {
        object : SemanticSearchProvider {
            override fun semanticDocHits(query: String, topK: Int): List<SemanticDocHit> =
                semanticMemory.semanticDocHits(query, topK).map {
                    SemanticDocHit(it.refId, it.chunkIndex, it.similarity, it.source)
                }
        }
    }
    val realFieldProvider = remember {
        object : FieldSearchProvider {
            override fun searchFields(query: String): List<FieldHit> =
                fieldStore.listFields().filter {
                    it.name.contains(query, ignoreCase = true) ||
                        it.value.contains(query, ignoreCase = true)
                }.map { FieldHit(it.name, it.value, it.source) }
        }
    }
    val resolvedSemanticProvider =
        MemorySearchPolicy.resolveSemanticProvider(semanticProvider, realSemanticProvider)
    val resolvedFieldProvider =
        MemorySearchPolicy.resolveFieldProvider(fieldProvider, realFieldProvider)
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<MemorySearchResults?>(null) }
    var semanticDisplay by remember { mutableStateOf<List<SemanticDisplay>>(emptyList()) }
    var keywordMetas by remember { mutableStateOf<Map<String, DocumentMeta>>(emptyMap()) }
    var browseDocs by remember { mutableStateOf<List<DocumentMeta>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var expandedId by remember { mutableStateOf<String?>(null) }
    var expandedText by remember { mutableStateOf("") }
    var deleteArmedId by remember { mutableStateOf<String?>(null) }
    var semanticReady by remember { mutableStateOf(false) }

    fun formatDate(ms: Long): String =
        if (ms <= 0L) "" else SimpleDateFormat("dd MMM yyyy", Locale.getDefault())
            .format(Date(ms))

    fun refreshBrowse() {
        scope.launch {
            val docs = withContext(Dispatchers.IO) {
                runCatching {
                    val pinned = documentMemory.listPinned()
                    val pinnedIds = pinned.map { it.id }.toSet()
                    val recent = documentMemory.listDocuments()
                    (pinned + recent.filter { it.id !in pinnedIds }).take(20)
                }.getOrDefault(emptyList())
            }
            browseDocs = docs
        }
    }

    fun runSearch() {
        val q = query.trim()
        scope.launch {
            busy = true
            status = ""
            semanticDisplay = emptyList()
            keywordMetas = emptyMap()
            // The IO block returns (merged results, resolved semantic
            // display, keyword metas); state is assigned on Main below
            // (never mutate Compose state from Dispatchers.IO).
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    val keyword = if (q.isBlank()) emptyList()
                    else documentMemory.search(q, MemorySearchPolicy.SEARCH_TOP_K)
                    val semantic = if (q.isBlank()) emptyList()
                    else runCatching {
                        resolvedSemanticProvider.semanticDocHits(
                            q, MemorySearchPolicy.SEARCH_SEMANTIC_TOP_K
                        )
                    }.getOrDefault(emptyList())
                    val fields = if (q.isBlank()) emptyList()
                    else runCatching { resolvedFieldProvider.searchFields(q) }
                        .getOrDefault(emptyList())
                    val archived = MemorySearchPolicy.filterArchived(
                        documentMemory.listArchived(), q
                    )
                    // Resolve semantic hits to titles/snippets here
                    // (the policy stays pure — it never touches the store).
                    val resolved = ArrayList<SemanticDisplay>()
                    for (hit in semantic) {
                        val record = runCatching {
                            documentMemory.getDocument(hit.docId)
                        }.getOrNull() ?: continue
                        val snippet = record.chunks
                            .getOrNull(hit.chunkIndex)
                            ?: record.chunks.firstOrNull().orEmpty()
                        resolved.add(
                            SemanticDisplay(
                                docId = hit.docId,
                                title = record.title,
                                source = record.source,
                                snippet = snippet,
                                similarity = hit.similarity,
                                updatedAtMs = record.updatedAtMs
                            )
                        )
                    }
                    val metas = documentMemory.listDocuments()
                        .associateBy { it.id }
                    Triple(
                        MemorySearchPolicy.merge(keyword, semantic, fields, archived),
                        resolved,
                        metas
                    )
                }.getOrNull()
            }
            busy = false
            if (outcome == null) {
                status = "Khoj nahi ho payi — dobara try karo."
                return@launch
            }
            semanticDisplay = outcome.second
            keywordMetas = outcome.third
            results = outcome.first
        }
    }

    fun togglePin(doc: DocumentMeta) {
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    if (doc.pinned) documentMemory.unpinDocument(doc.id)
                    else documentMemory.pinDocument(doc.id)
                }.getOrDefault(false)
            }
            if (ok) {
                refreshBrowse()
                if (results != null) runSearch()
            } else {
                status = "Pin nahi ho paya."
            }
        }
    }

    fun deleteDoc(doc: DocumentMeta) {
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching { documentMemory.deleteDocument(doc.id) }
                    .getOrDefault(false)
            }
            if (!ok) {
                status = "Delete nahi ho paya."
                return@launch
            }
            onDocDeleted?.invoke(doc.id)
            refreshBrowse()
            if (results != null) runSearch()
            status = when (val deleted =
                memoryClient.deleteDocumentMemory(doc.title)) {
                is MemoryClient.DeleteResult.Ok ->
                    "✓ '${doc.title}' hata diya — hub se bhi hata diya."
                is MemoryClient.DeleteResult.Err ->
                    "✓ '${doc.title}' phone se hata diya, hub se nahi hata (${deleted.reason})."
            }
        }
    }

    fun openDoc(docId: String) {
        if (expandedId == docId) {
            expandedId = null
            expandedText = ""
            return
        }
        scope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching { documentMemory.getDocument(docId)?.text }
                    .getOrDefault(null)
            }.orEmpty()
            expandedId = docId
            expandedText = text
        }
    }

    LaunchedEffect(Unit) {
        refreshBrowse()
        // The semantic leg reports readiness honestly: the resolved
        // provider is the real M1 adapter by default, so the section
        // searches; only an explicitly-passed Noop labels itself
        // "abhi nahi" instead of pretending to search.
        semanticReady = resolvedSemanticProvider !is NoopSemanticSearchProvider
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onClose) { Text("← Wapas") }
            Text(
                text = "Yaadein dhoondo",
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = JarvisTheme.DisplayFont,
                color = JarvisTheme.Primary
            )
        }
        Text(
            text = "Jo kuch Jarvis ne padha ya yaad rakha — yahan dhoondo. Pinned docs hamesha upar rehte hain; archive hue docs bhi milte hain.",
            fontSize = 13.sp,
            color = JarvisTheme.Muted
        )

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("Kya yaad dilau? (jaise: dentist, bill, PAN)") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            Button(
                onClick = { runSearch() },
                enabled = !busy && query.isNotBlank()
            ) { Text("Dhoondo") }
        }
        if (busy) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CircularProgressIndicator()
                Text(text = "Dhoond raha hoon…", fontSize = 13.sp)
            }
        }
        if (status.isNotBlank()) {
            Text(text = status, fontSize = 13.sp, color = JarvisTheme.Ink)
        }

        val res = results
        if (res == null) {
            // Browse mode: pinned first, then recent.
            if (browseDocs.isEmpty()) {
                Text(
                    text = "Abhi koi document nahi — Trained Jarvis se kuch do, Jarvis padh lega.",
                    fontSize = 13.sp,
                    color = JarvisTheme.Muted
                )
            }
            for (doc in browseDocs) {
                MemoryDocCard(
                    title = doc.title,
                    line2 = "${doc.source} · ${formatDate(doc.createdAtMs)} · ${doc.charCount} akshar",
                    snippet = "",
                    pinned = doc.pinned,
                    onOpen = { openDoc(doc.id) },
                    openLabel = if (expandedId == doc.id) "Band karo" else "Kholo",
                    expandedText = if (expandedId == doc.id) expandedText else null,
                    onTogglePin = { togglePin(doc) },
                    deleteArmed = deleteArmedId == doc.id,
                    onDelete = {
                        if (deleteArmedId == doc.id) {
                            deleteArmedId = null
                            deleteDoc(doc)
                        } else {
                            deleteArmedId = doc.id
                        }
                    },
                    onCancelDelete = { deleteArmedId = null }
                )
            }
        } else {
            // 1. Keyword hits.
            Text(
                text = "Exact milta (${res.keywordHits.size})",
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold
            )
            if (res.keywordHits.isEmpty()) {
                Text(
                    text = "Is khoj se exact kuch nahi mila.",
                    fontSize = 13.sp,
                    color = JarvisTheme.Muted
                )
            }
            for (hit in res.keywordHits) {
                val meta = keywordMetas[hit.docId]
                MemoryDocCard(
                    title = hit.title,
                    line2 = "${hit.source} · ${formatDate(hit.updatedAtMs)}",
                    snippet = hit.snippet,
                    pinned = meta?.pinned ?: false,
                    onOpen = { openDoc(hit.docId) },
                    openLabel = if (expandedId == hit.docId) "Band karo" else "Kholo",
                    expandedText = if (expandedId == hit.docId) expandedText else null,
                    onTogglePin = {
                        meta?.let { togglePin(it) }
                            ?: run { status = "Pin ke liye doc dobara kholo." }
                    },
                    deleteArmed = deleteArmedId == hit.docId,
                    onDelete = {
                        val doc = meta ?: return@MemoryDocCard
                        if (deleteArmedId == hit.docId) {
                            deleteArmedId = null
                            deleteDoc(doc)
                        } else {
                            deleteArmedId = hit.docId
                        }
                    },
                    onCancelDelete = { deleteArmedId = null }
                )
            }
            // 2. Semantic hits (milta-julta).
            Text(
                text = "Milta-julta (${semanticDisplay.size})" +
                    if (!semanticReady) " — abhi nahi (semantic provider band hai)" else "",
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold
            )
            if (semanticDisplay.isEmpty() && semanticReady) {
                Text(
                    text = "Matlab se milta kuch nahi mila.",
                    fontSize = 13.sp,
                    color = JarvisTheme.Muted
                )
            }
            for (hit in semanticDisplay) {
                MemoryDocCard(
                    title = hit.title,
                    line2 = "${hit.source} · ${formatDate(hit.updatedAtMs)} · " +
                        "milta-julta ${MemorySearchPolicy.similarityPercent(hit.similarity)}%",
                    snippet = hit.snippet,
                    pinned = false,
                    onOpen = { openDoc(hit.docId) },
                    openLabel = if (expandedId == hit.docId) "Band karo" else "Kholo",
                    expandedText = if (expandedId == hit.docId) expandedText else null,
                    onTogglePin = {},
                    deleteArmed = false,
                    onDelete = {},
                    onCancelDelete = {},
                    showPinDelete = false
                )
            }
            // 3. Field hits.
            if (res.fieldHits.isNotEmpty()) {
                Text(
                    text = "Fields (${res.fieldHits.size})",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
                for (field in res.fieldHits) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = JarvisTheme.Cream),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(text = field.name, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            Text(text = field.value, fontSize = 14.sp)
                            Text(
                                text = field.sourceLabel,
                                fontSize = 12.sp,
                                color = JarvisTheme.Muted
                            )
                        }
                    }
                }
            }
            // 4. Archived hits.
            if (res.archivedHits.isNotEmpty()) {
                Text(
                    text = "Archive ho gaya (${res.archivedHits.size})",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
                for (archived in res.archivedHits) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = JarvisTheme.Cream),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(text = archived.title, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            Text(
                                text = "${archived.source} · ${formatDate(archived.createdAtMs)} · " +
                                    "archive ${formatDate(archived.archivedAtMs)}" +
                                    if (archived.hubPushed) " · hub par bhi hai" else " · sirf yahan darj hai",
                                fontSize = 12.sp,
                                color = JarvisTheme.Muted
                            )
                        }
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
    }
}

/** A resolved semantic hit, ready to display (title + snippet). */
private data class SemanticDisplay(
    val docId: String,
    val title: String,
    val source: String,
    val snippet: String,
    val similarity: Double,
    val updatedAtMs: Long
)

@Composable
private fun MemoryDocCard(
    title: String,
    line2: String,
    snippet: String,
    pinned: Boolean,
    onOpen: () -> Unit,
    openLabel: String,
    expandedText: String?,
    onTogglePin: () -> Unit,
    deleteArmed: Boolean,
    onDelete: () -> Unit,
    onCancelDelete: () -> Unit,
    showPinDelete: Boolean = true
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = JarvisTheme.Cream),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = title + if (pinned) " · Pinned" else "",
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp
            )
            if (line2.isNotBlank()) {
                Text(text = line2, fontSize = 12.sp, color = JarvisTheme.Muted)
            }
            if (snippet.isNotBlank()) {
                Text(text = snippet, fontSize = 13.sp)
            }
            if (expandedText != null) {
                Text(text = expandedText, fontSize = 13.sp)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onOpen) { Text(openLabel) }
                if (showPinDelete) {
                    OutlinedButton(onClick = onTogglePin) {
                        Text(if (pinned) "Pinned ✓" else "Pin karo")
                    }
                    OutlinedButton(onClick = onDelete) {
                        Text(if (deleteArmed) "Pakka hatao?" else "Hatao")
                    }
                    if (deleteArmed) {
                        OutlinedButton(onClick = onCancelDelete) { Text("Ruko") }
                    }
                }
            }
        }
    }
}
