package com.maya.jarvis

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ComponentName
import android.content.Context
import android.graphics.Path
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.provider.Settings
import android.view.accessibility.AccessibilityNodeInfo
import kotlin.math.max
import kotlin.math.min

class MayaAccessibilityService : AccessibilityService() {
    private var windowManager: WindowManager? = null
    private var cursorView: CursorView? = null
    private var panelView: View? = null
    private var cursorX = 0f
    private var cursorY = 0f
    private var cursorLabel: TextView? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        activeService = this
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
    }

    override fun onAccessibilityEvent(event: android.view.accessibility.AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        hideFloatingControls()
        if (activeService === this) activeService = null
        super.onDestroy()
    }

    private fun showFloatingControls(): Boolean {
        if (panelView != null) return true
        val manager = windowManager ?: return false
        val metrics = resources.displayMetrics
        cursorX = metrics.widthPixels * 0.55f
        cursorY = metrics.heightPixels * 0.45f
        val crosshair = CursorView(this) { cursorX to cursorY }
        val cursorParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            android.graphics.PixelFormat.TRANSLUCENT
        )
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(6), dp(8), dp(8))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(Color.argb(238, 24, 27, 38))
                cornerRadius = dp(14).toFloat()
                setStroke(dp(1), Color.rgb(115, 217, 207))
            }
        }
        cursorLabel = TextView(this).apply { setTextColor(Color.WHITE); textSize = 12f }
        panel.addView(cursorLabel)
        val moves = LinearLayout(this).apply { gravity = Gravity.CENTER }
        moves.addView(button("←") { moveCursor(-1, 0, crosshair) })
        moves.addView(button("↑") { moveCursor(0, -1, crosshair) })
        moves.addView(button("↓") { moveCursor(0, 1, crosshair) })
        moves.addView(button("→") { moveCursor(1, 0, crosshair) })
        panel.addView(moves)
        val taps = LinearLayout(this).apply { gravity = Gravity.CENTER }
        taps.addView(button("Tap") { tap(cursorX, cursorY); updateCursor(crosshair) })
        taps.addView(button("2×") { doubleTap(cursorX, cursorY); updateCursor(crosshair) })
        taps.addView(button("Hold") { longPress(cursorX, cursorY); updateCursor(crosshair) })
        panel.addView(taps)
        val scroll = LinearLayout(this).apply { gravity = Gravity.CENTER }
        scroll.addView(button("Swipe ↑") { swipe(cursorX, cursorY, cursorX, max(30f, cursorY - dp(180))); updateCursor(crosshair) })
        scroll.addView(button("Swipe ↓") { swipe(cursorX, cursorY, cursorX, min(metrics.heightPixels - 30f, cursorY + dp(180))); updateCursor(crosshair) })
        panel.addView(scroll)
        val textActions = LinearLayout(this).apply { gravity = Gravity.CENTER }
        textActions.addView(button("Copy") { copy() })
        textActions.addView(button("Paste") { paste() })
        panel.addView(textActions)
        val nav = LinearLayout(this).apply { gravity = Gravity.CENTER }
        nav.addView(button("Back") { goBack() })
        nav.addView(button("Home") { goHome() })
        nav.addView(button("Close") { hideFloatingControls() })
        panel.addView(nav)
        panelView = panel
        val panelParams = WindowManager.LayoutParams(
            dp(250),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            android.graphics.PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(12)
            y = dp(80)
        }
        cursorView = crosshair
        return try {
            manager.addView(crosshair, cursorParams)
            manager.addView(panel, panelParams)
            updateCursor(crosshair)
            true
        } catch (_: WindowManager.BadTokenException) {
            hideFloatingControls()
            false
        } catch (_: SecurityException) {
            hideFloatingControls()
            false
        }
    }

    private fun hideFloatingControls() {
        val manager = windowManager
        listOf(panelView, cursorView).forEach { view ->
            if (manager != null && view?.isAttachedToWindow == true) manager.removeView(view)
        }
        panelView = null
        cursorView = null
        cursorLabel = null
    }

    private fun moveCursor(dx: Int, dy: Int, view: CursorView) {
        cursorX = (cursorX + dx * dp(55)).coerceIn(dp(12).toFloat(), resources.displayMetrics.widthPixels - dp(12).toFloat())
        cursorY = (cursorY + dy * dp(55)).coerceIn(dp(30).toFloat(), resources.displayMetrics.heightPixels - dp(30).toFloat())
        updateCursor(view)
    }

    private fun updateCursor(view: CursorView) {
        cursorLabel?.text = "Cursor  ${cursorX.toInt()}, ${cursorY.toInt()}"
        view.invalidate()
    }

    private fun button(label: String, action: () -> Unit) = Button(this).apply {
        text = label
        textSize = 10f
        minWidth = 0
        minimumWidth = 0
        setPadding(dp(5), 0, dp(5), 0)
        setOnClickListener { action() }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun gesture(path: Path, duration: Long): Boolean {
        val stroke = GestureDescription.StrokeDescription(path, 0, duration)
        return dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }

    private fun tap(x: Float, y: Float, duration: Long = 70): Boolean {
        val path = Path().apply { moveTo(x, y); lineTo(x, y) }
        return gesture(path, duration)
    }

    private fun typeText(text: String): Boolean {
        val target = rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return false
        if (!target.isEditable) return false
        return target.performAction(
            AccessibilityNodeInfo.ACTION_SET_TEXT,
            Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) }
        )
    }

    companion object {
        @Volatile
        private var activeService: MayaAccessibilityService? = null

        fun isEnabled(context: Context): Boolean {
            val component = ComponentName(context, MayaAccessibilityService::class.java).flattenToString()
            val enabled = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ).orEmpty()
            return enabled.split(':').any { it.equals(component, ignoreCase = true) }
        }

        fun goBack(): Boolean = activeService?.performGlobalAction(GLOBAL_ACTION_BACK) ?: false
        fun goHome(): Boolean = activeService?.performGlobalAction(GLOBAL_ACTION_HOME) ?: false

        fun lockScreen(): Boolean =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                activeService?.performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN) ?: false
            } else {
                false
            }

        fun tap(x: Float, y: Float): Boolean = activeService?.tap(x, y) ?: false

        fun longPress(x: Float, y: Float): Boolean = activeService?.tap(x, y, 900) ?: false

        fun doubleTap(x: Float, y: Float): Boolean {
            val service = activeService ?: return false
            if (!service.tap(x, y)) return false
            android.os.Handler(service.mainLooper).postDelayed({ service.tap(x, y) }, 100)
            return true
        }

        fun swipe(startX: Float, startY: Float, endX: Float, endY: Float): Boolean {
            val path = Path().apply { moveTo(startX, startY); lineTo(endX, endY) }
            return activeService?.gesture(path, 350) ?: false
        }

        fun type(text: String): Boolean = activeService?.typeText(text) ?: false

        fun copy(): Boolean =
            activeService?.rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
                ?.performAction(AccessibilityNodeInfo.ACTION_COPY) ?: false

        fun paste(): Boolean =
            activeService?.rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
                ?.performAction(AccessibilityNodeInfo.ACTION_PASTE) ?: false

        fun startFloatingControls(): Boolean = activeService?.showFloatingControls() ?: false

        fun stopFloatingControls() {
            activeService?.hideFloatingControls()
        }
    }
}

private class CursorView(
    context: Context,
    private val position: () -> Pair<Float, Float>
) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(115, 217, 207)
        style = Paint.Style.STROKE
        strokeWidth = 3f * resources.displayMetrics.density
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val (x, y) = position()
        val radius = 15f * resources.displayMetrics.density
        canvas.drawCircle(x, y, radius, paint)
        canvas.drawLine(x - radius * 1.5f, y, x + radius * 1.5f, y, paint)
        canvas.drawLine(x, y - radius * 1.5f, x, y + radius * 1.5f, paint)
    }
}
