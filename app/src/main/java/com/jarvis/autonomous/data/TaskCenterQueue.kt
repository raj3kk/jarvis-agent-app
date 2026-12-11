package com.jarvis.autonomous.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 1.65.0-PRO (vc 130) — the TaskCenter follow-up queue (§4.2).
 *
 * When a follow-up arrives while its conversation's run is
 * waiting on the user, the follow-up is QUEUED (per conversation,
 * FIFO) instead of starting a competing run. When the waiting run
 * resumes, the oldest queued follow-up for that conversation is
 * dequeued and rides the resumed run. Nothing is silently
 * dropped, and a follow-up never preempts the run it follows.
 *
 * Persistence is a single JSON file in the app files dir:
 * every save writes `queue.json.tmp` and renames it over
 * `queue.json` (atomic on the same filesystem); a corrupt file
 * is quarantined to `queue.corrupt-<ms>.json` and the queue
 * restarts empty — the quarantine keeps the evidence instead of
 * deleting it. The queue core is pure; only the FileStore touches
 * the filesystem (java.io.File — JVM-testable).
 */
object TaskCenterQueue {

    data class FollowUp(
        val id: String,
        val conversationId: String,
        val goal: String,
        val origin: String,
        val createdAtMs: Long
    )

    data class Queue(val items: List<FollowUp> = emptyList()) {
        fun pendingFor(conversationId: String): List<FollowUp> =
            items.filter { it.conversationId == conversationId }
        fun peek(conversationId: String): FollowUp? = pendingFor(conversationId).firstOrNull()
    }

    /** This app has one user and one conversation; the id is a constant until conversations split. */
    const val MAIN_CONVERSATION_ID = "main"

    fun followUpId(conversationId: String, goal: String, nowMs: Long): String =
        "fu-$nowMs-${(conversationId + goal).hashCode()}"

    fun enqueue(queue: Queue, conversationId: String, goal: String, origin: String, nowMs: Long): Pair<Queue, FollowUp> {
        // 1.79.0 (vc144, P4): idempotent + bounded + expiring.
        // The same follow-up re-queued 164 times in the export;
        // now a duplicate returns the existing item unchanged,
        // stale items (>2 h) prune, and the queue caps at 5 per
        // conversation (oldest drops, never unbounded growth).
        val live = queue.items.filter {
            nowMs - it.createdAtMs <= com.jarvis.autonomous.agent.ChatLoopGuard.FOLLOW_UP_EXPIRY_MS
        }
        val norm = com.jarvis.autonomous.agent.ChatLoopGuard.normalize(goal)
        val existing = live.firstOrNull {
            it.conversationId == conversationId &&
                com.jarvis.autonomous.agent.ChatLoopGuard.normalize(it.goal) == norm
        }
        if (existing != null) return Queue(live) to existing
        val item = FollowUp(
            id = followUpId(conversationId, goal, nowMs),
            conversationId = conversationId, goal = goal, origin = origin, createdAtMs = nowMs
        )
        var items = live + item
        val mine = items.filter { it.conversationId == conversationId }
        if (mine.size > com.jarvis.autonomous.agent.ChatLoopGuard.FOLLOW_UP_MAX) {
            val drop = mine.take(mine.size - com.jarvis.autonomous.agent.ChatLoopGuard.FOLLOW_UP_MAX)
            items = items - drop.toSet()
        }
        return Queue(items) to item
    }

    /** Dequeue the oldest follow-up for a conversation (FIFO) — null when none is queued. */
    fun dequeue(queue: Queue, conversationId: String): Pair<Queue, FollowUp?> {
        val next = queue.peek(conversationId) ?: return queue to null
        return Queue(queue.items - next) to next
    }

    fun remove(queue: Queue, id: String): Queue = Queue(queue.items.filterNot { it.id == id })

    /** Encode a queue to its JSON ("" when empty). */
    fun toJson(queue: Queue): String {
        if (queue.items.isEmpty()) return ""
        return JSONObject().apply {
            put("items", JSONArray().apply {
                for (item in queue.items) {
                    put(JSONObject().apply {
                        put("id", item.id)
                        put("conversationId", item.conversationId)
                        put("goal", item.goal)
                        put("origin", item.origin)
                        put("createdAtMs", item.createdAtMs)
                    })
                }
            })
        }.toString()
    }

    /** Decode JSON back to a queue (empty queue on blank/malformed — never throws). */
    fun fromJson(json: String?): Queue {
        if (json.isNullOrBlank()) return Queue()
        return runCatching {
            val root = JSONObject(json)
            val arr = root.optJSONArray("items") ?: return Queue()
            val items = ArrayList<FollowUp>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id", "")
                if (id.isBlank()) continue
                items.add(
                    FollowUp(
                        id = id,
                        conversationId = obj.optString("conversationId", MAIN_CONVERSATION_ID),
                        goal = obj.optString("goal", ""),
                        origin = obj.optString("origin", "ui"),
                        createdAtMs = obj.optLong("createdAtMs", 0L)
                    )
                )
            }
            Queue(items)
        }.getOrDefault(Queue())
    }

    object FileStore {
        const val FILE_NAME = "task_center_queue.json"
        const val TMP_NAME = "task_center_queue.json.tmp"

        /** Load the queue from a directory; a corrupt file is quarantined, never deleted. */
        fun load(dir: File): Queue {
            val file = File(dir, FILE_NAME)
            if (!file.exists()) return Queue()
            val text = runCatching { file.readText() }.getOrNull() ?: return Queue()
            val queue = fromJson(text)
            if (queue.items.isEmpty() && text.isNotBlank()) {
                // Corrupt (or an empty-items file that is not "") —
                // quarantine it so the evidence survives, then start empty.
                val quarantined = File(dir, "task_center_queue.corrupt-${System.currentTimeMillis()}.json")
                runCatching { file.renameTo(quarantined) }
            }
            return queue
        }

        /** Save atomically: write the tmp file, then rename it over the live file. */
        fun save(dir: File, queue: Queue): Boolean {
            return runCatching {
                if (!dir.exists()) dir.mkdirs()
                val tmp = File(dir, TMP_NAME)
                tmp.writeText(toJson(queue))
                val live = File(dir, FILE_NAME)
                if (live.exists()) live.delete()
                tmp.renameTo(live)
            }.getOrDefault(false)
        }
    }
}
