package com.jarvis.autonomous.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Work
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.autonomous.BuildConfig

/**
 * 1.39.0 — the app's navigation, in ONE place.
 *
 * The old layout was a bottom tab bar (a horizontally scrollable
 * LazyRow in MainActivity's Scaffold bottomBar). 1.39.0 removes it:
 * every section lives in the hamburger drawer (top left), and the
 * content takes the whole screen. This list is the single source of
 * truth — the drawer reads it, the TopAppBar title reads it, and
 * MainActivity's `when (selectedTab)` covers exactly these indices.
 * No section is removed, renamed, or reordered here.
 *
 * 1.68.0 (drawer scroll + grouping): the drawer is now fixed
 * header + scrollable middle + pinned footer — the old drawer had
 * NO scroll modifier, so with 17 items (~1,160 dp) against a
 * ~700–800 dp viewport the bottom sections (Work, Live,
 * Automation, Phone Control) were unreachable. The grouping below
 * changes the DISPLAY order only: indices never change (the engine
 * opens tabs by index — `JarvisStateRepository.requestOpenTab`,
 * `JarvisForegroundService` — so renumbering is rejected, §6.3).
 * A future 18th section works with zero drawer changes: the
 * grouped renderer iterates the list. That 18th section arrived
 * with the 1.68.0 amendment (2026-12-11 ~13:08 IST): Jarvis Home
 * (index 17) holds the permanent non-chat blocks moved out of
 * Command, which is chat-only now. Indices 0..16 never renumber.
 *
 * Future tab (1.37.0, PR #44, merges AFTER 1.36.18/1.36.19):
 * Live (index 14, Icons.Default.Videocam, "Live") was ONE line in
 * APP_SECTIONS + one `when` branch in MainActivity at rebase time.
 * ADDED at the 1.39.0 rebase onto 2cd6dca5 (1.38.0 tip, which already
 * has LiveScreen from 1.37.0): the drawer now lists 15 sections.
 */
data class AppSection(
    val index: Int,
    val icon: ImageVector,
    val label: String,
    /** Display group (1.68.0 §6.3) — display order only, never an index. */
    val group: String
)

/**
 * Canonical drawer groups (1.68.0 §6.3), in display order. Each
 * entry is a group header + the section indices it holds, in
 * display order within the group.
 */
val APP_SECTION_GROUPS: List<Pair<String, List<Int>>> = listOf(
    "Baat" to listOf(0, 17),
    "Kaam" to listOf(13, 15, 4, 18, 19, 21, 22, 23, 24, 25, 26, 27, 28),
    "Browser & Live" to listOf(5, 14),
    "Seekhna & Yaad" to listOf(3, 9, 10, 20),
    "Phone" to listOf(12, 16, 11),
    "System" to listOf(1, 2, 6, 7, 8, 29, 30)
)

val APP_SECTIONS: List<AppSection> = listOf(
    AppSection(0, Icons.Default.Home, "Command", "Baat"),
    AppSection(1, Icons.Default.Security, "Permissions", "System"),
    AppSection(2, Icons.Default.Settings, "AI Brain", "System"),
    AppSection(3, Icons.Default.List, "Memory & Logs", "Seekhna & Yaad"),
    AppSection(4, Icons.Default.Build, "Projects", "Kaam"),
    AppSection(5, Icons.Default.Send, "Browser", "Browser & Live"),
    // 1.68.0: Licence gets its own icon — it shared Security with
    // Permissions before, so the two were indistinguishable.
    AppSection(6, Icons.Default.Verified, "Licence", "System"),
    AppSection(7, Icons.Default.Edit, "Whiteboard", "System"),
    AppSection(8, Icons.Default.Terminal, "Terminal", "System"),
    AppSection(9, Icons.Default.School, "Trained", "Seekhna & Yaad"),
    AppSection(10, Icons.Default.Extension, "Skills", "Seekhna & Yaad"),
    AppSection(11, Icons.Default.Folder, "Files", "Phone"),
    AppSection(12, Icons.Default.Call, "Calls", "Phone"),
    AppSection(13, Icons.Default.Work, "Work", "Kaam"),
    // 1.37.0-PRO: Live — YouTube live stream control panel (LiveScreen).
    // Added at the 1.39.0 rebase onto 2cd6dca5; the `when` branch
    // (14 -> LiveScreen()) already came in with the new base.
    AppSection(14, Icons.Default.Videocam, "Live", "Browser & Live"),
    // 1.52.0-PRO: Automation — the durable "set once, runs daily"
    // entity + Flow→post chains (AutomationScreen). Section 15:
    // on the 5d4c0be0 base this was tab 14, but 1.37.0's Live tab
    // already takes 14 on the current tip, so the rebase at filing
    // (onto 054b5070) renumbers Automation to 15.
    AppSection(15, Icons.Default.Schedule, "Automation", "Kaam"),
    // 1.65.0-PRO: Phone Control — the hidden-display agent, the
    // watchdog bootstrap, the 9-line self-check, the seat queue,
    // triage whitelist, and the global pause (PhoneControlScreen).
    // Section 16: Automation already takes 15 on this tip.
    AppSection(16, Icons.Default.PhoneAndroid, "Phone Control", "Phone"),
    // 1.68.0 amendment: Jarvis Home — header/accessibility, Mic
    // off, TrustStrip, telemetry/STOP, plan, Automation info,
    // Whiteboard entry, Documents/Phone-par-yaad-rakho. Command
    // (0) is chat-only. Grouped under "Baat" next to Command.
    AppSection(17, Icons.Default.Dashboard, "Jarvis Home", "Baat"),
    // Cafe 1: CSC-on-phone — form/certificate/scholarship apply
    // with consent-bound cases (CafeScreen). Section 18.
    AppSection(18, Icons.Default.AccountBalance, "Cafe", "Kaam"),
    // 1.83.0 (vc148): Muse surfaces v1 — Goals/Tracking/Watch/Brief.
    AppSection(19, Icons.Default.CheckCircle, "Goals & Watch", "Kaam"),
    // 1.83.0 (vc148): Memory UI — kya/kyun yaad, edit/delete/forget.
    AppSection(20, Icons.Default.List, "Meri Yaad", "Seekhna & Yaad"),
    // 1.84.0 (vc149): Triage & Trust — notification triage,
    // approval modes, Feed/Ideas, proactivity, hooks, log.
    AppSection(21, Icons.Default.CheckCircle, "Triage & Trust", "Kaam"),
    // 1.85.0 (vc150): Share & Surface — share/webhook triggers,
    // import/export, permission health, Library, native cards.
    AppSection(22, Icons.Default.Send, "Share & Surface", "Kaam"),
    // 1.86.0 (vc151): Voice & Research — latency/barge-in,
    // Bengali/Marathi, cited deep research, compare, file links.
    AppSection(23, Icons.Default.Search, "Voice & Research", "Kaam"),
    // 1.87.0 (vc152): Lite & People — data-saver mode +
    // people/groups pages (on-device, confirmed facts hi).
    AppSection(24, Icons.Default.AccountCircle, "Lite & People", "Kaam"),
    // 1.88.0 (vc153): Creator & MCP — caption pipeline,
    // suggested routines, MCP server, audio briefing,
    // live mini-view patterns.
    AppSection(25, Icons.Default.Videocam, "Creator & MCP", "Kaam"),
    // 1.89.0 (vc154): Spaces & Connectors — template gallery,
    // describe-to-space, connector generator, code sandbox.
    AppSection(26, Icons.Default.Dashboard, "Spaces & Connectors", "Kaam"),
    // 1.90.0 (vc155): Gmail, Drive & Activity — search user
    // session se, unified activity, background/billing haalat.
    AppSection(27, Icons.Default.Search, "Gmail, Drive & Activity", "Kaam"),
    // 1.92.0 (vc157): Subagent Team — Planner/Browser/Research/
    // Builder/Automation/Cafe/Content/Triage/Memory/Checker.
    AppSection(28, Icons.Default.List, "Subagent Team", "Kaam"),
    // 1.98.0-PRO (vc163): Logs alag section — har log details,
    // kab-se-kab-tak range select, PDF export/share.
    AppSection(29, Icons.Default.List, "Logs", "System"),
    // 2.4.2 P1: Phone Test checklist — number+naam+tick,
    // khud-tick asal signal par, haath-tick, copy hisaab
    // (PhoneTestScreen242; MainActivity branch 31 wahi khole (30 Brain Test reserved, NEVER_RESTORE)).
    AppSection(31, Icons.Default.CheckCircle, "Phone Test", "System")
)

/** The TopAppBar title for a tab index; "Jarvis" for an unknown index. */
fun sectionLabel(index: Int): String =
    APP_SECTIONS.firstOrNull { it.index == index }?.label ?: "Jarvis"

/**
 * The hamburger drawer: profile header + every section + version.
 *
 * Header: profile icon + Google account email (or "Google connect
 * nahi hai") + licence state. Tapping the header opens the Licence
 * section (index 6) — the profile icon is a real destination, not
 * decoration. [googleEmail] / [licenceActivated] are refreshed every
 * time the drawer opens (MainActivity), so an activation done in the
 * Licence screen is never stale here.
 *
 * 1.68.0 structure: fixed header + scrollable middle (the grouped
 * section list — its own scroll state, never shared with the
 * content) + pinned footer (version, never scrolls away). The old
 * `Spacer(weight(1f))` could push the version text down but could
 * never make the list scroll — it was the mechanism of the bug.
 */
@Composable
fun AppDrawer(
    selectedTab: Int,
    googleEmail: String?,
    licenceActivated: Boolean,
    onSelectTab: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    ModalDrawerSheet(modifier = modifier) {
        Column(modifier = Modifier.fillMaxHeight()) {
            // Fixed header (unchanged).
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(JarvisTheme.Cream)
                    .clickable { onSelectTab(6) }
                    .padding(16.dp)
            ) {
                Icon(
                    Icons.Default.AccountCircle,
                    contentDescription = "Profile",
                    tint = JarvisTheme.Primary,
                    modifier = Modifier.size(56.dp)
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    "Jarvis",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = JarvisTheme.DisplayFont,
                    color = JarvisTheme.Ink
                )
                Text(
                    googleEmail ?: "Google connect nahi hai",
                    fontSize = 13.sp,
                    color = JarvisTheme.Muted
                )
                Text(
                    if (licenceActivated) "PRO • Licence active"
                    else "Licence inactive — kholne ke liye tap karo",
                    fontSize = 13.sp,
                    color = if (licenceActivated) JarvisTheme.Success
                    else JarvisTheme.Primary
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            // Scrollable middle: grouped sections in canonical
            // display order (§6.3). No fixed height, no item cap,
            // no "show more" — it scrolls however many sections
            // there are.
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
            ) {
                val byIndex = APP_SECTIONS.associateBy { it.index }
                for ((groupName, indices) in APP_SECTION_GROUPS) {
                    Text(
                        text = groupName,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = JarvisTheme.DisplayFont,
                        color = JarvisTheme.Primary,
                        modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp)
                    )
                    for (index in indices) {
                        val section = byIndex[index] ?: continue
                        NavigationDrawerItem(
                            label = {
                                Text(
                                    section.label,
                                    fontFamily = JarvisTheme.DisplayFont,
                                    fontWeight = if (selectedTab == section.index) FontWeight.Bold
                                    else FontWeight.Normal
                                )
                            },
                            icon = { Icon(section.icon, contentDescription = null) },
                            selected = selectedTab == section.index,
                            onClick = { onSelectTab(section.index) },
                            modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
                        )
                    }
                }
            }
            // Pinned footer: version, never scrolls away.
            Text(
                "Jarvis ${BuildConfig.VERSION_NAME} (vc ${BuildConfig.VERSION_CODE})",
                fontSize = 12.sp,
                color = JarvisTheme.Muted,
                modifier = Modifier.padding(16.dp)
            )
        }
    }
}
