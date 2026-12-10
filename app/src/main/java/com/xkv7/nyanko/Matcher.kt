package com.xkv7.nyanko

import android.graphics.BitmapFactory
import android.graphics.Rect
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
 * 1) 녹화했던 위치 주변(ROI)만 먼저 검색 → 대부분 여기서 끝나서 빠름
 * 2) 못 찾으면 화면 전체 검색
 */
class Matcher {

    data class Hit(val x: Float, val y: Float, val score: Double)

    private val cache = HashMap<String, Mat>()
    private val result by lazy { Mat() }

    fun release() {
        cache.values.forEach { it.release() }
        cache.clear()
    }

    private fun template(file: File, scale: Double): Mat? {
        val key = file.path + "@" + scale
        cache[key]?.let { return it }
        if (!file.exists()) return null
        val bmp = BitmapFactory.decodeFile(file.path) ?: return null
        val rgba = Mat()
        Utils.bitmapToMat(bmp, rgba)
        bmp.recycle()
        val gray = Mat()
        Imgproc.cvtColor(rgba, gray, Imgproc.COLOR_RGBA2GRAY)
        rgba.release()
        val small = Mat()
        Imgproc.resize(
            gray, small, Size(max(4.0, gray.cols() * scale), max(4.0, gray.rows() * scale)),
            0.0, 0.0, Imgproc.INTER_AREA
        )
        gray.release()
        cache[key] = small
        return small
    }

    /**
     * @param tplScale 템플릿을 찍은 화면과 지금 화면의 배율 차이 (내장 이미지용)
     * @param roiOnly true면 rect 주변만 검색 (전체 검색 안 함)
     */
    fun find(
        cap: Capture, file: File, rect: Rect?, threshold: Double,
        tplScale: Double = 1.0, roiOnly: Boolean = false,
    ): Hit? {
        val img = cap.gray
        if (img.empty()) return null
        val s = cap.scale
        val t = template(file, s * tplScale) ?: return null
        if (t.cols() > img.cols() || t.rows() > img.rows()) return null

        if (rect != null) {
            val pad = (img.cols() * 0.10).toInt()
            val x0 = max(0, (rect.left * s).toInt() - pad)
            val y0 = max(0, (rect.top * s).toInt() - pad)
            val x1 = min(img.cols(), (rect.right * s).toInt() + pad)
            val y1 = min(img.rows(), (rect.bottom * s).toInt() + pad)
            if (x1 - x0 >= t.cols() && y1 - y0 >= t.rows()) {
                val roi = img.submat(y0, y1, x0, x1)
                val hit = match(roi, t, x0, y0, s)
                roi.release()
                if (hit.score >= threshold) return hit
            }
        }
        if (roiOnly) return null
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
