package com.jarvis.autonomous.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.autonomous.data.ChatEntry
import com.jarvis.autonomous.data.ChatExportText
import com.jarvis.autonomous.data.ChatSection
import com.jarvis.autonomous.data.ChatSectionOps
import com.jarvis.autonomous.data.ChatSectionStore
import com.jarvis.autonomous.agent.ResumeGate2010

/**
 * 1.68.0 — the chat side panel (U6): all chats, separate and
 * switchable, like Muse's sidebar.
 *
 * A chat IS a section (no new store, no migration — §5.2): each
 * [ChatSection] is listed as a chat (title + live/archive count +
 * last-message preview + time), latest first. The panel lives on
 * the Command tab only, as a right-edge slide-over (~85% width,
 * max 340 dp) + scrim over the transcript — NOT a second
 * ModalNavigationDrawer (Compose supports one drawer per scaffold;
 * a second fights the first one's gestures and back handler).
 * Back closes the panel first; the transcript's ScrollState is
 * untouched by the panel, so closing returns to the exact scroll
 * position. The list scrolls vertically on its own (the drawer
 * lesson, §6.1: a list that cannot scroll is a bug).
 *
 * Privacy: on-device only, no hub sync, no new permission.
 */
@Composable
fun ChatSidePanel(
    visible: Boolean,
    sections: List<ChatSection>,
    chatHistory: List<ChatEntry>,
    /** Archived turns per section id (from JarvisPreferences). */
    archiveCounts: Map<String, Int>,
    selectedSectionId: String?,
    onSelectSection: (String?) -> Unit,
    onCreateSection: () -> Unit,
    onRenameSection: (String, String) -> Unit,
    onDeleteSection: (String) -> Unit,
    // 1.75.0 (VOICE_FIX C5): merge into previous chat —
    // moved here when Command lost its grouping headers.
    onMergeSection: (String) -> Unit = {},
    onClose: () -> Unit
) {
    var search by remember { mutableStateOf("") }
    var actionSection by remember { mutableStateOf<ChatSection?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var renameText by remember { mutableStateOf("") }

    // Blank sectionId (greeting seed, pre-section lines) counts
    // under the first section — the same rule the transcript uses.
    val effectiveSectionId: (ChatEntry) -> String = { entry ->
        entry.sectionId.ifBlank { sections.firstOrNull()?.id ?: "" }
    }
    val query = search.trim().lowercase()
    // 1.68.0 (§5.3): latest first + title search — the rules live
    // in ChatSectionOps (pure, harness-tested); the panel only
    // renders them.
    val shownSections = ChatSectionOps.filterSectionsByTitle(
        ChatSectionOps.latestFirst(sections), search
    )

    AnimatedVisibility(
        visible = visible,
        enter = slideInHorizontally(initialOffsetX = { it }),
        exit = slideOutHorizontally(targetOffsetX = { it })
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            // Scrim: tap = close.
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.5f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { onClose() }
            )
            // Panel: right edge, full height below the TopAppBar
            // (it overlays the transcript; it never resizes it).
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(0.85f)
                    .widthIn(max = 340.dp)
                    .align(Alignment.CenterEnd)
                    .background(JarvisTheme.Surface)
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    Text(
                        text = "Chats",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.ExtraBold,
                        fontFamily = JarvisTheme.DisplayFont,
                        color = JarvisTheme.Primary,
                        modifier = Modifier.padding(start = 16.dp, top = 16.dp, end = 16.dp)
                    )
                    OutlinedTextField(
                        value = search,
                        onValueChange = { search = it },
                        placeholder = { Text("Chat dhoondo…", fontSize = 12.sp) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                    Button(
                        onClick = onCreateSection,
                        colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Primary),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp)
                    ) {
                        Text("Naya chat", color = JarvisTheme.OnDark, fontSize = 13.sp)
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    if (sections.isEmpty()) {
                        Text(
                            text = "Abhi koi chat nahi — 'Naya chat' se shuru karo",
                            fontSize = 13.sp,
                            color = JarvisTheme.Muted,
                            modifier = Modifier.padding(16.dp)
                        )
                    } else if (shownSections.isEmpty()) {
                        Text(
                            text = "Is naam ki koi chat nahi mili",
                            fontSize = 13.sp,
                            color = JarvisTheme.Muted,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState())
                    ) {
                        shownSections.forEach { section ->
                            val liveCount = chatHistory.count { effectiveSectionId(it) == section.id }
                            val archived = archiveCounts[section.id] ?: 0
                            val last = chatHistory.lastOrNull { effectiveSectionId(it) == section.id }
                            val isCurrent = selectedSectionId == section.id
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    // 1.91.0: ONE gesture detector.
                                    // clickable + detectTapGestures
                                    // stacked fought over the tap —
                                    // the long-press detector ate it
                                    // and the section never opened
                                    // ("section click khulta nahi").
                                    .pointerInput(section.id) {
                                        detectTapGestures(
                                            onTap = {
                                                onSelectSection(section.id)
                                                onClose()
                                            },
                                            onLongPress = {
                                                actionSection = section
                                                renameText = section.title
                                                confirmDelete = false
                                            }
                                        )
                                    }
                            ) {
                                // Current chat: maroon (Accent) left border + bold title.
                                Box(
                                    modifier = Modifier
                                        .width(4.dp)
                                        .height(64.dp)
                                        .background(
                                            if (isCurrent) JarvisTheme.Accent
                                            else Color.Transparent
                                        )
                                )
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(
                                            start = 12.dp, end = 12.dp,
                                            top = 8.dp, bottom = 8.dp
                                        )
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = ResumeGate2010.displayTitle(section.title),
                                            fontSize = 13.sp,
                                            fontWeight = if (isCurrent) FontWeight.Bold
                                            else FontWeight.Normal,
                                            fontFamily = JarvisTheme.DisplayFont,
                                            color = JarvisTheme.Primary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        val countText = if (archived > 0) {
                                            "$liveCount (+$archived archive)"
                                        } else {
                                            "$liveCount"
                                        }
                                        Text(
                                            text = countText,
                                            fontSize = 11.sp,
                                            color = JarvisTheme.Muted
                                        )
                                    }
                                    Text(
                                        text = last?.message?.replace("\n", " ")?.take(80)
                                            ?: "Khaali chat",
                                        fontSize = 12.sp,
                                        color = JarvisTheme.Muted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (last != null && last.tsMs >= 0) {
                                        Text(
                                            text = "${ChatExportText.formatDay(last.tsMs)}, ${ChatExportText.formatTime(last.tsMs)}",
                                            fontSize = 11.sp,
                                            color = JarvisTheme.Muted
                                        )
                                    }
                                }
                            }
                        }
                    }
                    // Honest ceiling, visible, not buried (§5.3).
                    Text(
                        text = "${sections.size} chats • live 80 + archive ≤ 500",
                        fontSize = 11.sp,
                        color = JarvisTheme.Muted,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        }
    }

    // Long-press sheet: rename / delete (delete confirms first,
    // SL-2; the migration section can be renamed, never deleted).
    if (actionSection != null) {
        val section = actionSection!!
        val isMigration = section.title == ChatSectionStore.MIGRATION_TITLE
        AlertDialog(
            onDismissRequest = { actionSection = null },
            title = { Text("Chat: ${ResumeGate2010.displayTitle(section.title)}", maxLines = 1, overflow = TextOverflow.Ellipsis) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = renameText,
                        onValueChange = { renameText = it },
                        label = { Text("Chat ka naam") },
                        singleLine = true
                    )
                    if (confirmDelete) {
                        Text(
                            text = "Pakka delete karein? Is chat ke saare messages + archive delete ho jayenge.",
                            fontSize = 12.sp,
                            color = JarvisTheme.Error
                        )
                    } else if (isMigration) {
                        Text(
                            text = "Ye purani baat-cheet (migration) hai — iska naam badal sakte ho, delete nahi.",
                            fontSize = 12.sp,
                            color = JarvisTheme.Muted
                        )
                    } else {
                        Text(
                            text = "Long-press se naam badlo ya chat delete karo.",
                            fontSize = 12.sp,
                            color = JarvisTheme.Muted
                        )
                    }
                }
            },
            confirmButton = {
                if (confirmDelete) {
                    TextButton(onClick = {
                        onDeleteSection(section.id)
                        actionSection = null
                    }) { Text("Haan, delete karo") }
                } else {
                    TextButton(onClick = {
                        onRenameSection(section.id, renameText)
                        actionSection = null
                    }) { Text("Rename karo") }
                }
            },
            dismissButton = {
                Row {
                    if (!confirmDelete && !isMigration) {
                        TextButton(onClick = {
                            onMergeSection(section.id)
                            actionSection = null
                        }) { Text("Pichle se jodo") }
                        TextButton(onClick = { confirmDelete = true }) {
                            Text("Delete karo", color = JarvisTheme.Error)
                        }
                    }
                    TextButton(onClick = { actionSection = null }) { Text("Band karo") }
                }
            }
        )
    }
}
