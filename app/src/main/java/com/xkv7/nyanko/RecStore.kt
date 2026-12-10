package com.xkv7.nyanko

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Point
import android.graphics.Rect
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

/**
 * 녹화된 한 판.
 * - 일반 단계: 누른 곳 주변 이미지(rect) + 이미지 중심에서 실제 누른 곳까지 오프셋(dx, dy)
 * - 전투 단계: 전투 중 누른 지점들(points) → 재생 때 연타
 */
data class RecStep(
    val battle: Boolean,
    val rect: Rect? = null,
    val dx: Int = 0,
    val dy: Int = 0,
    val points: List<Point> = emptyList(),
)

object RecStore {
    fun dir(ctx: Context) = File(ctx.filesDir, "rec")
    fun tplFile(ctx: Context, i: Int) = File(dir(ctx), "step$i.png")

    fun load(ctx: Context): List<RecStep> {
        val f = File(dir(ctx), "steps.json")
        if (!f.exists()) return emptyList()
        return try {
            val arr = JSONArray(f.readText())
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                if (o.getBoolean("battle")) {
                    val pa = o.getJSONArray("points")
                    RecStep(true, points = (0 until pa.length()).map {
                        val p = pa.getJSONArray(it); Point(p.getInt(0), p.getInt(1))
                    })
                } else {
                    val r = o.getJSONArray("rect")
                    RecStep(
                        false, Rect(r.getInt(0), r.getInt(1), r.getInt(2), r.getInt(3)),
                        o.getInt("dx"), o.getInt("dy")
                    )
                }
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun save(ctx: Context, steps: List<RecStep>, patches: List<Bitmap?>) {
        val d = dir(ctx)
        d.deleteRecursively()
        d.mkdirs()
        val arr = JSONArray()
        steps.forEachIndexed { i, s ->
            val o = JSONObject().put("battle", s.battle)
            if (s.battle) {
                val pa = JSONArray()
                s.points.forEach { pa.put(JSONArray().put(it.x).put(it.y)) }
                o.put("points", pa)
            } else {
                val r = s.rect ?: Rect()
                o.put("rect", JSONArray().put(r.left).put(r.top).put(r.right).put(r.bottom))
                o.put("dx", s.dx).put("dy", s.dy)
                patches.getOrNull(i)?.let { bmp ->
                    FileOutputStream(tplFile(ctx, i)).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                }
            }
            arr.put(o)
        }
        File(d, "steps.json").writeText(arr.toString())
    }

    fun clear(ctx: Context) {
        dir(ctx).deleteRecursively()
    }
}
