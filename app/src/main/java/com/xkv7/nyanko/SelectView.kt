package com.xkv7.nyanko

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.Rect
import android.view.MotionEvent
import android.view.View
import kotlin.math.max
import kotlin.math.min

/**
 * 전체 화면 오버레이용 뷰.
 * - bmp가 있으면: 스크린샷을 보여주고 드래그로 영역 선택 (템플릿 등록)
 * - bmp가 없으면: 반투명 화면에서 탭한 위치를 전달 (좌표 찍기)
 * 좌표는 모두 화면 절대 좌표(rawX/rawY) 기준.
 */
@SuppressLint("ViewConstructor")
class SelectView(ctx: Context, private val bmp: Bitmap?) : View(ctx) {

    var selection: Rect? = null
        private set
    var onTap: ((Float, Float) -> Unit)? = null
    val marks = LinkedHashMap<String, Pair<String, PointF>>()

    private var sx = 0f
    private var sy = 0f
    private val loc = IntArray(2)
    private val density = ctx.resources.displayMetrics.density

    private val selPaint = Paint().apply {
        color = Color.rgb(0, 230, 118); style = Paint.Style.STROKE; strokeWidth = 3 * density
    }
    private val selFill = Paint().apply { color = Color.argb(50, 0, 230, 118) }
    private val markPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(255, 64, 96); style = Paint.Style.STROKE; strokeWidth = 3 * density
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; textSize = 14 * density; setShadowLayer(4f, 0f, 0f, Color.BLACK)
    }

    override fun onDraw(c: Canvas) {
        getLocationOnScreen(loc)
        val ox = -loc[0].toFloat()
        val oy = -loc[1].toFloat()
        if (bmp != null) c.drawBitmap(bmp, ox, oy, null) else c.drawColor(Color.argb(70, 0, 0, 0))
        selection?.let {
            val l = it.left + ox; val t = it.top + oy; val r = it.right + ox; val b = it.bottom + oy
            c.drawRect(l, t, r, b, selFill)
            c.drawRect(l, t, r, b, selPaint)
        }
        val rad = 16 * density
        for ((_, v) in marks) {
            val (label, p) = v
            c.drawCircle(p.x + ox, p.y + oy, rad, markPaint)
            c.drawText(label, p.x + ox + rad + 4, p.y + oy + 5 * density, textPaint)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val x = e.rawX
        val y = e.rawY
        if (bmp == null) {
            if (e.action == MotionEvent.ACTION_UP) onTap?.invoke(x, y)
            return true
        }
        when (e.action) {
            MotionEvent.ACTION_DOWN -> {
                sx = x; sy = y; selection = null
            }
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> {
                val r = Rect(min(sx, x).toInt(), min(sy, y).toInt(), max(sx, x).toInt(), max(sy, y).toInt())
                selection = if (e.action == MotionEvent.ACTION_UP && (r.width() < 8 || r.height() < 8)) null else r
            }
        }
        invalidate()
        return true
    }
}
