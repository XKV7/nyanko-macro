package com.xkv7.nyanko

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView

/** 앱 전체 테마 (따뜻한 크림 + 냥코 오렌지) */
object Theme {
    val BG = Color.parseColor("#FFF7EA")
    val CARD = Color.WHITE
    val CARD_STROKE = Color.parseColor("#F3E3C7")
    val PRIMARY = Color.parseColor("#FF8A00")
    val PRIMARY_DARK = Color.parseColor("#E06A00")
    val HERO_TOP = Color.parseColor("#FFC233")
    val HERO_BOTTOM = Color.parseColor("#FF7A00")
    val TEXT = Color.parseColor("#2B2118")
    val MUTED = Color.parseColor("#8C7B68")
    val SOFT = Color.parseColor("#FFF1DA")
    val GREEN = Color.parseColor("#22A05B")
    val GREEN_SOFT = Color.parseColor("#E6F6EC")
    val RED = Color.parseColor("#E5484D")
    val RED_SOFT = Color.parseColor("#FDECEC")
    val BLUE_SOFT = Color.parseColor("#EAF3FF")

    // 떠있는 패널
    val PANEL = Color.parseColor("#EE231B14")
    val PANEL_BTN = Color.parseColor("#33FFFFFF")
}

/** 코드로 만드는 UI 부품 모음 */
class Ui(private val ctx: Context) {
    private val d = ctx.resources.displayMetrics.density
    fun px(v: Int) = (v * d).toInt()
    fun pxf(v: Float) = v * d

    fun round(color: Int, radiusDp: Float, strokeColor: Int? = null, strokeDp: Float = 1f) =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = pxf(radiusDp)
            if (strokeColor != null) setStroke(pxf(strokeDp).toInt().coerceAtLeast(1), strokeColor)
        }

    fun ripple(content: Drawable, rippleColor: Int = 0x33000000) =
        RippleDrawable(ColorStateList.valueOf(rippleColor), content, null)

    fun lp(w: Int = ViewGroup.LayoutParams.MATCH_PARENT, h: Int = ViewGroup.LayoutParams.WRAP_CONTENT,
           top: Int = 0, bottom: Int = 0, weight: Float = 0f) =
        LinearLayout.LayoutParams(w, h, weight).apply { topMargin = px(top); bottomMargin = px(bottom) }

    fun column(padH: Int = 0, padV: Int = 0) = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(px(padH), px(padV), px(padH), px(padV))
    }

    fun row() = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    fun text(s: String, size: Float = 14f, color: Int = Theme.TEXT, bold: Boolean = false) = TextView(ctx).apply {
        text = s
        textSize = size
        setTextColor(color)
        if (bold) setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        setLineSpacing(0f, 1.15f)
    }

    /** 흰 카드 + 제목 */
    fun card(emoji: String, title: String, subtitle: String? = null): LinearLayout {
        val c = column(18, 16).apply {
            background = round(Theme.CARD, 20f, Theme.CARD_STROKE)
            elevation = pxf(2f)
        }
        val head = row()
        head.addView(TextView(ctx).apply {
            text = emoji
            textSize = 18f
            gravity = Gravity.CENTER
            background = round(Theme.SOFT, 12f)
        }, LinearLayout.LayoutParams(px(38), px(38)))
        val tt = column()
        tt.addView(text(title, 17f, Theme.TEXT, true))
        if (subtitle != null) tt.addView(text(subtitle, 12f, Theme.MUTED))
        head.addView(tt, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = px(12) })
        c.addView(head, lp(bottom = 10))
        return c
    }

    /** 둥근 버튼. filled=true면 주황, false면 연한 배경 */
    fun button(s: String, filled: Boolean = false, color: Int = Theme.PRIMARY, onClick: () -> Unit) =
        TextView(ctx).apply {
            text = s
            textSize = 14f
            gravity = Gravity.CENTER
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(if (filled) Color.WHITE else color)
            setPadding(px(16), px(10), px(16), px(10))
            background = ripple(
                if (filled) round(color, 14f) else round(Theme.SOFT, 14f),
                if (filled) 0x44FFFFFF else 0x22FF8A00
            )
            isClickable = true
            setOnClickListener { onClick() }
        }

    /** 상태 뱃지 */
    fun chip(s: String, ok: Boolean) = TextView(ctx).apply {
        text = s
        textSize = 12f
        setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        setTextColor(if (ok) Theme.GREEN else Theme.RED)
        setPadding(px(10), px(4), px(10), px(4))
        background = round(if (ok) Theme.GREEN_SOFT else Theme.RED_SOFT, 20f)
    }

    fun setChip(v: TextView, s: String, ok: Boolean) {
        v.text = s
        v.setTextColor(if (ok) Theme.GREEN else Theme.RED)
        v.background = round(if (ok) Theme.GREEN_SOFT else Theme.RED_SOFT, 20f)
    }

    /** 제목 + 설명 + 스위치 한 줄 */
    @Suppress("UseSwitchCompatOrMaterialCode")
    fun switchRow(parent: LinearLayout, title: String, desc: String?, value: Boolean): Switch {
        val r = row().apply { setPadding(0, px(8), 0, px(8)) }
        val t = column()
        t.addView(text(title, 15f, Theme.TEXT, true))
        if (desc != null) t.addView(text(desc, 12f, Theme.MUTED))
        r.addView(t, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val sw = Switch(ctx).apply {
            isChecked = value
            val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
            thumbTintList = ColorStateList(states, intArrayOf(Theme.PRIMARY, Color.parseColor("#F4F0EA")))
            trackTintList = ColorStateList(states, intArrayOf(Color.parseColor("#FFC680"), Color.parseColor("#D9CFC2")))
        }
        r.addView(sw)
        r.setOnClickListener { sw.toggle() }
        parent.addView(r)
        return sw
    }

    /** 라벨 + 작은 입력칸 한 줄 */
    fun field(parent: LinearLayout, label: String, value: String, decimal: Boolean, unit: String = ""): EditText {
        val r = row().apply { setPadding(0, px(6), 0, px(6)) }
        r.addView(text(label, 14f, Theme.TEXT), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val et = EditText(ctx).apply {
            setText(value)
            textSize = 15f
            gravity = Gravity.CENTER
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(Theme.PRIMARY_DARK)
            inputType = if (decimal) InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            else InputType.TYPE_CLASS_NUMBER
            setSingleLine()
            background = round(Theme.SOFT, 10f)
            setPadding(px(8), px(6), px(8), px(6))
        }
        r.addView(et, LinearLayout.LayoutParams(px(96), ViewGroup.LayoutParams.WRAP_CONTENT))
        if (unit.isNotEmpty()) r.addView(text(unit, 13f, Theme.MUTED).apply { setPadding(px(8), 0, 0, 0) })
        parent.addView(r)
        return et
    }

    /** 연한 색 정보 상자 */
    fun infoBox(s: String, bg: Int = Theme.SOFT, color: Int = Theme.TEXT) = text(s, 13f, color).apply {
        background = round(bg, 14f)
        setPadding(px(14), px(12), px(14), px(12))
    }

    fun divider() = View(ctx).apply { setBackgroundColor(Theme.CARD_STROKE) }
}
