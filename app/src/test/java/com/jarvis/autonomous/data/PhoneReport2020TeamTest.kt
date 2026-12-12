package com.jarvis.autonomous.data

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 2.0.2 addendum point 11: ek asal multi-part kaam end-to-end —
 * Planner split, parallel workers, Keeper context, Supervisor
 * ping + route-change (atka worker), Checker jaanch. Har role ka
 * log evidence progress lines me sabit.
 */
class PhoneReport2020TeamTest {

    @Test fun multiPartTeamHarRoleLogEvidence() = runBlocking {
        val progress = mutableListOf<String>()
        val starts = mutableListOf<Pair<String, Long>>()
        val keeper = SubagentSystem.Keeper(listOf(
            SubagentSystem.Fact(
                "topic", "comedy", SubagentSystem.FactScope.SECTION,
                "default", "slots"
            )
        ))
        // Keeper context pack brief me jata hai — sabit karo.
        assertTrue(keeper.contextPack("default", "caption").contains("comedy"))
        assertEquals(
            "comedy", keeper.answer("topic kya hai", "default")?.first
        )

        val exec = SubagentSystem.Executor { brief, attempt, _, heartbeat ->
            heartbeat()
            synchronized(starts) {
                starts += brief.role.label to System.currentTimeMillis()
            }
            when (brief.role) {
                // Research pehle atakta hai (transient), retry me hota hai.
                SubagentSystem.Role.RESEARCH -> {
                    delay(300)
                    if (attempt == 1) {
                        SubagentSystem.RawResult("", transientFail = "network atka")
                    } else {
                        SubagentSystem.RawResult(
                            "Train jaankari mili",
                            listOf(SubagentSystem.Evidence(
                                "source", "rail.example", "train time"))
                        )
                    }
                }
                SubagentSystem.Role.CONTENT -> {
                    delay(300)
                    SubagentSystem.RawResult(
                        "Caption draft taiyaar",
                        listOf(SubagentSystem.Evidence(
                            "draft", "caption-1", "comedy caption"))
                    )
                }
                SubagentSystem.Role.CHECKER -> SubagentSystem.RawResult(
                    "Sab saboot jaanch liya",
                    listOf(SubagentSystem.Evidence(
                        "verdict", "checker", "done-bar pura"))
                )
                else -> SubagentSystem.RawResult(
                    "${brief.role.label} ho gaya",
                    listOf(SubagentSystem.Evidence(
                        brief.role.evidenceKinds.first(), "ref", "saboot"))
                )
            }
        }
        val plan = SubagentSystem.plan(
            "mausam jaankari pata karo aur caption likho reel ke liye", 3000L
        )
        // Planner: 2 worker + Checker.
        assertTrue(plan.briefs.size >= 3)
        assertEquals(SubagentSystem.Role.CHECKER, plan.briefs.last().role)

        val results = SubagentSystem.runTeam(
            plan, exec, idleMs = 5_000, keeper = keeper,
            onProgress = { synchronized(progress) { progress += it } }
        )
        // Supervisor report + Checker result maujud.
        assertTrue(results.any { it.role == SubagentSystem.Role.SUPERVISOR })
        assertTrue(results.any { it.role == SubagentSystem.Role.CHECKER })
        assertTrue("statuses=" + results.map { it.role.label to it.status }, results.all { it.status == SubagentSystem.Status.DONE })
        assertTrue(results.all { it.evidence.isNotEmpty() })
        // Log evidence: har role start + Supervisor ping.
        val log = progress.joinToString("\n")
        assertTrue("log=$log", log.contains("Supervisor ping"))
        assertTrue(log.contains("Research kaam shuru"))
        assertTrue(log.contains("Content kaam shuru"))
        assertTrue(log.contains("Checker kaam shuru"))
        // Parallel: dono worker lagbhag saath shuru (60ms kaam,
        // serial hota to dusra >=60ms baad shuru hota).
        // Pehla start har role ka (Research retry dusra start hai).
        val workerStarts = listOf("Research", "Content").mapNotNull { role ->
            starts.firstOrNull { it.first == role }?.second
        }
        assertTrue(workerStarts.size >= 2)
        assertTrue(
            "parallel start gap=${workerStarts.max() - workerStarts.min()}",
            workerStarts.max() - workerStarts.min() < 250
        )
        val merged = SubagentSystem.mergeFinal(plan.parentGoal, results)
        assertTrue("merged=$merged", merged.startsWith("Ho gaya"))
    }

    @Test fun supervisorRouteChangeAtkaWorker() = runBlocking {
        val progress = mutableListOf<String>()
        val exec = SubagentSystem.Executor { brief, _, _, heartbeat ->
            heartbeat()
            if (brief.goal.contains("route-change")) {
                SubagentSystem.RawResult(
                    "dusre tareeke se ho gaya",
                    listOf(SubagentSystem.Evidence(
                        brief.role.evidenceKinds.first(), "ref", "saboot"))
                )
            } else if (brief.role == SubagentSystem.Role.RESEARCH) {
                SubagentSystem.RawResult("", transientFail = "hamesha atka")
            } else {
                SubagentSystem.RawResult(
                    "${brief.role.label} ho gaya",
                    listOf(SubagentSystem.Evidence(
                        brief.role.evidenceKinds.first(), "ref", "saboot"))
                )
            }
        }
        val plan = SubagentSystem.plan(
            "mausam jaankari pata karo aur caption likho reel ke liye", 4000L
        )
        val results = SubagentSystem.runTeam(
            plan, exec, idleMs = 5_000,
            onProgress = { synchronized(progress) { progress += it } }
        )
        val log = progress.joinToString("\n")
        assertTrue(log.contains("Supervisor route-change"))
        // Route-change ke baad Research DONE mana gaya.
        assertTrue(results.any {
            it.role == SubagentSystem.Role.RESEARCH &&
                it.status == SubagentSystem.Status.DONE
        })
    }
}
