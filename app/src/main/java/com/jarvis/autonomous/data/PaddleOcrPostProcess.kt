package com.jarvis.autonomous.data

import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * 1.46.0 (Memory M3 — OSS OCR): the pure PP-OCRv6-tiny pipeline —
 * detection pre/post-processing, recognition pre-processing and CTC
 * decode, and the rec character-dict parser. No Android imports, no
 * ONNX Runtime imports: the ORT sessions live in PaddleOcrEngine
 * (CI-gated); everything here runs on IntArray/FloatArray and is
 * harness-tested, including against the real rec inference.yml
 * (6904 entries — see PaddleOcrPostProcessTest + the scratch check
 * in BUILD_NOTES §0).
 *
 * Pipeline (mirrors PaddleOCR's DBPostProcess + CTCLabelDecode):
 * det: resize (long side ≤ 960) → ImageNet-normalise → ORT det
 *   → prob map → threshold 0.2 → connected components → score
 *   (mean prob, keep ≥ 0.4) → convex hull → min-area rect
 *   (rotating-calipers projection) → unclip ×1.4 → reading order.
 * rec: warp each box to a straight crop → resize to height 48
 *   (width ≤ 320) → normalise (0.5/0.5) → ORT rec → CTC decode.
 *
 * HONEST LIMIT — unclip is an approximation: PaddleOCR offsets the
 * polygon with pyclipper (a polygon-clipping library); this port
 * moves each rect corner away from the centroid by
 * area × ratio / perimeter instead. On near-rectangular text boxes
 * the two agree closely; the A/B test on the phone is the proof of
 * whether it costs accuracy.
 */
object PaddleOcrPostProcess {

    data class DetBox(
        /** 4 corners, cyclic order, original-image coords: x0,y0..x3,y3. */
        val points: FloatArray,
        /** Mean det probability over the component's pixels. */
        val score: Float
    ) {
        fun left(): Float = minOf(points[0], points[2], points[4], points[6])
        fun top(): Float = minOf(points[1], points[3], points[5], points[7])
        fun width(): Float = maxOf(points[0], points[2], points[4], points[6]) - left()
        fun height(): Float = maxOf(points[1], points[3], points[5], points[7]) - top()
    }

    data class CtcResult(val text: String, val confidence: Float)

    // ---- image helpers (ARGB IntArray) ----

    /** Bilinear resize of ARGB pixels to (tw × th). */
    fun resizeBilinear(pixels: IntArray, w: Int, h: Int, tw: Int, th: Int): IntArray {
        if (w == tw && h == th) return pixels.copyOf()
        val out = IntArray(tw * th)
        val xScale = w.toFloat() / tw
        val yScale = h.toFloat() / th
        for (y in 0 until th) {
            val sy = ((y + 0.5f) * yScale - 0.5f).coerceIn(0f, (h - 1).toFloat())
            val y0 = sy.toInt().coerceIn(0, h - 1)
            val y1 = min(y0 + 1, h - 1)
            val fy = sy - y0
            for (x in 0 until tw) {
                val sx = ((x + 0.5f) * xScale - 0.5f).coerceIn(0f, (w - 1).toFloat())
                val x0 = sx.toInt().coerceIn(0, w - 1)
                val x1 = min(x0 + 1, w - 1)
                val fx = sx - x0
                out[y * tw + x] = bilerpPixel(pixels, w, x0, y0, x1, y1, fx, fy)
            }
        }
        return out
    }

    private fun bilerpPixel(
        pixels: IntArray, w: Int, x0: Int, y0: Int, x1: Int, y1: Int, fx: Float, fy: Float
    ): Int {
        fun channel(p: Int, shift: Int): Float = ((p shr shift) and 0xFF).toFloat()
        val p00 = pixels[y0 * w + x0]
        val p10 = pixels[y0 * w + x1]
        val p01 = pixels[y1 * w + x0]
        val p11 = pixels[y1 * w + x1]
        var out = 0xFF000000.toInt()
        for (shift in listOf(16, 8, 0)) {
            val v = (channel(p00, shift) * (1 - fx) * (1 - fy) +
                channel(p10, shift) * fx * (1 - fy) +
                channel(p01, shift) * (1 - fx) * fy +
                channel(p11, shift) * fx * fy).roundToInt().coerceIn(0, 255)
            out = out or (v shl shift)
        }
        return out
    }

    /** Det input: resize so the long side is ≤ maxSide, then ImageNet-normalise to CHW float. */
    fun normalizeDetInput(
        pixels: IntArray, w: Int, h: Int, maxSide: Int = OssOcrPolicy.DET_MAX_SIDE
    ): Triple<FloatArray, Int, Int> {
        val scale = if (max(w, h) <= maxSide) 1f else maxSide.toFloat() / max(w, h)
        val tw = max(32, (w * scale).roundToInt() / 32 * 32)
        val th = max(32, (h * scale).roundToInt() / 32 * 32)
        val resized = resizeBilinear(pixels, w, h, tw, th)
        val out = FloatArray(3 * tw * th)
        val mean = floatArrayOf(0.485f, 0.456f, 0.406f)
        val std = floatArrayOf(0.229f, 0.224f, 0.225f)
        for (i in resized.indices) {
            val p = resized[i]
            out[i] = (((p shr 16) and 0xFF) / 255f - mean[0]) / std[0]
            out[tw * th + i] = (((p shr 8) and 0xFF) / 255f - mean[1]) / std[1]
            out[2 * tw * th + i] = ((p and 0xFF) / 255f - mean[2]) / std[2]
        }
        return Triple(out, tw, th)
    }

    // ---- detection post-processing ----

    /**
     * DBNet post-process over the det prob map (inputW × inputH,
     * row-major). Returns boxes in ORIGINAL image coords
     * (origW × origH). Components are 4-connected regions of
     * prob ≥ thresh; a component survives when its mean prob is ≥
     * boxThresh and its box is ≥ DET_MIN_BOX_SIDE after scaling.
     */
    fun extractBoxes(
        prob: FloatArray, inputW: Int, inputH: Int, origW: Int, origH: Int,
        thresh: Float = OssOcrPolicy.DET_THRESH,
        boxThresh: Float = OssOcrPolicy.DET_BOX_THRESH,
        unclipRatio: Float = OssOcrPolicy.DET_UNCLIP_RATIO
    ): List<DetBox> {
        val n = inputW * inputH
        val parent = IntArray(n) { it }
        fun find(x: Int): Int {
            var r = x
            while (parent[r] != r) r = parent[r]
            var c = x
            while (parent[c] != r) {
                val nxt = parent[c]
                parent[c] = r
                c = nxt
            }
            return r
        }
        fun union(a: Int, b: Int) {
            val ra = find(a)
            val rb = find(b)
            if (ra != rb) parent[rb] = ra
        }
        val mask = BooleanArray(n) { prob[it] >= thresh }
        for (y in 0 until inputH) {
            for (x in 0 until inputW) {
                val i = y * inputW + x
                if (!mask[i]) continue
                if (x > 0 && mask[i - 1]) union(i, i - 1)
                if (y > 0 && mask[i - inputW]) union(i, i - inputW)
            }
        }
        val comps = LinkedHashMap<Int, MutableList<Int>>()
        for (i in 0 until n) {
            if (!mask[i]) continue
            comps.getOrPut(find(i)) { ArrayList() }.add(i)
        }
        val sx = origW.toFloat() / inputW
        val sy = origH.toFloat() / inputH
        val boxes = ArrayList<DetBox>()
        for ((_, pixels) in comps) {
            if (pixels.size < OssOcrPolicy.DET_MIN_COMPONENT_PIXELS) continue
            var sum = 0.0
            for (i in pixels) sum += prob[i].toDouble()
            val score = (sum / pixels.size).toFloat()
            if (score < boxThresh) continue
            val hull = convexHull(boundaryPoints(pixels, inputW, inputH))
            if (hull.size < 3) continue
            val rect = minAreaRect(hull) ?: continue
            val unclipped = unclipRect(rect, unclipRatio)
            val scaled = FloatArray(8) { k ->
                val v = unclipped[k]
                if (k % 2 == 0) (v * sx).coerceIn(0f, origW.toFloat())
                else (v * sy).coerceIn(0f, origH.toFloat())
            }
            val box = DetBox(scaled, score)
            if (box.width() < OssOcrPolicy.DET_MIN_BOX_SIDE ||
                box.height() < OssOcrPolicy.DET_MIN_BOX_SIDE
            ) continue
            boxes.add(box)
        }
        return sortBoxesReadingOrder(boxes)
    }

    /** Boundary pixels of a component (any 4-neighbour outside it). */
    fun boundaryPoints(
        pixels: List<Int>, w: Int, h: Int
    ): List<Pair<Float, Float>> {
        val set = pixels.toHashSet()
        val out = ArrayList<Pair<Float, Float>>(pixels.size)
        for (i in pixels) {
            val x = i % w
            val y = i / w
            val edge = x == 0 || y == 0 || x == w - 1 || y == h - 1 ||
                !set.contains(i - 1) || !set.contains(i + 1) ||
                !set.contains(i - w) || !set.contains(i + w)
            if (edge) out.add(Pair(x.toFloat(), y.toFloat()))
        }
        return out
    }

    /** Monotone-chain convex hull (CCW, no duplicate last point). */
    fun convexHull(points: List<Pair<Float, Float>>): List<Pair<Float, Float>> {
        val pts = points.distinct().sortedWith(compareBy({ it.first }, { it.second }))
        if (pts.size <= 2) return pts
        fun cross(o: Pair<Float, Float>, a: Pair<Float, Float>, b: Pair<Float, Float>): Float =
            (a.first - o.first) * (b.second - o.second) -
                (a.second - o.second) * (b.first - o.first)
        val lower = ArrayList<Pair<Float, Float>>()
        for (p in pts) {
            while (lower.size >= 2 &&
                cross(lower[lower.size - 2], lower[lower.size - 1], p) <= 0f
            ) lower.removeAt(lower.size - 1)
            lower.add(p)
        }
        val upper = ArrayList<Pair<Float, Float>>()
        for (p in pts.asReversed()) {
            while (upper.size >= 2 &&
                cross(upper[upper.size - 2], upper[upper.size - 1], p) <= 0f
            ) upper.removeAt(upper.size - 1)
            upper.add(p)
        }
        lower.removeAt(lower.size - 1)
        upper.removeAt(upper.size - 1)
        return lower + upper
    }

    /**
     * Minimum-area enclosing rectangle of a convex hull, by
     * projecting the hull onto each edge direction (rotating
     * calipers, O(n²) — hulls here are small). Returns 4 corners
     * in cyclic order, or null when the hull is degenerate.
     */
    fun minAreaRect(hull: List<Pair<Float, Float>>): FloatArray? {
        if (hull.size < 3) return null
        var bestArea = Float.MAX_VALUE
        var best: FloatArray? = null
        for (i in hull.indices) {
            val a = hull[i]
            val b = hull[(i + 1) % hull.size]
            val ex = b.first - a.first
            val ey = b.second - a.second
            val len = sqrt(ex * ex + ey * ey)
            if (len < 1e-6f) continue
            val dx = ex / len
            val dy = ey / len
            val nx = -dy
            val ny = dx
            var minD = Float.MAX_VALUE
            var maxD = -Float.MAX_VALUE
            var minN = Float.MAX_VALUE
            var maxN = -Float.MAX_VALUE
            for (p in hull) {
                val d = p.first * dx + p.second * dy
                val nn = p.first * nx + p.second * ny
                if (d < minD) minD = d
                if (d > maxD) maxD = d
                if (nn < minN) minN = nn
                if (nn > maxN) maxN = nn
            }
            val area = (maxD - minD) * (maxN - minN)
            if (area < bestArea) {
                bestArea = area
                best = floatArrayOf(
                    minD * dx + minN * nx, minD * dy + minN * ny,
                    maxD * dx + minN * nx, maxD * dy + minN * ny,
                    maxD * dx + maxN * nx, maxD * dy + maxN * ny,
                    minD * dx + maxN * nx, minD * dy + maxN * ny
                )
            }
        }
        return best
    }

    /**
     * Unclip approximation (see file header): move each rect corner
     * away from the centroid by area × ratio / perimeter.
     */
    fun unclipRect(rect: FloatArray, ratio: Float): FloatArray {
        var cx = 0f
        var cy = 0f
        for (i in 0 until 4) {
            cx += rect[i * 2]
            cy += rect[i * 2 + 1]
        }
        cx /= 4f
        cy /= 4f
        var area2 = 0f
        var perim = 0f
        for (i in 0 until 4) {
            val j = (i + 1) % 4
            area2 += rect[i * 2] * rect[j * 2 + 1] - rect[j * 2] * rect[i * 2 + 1]
            val dx = rect[j * 2] - rect[i * 2]
            val dy = rect[j * 2 + 1] - rect[i * 2 + 1]
            perim += sqrt(dx * dx + dy * dy)
        }
        val area = kotlin.math.abs(area2) / 2f
        if (perim < 1e-6f) return rect.copyOf()
        val offset = area * ratio / perim
        val out = FloatArray(8)
        for (i in 0 until 4) {
            val dx = rect[i * 2] - cx
            val dy = rect[i * 2 + 1] - cy
            val len = sqrt(dx * dx + dy * dy)
            if (len < 1e-6f) {
                out[i * 2] = rect[i * 2]
                out[i * 2 + 1] = rect[i * 2 + 1]
            } else {
                out[i * 2] = rect[i * 2] + dx / len * offset
                out[i * 2 + 1] = rect[i * 2 + 1] + dy / len * offset
            }
        }
        return out
    }

    /**
     * Reading order: top-to-bottom bands, left-to-right inside a
     * band. Two boxes share a band when their vertical centres are
     * within half the first box's height of each other.
     */
    fun sortBoxesReadingOrder(boxes: List<DetBox>): List<DetBox> {
        if (boxes.size <= 1) return boxes
        val byTop = boxes.sortedWith(compareBy({ it.top() }, { it.left() }))
        val bands = ArrayList<MutableList<DetBox>>()
        for (box in byTop) {
            val cy = box.top() + box.height() / 2f
            val band = bands.lastOrNull()
            if (band != null) {
                val first = band[0]
                val fcy = first.top() + first.height() / 2f
                if (kotlin.math.abs(cy - fcy) <= first.height() / 2f) {
                    band.add(box)
                    continue
                }
            }
            bands.add(mutableListOf(box))
        }
        val out = ArrayList<DetBox>(boxes.size)
        for (band in bands) {
            band.sortBy { it.left() }
            out.addAll(band)
        }
        return out
    }

    // ---- recognition pre-processing ----

    /**
     * Warp a quad box to a straight crop (bilinear sampling in
     * quad parameter space). Returns the crop pixels + (width, height).
     */
    fun warpCrop(
        pixels: IntArray, w: Int, h: Int, box: DetBox
    ): Pair<IntArray, Pair<Int, Int>> {
        val p = box.points
        fun dist(ax: Float, ay: Float, bx: Float, by: Float): Float {
            val dx = bx - ax
            val dy = by - ay
            return sqrt(dx * dx + dy * dy)
        }
        // Crop size follows the box geometry exactly (no minimum:
        // the rec input clamps width to [8, 320] in
        // normalizeRecInput; forcing 8 here would stretch small
        // boxes and break the corner mapping below).
        val tw = max(1, ((dist(p[0], p[1], p[2], p[3]) + dist(p[6], p[7], p[4], p[5])) / 2f).roundToInt())
        val th = max(1, ((dist(p[2], p[3], p[4], p[5]) + dist(p[0], p[1], p[6], p[7])) / 2f).roundToInt())
        val out = IntArray(tw * th)
        for (y in 0 until th) {
            val v = if (th == 1) 0f else y.toFloat() / (th - 1)
            for (x in 0 until tw) {
                val u = if (tw == 1) 0f else x.toFloat() / (tw - 1)
                val sx = (1 - u) * (1 - v) * p[0] + u * (1 - v) * p[2] +
                    u * v * p[4] + (1 - u) * v * p[6]
                val sy = (1 - u) * (1 - v) * p[1] + u * (1 - v) * p[3] +
                    u * v * p[5] + (1 - u) * v * p[7]
                out[y * tw + x] = sampleBilinear(pixels, w, h, sx, sy)
            }
        }
        return Pair(out, Pair(tw, th))
    }

    private fun sampleBilinear(
        pixels: IntArray, w: Int, h: Int, sx: Float, sy: Float
    ): Int {
        val x = sx.coerceIn(0f, (w - 1).toFloat())
        val y = sy.coerceIn(0f, (h - 1).toFloat())
        val x0 = x.toInt().coerceIn(0, w - 1)
        val y0 = y.toInt().coerceIn(0, h - 1)
        val x1 = min(x0 + 1, w - 1)
        val y1 = min(y0 + 1, h - 1)
        return bilerpPixel(pixels, w, x0, y0, x1, y1, x - x0, y - y0)
    }

    /**
     * Rec input: resize the crop to height 48 keeping aspect
     * (width clamped to [8, 320]), normalise (0.5/0.5) to CHW.
     * Returns (data, width) — the ORT tensor shape is [1, 3, 48, width].
     */
    fun normalizeRecInput(
        cropPixels: IntArray, cw: Int, ch: Int
    ): Pair<FloatArray, Int> {
        val w = ((OssOcrPolicy.REC_HEIGHT.toFloat() * cw / ch).roundToInt())
            .coerceIn(OssOcrPolicy.REC_MIN_WIDTH, OssOcrPolicy.REC_MAX_WIDTH)
        val resized = resizeBilinear(cropPixels, cw, ch, w, OssOcrPolicy.REC_HEIGHT)
        val out = FloatArray(3 * w * OssOcrPolicy.REC_HEIGHT)
        for (i in resized.indices) {
            val p = resized[i]
            out[i] = (((p shr 16) and 0xFF) / 255f - 0.5f) / 0.5f
            out[w * OssOcrPolicy.REC_HEIGHT + i] =
                (((p shr 8) and 0xFF) / 255f - 0.5f) / 0.5f
            out[2 * w * OssOcrPolicy.REC_HEIGHT + i] =
                ((p and 0xFF) / 255f - 0.5f) / 0.5f
        }
        return Pair(out, w)
    }

    // ---- CTC decode ----

    /**
     * Greedy CTC decode of rec logits [timeSteps, numClasses]
     * (row-major). Class 0 is the blank; repeats collapse.
     * `dict[i]` is the char for class i+1. Confidence is the mean
     * softmax probability of the emitted steps (0 when nothing
     * is emitted).
     */
    fun ctcDecode(
        logits: FloatArray, timeSteps: Int, numClasses: Int, dict: List<String>
    ): CtcResult {
        require(logits.size >= timeSteps * numClasses) { "logits too short" }
        val sb = StringBuilder()
        var prev = -1
        var confSum = 0.0
        var confCount = 0
        for (t in 0 until timeSteps) {
            val base = t * numClasses
            var best = 0
            var bestLogit = Float.NEGATIVE_INFINITY
            for (c in 0 until numClasses) {
                val v = logits[base + c]
                if (v > bestLogit) {
                    bestLogit = v
                    best = c
                }
            }
            // Softmax probability of the argmax (for confidence).
            var sumExp = 0.0
            for (c in 0 until numClasses) {
                sumExp += exp((logits[base + c] - bestLogit).toDouble())
            }
            val pBest = 1.0 / sumExp
            if (best != 0 && best != prev) {
                val idx = best - 1
                if (idx in dict.indices) sb.append(dict[idx])
                confSum += pBest
                confCount++
            }
            prev = best
        }
        val conf = if (confCount == 0) 0f else (confSum / confCount).toFloat()
        return CtcResult(sb.toString(), conf)
    }

    // ---- character dict (rec inference.yml) ----

    /**
     * Parse the `character_dict:` block list out of a PaddleOCR rec
     * `inference.yml`. Items are `- <scalar>` lines where the scalar
     * is single-quoted ('' = a literal quote), double-quoted (with
     * \" and \\ escapes), or bare. Stops at the first non-blank,
     * non-item line after the dict starts. Returns the chars in
     * order (index i = CTC class i+1).
     */
    fun parseCharacterDict(yml: String): List<String> {
        val lines = yml.lines()
        var start = -1
        for (i in lines.indices) {
            if (lines[i].trim() == "character_dict:") {
                start = i + 1
                break
            }
        }
        if (start < 0) return emptyList()
        val out = ArrayList<String>()
        for (i in start until lines.size) {
            val line = lines[i]
            if (line.isBlank()) continue
            val trimmed = line.trimStart()
            if (!trimmed.startsWith("- ")) break
            out.add(parseYamlScalar(trimmed.substring(2).trim()))
        }
        return out
    }

    /** One YAML scalar: single-quoted, double-quoted, or bare. */
    fun parseYamlScalar(raw: String): String {
        if (raw.startsWith("'")) {
            val sb = StringBuilder()
            var i = 1
            while (i < raw.length) {
                val c = raw[i]
                if (c == '\'') {
                    if (i + 1 < raw.length && raw[i + 1] == '\'') {
                        sb.append('\'')
                        i += 2
                    } else {
                        break
                    }
                } else {
                    sb.append(c)
                    i++
                }
            }
            return sb.toString()
        }
        if (raw.startsWith("\"")) {
            val sb = StringBuilder()
            var i = 1
            while (i < raw.length) {
                val c = raw[i]
                if (c == '"') break
                if (c == '\\' && i + 1 < raw.length) {
                    when (raw[i + 1]) {
                        'n' -> sb.append('\n')
                        't' -> sb.append('\t')
                        'r' -> sb.append('\r')
                        '"' -> sb.append('"')
                        '\\' -> sb.append('\\')
                        else -> sb.append(raw[i + 1])
                    }
                    i += 2
                } else {
                    sb.append(c)
                    i++
                }
            }
            return sb.toString()
        }
        return raw
    }
}
