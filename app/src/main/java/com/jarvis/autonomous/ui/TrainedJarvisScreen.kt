package com.jarvis.autonomous.ui

import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.jarvis.autonomous.agent.TrainedSach239
import com.jarvis.autonomous.data.DocumentMemoryStore
import com.jarvis.autonomous.data.DocumentMeta
import com.jarvis.autonomous.data.FieldHit
import com.jarvis.autonomous.data.FieldSearchProvider
import com.jarvis.autonomous.data.FieldStore
import com.jarvis.autonomous.data.FileDocumentStorage
import com.jarvis.autonomous.data.FileFieldStorage
import com.jarvis.autonomous.data.FilePatternStorage
import com.jarvis.autonomous.data.JarvisPreferences
import com.jarvis.autonomous.data.JarvisStateRepository
import com.jarvis.autonomous.data.JarvisStore
import com.jarvis.autonomous.data.JarvisStorePatternStorage
import com.jarvis.autonomous.data.LearnedPatternStore
import com.jarvis.autonomous.data.MemoryClient
import com.jarvis.autonomous.data.OssOcrAbRecord
import com.jarvis.autonomous.data.OssOcrCoordinator
import com.jarvis.autonomous.data.OssOcrModelDownloader
import com.jarvis.autonomous.data.OssOcrPolicy
import com.jarvis.autonomous.data.SemanticDocHit
import com.jarvis.autonomous.data.SemanticMemoryCoordinator
import com.jarvis.autonomous.data.SemanticSearchProvider
import com.jarvis.autonomous.data.TrainedIngestion
import com.jarvis.autonomous.service.JarvisForegroundService
import com.jarvis.autonomous.ui.overlay.HudMemoryPolicy
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * R2.1 (1.17.0-PRO) — Trained Jarvis tab (tab 9).
 *
 * "Jo dikha de user, Jarvis pura padh ke yaad rakhega" — the user
 * hands Jarvis a document / PDF / photo / link / voice note, Jarvis
 * reads it, remembers it on-device (I1 DocumentMemoryStore), and can
 * work from it (doc recall in handleUserCommand). Every ingested doc
 * also pushes a summary to the hub's shared memory (kind
 * "document") so Main and the admin side can recall it too.
 *
 * Per-doc labels (what the store guarantees): "Jarvis ne padha ✓"
 * (the text was read and stored), "yaad hai ✓" (it is indexed and
 * searchable), "isse kaam kar sakta hai" (doc recall feeds it to the
 * planner/Talker as labelled context).
 *
 * The screen owns its own DocumentMemoryStore / LearnedPatternStore
 * instances (same pattern as the Memory & Logs tab's doc UI in
 * MainActivity) — MainActivity talks to the engine only via service
 * intents, so the engine's instances are not reachable here. The
 * pattern store picks the Jarvis Store backing once migrated, same
 * conditional as the engine.
 */
@Composable
fun TrainedJarvisScreen() {
    val context = LocalContext.current
    val documentMemory = remember {
        DocumentMemoryStore(FileDocumentStorage(context.applicationContext))
    }
    val patternStore = remember {
        LearnedPatternStore(
            if (JarvisStore.isMigrated()) JarvisStorePatternStorage()
            else FilePatternStorage(context.applicationContext)
        )
    }
    val memoryClient = remember { MemoryClient(context.applicationContext) }
    // 1.45.0 (M2): the on-device FieldStore for the detail-fill card
    // below (same file as the engine/ingestion instances).
    val fieldStore = remember { FieldStore(FileFieldStorage(context.applicationContext)) }
    val scope = rememberCoroutineScope()
    // 1.40.0 (M1): local semantic memory — shared singleton with
    // the engine (ingest embeds + delete prunes vectors).
    val semanticMemory = remember { SemanticMemoryCoordinator.getInstance(context) }
    val ingestion = remember {
        TrainedIngestion(context, documentMemory, memoryClient, semanticMemory)
    }

    var docs by remember { mutableStateOf<List<DocumentMeta>>(emptyList()) }
    var search by remember { mutableStateOf("") }
    // M4 (1.47.0): the memory search screen ("Yaadein dhoondo") —
    // shown in place of this tab until the user goes back.
    var showSearch by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var pasteTitle by remember { mutableStateOf("") }
    var pasteText by remember { mutableStateOf("") }
    // 1.45.0 (M2): HUD detail-fill input (same write the 1.38.0 HUD
    // will make) — a typed detail is a FIELD, not a document.
    var detailName by remember { mutableStateOf("") }
    var detailValue by remember { mutableStateOf("") }
    var linkUrl by remember { mutableStateOf("") }
    var deleteArmedId by remember { mutableStateOf<String?>(null) }
    // 2.3.9 A7: view user ke haath me + personal-detail rok.
    var viewDocId by remember { mutableStateOf<String?>(null) }
    var viewText by remember { mutableStateOf("") }
    var photoUri by remember { mutableStateOf<Uri?>(null) }
    // 1.46.0 (M3 — OSS OCR): mode + A/B state for the OCR card.
    val prefs = remember { JarvisPreferences(context.applicationContext) }
    var ocrMode by remember { mutableStateOf(prefs.ossOcrMode) }
    var ocrStatus by remember { mutableStateOf("") }
    var abRecord by remember { mutableStateOf<OssOcrAbRecord?>(null) }
    var abBusy by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    val memoryPushVersion by JarvisStateRepository.memoryPushVersion.collectAsState()
    // R3.3: an overlay-requested ingest gets a spoken confirmation
    // ("Padh liya, yaad rakhunga") from the Talker on success.
    var overlayIngestPending by remember { mutableStateOf(false) }
    val linkFocusRequester = remember { FocusRequester() }

    fun speakOverlayConfirmation() {
        val intent = Intent(context, JarvisForegroundService::class.java).apply {
            action = JarvisForegroundService.ACTION_SPEAK_TEXT
            putExtra(JarvisForegroundService.EXTRA_SPEAK_TEXT, "Padh liya, yaad rakhunga.")
        }
        runCatching { context.startService(intent) }
    }

    fun refresh() {
        docs = runCatching { documentMemory.listDocuments() }.getOrDefault(emptyList())
    }

    LaunchedEffect(Unit) { refresh() }

    // MEMORY_PUSH (R2.4): the hub has new shared memories — pull them
    // and cache the document summaries + admin instructions on-device.
    LaunchedEffect(memoryPushVersion) {
        if (memoryPushVersion == 0) return@LaunchedEffect
        when (val pulled = memoryClient.pullMemories()) {
            is MemoryClient.PullOutcome.Ok -> {
                val cached = memoryClient.applyPullToDeviceStores(
                    pulled.result, documentMemory, patternStore
                )
                status = "Hub se ${pulled.result.memories.size} yaadein aayi — " +
                    "${cached.first} doc aur ${cached.second} instruction phone par save hue."
                refresh()
            }
            is MemoryClient.PullOutcome.Err -> {
                status = "Hub se yaadein nahi aayi (${pulled.reason}) — phone wale docs yahin hain."
            }
        }
    }

    fun runIngest(block: suspend () -> TrainedIngestion.IngestResult) {
        scope.launch {
            busy = true
            status = "Padh raha hoon…"
            val result = runCatching { block() }
                .getOrElse { TrainedIngestion.IngestResult.Err(it.javaClass.simpleName) }
            busy = false
            when (result) {
                is TrainedIngestion.IngestResult.Ok -> {
                    val detailPart = if (result.detail.isNotBlank()) " ${result.detail}" else ""
                    status = "✓ ${result.title} — ${result.chars} akshar padhe.$detailPart ${result.d1Note}" +
                        if (result.fieldsSaved > 0) " ${result.fieldsSaved} details bhi yaad rakhe." else "" +
                        // M4: this save evicted older docs — say so
                        // honestly (they are archived, not lost).
                        if (result.archivedCount > 0) {
                            " · ${result.archivedCount} purana doc archive hua " +
                                "(${result.archivedPushed} hub par bhi)."
                        } else ""
                    pasteTitle = ""
                    pasteText = ""
                    linkUrl = ""
                    refresh()
                    // 1.38.0: the HUD's stored-text view — read the
                    // stored text back and publish it (title + chars
                    // + snippet + hub note), so the user can see
                    // what Jarvis remembered, from the HUD itself.
                    // (The ingest does NOT auto-show the HUD: the
                    // user is looking at this tab, which already
                    // shows the status line above.)
                    val storedText = runCatching {
                        documentMemory.getDocument(result.docId)?.text.orEmpty()
                    }.getOrDefault("")
                    JarvisStateRepository.setLastIngestedDoc(
                        JarvisStateRepository.IngestedDocView(
                            docId = result.docId,
                            title = result.title,
                            chars = result.chars,
                            snippet = HudMemoryPolicy.snippet(storedText),
                            d1Note = result.d1Note,
                            atMs = System.currentTimeMillis()
                        )
                    )
                    // R3.3: the overlay asked for this ingest — the
                    // Talker confirms aloud (O-T9).
                    if (overlayIngestPending) {
                        overlayIngestPending = false
                        speakOverlayConfirmation()
                    }
                }
                is TrainedIngestion.IngestResult.Err -> {
                    status = "✗ ${result.reason}"
                }
            }
        }
    }

    val pickFile = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val mime = runCatching { context.contentResolver.getType(uri) }.getOrNull() ?: ""
        when {
            mime == "application/pdf" || uri.toString().endsWith(".pdf", ignoreCase = true) -> {
                val name = runCatching {
                    context.contentResolver.query(uri, null, null, null, null)?.use { c ->
                        if (c.moveToFirst()) {
                            val idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                            if (idx >= 0) c.getString(idx) else null
                        } else null
                    }
                }.getOrNull() ?: "document.pdf"
                runIngest { ingestion.ingestPdf(uri, name) }
            }
            mime.startsWith("image/") -> {
                runIngest { ingestion.ingestImage(uri, "photo") }
            }
            else -> {
                val text = runCatching {
                    context.contentResolver.openInputStream(uri)?.use {
                        it.readBytes().toString(Charsets.UTF_8)
                    }
                }.getOrNull() ?: ""
                runIngest { ingestion.ingestText("file", text, "pasted") }
            }
        }
    }

    val takePhoto = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicture()
    ) { ok ->
        val uri = photoUri
        if (ok && uri != null) runIngest { ingestion.ingestImage(uri, "photo") }
    }

    // 1.46.0 (M3 — OSS OCR): A/B picker — one photo, every ready
    // engine reads it, the record shows all three side by side.
    val pickAbImage = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            abBusy = true
            ocrStatus = "A/B chal raha hai…"
            val record = withContext(Dispatchers.IO) {
                runCatching {
                    val bitmap = context.contentResolver.openInputStream(uri)?.use {
                        BitmapFactory.decodeStream(it)
                    } ?: return@runCatching null
                    val longSide = maxOf(bitmap.width, bitmap.height)
                    val scaled = if (longSide <= OssOcrPolicy.TESSERACT_MAX_SIDE) bitmap
                    else {
                        val scale = OssOcrPolicy.TESSERACT_MAX_SIDE.toFloat() / longSide
                        android.graphics.Bitmap.createScaledBitmap(
                            bitmap,
                            (bitmap.width * scale).toInt(),
                            (bitmap.height * scale).toInt(),
                            true
                        )
                    }
                    val pixels = IntArray(scaled.width * scaled.height)
                    scaled.getPixels(pixels, 0, scaled.width, 0, 0, scaled.width, scaled.height)
                    val label = uri.lastPathSegment?.takeLast(40) ?: "photo"
                    val record = OssOcrCoordinator.getInstance(context)
                        .abCompare(pixels, scaled.width, scaled.height, label)
                    runCatching { scaled.recycle() }
                    if (bitmap !== scaled) runCatching { bitmap.recycle() }
                    record
                }.getOrNull()
            }
            abBusy = false
            if (record == null) {
                ocrStatus = "A/B nahi chala — photo khul nahi payi."
            } else {
                abRecord = record
                ocrStatus = "A/B taiyaar — neeche teeno engines ka result hai."
            }
        }
    }

    // 1.46.0 (M3): engine readiness line on first show.
    LaunchedEffect(Unit) {
        ocrStatus = runCatching {
            OssOcrCoordinator.getInstance(context).engineStatus().values.joinToString(" · ")
        }.getOrDefault("")
    }

    val speakLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val spoken = result.data
            ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            ?.firstOrNull().orEmpty()
        if (spoken.isNotBlank()) {
            pasteText = spoken
            status = "Bola hua text aa gaya — 'Yaad rakho' dabao."
        }
    }

    fun startPhoto() {
        val file = File(context.cacheDir, "trained-photo-${System.currentTimeMillis()}.jpg")
        val uri = runCatching {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        }.getOrNull() ?: return
        photoUri = uri
        takePhoto.launch(uri)
    }

    fun startSpeech() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
            )
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Bolo — Jarvis yaad rakhega")
        }
        runCatching { speakLauncher.launch(intent) }
    }

    // R3.3: overlay panel asked for a picker — launch it once,
    // then clear. The ingestion itself runs the normal runIngest
    // path (same as the on-screen buttons); the spoken
    // confirmation fires from there (overlayIngestPending).
    val overlayAction by JarvisStateRepository.overlayAction.collectAsState()
    LaunchedEffect(overlayAction) {
        val action = overlayAction ?: return@LaunchedEffect
        JarvisStateRepository.setOverlayAction(null)
        overlayIngestPending = true
        when (action) {
            JarvisStateRepository.OverlayAction.ADD_DOC -> pickFile.launch("*/*")
            JarvisStateRepository.OverlayAction.ADD_IMAGE -> startPhoto()
            JarvisStateRepository.OverlayAction.ADD_LINK -> {
                status = "Link paste karo, phir 'Padho' dabao."
                runCatching { linkFocusRequester.requestFocus() }
            }
        }
    }

    val stats = remember(docs) {
        runCatching { documentMemory.stats() }.getOrNull()
    }
    val pinnedCount = docs.count { it.pinned }
    val shownDocs = if (search.isBlank()) docs else docs.filter {
        it.title.contains(search, ignoreCase = true) ||
            it.keywords.any { kw -> kw.contains(search, ignoreCase = true) }
    }

    // M4: the search screen replaces this tab while open (early
    // return AFTER all remembers/LaunchedEffects above — hooks must
    // run unconditionally). M1 + M2 legs wired at the 1.47.0
    // rebase (see BUILD_NOTES rebase notes): semantic via
    // SemanticMemoryCoordinator, fields via the screen's
    // FieldStore, delete prunes vectors via deleteForRefAsync.
    if (showSearch) {
        MemorySearchScreen(
            documentMemory = documentMemory,
            memoryClient = memoryClient,
            semanticProvider = object : SemanticSearchProvider {
                override fun semanticDocHits(query: String, topK: Int): List<SemanticDocHit> =
                    semanticMemory.semanticDocHits(query, topK).map {
                        SemanticDocHit(it.refId, it.chunkIndex, it.similarity, it.source)
                    }
            },
            fieldProvider = object : FieldSearchProvider {
                override fun searchFields(query: String): List<FieldHit> =
                    fieldStore.listFields().filter {
                        it.name.contains(query, ignoreCase = true) ||
                            it.value.contains(query, ignoreCase = true)
                    }.map { FieldHit(it.name, it.value, it.source) }
            },
            onDocDeleted = { semanticMemory.deleteForRefAsync(it) },
            onClose = { showSearch = false }
        )
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        SectionTitle("Trained Jarvis")
        Text(
            text = "Document, PDF, photo, link ya bolo — Jarvis padh ke yaad rakhega, aur us se kaam kar payega.",
            fontSize = 13.sp,
            color = JarvisTheme.Muted
        )
        // 2.3.9 A7 trained sach: personal detail nahi,
        // view/delete user haath me, hub summary sach.
        Card(colors = CardDefaults.cardColors(containerColor = JarvisTheme.Cream)) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Yaad ka sach bhai",
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )
                TrainedSach239.sachLines(docs.size).forEach { line ->
                    Text(text = "• $line", fontSize = 12.sp, color = JarvisTheme.Ink)
                }
            }
        }
        Text(
            text = "Yaad rakhe documents (${docs.size}/${DocumentMemoryStore.MAX_DOCUMENTS})" +
                (stats?.let { " · ${(it.totalBytes / 1024)} KB / 20 MB" } ?: "") +
                if (pinnedCount > 0) " · $pinnedCount pinned" else "",
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold
        )

        if (busy) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CircularProgressIndicator()
                Text(text = "Padh raha hoon…", fontSize = 13.sp)
            }
        }
        if (status.isNotBlank()) {
            Text(text = status, fontSize = 13.sp, color = JarvisTheme.Ink)
        }

        // Upload row.
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { pickFile.launch("*/*") }, enabled = !busy) {
                Text("File chuno")
            }
            OutlinedButton(onClick = { startPhoto() }, enabled = !busy) {
                Text("Photo lo")
            }
            OutlinedButton(onClick = { startSpeech() }, enabled = !busy) {
                Text("Bolo")
            }
        }

        // Link.
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = linkUrl,
                onValueChange = { linkUrl = it },
                label = { Text("Link daalo (https://…)") },
                singleLine = true,
                modifier = Modifier.weight(1f).focusRequester(linkFocusRequester)
            )
            Button(
                onClick = { runIngest { ingestion.ingestLink(linkUrl) } },
                enabled = !busy && linkUrl.isNotBlank()
            ) { Text("Padho") }
        }

        // Paste.
        Card(colors = CardDefaults.cardColors(containerColor = JarvisTheme.Cream)) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = pasteTitle,
                    onValueChange = { pasteTitle = it },
                    label = { Text("Title (khali ho to auto)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = pasteText,
                    onValueChange = {
                        pasteText = it
                    },
                    label = { Text("Text likho ya bolo — Jarvis yaad rakhega") },
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = {
                        // 2.3.9 checker M4 HARD ROK: password/
                        // OTP/key jaisa lage to save kabhi
                        // nahi — dobara dabane par bhi nahi
                        // (purana pakka-dabao rasta band; asal
                        // rok TrainedIngestion funnel par bhi).
                        val wajah = TrainedSach239.personalDetailWajah(pasteText)
                        if (wajah != null) {
                            status = TrainedSach239.rokLine(wajah)
                        } else {
                            runIngest {
                                ingestion.ingestText(pasteTitle.ifBlank { "note" }, pasteText, "pasted")
                            }
                        }
                    },
                    enabled = !busy && pasteText.isNotBlank()
                ) { Text("Yaad rakho") }
            }
        }

        // 1.45.0 (M2): detail-fill — a typed detail is a FIELD, not a
        // document. Writes straight to the on-device FieldStore
        // (confirmed, never hub-synced); no doc round-trip. This is
        // the same write the 1.38.0 HUD detail-fill input will make.
        Card(colors = CardDefaults.cardColors(containerColor = JarvisTheme.SuccessTint)) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = detailName,
                    onValueChange = { detailName = it },
                    label = { Text("Detail ka naam (jaise: Phone, Email)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = detailValue,
                    onValueChange = { detailValue = it },
                    label = { Text("Value") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = {
                        scope.launch {
                            val ok = runCatching {
                                withContext(Dispatchers.IO) {
                                    fieldStore.saveDetailField(detailName, detailValue)
                                }
                            }.getOrDefault(false)
                            status = if (ok) {
                                "✓ '${detailName.trim()}' yaad rakha — form bharte waqt istemal hoga."
                            } else {
                                "✗ Detail save nahi hua — naam/value check karo (OTP/password save nahi hote)."
                            }
                            if (ok) {
                                detailName = ""
                                detailValue = ""
                            }
                        }
                    },
                    enabled = !busy && detailName.isNotBlank() && detailValue.isNotBlank()
                ) { Text("Detail yaad rakho") }
            }
        }

        // Hub pull.
        OutlinedButton(
            onClick = {
                scope.launch {
                    busy = true
                    when (val pulled = memoryClient.pullMemories()) {
                        is MemoryClient.PullOutcome.Ok -> {
                            val cached = memoryClient.applyPullToDeviceStores(
                                pulled.result, documentMemory, patternStore
                            )
                            status = "Hub se ${pulled.result.memories.size} yaadein aayi — " +
                                "${cached.first} doc aur ${cached.second} instruction phone par save hue."
                            refresh()
                        }
                        is MemoryClient.PullOutcome.Err -> {
                            status = "Hub se yaadein nahi aayi (${pulled.reason})."
                        }
                    }
                    busy = false
                }
            },
            enabled = !busy
        ) { Text("Hub se nayi yaadein lao") }

        // 1.46.0 (M3 — OSS OCR): engine mode + models + A/B compare.
        // Default ML Kit — OSS tabhi chalta hai jab user mode badle;
        // A/B record hi woh saboot hai jisse ML Kit kabhi hat sakta hai.
        Card(colors = CardDefaults.cardColors(containerColor = JarvisTheme.SuccessTint)) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "OCR — photo kaise padhe",
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )
                Text(
                    text = "Default ML Kit hai. Tesseract / PaddleOCR (open-source) " +
                        "chunne se pehle uska model download karna hoga (Wi-Fi).",
                    fontSize = 12.sp,
                    color = JarvisTheme.Ink
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for ((key, label) in listOf(
                        "mlkit" to "ML Kit",
                        "tesseract" to "Tesseract",
                        "paddle" to "PaddleOCR",
                        "auto" to "Auto-OSS"
                    )) {
                        if (ocrMode == key) {
                            Button(
                                onClick = { },
                                enabled = false
                            ) { Text(label) }
                        } else {
                            OutlinedButton(
                                onClick = {
                                    prefs.ossOcrMode = key
                                    ocrMode = key
                                    ocrStatus = runCatching {
                                        OssOcrCoordinator.getInstance(context)
                                            .engineStatus().values.joinToString(" · ")
                                    }.getOrDefault("")
                                },
                                enabled = !busy
                            ) { Text(label) }
                        }
                    }
                }
                if (ocrStatus.isNotBlank()) {
                    Text(text = ocrStatus, fontSize = 12.sp, color = JarvisTheme.Ink)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                busy = true
                                ocrStatus = "Models download ho rahe hain (Wi-Fi)…"
                                val res = withContext(Dispatchers.IO) {
                                    runCatching {
                                        OssOcrModelDownloader.downloadMissing(context)
                                    }.getOrNull()
                                }
                                busy = false
                                ocrStatus = res?.note
                                    ?: "Download nahi hua — dobara try karo."
                            }
                        },
                        enabled = !busy
                    ) { Text("OCR models download karo") }
                    OutlinedButton(
                        onClick = { pickAbImage.launch("image/*") },
                        enabled = !busy && !abBusy
                    ) { Text(if (abBusy) "A/B chal raha…" else "OCR compare karo") }
                }
                if (abRecord != null) {
                    val record = abRecord!!
                    Text(
                        text = record.formatForDisplay(),
                        fontSize = 12.sp,
                        color = JarvisTheme.Ink
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(record.formatForDisplay()))
                                ocrStatus = "A/B result copy ho gaya."
                            }
                        ) { Text("Copy karo") }
                        OutlinedButton(onClick = { abRecord = null }) { Text("Band karo") }
                    }
                }
            }
        }

        // Search (M4: the full search screen lives behind this button).
        OutlinedButton(
            onClick = { showSearch = true },
            enabled = !busy
        ) { Text("Yaadein dhoondo (search)") }
        OutlinedTextField(
            value = search,
            onValueChange = { search = it },
            label = { Text("Documents me dhoondo") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        // Doc list.
        if (shownDocs.isEmpty()) {
            Text(
                text = if (docs.isEmpty()) "Abhi koi document nahi — upar se kuch do, Jarvis padh lega."
                else "Is khoj ke liye kuch nahi mila.",
                fontSize = 13.sp,
                color = JarvisTheme.Muted
            )
        }
        for (doc in shownDocs) {
            Card(
                colors = CardDefaults.cardColors(containerColor = JarvisTheme.Cream),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(text = doc.title + if (doc.pinned) " · Pinned" else "", fontWeight = FontWeight.Bold, fontSize = 14.sp, fontFamily = JarvisTheme.DisplayFont)
                    Text(
                        text = "Jarvis ne padha ✓ · yaad hai ✓ · isse kaam kar sakta hai",
                        fontSize = 12.sp,
                        color = JarvisTheme.Success
                    )
                    Text(
                        text = "${doc.source} · ${doc.charCount} akshar",
                        fontSize = 12.sp,
                        color = JarvisTheme.Muted
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        // 2.3.9 A7: view user ke haath me —
                        // jo yaad hai wahi pura dikhao.
                        OutlinedButton(
                            onClick = {
                                if (viewDocId == doc.id) {
                                    viewDocId = null
                                    viewText = ""
                                } else {
                                    val id = doc.id
                                    scope.launch {
                                        val text = withContext(Dispatchers.IO) {
                                            runCatching {
                                                documentMemory.getDocument(id)?.text.orEmpty()
                                            }.getOrDefault("")
                                        }
                                        viewDocId = id
                                        viewText = text
                                        status = if (text.isBlank()) {
                                            "Is document ka text nahi mila bhai — yaad khaali hai, jhooth nahi bolunga."
                                        } else {
                                            TrainedSach239.viewLine(doc.title, text.length)
                                        }
                                    }
                                }
                            }
                        ) {
                            Text(if (viewDocId == doc.id) "Band karo" else "Dekho")
                        }
                        // M4: pin — a pinned doc is never evicted.
                        OutlinedButton(
                            onClick = {
                                val id = doc.id
                                val pinned = doc.pinned
                                scope.launch {
                                    val ok = withContext(Dispatchers.IO) {
                                        runCatching {
                                            if (pinned) documentMemory.unpinDocument(id)
                                            else documentMemory.pinDocument(id)
                                        }.getOrDefault(false)
                                    }
                                    if (ok) refresh() else status = "Pin nahi ho paya."
                                }
                            }
                        ) {
                            Text(if (doc.pinned) "Pinned ✓" else "Pin karo")
                        }
                        OutlinedButton(
                            onClick = {
                                if (deleteArmedId == doc.id) {
                                    // F3 (1.28.0): local delete first
                                    // (unchanged), then the hub copy — and
                                    // the outcome is reported honestly,
                                    // never claimed.
                                    deleteArmedId = null
                                    val title = doc.title
                                    val docId = doc.id
                                    scope.launch {
                                        val ok = runCatching {
                                            documentMemory.deleteDocument(docId)
                                        }.getOrDefault(false)
                                        if (!ok) {
                                            status = "Delete nahi ho paya."
                                            refresh()
                                            return@launch
                                        }
                                        // 1.40.0 (M1): the deleted doc's
                                        // vectors go too.
                                        semanticMemory.deleteForRefAsync(docId)
                                        refresh()
                                        status = when (val deleted =
                                            memoryClient.deleteDocumentMemory(title)) {
                                            is MemoryClient.DeleteResult.Ok ->
                                                "✓ '$title' hata diya — hub se bhi hata diya."
                                            is MemoryClient.DeleteResult.Err ->
                                                "✓ '$title' phone se hata diya, hub se nahi hata (${deleted.reason})."
                                        }
                                    }
                                } else {
                                    deleteArmedId = doc.id
                                }
                            }
                        ) {
                            Text(if (deleteArmedId == doc.id) "Pakka hatao?" else "Hatao")
                        }
                        if (deleteArmedId == doc.id) {
                            OutlinedButton(onClick = { deleteArmedId = null }) {
                                Text("Ruko")
                            }
                        }
                    }
                    if (viewDocId == doc.id && viewText.isNotBlank()) {
                        Text(
                            text = viewText.take(4000) +
                                if (viewText.length > 4000) "\n… (aage ka text yahan kata hai bhai, yaad pura hai)" else "",
                            fontSize = 12.sp,
                            color = JarvisTheme.Ink
                        )
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
    }
}
