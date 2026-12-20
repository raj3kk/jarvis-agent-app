package com.jarvis.autonomous.data

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.92.0-PRO (vc157) — subagent team asal me kaam kare: planner
 * role/split/cap, brief reject, runner end-to-end evidence ke
 * saath, idle watchdog, retry dusra tareeka, safety no-retry,
 * bina saboot DONE downgrade, checker fix round, merge honesty,
 * quota, JSON roundtrip, secret mask. Deterministic harness.
 */
class SubagentSystem1920Test {

    private fun brief(role: SubagentSystem.Role, goal: String = "kaam karo") =
        SubagentSystem.Brief(
            id = "t1", parentGoal = "parent kaam", role = role, goal = goal,
            doneBar = "saboot ke saath ho", sources = "test",
            kyaNahi = "paisa/otp nahi", reportFormat = "status+saboot"
        )

    @Test
    fun plannerRoleDetectAurSplit() {
        assertEquals(SubagentSystem.Role.CAFE_FORM,
            SubagentSystem.detectRole("scholarship form bharo"))
        assertEquals(SubagentSystem.Role.BUILDER,
            SubagentSystem.detectRole("meri website banao"))
        assertEquals(SubagentSystem.Role.CONTENT,
            SubagentSystem.detectRole("reel ke liye caption likho"))
        assertEquals(SubagentSystem.Role.TRIAGE,
            SubagentSystem.detectRole("notification chhanto"))
        val plan = SubagentSystem.plan(
            "train status dekho aur caption likho reel ke liye", 1000L)
        assertTrue(plan.briefs.size >= 3) // 2 worker + checker
        assertEquals(SubagentSystem.Role.CHECKER, plan.briefs.last().role)
        assertTrue(plan.totalBudget <= SubagentSystem.TOTAL_BUDGET)
        val single = SubagentSystem.plan("Delhi mausam pata karo", 1000L)
        assertEquals(1, single.briefs.size)
    }

    @Test
    fun briefRejectDoneBarSafetyNesting() {
        assertNotNull(SubagentSystem.validateBrief(
            brief(SubagentSystem.Role.RESEARCH).copy(doneBar = "")))
        assertNotNull(SubagentSystem.validateBrief(
            brief(SubagentSystem.Role.RESEARCH).copy(depth = 2)))
        val safety = SubagentSystem.validateBrief(
            brief(SubagentSystem.Role.BROWSER, "otp dal kar login karo"))
        assertTrue(safety!!.startsWith("BLOCKED_SAFETY"))
        assertNull(SubagentSystem.validateBrief(brief(SubagentSystem.Role.RESEARCH)))
    }

    @Test
    fun runnerAsalKaamEvidenceKeSaath() = runBlocking {
        val exec = SubagentSystem.Executor { b, _, _, heartbeat ->
            heartbeat()
            SubagentSystem.RawResult(
                summary = "${b.role.label} ne kaam kiya: ${b.goal}",
                evidence = listOf(SubagentSystem.Evidence(
                    b.role.evidenceKinds.first(), "ref-1", "asal saboot"))
            )
        }
        val plan = SubagentSystem.plan(
            "train status dekho aur caption likho reel ke liye", 2000L)
        val results = SubagentSystem.runTeam(plan, exec, idleMs = 5_000)
        assertEquals(plan.briefs.size + 1, results.size) // + Supervisor report
        assertTrue(results.all { it.status == SubagentSystem.Status.DONE })
        assertTrue(results.all { it.evidence.isNotEmpty() })
        val final = SubagentSystem.mergeFinal(plan.parentGoal, results)
        assertTrue(final.startsWith("Ho gaya"))
    }

    @Test
    fun binaSabootDoneNahiPartial() = runBlocking {
        val exec = SubagentSystem.Executor { _, _, _, heartbeat ->
            heartbeat()
            SubagentSystem.RawResult(summary = "ho gaya bas bol raha hun")
        }
        val r = SubagentSystem.runOne(brief(SubagentSystem.Role.RESEARCH), exec, 5_000)
        assertEquals(SubagentSystem.Status.PARTIAL, r.status)
        assertTrue(r.summary.contains("saboot nahi"))
    }

    @Test
    fun idleWatchdogChupFailNahi() = runBlocking {
        var calls = 0
        val exec = SubagentSystem.Executor { _, _, _, _ ->
            calls++; delay(5_000) // khali baitha, heartbeat nahi
            SubagentSystem.RawResult("late")
        }
        val r = SubagentSystem.runOne(brief(SubagentSystem.Role.RESEARCH), exec, idleMs = 120)
        assertEquals(SubagentSystem.Status.FAILED_IDLE, r.status)
        assertEquals(2, calls) // ek retry dusre tareeke se, phir naam se fail
        assertTrue(r.summary.contains("FAILED_IDLE"))
    }

    @Test
    fun transientFailRetryDusraTareeka() = runBlocking {
        var calls = 0
        val exec = SubagentSystem.Executor { b, attempt, failureNote, heartbeat ->
            calls++; heartbeat()
            if (attempt == 1) SubagentSystem.RawResult("", transientFail = "network atka")
            else {
                assertTrue(failureNote.contains("network"))
                SubagentSystem.RawResult("dusre tareeke se ho gaya",
                    listOf(SubagentSystem.Evidence("source", "s1", "saboot")))
            }
        }
        val r = SubagentSystem.runOne(brief(SubagentSystem.Role.RESEARCH), exec, 5_000)
        assertEquals(SubagentSystem.Status.DONE, r.status)
        assertEquals(2, calls)
    }

    @Test
    fun safetyBlockRetryNahi() = runBlocking {
        var calls = 0
        val exec = SubagentSystem.Executor { _, _, _, _ ->
            calls++; SubagentSystem.RawResult("x")
        }
        val r = SubagentSystem.runOne(
            brief(SubagentSystem.Role.BROWSER, "paisa bhejo usko"), exec, 5_000)
        assertEquals(SubagentSystem.Status.BLOCKED_SAFETY, r.status)
        assertEquals(0, calls)
    }

    @Test
    fun checkerFixRoundKamzorWorker() = runBlocking {
        var workerCalls = 0
        val exec = SubagentSystem.Executor { b, _, _, heartbeat ->
            heartbeat()
            when (b.role) {
                SubagentSystem.Role.CHECKER ->
                    if (b.inputs.contains("PARTIAL"))
                        SubagentSystem.RawResult("kamzori hai")
                    else SubagentSystem.RawResult("sab sahi",
                        listOf(SubagentSystem.Evidence("verdict", "v1", "jaanch pass")))
                SubagentSystem.Role.CONTENT -> {
                    workerCalls++
                    if (workerCalls == 1) SubagentSystem.RawResult("draft bina saboot")
                    else SubagentSystem.RawResult("draft taiyaar",
                        listOf(SubagentSystem.Evidence("draft", "d1", "caption text")))
                }
                else -> SubagentSystem.RawResult("ho gaya",
                    listOf(SubagentSystem.Evidence(
                        b.role.evidenceKinds.first(), "r1", "saboot")))
            }
        }
        val plan = SubagentSystem.plan(
            "train status dekho aur caption likho reel ke liye", 3000L)
        val results = SubagentSystem.runTeam(plan, exec, idleMs = 5_000)
        val content = results.first { it.role == SubagentSystem.Role.CONTENT }
        assertEquals(SubagentSystem.Status.DONE, content.status)
        assertTrue(workerCalls >= 2)
    }

    @Test
    fun modelJsonParseAurSecretMask() {
        val raw = SubagentSystem.parseModelResult(
            """{"summary":"jawab mila otp 123456","evidence":[{"kind":"source","ref":"site","detail":"fact"}],"needs_user":""}""")
        assertNotNull(raw)
        assertEquals(1, raw!!.evidence.size)
        assertTrue(!raw.summary.contains("123456"))
        assertNull(SubagentSystem.parseModelResult("koi json nahi"))
        val prompt = SubagentSystem.rolePrompt(brief(SubagentSystem.Role.RESEARCH))
        assertTrue(prompt.contains("Done-bar"))
        assertTrue(prompt.contains("parent kaam"))
    }

    @Test
    fun storeRoundtripAurMergeHonesty() {
        val results = listOf(
            SubagentSystem.Result("a", SubagentSystem.Role.RESEARCH, "g",
                SubagentSystem.Status.DONE, "mila",
                listOf(SubagentSystem.Evidence("source", "s", "d")), 1, 1, 1, 0L),
            SubagentSystem.Result("b", SubagentSystem.Role.BROWSER, "g2",
                SubagentSystem.Status.BLOCKED_NEEDS_USER, "login chahiye",
                emptyList(), 1, 1, 1, 0L)
        )
        val decoded = SubagentSystem.decodeRuns(
            SubagentSystem.encodeRuns(listOf("goal" to results)))
        assertEquals(1, decoded.size)
        assertEquals(2, decoded[0].second.size)
        assertEquals("s", decoded[0].second[0].evidence[0].ref)
        val merged = SubagentSystem.mergeFinal("goal", results)
        assertTrue(merged.contains("1/2"))
        assertTrue(merged.contains("Tumse chahiye"))
    }

    @Test
    fun keeperJawabParUserSeNahiPoochha() = runBlocking {
        val keeper = SubagentSystem.Keeper(listOf(
            SubagentSystem.Fact("mera naam", "Priyadarshi",
                SubagentSystem.FactScope.GLOBAL, source = "memory"),
            SubagentSystem.Fact("section secret", "sirf section A ki baat",
                SubagentSystem.FactScope.SECTION, sectionId = "A")
        ))
        // Section isolation: B ko A ki baat nahi dikhegi.
        assertNull(keeper.answer("section secret kya hai", "B"))
        assertNotNull(keeper.answer("section secret kya hai", "A"))
        val exec = SubagentSystem.Executor { _, _, _, heartbeat ->
            heartbeat()
            SubagentSystem.RawResult("", needsUser = "mera naam kya hai")
        }
        val r = SubagentSystem.runOne(
            brief(SubagentSystem.Role.RESEARCH), exec, 5_000, keeper = keeper)
        assertEquals(SubagentSystem.Status.DONE, r.status)
        assertTrue(r.summary.contains("Priyadarshi"))
    }

    @Test
    fun supervisorAtkeKoRouteChangeKarkePura() = runBlocking {
        val exec = SubagentSystem.Executor { b, _, _, heartbeat ->
            heartbeat()
            if (b.role == SubagentSystem.Role.CONTENT)
                SubagentSystem.RawResult("", transientFail = "content atka")
            else SubagentSystem.RawResult("ho gaya ${b.role.label} se",
                listOf(SubagentSystem.Evidence(
                    b.role.evidenceKinds.first(), "r1", "saboot")))
        }
        val plan = SubagentSystem.plan(
            "train status dekho aur caption likho reel ke liye", 4000L)
        val results = SubagentSystem.runTeam(plan, exec, idleMs = 5_000)
        val content = results.first { it.role == SubagentSystem.Role.CONTENT }
        assertEquals(SubagentSystem.Status.DONE, content.status)
        val sup = results.first { it.role == SubagentSystem.Role.SUPERVISOR }
        assertTrue(sup.summary.contains("Route-change"))
        assertEquals(12, SubagentSystem.Role.values().size)
    }

    @Test
    fun teamParallelEkCancelBakiZindaSachStatus() = runBlocking {
        // 2.3.4 L3: parallel asal (ek saath 2), ek worker
        // cancel ho to baki na mare, har khatm par sach status.
        val chalRahe = java.util.concurrent.atomic.AtomicInteger(0)
        val maxSaath = java.util.concurrent.atomic.AtomicInteger(0)
        val status = java.util.Collections.synchronizedList(
            ArrayList<String>())
        val exec = SubagentSystem.Executor { b, _, _, heartbeat ->
            heartbeat()
            if (b.role == SubagentSystem.Role.CHECKER) {
                return@Executor SubagentSystem.RawResult("jaanch ho gayi",
                    listOf(SubagentSystem.Evidence("verdict", "v1", "pass")))
            }
            val ab = chalRahe.incrementAndGet()
            maxSaath.accumulateAndGet(ab) { a, c -> maxOf(a, c) }
            try {
                delay(200)
                // train status = Browser worker; route-change
                // fallback Research — dono cancel, sach FAILED bache.
                if (b.role == SubagentSystem.Role.BROWSER ||
                    b.role == SubagentSystem.Role.RESEARCH) {
                    throw kotlinx.coroutines.CancellationException(
                        "tab band ho gaya")
                }
                SubagentSystem.RawResult("${b.role.label} ho gaya",
                    listOf(SubagentSystem.Evidence(
                        b.role.evidenceKinds.first(), "r1", "saboot")))
            } finally {
                chalRahe.decrementAndGet()
            }
        }
        val plan = SubagentSystem.plan(
            "train status dekho aur caption likho reel ke liye", 5000L)
        val results = SubagentSystem.runTeam(
            plan, exec, idleMs = 5_000,
            onProgress = { status += it })
        assertEquals(2, maxSaath.get()) // asal parallel, naam ka nahi
        val content = results.first {
            it.role == SubagentSystem.Role.CONTENT }
        assertEquals(SubagentSystem.Status.DONE, content.status)
        val browser = results.first {
            it.role == SubagentSystem.Role.BROWSER }
        assertEquals(SubagentSystem.Status.FAILED, browser.status)
        assertTrue(browser.summary.contains("ruk gaya"))
        assertTrue(status.any { it.contains("(1/2)") || it.contains("(2/2)") })
    }

    @Test
    fun teamCommandPehchan() {
        assertTrue(SubagentSystem.isTeamCommand("subagent team: train status aur caption"))
        assertEquals("train status aur caption",
            SubagentSystem.teamGoal("subagent team: train status aur caption"))
    }
}
