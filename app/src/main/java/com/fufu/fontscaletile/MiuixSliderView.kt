package com.fufu.fontscaletile

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.roundToInt

/**
 * ============================================================
 * MIUI 风格滑块（自绘）
 * ============================================================
 *
 * 为什么不用系统 SeekBar：Miuix（MIUI 设计体系）的 Slider 是
 * 「粗圆角条 + 填充色，没有 thumb」的形态，和系统 SeekBar 的
 * 「细线 + 圆形滑块」观感差别很明显。悬浮窗如果继续用 SeekBar，
 * 和主界面（Miuix Slider）就不一致了。
 *
 * 为什么不在悬浮窗里直接用 Compose 的 Miuix Slider：
 * Service 里挂 ComposeView 需要手动补 ViewTreeLifecycleOwner /
 * SavedStateRegistryOwner，属于额外风险面；而 Miuix 的滑块形态极简，
 * 自绘 40 行就能做到像素级接近，风险为零。
 *
 * 数值语义：直接以「倍率」为单位（minValue ~ maxValue），
 * 内部按 [step] 吸附（默认 0.01），保证与 `%.2f` 的命令行、以及
 * 界面显示的两位小数完全自洽，不会出现"显示了 1.45 实际下发 1.446"。
 */
class MiuixSliderView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    var minValue: Float = 0.8f
    var maxValue: Float = 2.0f

    /** 吸附步长，0.01 对应"两位小数" */
    var step: Float = 0.01f

    /** 轨道颜色（未填充部分） */
    var trackColor: Int = Color.argb(255, 0xE0, 0xE0, 0xE0)
        set(value) {
            field = value
            invalidate()
        }

    /** 填充颜色（已选部分） */
    var fillColor: Int = Color.argb(255, 0x34, 0x82, 0xFF)
        set(value) {
            field = value
            invalidate()
        }

    /** 当前值变化（拖动中就会回调，调用方需要自己做防抖） */
    var onValueChanged: ((value: Float, fromUser: Boolean) -> Unit)? = null

    /** 手势结束（松手）时回调一次，用于"最终值一定落地" */
    var onValueCommitted: ((value: Float) -> Unit)? = null

    private var currentValue: Float = minValue

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private var tracking = false

    /** 轨道高度（相对整体高度的比例），让条更"胖"以贴近 MIUI 观感 */
    private val trackHeightRatio = 0.72f

    init {
        isClickable = true
        isFocusable = true
    }

    /** 以倍率设置当前值（不会触发回调，也不会触发提交） */
    fun setValue(value: Float) {
        currentValue = snap(value.coerceIn(minValue, maxValue))
        updateAccessibilityDescription()
        invalidate()
    }

    fun getValue(): Float = currentValue

    private fun snap(value: Float): Float =
        if (step <= 0f) value else (value / step).roundToInt() * step

    /** 进度比例 0..1 */
    private fun ratio(): Float =
        if (maxValue - minValue <= 0f) 0f
        else ((currentValue - minValue) / (maxValue - minValue)).coerceIn(0f, 1f)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        val h = height.toFloat()
        val w = width.toFloat()
        val trackH = h * trackHeightRatio
        val top = (h - trackH) / 2f
        val radius = trackH / 2f

        // 轨道
        paint.color = trackColor
        rect.set(0f, top, w, top + trackH)
        canvas.drawRoundRect(rect, radius, radius, paint)

        // 已填充部分
        val fillW = w * ratio()
        if (fillW > 0f) {
            paint.color = fillColor
            rect.set(0f, top, fillW.coerceAtLeast(trackH), top + trackH)
            canvas.drawRoundRect(rect, radius, radius, paint)
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val desiredHeight = (30 * resources.displayMetrics.density).toInt()
        val h = resolveSize(desiredHeight, heightMeasureSpec)
        setMeasuredDimension(resolveSize(suggestedMinimumWidth, widthMeasureSpec), h)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                tracking = true
                parent?.requestDisallowInterceptTouchEvent(true)
                updateFromTouch(event.x)
                performClick()
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (tracking) updateFromTouch(event.x)
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (tracking) {
                    updateFromTouch(event.x)
                    tracking = false
                    parent?.requestDisallowInterceptTouchEvent(false)
                    // 松手：把最终值明确交出去，让调用方立刻提交一次
                    onValueCommitted?.invoke(currentValue)
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun updateFromTouch(x: Float) {
        val w = width.toFloat()
        if (w <= 0f) return
        val r = (x / w).coerceIn(0f, 1f)
        val raw = minValue + r * (maxValue - minValue)
        val v = snap(raw).coerceIn(minValue, maxValue)
        if (v != currentValue) {
            currentValue = v
            updateAccessibilityDescription()
            invalidate()
            onValueChanged?.invoke(v, true)
        }
    }

    /** 让 TalkBack 能读出当前倍率（自绘 View 必须自己喂无障碍信息） */
    private fun updateAccessibilityDescription() {
        contentDescription = "字体倍率 ${String.format(java.util.Locale.US, "%.2f", currentValue)}x"
    }
}
