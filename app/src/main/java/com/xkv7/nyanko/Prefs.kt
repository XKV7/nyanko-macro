package com.xkv7.nyanko

import android.content.Context
import android.graphics.Point
import android.graphics.Rect
import java.io.File

/** 화면에서 찾을 이미지 (키, 표시 이름) */
val TEMPLATES = listOf(
    "stage" to "스테이지",
    "attack" to "공격 개시",
    "win" to "승리",
    "lose" to "패배",
    "r1" to "결과버튼1",
    "r2" to "결과버튼2",
    "r3" to "결과버튼3",
    "speed" to "배속(선택)",
)

/** 전투 중 탭할 좌표 (키, 표시 이름) — 이 순서대로 찍게 됨 */
val POINTS = listOf(
    "worker" to "일꾼",
    "cannon" to "대포",
    "s0" to "슬롯1",
    "s1" to "슬롯2",
    "s2" to "슬롯3",
    "s3" to "슬롯4",
    "s4" to "슬롯5",
    "swap" to "줄 전환(선택)",
)

class Prefs(private val ctx: Context) {
    private val sp = ctx.getSharedPreferences("macro", Context.MODE_PRIVATE)

    var repeat: Int
        get() = sp.getInt("repeat", 0)
        set(v) = sp.edit().putInt("repeat", v).apply()

    var slotInterval: Float
        get() = sp.getFloat("slotInterval", 1.0f)
        set(v) = sp.edit().putFloat("slotInterval", v).apply()

    var threshold: Float
        get() = sp.getFloat("threshold", 0.8f)
        set(v) = sp.edit().putFloat("threshold", v).apply()

    var battleTimeout: Int
        get() = sp.getInt("battleTimeout", 300)
        set(v) = sp.edit().putInt("battleTimeout", v).apply()

    var useWorker: Boolean
        get() = sp.getBoolean("useWorker", true)
        set(v) = sp.edit().putBoolean("useWorker", v).apply()

    var useCannon: Boolean
        get() = sp.getBoolean("useCannon", true)
        set(v) = sp.edit().putBoolean("useCannon", v).apply()

    var stopOnLose: Boolean
        get() = sp.getBoolean("stopOnLose", false)
        set(v) = sp.edit().putBoolean("stopOnLose", v).apply()

    var tapEmpty: Boolean
        get() = sp.getBoolean("tapEmpty", true)
        set(v) = sp.edit().putBoolean("tapEmpty", v).apply()

    fun slotOn(i: Int) = sp.getBoolean("slot$i", i < 5)
    fun setSlotOn(i: Int, on: Boolean) = sp.edit().putBoolean("slot$i", on).apply()

    fun point(key: String): Point? {
        val s = sp.getString("pt_$key", null) ?: return null
        val p = s.split(",")
        return if (p.size == 2) Point(p[0].toInt(), p[1].toInt()) else null
    }

    fun setPoint(key: String, p: Point?) {
        sp.edit().apply {
            if (p == null) remove("pt_$key") else putString("pt_$key", "${p.x},${p.y}")
        }.apply()
    }

    fun rect(key: String): Rect? {
        val s = sp.getString("rect_$key", null) ?: return null
        val p = s.split(",").map { it.toInt() }
        return if (p.size == 4) Rect(p[0], p[1], p[2], p[3]) else null
    }

    fun setRect(key: String, r: Rect) =
        sp.edit().putString("rect_$key", "${r.left},${r.top},${r.right},${r.bottom}").apply()

    fun clearRegistered() {
        val e = sp.edit()
        TEMPLATES.forEach { e.remove("rect_${it.first}") }
        POINTS.forEach { e.remove("pt_${it.first}") }
        e.apply()
        File(ctx.filesDir, "tpl").listFiles()?.forEach { it.delete() }
    }
}
