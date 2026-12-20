package com.jarvis.autonomous.ui.overlay

/**
 * 2.3.3 Lane-1: draw_on_hud ke commands ka pure parser.
 * Commands JSON array string hai, har command flat object:
 *   {"type":"line","x1":..,"y1":..,"x2":..,"y2":..,"color":"#RRGGBB","width":4}
 *   {"type":"circle","cx":..,"cy":..,"r":..,"color":..,"fill":true}
 *   {"type":"rect","x":..,"y":..,"w":..,"h":..,"color":..,"fill":false}
 *   {"type":"text","x":..,"y":..,"text":"..","size":40,"color":..}
 *   {"type":"clear"}
 * Coords 0-1000 normalized (HUD canvas ke hisaab se scale
 * overlay karta hai); seema se bahar wale clamp hote hain.
 * Galat command (anjaan type, missing/zero size, khaali text,
 * object hi nahi) skip hota hai aur sach count [Result.skipped]
 * me jaata hai — jhootha "sab draw ho gaya" kabhi nahi.
 * Cap [MAX_COMMANDS]; usse zyada bhi skipped me gine jaate hain.
 * Pure Kotlin, koi Android/org.json nahi — JVM test seedha.
 */
object HudDraw233 {

    const val MAX_COMMANDS = 200
    const val MAX_WIDTH = 40f
    const val MAX_TEXT_SIZE = 160f
    const val DEFAULT_COLOR: Long = 0xFFECD3B5L

    sealed class Cmd {
        data class Line(
            val x1: Float, val y1: Float, val x2: Float, val y2: Float,
            val colorArgb: Long, val width: Float
        ) : Cmd()

        data class Circle(
            val cx: Float, val cy: Float, val r: Float,
            val colorArgb: Long, val fill: Boolean, val width: Float
        ) : Cmd()

        data class Rect(
            val x: Float, val y: Float, val w: Float, val h: Float,
            val colorArgb: Long, val fill: Boolean, val width: Float
        ) : Cmd()

        data class Text(
            val x: Float, val y: Float, val text: String,
            val colorArgb: Long, val size: Float
        ) : Cmd()

        object Clear : Cmd()
    }

    data class Result(
        val commands: List<Cmd>,
        val skipped: Int,
        val total: Int
    )

    fun parse(raw: String?): Result {
        val s = raw?.trim().orEmpty()
        if (s.isEmpty()) return Result(emptyList(), 0, 0)
        val top = try {
            MiniJson(s).parseTop()
        } catch (e: Exception) {
            null
        }
        if (top !is List<*>) return Result(emptyList(), 1, 1)
        val out = mutableListOf<Cmd>()
        var skipped = 0
        for (item in top) {
            if (out.size >= MAX_COMMANDS) {
                skipped++
                continue
            }
            val cmd = (item as? Map<*, *>)?.let { toCmd(it) }
            if (cmd == null) skipped++ else out.add(cmd)
        }
        return Result(out, skipped, top.size)
    }

    private fun toCmd(m: Map<*, *>): Cmd? {
        fun num(key: String): Float? =
            (m[key] as? Double)?.takeIf { it.isFinite() }?.toFloat()
        fun coord(key: String): Float? = num(key)?.coerceIn(0f, 1000f)
        fun color(): Long = parseColor(m["color"] as? String)
        fun width(): Float =
            (num("width") ?: 4f).coerceIn(1f, MAX_WIDTH)
        fun fill(): Boolean = m["fill"] as? Boolean ?: false
        return when ((m["type"] as? String)?.trim()?.lowercase()) {
            "line" -> {
                val x1 = coord("x1"); val y1 = coord("y1")
                val x2 = coord("x2"); val y2 = coord("y2")
                if (x1 == null || y1 == null || x2 == null || y2 == null) null
                else Cmd.Line(x1, y1, x2, y2, color(), width())
            }
            "circle" -> {
                val cx = coord("cx"); val cy = coord("cy")
                val r = num("r")?.takeIf { it > 0f }?.coerceAtMost(1000f)
                if (cx == null || cy == null || r == null) null
                else Cmd.Circle(cx, cy, r, color(), fill(), width())
            }
            "rect" -> {
                val x = coord("x"); val y = coord("y")
                val w = num("w")?.takeIf { it > 0f }?.coerceAtMost(1000f)
                val h = num("h")?.takeIf { it > 0f }?.coerceAtMost(1000f)
                if (x == null || y == null || w == null || h == null) null
                else Cmd.Rect(x, y, w, h, color(), fill(), width())
            }
            "text" -> {
                val x = coord("x"); val y = coord("y")
                val text = (m["text"] as? String)?.take(200)
                if (x == null || y == null || text.isNullOrBlank()) null
                else Cmd.Text(
                    x, y, text, color(),
                    (num("size") ?: 40f).coerceIn(10f, MAX_TEXT_SIZE)
                )
            }
            "clear" -> Cmd.Clear
            else -> null
        }
    }

    /** "#RRGGBB" / "#AARRGGBB" -> ARGB; galat ho to default. */
    fun parseColor(raw: String?): Long {
        val s = raw?.trim().orEmpty()
        if (!s.startsWith("#")) return DEFAULT_COLOR
        val hex = s.substring(1)
        if (hex.length != 6 && hex.length != 8) return DEFAULT_COLOR
        val v = hex.toLongOrNull(16) ?: return DEFAULT_COLOR
        return if (hex.length == 6) 0xFF000000L or v else v
    }

    /** show_on_hud ka url asal image hai? Sirf http(s) + image
     *  extension (query/fragment hata ke). Page/data/file nahi. */
    fun isImageUrl(url: String?): Boolean {
        val u = url?.trim()?.lowercase().orEmpty()
        if (!u.startsWith("http://") && !u.startsWith("https://")) return false
        val path = u.substringBefore('?').substringBefore('#')
        return path.endsWith(".png") || path.endsWith(".jpg") ||
            path.endsWith(".jpeg") || path.endsWith(".webp") ||
            path.endsWith(".gif")
    }

    /** Chhota JSON parser: object/array/string/number/bool/null.
     *  Galat JSON par exception — caller sach skipped gin leta hai. */
    private class MiniJson(private val s: String) {
        private var i = 0

        fun parseTop(): Any? {
            val v = value()
            ws()
            if (i != s.length) throw IllegalArgumentException("trailing")
            return v
        }

        private fun ws() {
            while (i < s.length && s[i].isWhitespace()) i++
        }

        private fun peek(): Char {
            ws()
            if (i >= s.length) throw IllegalArgumentException("eof")
            return s[i]
        }

        private fun value(): Any? = when (peek()) {
            '{' -> obj()
            '[' -> arr()
            '"' -> str()
            't' -> lit("true", true)
            'f' -> lit("false", false)
            'n' -> lit("null", null)
            else -> number()
        }

        private fun lit(word: String, v: Any?): Any? {
            if (!s.startsWith(word, i)) throw IllegalArgumentException("lit")
            i += word.length
            return v
        }

        private fun obj(): Map<String, Any?> {
            i++ // {
            val map = mutableMapOf<String, Any?>()
            if (peek() == '}') { i++; return map }
            while (true) {
                if (peek() != '"') throw IllegalArgumentException("key")
                val key = str()
                if (peek() != ':') throw IllegalArgumentException("colon")
                i++
                map[key] = value()
                when (peek()) {
                    ',' -> i++
                    '}' -> { i++; return map }
                    else -> throw IllegalArgumentException("obj sep")
                }
            }
        }

        private fun arr(): List<Any?> {
            i++ // [
            val list = mutableListOf<Any?>()
            if (peek() == ']') { i++; return list }
            while (true) {
                list.add(value())
                when (peek()) {
                    ',' -> i++
                    ']' -> { i++; return list }
                    else -> throw IllegalArgumentException("arr sep")
                }
            }
        }

        private fun str(): String {
            i++ // opening quote
            val sb = StringBuilder()
            while (i < s.length) {
                val c = s[i++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (i >= s.length) throw IllegalArgumentException("esc")
                        when (val e = s[i++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (i + 4 > s.length) {
                                    throw IllegalArgumentException("unicode")
                                }
                                val code = s.substring(i, i + 4)
                                    .toIntOrNull(16)
                                    ?: throw IllegalArgumentException("unicode")
                                sb.append(code.toChar())
                                i += 4
                            }
                            else -> throw IllegalArgumentException("esc $e")
                        }
                    }
                    else -> sb.append(c)
                }
            }
            throw IllegalArgumentException("unterminated string")
        }

        private fun number(): Double {
            val start = i
            if (i < s.length && s[i] == '-') i++
            var sawDigit = false
            while (i < s.length &&
                (s[i].isDigit() || s[i] == '.' || s[i] == 'e' ||
                    s[i] == 'E' || s[i] == '+' || s[i] == '-')
            ) {
                if (s[i].isDigit()) sawDigit = true
                i++
            }
            if (!sawDigit) throw IllegalArgumentException("number")
            return s.substring(start, i).toDoubleOrNull()
                ?: throw IllegalArgumentException("number parse")
        }
    }
}

/**
 * 2.3.3 Lane-1: Live partial transcript HUD line — tukde jodo
 * (dohra tukda na dohrao), bade akshar ke liye aakhiri hissa.
 */
object HudLive233 {

    const val MAX_LINE = 240

    fun join(prev: String, next: String): String {
        val a = prev.trim()
        val b = next.trim()
        if (a.isBlank()) return b
        if (b.isBlank() || a.endsWith(b)) return a
        if (b.startsWith(a)) return b
        return "$a $b"
    }

    /** "Tum: …" / "Jarvis: …", lambi line ka aakhiri hissa. */
    fun line(isInput: Boolean, text: String): String {
        val prefix = if (isInput) "Tum: " else "Jarvis: "
        val room = MAX_LINE - prefix.length
        val body = text.trim()
        val tail = if (body.length <= room) body
            else "…" + body.takeLast(room - 1)
        return prefix + tail
    }
}

/**
 * 2.3.4 Lane-1: HUD par haath se draw — touch strokes ka pure
 * model. Points 0-1000 normalized (canvas scale overlay karta
 * hai), seema se bahar clamp. Stroke/point hisaab [summary] me
 * sach padh ke dikhta hai — andaza kabhi nahi. Cap: zyada
 * stroke/point chup-chaap nahi badhte (memory band).
 * Pure Kotlin — JVM test seedha.
 */
class HudHandDraw234 {

    data class Pt(val x: Float, val y: Float)

    private val done = mutableListOf<List<Pt>>()
    private var current: MutableList<Pt>? = null

    val strokeCount: Int get() = done.size + if (current != null) 1 else 0
    val pointCount: Int
        get() = done.sumOf { it.size } + (current?.size ?: 0)

    fun begin(x: Float, y: Float) {
        end()
        if (done.size >= MAX_STROKES) return
        current = mutableListOf(pt(x, y))
    }

    fun extend(x: Float, y: Float) {
        val c = current ?: return
        if (c.size >= MAX_POINTS_PER_STROKE) return
        c.add(pt(x, y))
    }

    fun end() {
        val c = current ?: return
        current = null
        if (c.isNotEmpty()) done.add(c.toList())
    }

    fun clear() {
        done.clear()
        current = null
    }

    /** Draw ke liye snapshot — chalta stroke bhi shaamil. */
    fun strokes(): List<List<Pt>> =
        if (current == null) done.toList()
        else done + listOf(current!!.toList())

    /** Sach hisaab line — jo asal me draw hua wahi gina. */
    fun summary(): String =
        "Haath-draw: $strokeCount stroke, $pointCount point"

    private fun pt(x: Float, y: Float): Pt = Pt(
        if (x.isFinite()) x.coerceIn(0f, 1000f) else 0f,
        if (y.isFinite()) y.coerceIn(0f, 1000f) else 0f
    )

    companion object {
        const val MAX_STROKES = 200
        const val MAX_POINTS_PER_STROKE = 2000
    }
}

/**
 * 2.3.4 Lane-1: generate_media ka result local file ho to HUD
 * bitmap path (show_on_hud wala hi mini-screen bitmap) par
 * seedha dikhe. Sirf asal local image path (ya file:// uri);
 * http link, video, khaali — nahi. File na mile to sach line,
 * mock bitmap kabhi nahi. Pure Kotlin.
 */
object HudLocalMedia234 {

    fun isLocalImagePath(path: String?): Boolean {
        var p = path?.trim().orEmpty()
        if (p.isEmpty()) return false
        val lower = p.lowercase()
        if (lower.startsWith("http://") || lower.startsWith("https://") ||
            lower.startsWith("data:") || lower.startsWith("content://")
        ) return false
        if (lower.startsWith("file://")) p = p.substring(7)
        val clean = p.substringBefore('?').substringBefore('#')
            .lowercase()
        return clean.endsWith(".png") || clean.endsWith(".jpg") ||
            clean.endsWith(".jpeg") || clean.endsWith(".webp") ||
            clean.endsWith(".gif")
    }

    /** Pehli asal local image; na mile to null (sach). */
    fun pickLocalImage(paths: List<String>): String? =
        paths.firstOrNull { isLocalImagePath(it) }?.trim()

    /** File ho to naam ke saath, na ho to saaf sach line. */
    fun sachLine(path: String?): String {
        val p = path?.trim().orEmpty()
        return if (p.isNotEmpty()) {
            val name = p.substringAfterLast('/')
            "HUD par asal file dikha di: $name"
        } else {
            "Media ka jawab aaya par local image file nahi " +
                "mili — HUD par bitmap nahi dikhaya."
        }
    }
}
