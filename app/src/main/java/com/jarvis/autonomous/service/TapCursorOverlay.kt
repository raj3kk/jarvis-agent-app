package com.jarvis.autonomous.service

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import com.jarvis.autonomous.agent.SessionModes213
import com.jarvis.autonomous.agent.Skydive213Policy

/**
 * 2.1.3 G1+G2 — visible tap cursor/ripple + target ghera, aur
 * model annotation note. Halka overlay: FLAG_NOT_TOUCHABLE
 * (ghera) taaki user ka touch kabhi na ruke; note tap se hate
 * isliye note touchable hai par chhota hai, 5s me khud hatta hai.
 * Nayi permission nahi — wahi overlay permission jo HUD use
 * karta hai; na ho to chup-chaap kuch nahi dikhta (kaam nahi rukta).
 */
object TapCursorOverlay {

    private val main = Handler(Looper.getMainLooper())
    private var ringView: View? = null
    private var noteView: View? = null
    private var noteShownAtMs: Long = 0L

    private fun wm(ctx: Context) =
        ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    private fun canDraw(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(ctx)

    private fun params(w: Int, h: Int, x: Int, y: Int, touchable: Boolean): WindowManager.LayoutParams {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE
        var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        if (!touchable) flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        return WindowManager.LayoutParams(w, h, type, flags, PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.START
            this.x = x; this.y = y
        }
    }

    /**
     * G1: tap se pehle target par ghera+ripple. [screenText]
     * sensitive ho to ghera nahi (sirf false return — caller
     * chahe to sach-line bole). Blocking nahi: caller delay
     * gheraMs ka khud rakhta hai taaki STOP beech me aa sake.
     */
    fun showGhera(ctx: Context, cx: Int, cy: Int, screenText: String): Boolean {
        if (!Skydive213Policy.showGhera(Skydive213Policy.isSensitiveScreen(screenText))) return false
        if (!canDraw(ctx)) return false
        val size = 140
        main.post {
            hideGheraInternal(ctx)
            val ring = object : View(ctx) {
                private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.parseColor("#FFC107"); style = Paint.Style.STROKE; strokeWidth = 8f
                }
                private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.parseColor("#FF5252"); style = Paint.Style.FILL
                }
                override fun onDraw(c: Canvas) {
                    val r = width / 2f
                    c.drawCircle(r, r, r - 10f, paint)
                    c.drawCircle(r, r, r / 2.2f, paint)
                    c.drawCircle(r, r, 10f, dot)
                }
            }
            runCatching {
                wm(ctx).addView(ring, params(size, size, cx - size / 2, cy - size / 2, touchable = false))
                ringView = ring
            }
            val ms = Skydive213Policy.gheraMs(SessionModes213.speedMode) + 250L
            main.postDelayed({ hideGheraInternal(ctx) }, ms)
        }
        return true
    }

    private fun hideGheraInternal(ctx: Context) {
        ringView?.let { runCatching { wm(ctx).removeView(it) } }
        ringView = null
    }

    fun hideGhera(ctx: Context) { main.post { hideGheraInternal(ctx) } }

    /**
     * G2: annotation note ("ye wala button") target ke paas.
     * 5s me khud hate, user tap kare to turant hate. Sensitive
     * screen par note bhi nahi.
     */
    fun showNote(ctx: Context, rawText: String, cx: Int, cy: Int, screenText: String): Boolean {
        if (Skydive213Policy.isSensitiveScreen(screenText)) return false
        if (!canDraw(ctx)) return false
        val text = Skydive213Policy.cleanNote(rawText)
        if (text.isBlank()) return false
        main.post {
            hideNoteInternal(ctx)
            val note = TextView(ctx).apply {
                this.text = "👉 $text"
                textSize = 15f
                setTextColor(Color.WHITE)
                setPadding(28, 16, 28, 16)
                setBackgroundColor(Color.parseColor("#E6000000"))
                setOnClickListener { hideNoteInternal(ctx) }
            }
            runCatching {
                wm(ctx).addView(
                    note,
                    params(
                        WindowManager.LayoutParams.WRAP_CONTENT,
                        WindowManager.LayoutParams.WRAP_CONTENT,
                        (cx - 120).coerceAtLeast(0), (cy + 90).coerceAtLeast(0),
                        touchable = true
                    )
                )
                noteView = note
                noteShownAtMs = System.currentTimeMillis()
            }
            main.postDelayed({
                if (!Skydive213Policy.annotationAlive(noteShownAtMs, System.currentTimeMillis()))
                    hideNoteInternal(ctx)
            }, Skydive213Policy.ANNOTATION_MS + 50L)
        }
        return true
    }

    private fun hideNoteInternal(ctx: Context) {
        noteView?.let { runCatching { wm(ctx).removeView(it) } }
        noteView = null
    }

    fun hideAll(ctx: Context) {
        main.post { hideGheraInternal(ctx); hideNoteInternal(ctx) }
    }
}
