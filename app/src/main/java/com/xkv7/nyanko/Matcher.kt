package com.xkv7.nyanko

import android.content.Context
import android.graphics.BitmapFactory
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.Mat
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import java.io.File
import kotlin.math.max
import kotlin.math.min

/**
 * 템플릿 매칭.
 * 1) 템플릿을 등록했던 위치 주변(ROI)만 먼저 검색 → 대부분 여기서 끝나서 빠름
 * 2) 못 찾으면 화면 전체 검색
 */
class Matcher(private val ctx: Context, private val prefs: Prefs) {

    data class Hit(val x: Float, val y: Float, val score: Double)

    private val cache = HashMap<String, Mat>()
    private var cacheScale = -1.0
    private val result by lazy { Mat() }

    fun file(key: String) = File(ctx.filesDir, "tpl/$key.png")
    fun has(key: String) = file(key).exists()

    @Synchronized
    fun invalidate(key: String? = null) {
        if (key == null) {
            cache.values.forEach { it.release() }
            cache.clear()
        } else {
            cache.remove(key)?.release()
        }
    }

    @Synchronized
    private fun template(key: String, scale: Double): Mat? {
        if (scale != cacheScale) {
            cache.values.forEach { it.release() }
            cache.clear()
            cacheScale = scale
        }
        cache[key]?.let { return it }
        val f = file(key)
        if (!f.exists()) return null
        val bmp = BitmapFactory.decodeFile(f.path) ?: return null
        val rgba = Mat()
        Utils.bitmapToMat(bmp, rgba)
        bmp.recycle()
        val gray = Mat()
        Imgproc.cvtColor(rgba, gray, Imgproc.COLOR_RGBA2GRAY)
        rgba.release()
        val small = Mat()
        val w = max(4.0, gray.cols() * scale)
        val h = max(4.0, gray.rows() * scale)
        Imgproc.resize(gray, small, Size(w, h), 0.0, 0.0, Imgproc.INTER_AREA)
        gray.release()
        cache[key] = small
        return small
    }

    @Synchronized
    fun find(cap: Capture, key: String, threshold: Double): Hit? {
        val img = cap.gray
        if (img.empty()) return null
        val s = cap.scale
        val t = template(key, s) ?: return null
        if (t.cols() > img.cols() || t.rows() > img.rows()) return null

        prefs.rect(key)?.let { r ->
            val pad = (img.cols() * 0.12).toInt()
            val x0 = max(0, (r.left * s).toInt() - pad)
            val y0 = max(0, (r.top * s).toInt() - pad)
            val x1 = min(img.cols(), (r.right * s).toInt() + pad)
            val y1 = min(img.rows(), (r.bottom * s).toInt() + pad)
            if (x1 - x0 >= t.cols() && y1 - y0 >= t.rows()) {
                val roi = img.submat(y0, y1, x0, x1)
                val hit = match(roi, t, x0, y0, s)
                roi.release()
                if (hit.score >= threshold) return hit
            }
        }
        val hit = match(img, t, 0, 0, s)
        return if (hit.score >= threshold) hit else null
    }

    private fun match(src: Mat, t: Mat, ox: Int, oy: Int, s: Double): Hit {
        Imgproc.matchTemplate(src, t, result, Imgproc.TM_CCOEFF_NORMED)
        val mm = Core.minMaxLoc(result)
        val score = if (mm.maxVal.isNaN()) 0.0 else mm.maxVal
        val cx = (ox + mm.maxLoc.x + t.cols() / 2.0) / s
        val cy = (oy + mm.maxLoc.y + t.rows() / 2.0) / s
        return Hit(cx.toFloat(), cy.toFloat(), score)
    }
}
