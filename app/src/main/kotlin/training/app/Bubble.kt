package training.app

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import kotlin.math.abs
import kotlin.math.hypot

/**
 * The floating rest timer, like a chat bubble: drag it, flick it and it glides to the nearer side of the
 * screen and sticks there. While it is dragged an X shows at the bottom; dropping the bubble on it hides it
 * until the next rest. A tap opens Training. The ring around the time empties as the rest runs out.
 */
class Bubble(private val context: Context, private val onDismiss: () -> Unit) {
    private val wm = context.getSystemService(WindowManager::class.java)
    private fun dp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, context.resources.displayMetrics)
    private val size = dp(64f).toInt()
    private val margin = dp(6f).toInt()
    private val view = RingView(context)
    private val target = TargetView(context)
    private val params = overlayParams(size, size).apply { x = lastX ?: Int.MAX_VALUE; y = lastY ?: Int.MIN_VALUE }
    private val targetParams = overlayParams(dp(72f).toInt(), dp(72f).toInt()).apply { flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE }
    private var shown = false
    private var targetShown = false
    private var anim: ValueAnimator? = null

    private fun overlayParams(w: Int, h: Int) = WindowManager.LayoutParams(
        w, h,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT,
    ).apply { gravity = Gravity.TOP or Gravity.START }

    /** Screen area the bubble may sit in: left, top, right, bottom of its top-left corner. */
    private fun area(): IntArray {
        val m = wm.currentWindowMetrics
        val b = m.bounds
        val i = m.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
        return intArrayOf(margin, i.top + margin, b.width() - size - margin, b.height() - i.bottom - size - margin)
    }

    fun show(): Boolean {
        if (shown) return true
        val a = area()
        // first time on the right, a third of the way down; after that where it was left
        params.x = if (params.x == Int.MAX_VALUE) a[2] else params.x.coerceIn(a[0], a[2])
        params.y = if (params.y == Int.MIN_VALUE) a[1] + (a[3] - a[1]) / 3 else params.y.coerceIn(a[1], a[3])
        setupTouch()
        // the X is added first, hidden, so the bubble sits above it when dropped on it
        placeTarget()
        target.visibility = View.INVISIBLE
        targetShown = runCatching { wm.addView(target, targetParams) }.isSuccess
        shown = runCatching { wm.addView(view, params) }.isSuccess
        if (!shown) hideTargetWindow()
        return shown
    }

    fun update(text: String, fraction: Float) {
        view.text = text
        view.fraction = fraction
        view.invalidate()
    }

    fun hide() {
        anim?.cancel()
        hideTargetWindow()
        if (shown) runCatching { wm.removeView(view) }
        shown = false
    }

    private fun move(x: Int, y: Int) {
        params.x = x; params.y = y
        lastX = x; lastY = y
        if (shown) runCatching { wm.updateViewLayout(view, params) }
    }

    private fun placeTarget() {
        val b = wm.currentWindowMetrics.bounds
        val i = wm.currentWindowMetrics.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars())
        targetParams.x = (b.width() - targetParams.width) / 2
        targetParams.y = b.height() - i.bottom - targetParams.height - dp(40f).toInt()
    }

    private fun showTarget() {
        if (!targetShown) return
        placeTarget()
        runCatching { wm.updateViewLayout(target, targetParams) }
        target.alpha = 0f
        target.visibility = View.VISIBLE
        target.animate().alpha(1f).setDuration(150).start()
    }

    private fun hideTarget() {
        target.active = false
        target.visibility = View.INVISIBLE
    }

    private fun hideTargetWindow() {
        if (targetShown) runCatching { wm.removeView(target) }
        targetShown = false
        target.active = false
    }

    /** True when the bubble's centre is close enough to the X to drop it there. */
    private fun overTarget(x: Int, y: Int): Boolean {
        if (!targetShown || target.visibility != View.VISIBLE) return false
        val cx = targetParams.x + targetParams.width / 2f
        val cy = targetParams.y + targetParams.height / 2f
        return hypot(x + size / 2f - cx, y + size / 2f - cy) < dp(80f)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupTouch() {
        val slop = ViewConfiguration.get(context).scaledTouchSlop
        var downX = 0f; var downY = 0f; var startX = 0; var startY = 0
        var dragging = false
        var velocity: VelocityTracker? = null
        view.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    anim?.cancel()
                    downX = e.rawX; downY = e.rawY; startX = params.x; startY = params.y
                    dragging = false
                    velocity?.recycle(); velocity = VelocityTracker.obtain().also { it.addMovement(e) }
                    view.animate().scaleX(0.9f).scaleY(0.9f).setDuration(90).start()
                }
                MotionEvent.ACTION_MOVE -> {
                    velocity?.addMovement(e)
                    if (!dragging && hypot(e.rawX - downX, e.rawY - downY) > slop) { dragging = true; showTarget() }
                    if (dragging) {
                        val x = startX + (e.rawX - downX).toInt()
                        val y = startY + (e.rawY - downY).toInt()
                        val over = overTarget(x, y)
                        target.active = over
                        // pulled onto the X: the bubble sits on it
                        if (over) move(targetParams.x + (targetParams.width - size) / 2, targetParams.y + (targetParams.height - size) / 2)
                        else move(x, y)
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    view.animate().scaleX(1f).scaleY(1f).setDuration(120).start()
                    val v = velocity?.apply { addMovement(e); computeCurrentVelocity(1000) }
                    val vx = v?.xVelocity ?: 0f
                    val vy = v?.yVelocity ?: 0f
                    velocity?.recycle(); velocity = null
                    when {
                        !dragging && e.actionMasked == MotionEvent.ACTION_UP -> {
                            context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
                        }
                        // dropped on the X: the next rest starts where it was picked up, not on the X
                        target.active -> { hide(); params.x = startX; params.y = startY; lastX = startX; lastY = startY; onDismiss() }
                        else -> { hideTarget(); settle(vx, vy) }
                    }
                }
            }
            true
        }
    }

    /** Glides to the side the flick points to (or the nearer one), carrying on up or down with the flick. */
    private fun settle(vx: Float, vy: Float) {
        val a = area()
        val fromX = params.x; val fromY = params.y
        val flingX = abs(vx) > dp(600f)
        val right = if (flingX) vx > 0 else fromX + size / 2 > (a[0] + a[2] + size) / 2
        val toX = if (right) a[2] else a[0]
        val toY = (fromY + vy * 0.18f).toInt().coerceIn(a[1], a[3])
        val ease = OvershootInterpolator(1.1f)
        val slow = DecelerateInterpolator(2f)
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 380
            addUpdateListener {
                val t = it.animatedFraction
                move(fromX + ((toX - fromX) * ease.getInterpolation(t)).toInt(), fromY + ((toY - fromY) * slow.getInterpolation(t)).toInt())
            }
            start()
        }
    }

    /** Round dark bubble, the time in the middle, a ring that empties as the rest runs out. */
    private class RingView(context: Context) : View(context) {
        var text = ""
        var fraction = 1f
        private val d = context.resources.displayMetrics.density
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xF0121212.toInt() }
        private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3 * d; color = 0xFF2C2C2C.toInt() }
        private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3 * d; strokeCap = Paint.Cap.ROUND; color = ACCENT }
        private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFFFFF.toInt(); textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD
            textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 15f, context.resources.displayMetrics)
        }
        private val box = RectF()

        init { contentDescription = "Rest timer, tap to open Training" }

        override fun onDraw(c: Canvas) {
            val r = width / 2f
            c.drawCircle(r, r, r - d, fill)
            val inset = 4.5f * d
            box.set(inset, inset, width - inset, height - inset)
            c.drawOval(box, track)
            c.drawArc(box, -90f, 360f * fraction.coerceIn(0f, 1f), false, ring)
            c.drawText(text, r, r - (label.descent() + label.ascent()) / 2, label)
        }
    }

    /** The X to drop the bubble on; it fills in while the bubble is over it. */
    private class TargetView(context: Context) : View(context) {
        var active = false
            set(v) { if (field != v) { field = v; animate().scaleX(if (v) 1.15f else 1f).scaleY(if (v) 1.15f else 1f).setDuration(120).start(); invalidate() } }
        private val d = context.resources.displayMetrics.density
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        private val cross = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt(); strokeWidth = 2.5f * d; strokeCap = Paint.Cap.ROUND }

        override fun onDraw(c: Canvas) {
            val r = width / 2f
            fill.color = if (active) 0xFFB3261E.toInt() else 0xCC1C1C1C.toInt()
            c.drawCircle(r, r, r - d, fill)
            val k = 9 * d
            c.drawLine(r - k, r - k, r + k, r + k, cross)
            c.drawLine(r + k, r - k, r - k, r + k, cross)
        }
    }

    companion object {
        const val ACCENT = 0xFFB4C5FF.toInt()
        /** Where the bubble was left, kept while the app's process lives. */
        private var lastX: Int? = null
        private var lastY: Int? = null
    }
}
