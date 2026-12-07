package com.locator.app.overlay

import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import kotlin.math.abs
import kotlin.math.hypot

/**
 * 悬浮摇杆（M3 完整实现方向/速度映射，M1 仅提供可拖动的浮球骨架，
 * 用于先验证 WindowsManager 悬浮层在目标 ROM 上的权限与层级表现）。
 */
class JoystickService : Service() {

    private var windowManager: WindowManager? = null
    private var root: FrameLayout? = null
    private var knob: View? = null
    private lateinit var params: WindowManager.LayoutParams

    private var downX = 0f
    private var downY = 0f
    private var lastX = 0
    private var lastY = 0

    companion object {
        const val ACTION_START = "com.locator.app.action.JOYSTICK_START"
        const val ACTION_STOP = "com.locator.app.action.JOYSTICK_STOP"
        private const val SIZE = 108

        fun start(context: Context) {
            val intent = Intent(context, JoystickService::class.java).apply { action = ACTION_START }
            runCatching { context.startService(intent) }
        }

        fun stop(context: Context) {
            val intent = Intent(context, JoystickService::class.java).apply { action = ACTION_STOP }
            runCatching { context.startService(intent) }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                removeOverlay()
                stopSelf()
            }
            else -> addOverlay()
        }
        return START_STICKY
    }

    private fun addOverlay() {
        if (root != null) return
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }

        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        windowManager = wm
        val density = resources.displayMetrics.density
        val sizePx = (SIZE * density).toInt()

        params = WindowManager.LayoutParams(
            sizePx,
            sizePx,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 60
            y = 500
        }

        val container = FrameLayout(this)
        container.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.argb(200, 255, 255, 255))
            setStroke((1 * density).toInt(), Color.argb(60, 0, 0, 0))
        }

        val dot = View(this)
        val dotSize = (40 * density).toInt()
        dot.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.rgb(31, 111, 235))
        }
        container.addView(
            dot,
            FrameLayout.LayoutParams(dotSize, dotSize, Gravity.CENTER)
        )

        container.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    lastX = params.x
                    lastY = params.y
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downX).toInt()
                    val dy = (event.rawY - downY).toInt()
                    // 位移小于阈值时视作摇杆微调，不移动整个浮球
                    if (hypot(dx.toFloat(), dy.toFloat()) < density * 18) {
                        dot.translationX = dx.toFloat()
                        dot.translationY = dy.toFloat()
                    } else {
                        params.x = lastX + dx
                        params.y = lastY + dy
                        wm.updateViewLayout(container, params)
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (abs(dot.translationX) < density * 4 && abs(dot.translationY) < density * 4) {
                        // 视为点击：暂不处理，M3 接入开始/停止
                    }
                    dot.animate().translationX(0f).translationY(0f).setDuration(120).start()
                    true
                }
                else -> false
            }
        }

        runCatching { wm.addView(container, params) }
            .onSuccess {
                root = container
                knob = dot
            }
            .onFailure { stopSelf() }
    }

    private fun removeOverlay() {
        root?.let { view ->
            runCatching { windowManager?.removeView(view) }
        }
        root = null
        knob = null
    }

    override fun onDestroy() {
        removeOverlay()
        super.onDestroy()
    }
}
