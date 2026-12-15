package com.jarvis.autonomous.agent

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
     * (BrainSdk.loggedIn sach ho tabhi bulao).
     */
    suspend fun runAfterLogin(prefs: JarvisPreferences): Boolean {
        val task = load() ?: return false
        clear()
        val outcome = BrainSdk.adapter(prefs).run(task.work, task.prompt)
        val line = when (outcome) {
            is BrainOutcome.Success -> {
                val files = outcome.files.joinToString { it.fileName.ifBlank { it.localPath } }
                when {
                    outcome.files.isNotEmpty() ->
                        "Login ho gaya aur ruka hua kaam pura bhai — file: $files" +
                            (if (outcome.countMismatch.isNotBlank())
                                " (${outcome.countMismatch})" else "")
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
