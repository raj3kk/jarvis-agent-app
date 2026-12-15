package com.jarvis.autonomous.agent

/**
 * 2.0.7 bada order (2026-12-15 19:33 IST) — simple background jo
 * chale: text "video banao"/"image generate karo" auto catch ->
 * sahi provider (BrainAuto) -> ban ke fetch -> show + download +
 * gallery save/show. Upload chat jaise: attach -> analysis show
 * (document/image/file/audio/video AI Mode). Har ek second status
 * refresh sahi format me. Pure — unit-tested.
 */
object BrainMediaPolicy {

    private fun norm(text: String): String =
        " " + text.lowercase()
            .replace(Regex("[^a-z0-9\\u0900-\\u097F ]"), " ")
            .replace(Regex("\\s+"), " ").trim() + " "

    private fun has(n: String, vararg phrases: String): Boolean =
        phrases.any { n.contains(it) }

    /**
     * Text se image/video generate kaam auto catch. Chalana/
     * dikhana/bhejna generate nahi; negation par null (LLM path).
     */
    fun catchWork(text: String): BrainWork? {
        val n = norm(text)
        if (has(n, " mat ", " nahi chahiye", " rehne do", " chhod do")) return null
        if (has(n, "video chalao", "video kholo", "video dikhao",
                "photo dikhao", "photo bhejo", "image dikhao")) return null
        val generate = has(n, "banao", "bana do", "banado", "generate",
            "create karo", "bana kar", "banakar")
        if (!generate) return null
        return when {
            has(n, "video", "reel", "animation", "clip") -> BrainWork.VIDEO
            has(n, "image", "photo", "picture", "poster", "tasveer",
                "dp ", "wallpaper", "logo") -> BrainWork.IMAGE
            else -> null
        }
    }

    /** Generate prompt = user ke shabd hi (provider ko pura matlab). */
    fun mediaPrompt(text: String): String = text.trim()

    fun mimeFor(fileName: String, mime: String): String {
        if (mime.isNotBlank()) return mime
        return when (fileName.substringAfterLast('.', "").lowercase()) {
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            "mp4" -> "video/mp4"
            "webm" -> "video/webm"
            "mov" -> "video/quicktime"
            "mp3" -> "audio/mpeg"
            "wav" -> "audio/wav"
            "pdf" -> "application/pdf"
            else -> "application/octet-stream"
        }
    }

    fun isGalleryMedia(mime: String, fileName: String): Boolean {
        val m = mimeFor(fileName, mime)
        return m.startsWith("image/") || m.startsWith("video/")
    }

    /** Gallery jagah: image Pictures/Jarvis, video Movies/Jarvis. */
    fun galleryRelativePath(mime: String, fileName: String): String =
        if (mimeFor(fileName, mime).startsWith("video/")) "Movies/Jarvis"
        else "Pictures/Jarvis"

    /**
     * Har ek second status refresh ka sahi format — kaam + beeta
     * samay. Provider switching user ko nahi dikhti (2.0.6 niyam).
     */
    fun statusLine(work: BrainWork, elapsedMs: Long): String {
        val sec = (elapsedMs / 1000L).coerceAtLeast(0L)
        val samay = if (sec >= 60) "${sec / 60}m ${sec % 60}s" else "${sec}s"
        val kaam = when (work) {
            BrainWork.IMAGE -> "Image ban rahi hai"
            BrainWork.VIDEO -> "Video ban rahi hai"
            BrainWork.FILE -> "File padh kar analysis ho raha hai"
            BrainWork.LIVE_INFO -> "Live jaankari la raha hoon"
            BrainWork.RESEARCH, BrainWork.DETAILS -> "Research chal rahi hai"
            BrainWork.WEBSITE -> "Website ka kaam chal raha hai"
            BrainWork.CODE -> "Code likha ja raha hai"
            else -> "Jawab la raha hoon"
        }
        return "$kaam… $samay"
    }

    /** Ban ke aayi media ka show line — gallery/download sach ke saath. */
    fun mediaLine(
        work: BrainWork,
        fileNames: List<String>,
        galleryPaths: List<String>,
        countMismatch: String
    ): String {
        val kya = if (work == BrainWork.VIDEO) "Video" else "Image"
        val names = fileNames.joinToString(", ").ifBlank { "file" }
        val base = if (galleryPaths.isNotEmpty()) {
            "$kya ban gayi bhai — Gallery me save ho gayi: " +
                galleryPaths.joinToString(", ") + " ($names)"
        } else {
            "$kya ban gayi bhai — file: $names (Downloads me hai, " +
                "wahan se kholo/share karo)"
        }
        return base + if (countMismatch.isNotBlank())
            " Note: $countMismatch" else ""
    }

    /** Upload analysis sawal — har file kind AI Mode ko saaf matlab. */
    fun analysisQuestion(mime: String, fileName: String): String {
        val m = mimeFor(fileName, mime)
        return when {
            m.startsWith("audio/") ->
                "Ye audio file hai ($fileName). Audio sun kar batao: " +
                    "kya kaha gaya hai, main baatein, aur koi kaam ki detail."
            m.startsWith("video/") ->
                "Ye video file hai ($fileName). Video dekh kar batao: " +
                    "kya dikh raha hai, kya kaha gaya hai, main baatein."
            m.startsWith("image/") ->
                "Ye image hai ($fileName). Image dekh kar batao: " +
                    "kya hai, likha text, aur kaam ki details."
            m == "application/pdf" ->
                "Ye PDF document hai ($fileName). Padh kar saar batao: " +
                    "main baatein, dates/numbers, aur user ko kya karna hai."
            else ->
                "Ye file hai ($fileName). Padh kar saar batao: main " +
                    "baatein aur kaam ki details."
        }
    }
}
