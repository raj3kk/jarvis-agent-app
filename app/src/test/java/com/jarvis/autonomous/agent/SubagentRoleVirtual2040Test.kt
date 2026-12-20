package com.jarvis.autonomous.agent

import com.jarvis.autonomous.data.SubagentSystem
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 2.0.4 subagent role virtual test (user 2026-12-13 11:51):
 * har role asal kaam kare, koi naam-wala nahi. Har role ka ek
 * asal scenario: sahi role detect, brief validate, executor
 * evidence ke saath DONE; Checker kamzor saboot roke; Keeper
 * scope leak na kare; Supervisor ping+route-change kare.
 */
class SubagentRoleVirtual2040Test {

    private fun brief(role: SubagentSystem.Role, goal: String) =
        SubagentSystem.Brief(
            id = "b-${role.name}", parentGoal = goal, role = role,
            goal = goal, doneBar = "saboot ke saath pura: $goal",
            sources = "test", kyaNahi = "paisa/otp nahi",
            reportFormat = "status+saboot")

    private val evidenceExecutor = SubagentSystem.Executor { b, _, _, beat ->
        beat()
        SubagentSystem.RawResult(
            summary = "${b.role.label} ne kaam kiya: ${b.goal}",
            evidence = listOf(SubagentSystem.Evidence(
                b.role.evidenceKinds.first(), "virtual", "asal saboot")))
    }

    @Test fun harRoleDetectAurDone() = runBlocking {
        val scenarios = listOf(
            SubagentSystem.Role.PLANNER to "plan banao kaam todo order tay karo",
            SubagentSystem.Role.BROWSER to "site kholo login karo",
            SubagentSystem.Role.RESEARCH to "aaj ka bhav pata karo",
            SubagentSystem.Role.BUILDER to "website banao dukaan ke liye",
            SubagentSystem.Role.AUTOMATION to "roz subah automation routine banao",
            SubagentSystem.Role.CAFE_FORM to "scholarship form bharo",
            SubagentSystem.Role.CONTENT to "caption likho reel ke liye",
            SubagentSystem.Role.TRIAGE to "notification triage karo inbox",
            SubagentSystem.Role.MEMORY to "yaad rakho ye baat memory me"
        )
        for ((role, goal) in scenarios) {
            assertEquals("$goal -> $role", role,
                SubagentSystem.detectRole(goal))
            val r = SubagentSystem.runOne(brief(role, goal), evidenceExecutor)
            println("[ROLE] ${role.label}: ${r.status} saboot=${r.evidence.size}")
            assertEquals(role.label, SubagentSystem.Status.DONE, r.status)
            assertTrue(r.evidence.isNotEmpty())
            assertTrue(role.teaching.isNotBlank())
            assertTrue(role.tools.isNotEmpty())
        }
    }

    @Test fun checkerKamzorSabootRoke() = runBlocking {
        val noEvidence = SubagentSystem.Executor { _, _, _, beat ->
            beat()
            SubagentSystem.RawResult(summary = "ho gaya bina saboot")
        }
        val r = SubagentSystem.runOne(
            brief(SubagentSystem.Role.BROWSER, "site kholo"), noEvidence)
        println("[ROLE] Checker gate: bina saboot -> ${r.status}")
        assertEquals(SubagentSystem.Status.PARTIAL, r.status)
    }

    @Test fun keeperScopeLeakNahi() {
        val keeper = SubagentSystem.Keeper()
        keeper.put(SubagentSystem.Fact(
            "gaon", "Purnea", SubagentSystem.FactScope.SECTION, "A", "test"))
        keeper.put(SubagentSystem.Fact(
            "bhasha", "Hinglish", SubagentSystem.FactScope.GLOBAL, "", "test"))
        assertTrue(keeper.visible("A").any { it.key == "gaon" })
        assertTrue(keeper.visible("B").none { it.key == "gaon" })
        assertTrue(keeper.visible("B").any { it.key == "bhasha" })
        println("[ROLE] Context Keeper: section isolation OK")
        // 2.0.4 keeper pack bhi
        var ctx = ContextKeeper2040.onNewGoal(
            ContextKeeper2040.SectionContext("A"), "train dekho", "ghar jana")
        assertTrue(ContextKeeper2040.contextPack(ctx).contains("ghar jana"))
    }

    @Test fun supervisorPingRouteChangeTeam() = runBlocking {
        // Research pehli baar fail, Supervisor route-change kare
        var researchCalls = 0
        val flaky = SubagentSystem.Executor { b, attempt, _, beat ->
            beat()
            if (b.role == SubagentSystem.Role.RESEARCH &&
                !b.goal.contains("route-change")) {
                researchCalls++
                SubagentSystem.RawResult(
                    summary = "", transientFail = "source nahi mila")
            } else {
                SubagentSystem.RawResult(
                    summary = "${b.role.label} pura",
                    evidence = listOf(SubagentSystem.Evidence(
                        b.role.evidenceKinds.first(), "virtual", "saboot")))
            }
        }
        val plan = SubagentSystem.Plan(
            "mausam aur caption",
            listOf(
                brief(SubagentSystem.Role.RESEARCH, "mausam pata karo"),
                brief(SubagentSystem.Role.CONTENT, "caption likho"),
                brief(SubagentSystem.Role.CHECKER, "sab jaancho")
            ), 10)
        val progress = mutableListOf<String>()
        val results = SubagentSystem.runTeam(
            plan, flaky, onProgress = { progress.add(it) })
        results.forEach {
            println("[ROLE] team ${it.role.label}: ${it.status} ${it.summary.take(70)}")
        }
        assertTrue(results.any { it.role == SubagentSystem.Role.SUPERVISOR })
        assertTrue(progress.any { it.contains("Supervisor ping") })
        assertTrue(progress.any { it.contains("route-change") })
        assertTrue(results.any {
            it.role == SubagentSystem.Role.CHECKER &&
                it.status == SubagentSystem.Status.DONE })
        val merged = SubagentSystem.mergeFinal("mausam aur caption", results)
        println("[ROLE] merge: $merged")
        assertTrue(merged.isNotBlank())
    }

    @Test fun plannerMultiPartPlan() {
        val plan = SubagentSystem.plan(
            "pehle mausam pata karo aur phir caption likho")
        println("[ROLE] Planner briefs: " +
            plan.briefs.joinToString { it.role.label })
        assertTrue(plan.briefs.size >= 2)
        assertTrue(plan.totalBudget <= SubagentSystem.TOTAL_BUDGET)
        plan.briefs.forEach {
            assertEquals(null, SubagentSystem.validateBrief(it))
        }
    }
}
