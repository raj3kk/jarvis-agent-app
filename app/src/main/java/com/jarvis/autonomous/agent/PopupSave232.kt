package com.jarvis.autonomous.agent

/**
 * 2.3.2 A-P0-3: popup Download/Save hamesha "save ho gaya"
 * bolta tha, saver ka result check hi nahi hota tha (PDF/code/
 * file gallery me save hota hi nahi, phir bhi success line).
 * Ab line saver ke asal result se banti hai — save na ho to
 * sach wajah, jhootha success kabhi nahi. Pure Kotlin.
 */
object PopupSave232 {

    /**
     * [savedPaths] BrainMediaSaver.saveAll ka asal result.
     * Khaali = save nahi hua.
     */
    fun saveLine(savedPaths: List<String>, fileName: String): String {
        val naam = fileName.ifBlank { "file" }
        return if (savedPaths.isNotEmpty()) {
            "Gallery/Files me save ho gaya bhai: $naam " +
                "(${savedPaths.first()})"
        } else {
            "Save nahi ho paya bhai: $naam gallery me nahi gaya " +
                "(ye file type gallery wala nahi hai, ya jagah nahi mili). " +
                "File upar dikh rahi hai, wahi se dekho."
        }
    }
}
