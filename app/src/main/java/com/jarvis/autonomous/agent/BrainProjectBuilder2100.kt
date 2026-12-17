package com.jarvis.autonomous.agent

import android.content.Context
import com.jarvis.autonomous.data.JarvisPreferences
import com.jarvis.autonomous.data.JarvisStateRepository
import com.jarvis.autonomous.data.ProjectBundle2100
import com.jarvis.autonomous.data.ProjectStore

/**
 * 2.1.0 F-18 — SDK (Brain) lane se pura project: pura prompting
 * (bundlePrompt, ek jagah), multi-file code/SQL bundle fetch,
 * kata jawab par continuation (3 koshish), parse karke
 * ProjectStore me likhna, patch lagana, quality/validation,
 * gadbadi par console/validation fix prompt ek chakkar.
 * SDK AAR source nahi hai — ye app parat ka upgrade hai.
 */
object BrainProjectBuilder2100 {

    data class Result(
        val ok: Boolean,
        val project: String,
        val files: List<String>,
        val line: String
    )

    fun isSdkBuildRequest(text: String): Boolean {
        val g = text.lowercase()
        val sdk = listOf("sdk se", "brain se", "sdk use karke",
            "brain use karke").any { it in g }
        val build = listOf("website", "site", "project", "app banao",
            "page banao").any { it in g }
        return sdk && build
    }

    suspend fun build(
        context: Context,
        goal: String,
        projectName: String,
        fetch: suspend (String) -> BrainOutcome = { prompt ->
            JarvisBrain.adapter(JarvisPreferences(context))
                .run(BrainWork.WEBSITE, prompt)
        }
    ): Result {
        val name = ProjectStore.sanitizeProjectName(
            projectName.ifBlank { "jarvis-site" })
        val existing = ProjectStore.listProjects(context)
            .firstOrNull { it.name == name }?.files
            ?.associateWith { ProjectStore.readFile(context, name, it) }
            ?.filterValues { it.isNotBlank() } ?: emptyMap()
        var prompt = ProjectBundle2100.bundlePrompt(goal, existing)
        var bundle: ProjectBundle2100.Bundle? = null
        var lastLine = ""
        for (koshish in 1..3) {
            val outcome = fetch(prompt)
            when (outcome) {
                is BrainOutcome.Failure -> {
                    JarvisStateRepository.addDiagnostic(
                        "website", "BUNDLE_FETCH_FAIL",
                        "Apna system bundle fetch fail (koshish $koshish): ${outcome.code}")
                    return Result(false, name, emptyList(), outcome.line)
                }
                is BrainOutcome.Success -> {
                    val parsed = ProjectBundle2100.parse(outcome.text)
                    bundle = if (bundle == null) parsed else ProjectBundle2100.Bundle(
                        files = bundle!!.files + parsed.files,
                        patches = bundle!!.patches + parsed.patches,
                        complete = parsed.complete,
                        rejected = bundle!!.rejected + parsed.rejected)
                    if (!ProjectBundle2100.needsContinuation(bundle!!)) break
                    lastLine = "Jawab kata aaya, aage manga (koshish $koshish)"
                    JarvisStateRepository.addDiagnostic(
                        "website", "BUNDLE_CONTINUATION", lastLine)
                    prompt = ProjectBundle2100.continuationPrompt(bundle!!)
                }
            }
        }
        val b = bundle ?: return Result(
            false, name, emptyList(), "Apne system se code nahi aaya bhai.")
        if (b.files.isEmpty() && b.patches.isEmpty()) {
            return Result(false, name, emptyList(),
                "Jawab me code bundle nahi mila bhai — " +
                    "dobara bolo to phir koshish karunga.")
        }
        // SQL gate pehle.
        for ((path, content) in b.files) {
            if (path.endsWith(".sql")) {
                val issues = ProjectBundle2100.sqlIssues(content)
                if (issues.isNotEmpty()) {
                    return Result(false, name, emptyList(),
                        "SQL roka gaya: ${issues.joinToString("; ")}")
                }
            }
        }
        val likhi = mutableListOf<String>()
        for ((path, content) in b.files) {
            if (ProjectStore.writeFile(context, name, path, content)) {
                likhi.add(path)
            } else {
                JarvisStateRepository.addDiagnostic(
                    "website", "BUNDLE_WRITE_FAIL",
                    "$name/$path likhna fail")
            }
        }
        for (patch in b.patches) {
            val purana = ProjectStore.readFile(context, name, patch.path)
            val patched = ProjectBundle2100.applyPatch(
                purana, patch.oldText, patch.newText)
            if (patched != null &&
                ProjectStore.writeFile(context, name, patch.path, patched)) {
                likhi.add(patch.path + " (patch)")
            } else {
                JarvisStateRepository.addDiagnostic(
                    "website", "BUNDLE_PATCH_FAIL",
                    "$name/${patch.path} patch nahi laga")
            }
        }
        if (likhi.isEmpty()) {
            return Result(false, name, emptyList(),
                "Code aaya par file likhi nahi gayi bhai — Logs dekho.")
        }
        ProjectStore.createProject(context, name, null)
        val v = ProjectStore.validateProject(context, name)
        val line = if (v.ok) {
            "Apne system se project ban gaya bhai: $name (${likhi.size} file). " +
                "Preview Projects tab me dekho."
        } else {
            "Apne system se ${likhi.size} file likhi, par jaanch me kami hai: " +
                (v.missingFiles + v.emptyFiles + v.invalidRefs)
                    .joinToString(", ").take(200) +
                " — bolo to gadbadi theek karunga."
        }
        if (v.ok) ProjectStore.requestPreview(name)
        return Result(v.ok, name, likhi, line)
    }
}
