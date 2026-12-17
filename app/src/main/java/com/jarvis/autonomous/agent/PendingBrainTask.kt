package com.jarvis.autonomous.agent

import android.content.Context
import com.jarvis.autonomous.data.JarvisPreferences
import com.jarvis.autonomous.data.JarvisStateRepository
import com.jarvis.autonomous.data.JarvisStore
import org.json.JSONObject

/**
 * 2.0.6 pending kaam: login ki line dete samay asal kaam yaad rakho,
 * login hote hi khud pura karo — "dobara bolo" kabhi nahi.
 * Ek kaam, naya aaye to purana badal jaye. Prompt redact karke rakho.
 */
object PendingBrainTask {

    data class Task(val work: BrainWork, val prompt: String, val sectionId: String, val atMs: Long)

    private const val SECTION = "pending_brain_task"

    fun save(work: BrainWork, prompt: String, sectionId: String = "") {
        runCatching {
            JarvisStore.setSection(SECTION, JSONObject()
                .put("work", work.name)
                .put("prompt", BrainTrainPolicy.redactForBrain(prompt, work).text)
                .put("sectionId", sectionId)
                .put("atMs", System.currentTimeMillis()))
        }
    }

    fun load(): Task? = runCatching {
        val raw = JarvisStore.getSection(SECTION) ?: return null
        val obj = when (raw) {
            is JSONObject -> raw
            is String -> JSONObject(raw)
            else -> JSONObject(raw.toString())
        }
        val work = BrainWork.valueOf(obj.optString("work", "CHAT"))
        val prompt = obj.optString("prompt", "")
        if (prompt.isBlank()) null
        else Task(work, prompt, obj.optString("sectionId", ""), obj.optLong("atMs", 0L))
    }.getOrNull()

    fun clear() { runCatching { JarvisStore.setSection(SECTION, null) } }

    /**
     * Login safal hote hi pending kaam chalao. Natija chat me;
     * true = pending tha aur pura hua. Login pushti caller karega
     * (JarvisBrain.loggedIn sach ho tabhi bulao).
     */
    suspend fun runAfterLogin(prefs: JarvisPreferences, context: Context? = null): Boolean {
        val task = load() ?: return false
        clear()
        // 2.1.1: purana pending kaam login par bina bole khud
        // nahi chalega (silent-start) — sirf taaza (30 min) wala.
        if (!Brain211Policy.pendingFresh(
                task.atMs, System.currentTimeMillis())) {
            JarvisStateRepository.addDiagnostic("brain",
                "PENDING_BRAIN_STALE", "work=${task.work} purana, nahi chalaya")
            return false
        }
        val outcome = JarvisBrain.adapter(prefs).run(
            task.work, task.prompt,
            onProgress = { line ->
                JarvisStateRepository.setHudSubagentLine(line.take(90))
            })
        JarvisStateRepository.setHudSubagentLine("")
        val line = when (outcome) {
            is BrainOutcome.Success -> {
                val files = outcome.files.map { it.fileName.ifBlank { it.localPath } }
                when {
                    outcome.files.isNotEmpty() -> {
                        // Workflow audit 2.0.7: pending media bhi
                        // gallery save/show, sirf file naam nahi.
                        val gallery = context?.let {
                            BrainMediaSaver.saveAll(it, outcome.files)
                        } ?: emptyList()
                        "Login ho gaya aur ruka hua kaam pura bhai — " +
                            BrainMediaPolicy.mediaLine(
                                task.work, files, gallery,
                                outcome.countMismatch)
                    }
                    outcome.text.isNotBlank() -> outcome.text
                    else -> "Login ho gaya bhai, par ruke hue kaam ka jawab khaali aaya."
                }
            }
            is BrainOutcome.Failure -> outcome.line
        }
        JarvisStateRepository.addChatMessage("Jarvis", line)
        JarvisStateRepository.addDiagnostic("brain", "PENDING_BRAIN_DONE",
            "work=${task.work} ok=${outcome is BrainOutcome.Success}")
        return outcome is BrainOutcome.Success
    }
}
