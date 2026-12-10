package com.xkv7.nyanko

import android.content.Context
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.os.Handler
import android.os.HandlerThread
import android.util.DisplayMetrics
import android.view.Display
import org.opencv.android.Utils
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc

/**
 * MediaProjection 화면 캡처.
 * 최신 프레임을 회색조 + 축소본(gray)으로 보관해서 빠르게 매칭할 수 있게 함.
 */
class Capture(
    private val ctx: Context,
    private val projection: MediaProjection,
    private val onStopped: () -> Unit,
) {
    private val thread = HandlerThread("capture").apply { start() }
    private val handler = Handler(thread.looper)
    private val lock = Any()

    private var reader: ImageReader? = null
    private var display: VirtualDisplay? = null
    private var buf = ByteArray(0)
    private var rgba: Mat? = null
    private val grayFull = Mat()
    private var frameW = 0
    private var frameH = 0
    private var hasFrame = false
    private var released = false
    private var readerW = 0
    private var readerH = 0

    /** 매칭용 축소 회색조 프레임 */
    val gray = Mat()

    @Volatile var width = 0
        private set
    @Volatile var height = 0
        private set
    @Volatile var scale = 1.0
        private set

    private fun metrics(): DisplayMetrics {
        val dm = ctx.getSystemService(DisplayManager::class.java)
        val m = DisplayMetrics()
        @Suppress("DEPRECATION")
        dm.getDisplay(Display.DEFAULT_DISPLAY).getRealMetrics(m)
        return m
    }

    private fun calcScale(w: Int, h: Int) = minOf(1.0, 1280.0 / maxOf(w, h))

    fun start() {
        val m = metrics()
        readerW = m.widthPixels
        readerH = m.heightPixels
        width = readerW
        height = readerH
        scale = calcScale(readerW, readerH)
        projection.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                onStopped()
            }
        }, handler)
        val r = ImageReader.newInstance(readerW, readerH, PixelFormat.RGBA_8888, 2)
        reader = r
        display = projection.createVirtualDisplay(
            "nyanko-macro", readerW, readerH, m.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, r.surface, null, handler
        )
    }

    /** 화면 회전 등으로 크기가 바뀌면 캡처 크기도 맞춤 */
    private fun checkResize() {
        val m = metrics()
        if (m.widthPixels == readerW && m.heightPixels == readerH) return
        val old = reader
        val r = ImageReader.newInstance(m.widthPixels, m.heightPixels, PixelFormat.RGBA_8888, 2)
        display?.resize(m.widthPixels, m.heightPixels, m.densityDpi)
        display?.surface = r.surface
        reader = r
        old?.close()
        readerW = m.widthPixels
        readerH = m.heightPixels
        hasFrame = false
    }

    /** 최신 프레임 갱신. 새 프레임이 없으면 직전 프레임 유지. */
    fun grab(): Boolean {
        synchronized(lock) {
            if (released) return false
            checkResize()
            val r = reader ?: return false
            val img = try {
                r.acquireLatestImage()
            } catch (e: Exception) {
                null
            }
            if (img != null) {
                try {
                    val plane = img.planes[0]
                    val w = img.width
                    val h = img.height
                    val cols = plane.rowStride / plane.pixelStride
                    val need = plane.rowStride * h
                    if (buf.size != need) buf = ByteArray(need)
                    val bb = plane.buffer
                    bb.rewind()
                    bb.get(buf, 0, minOf(need, bb.remaining()))
                    val mat = rgba?.takeIf { it.rows() == h && it.cols() == cols }
                        ?: Mat(h, cols, CvType.CV_8UC4).also { rgba?.release(); rgba = it }
                    mat.put(0, 0, buf)
                    val view = mat.submat(0, h, 0, w)
                    Imgproc.cvtColor(view, grayFull, Imgproc.COLOR_RGBA2GRAY)
                    view.release()
                    val s = calcScale(w, h)
                    Imgproc.resize(grayFull, gray, Size(w * s, h * s), 0.0, 0.0, Imgproc.INTER_AREA)
                    frameW = w
                    frameH = h
                    width = w
                    height = h
                    scale = s
                    hasFrame = true
                } catch (e: Exception) {
                    // 프레임 하나 실패는 무시
                } finally {
                    img.close()
                }
            }
            return hasFrame
        }
    }

    /** 원본 해상도 컬러 스크린샷 (템플릿 등록용) */
    fun snapshot(): Bitmap? {
        synchronized(lock) {
            val m = rgba ?: return null
            if (!hasFrame) return null
            val view = m.submat(0, frameH, 0, frameW)
            val copy = view.clone()
            view.release()
            val bmp = Bitmap.createBitmap(frameW, frameH, Bitmap.Config.ARGB_8888)
            Utils.matToBitmap(copy, bmp)
            copy.release()
            return bmp
        }
    }

    /** 원본 해상도 컬러 일부 잘라내기 (녹화 시 버튼 주변 이미지) */
    fun crop(r: Rect): Bitmap? {
        synchronized(lock) {
            val m = rgba ?: return null
            if (!hasFrame) return null
            val l = r.left.coerceIn(0, frameW - 1)
            val t = r.top.coerceIn(0, frameH - 1)
            val rr = r.right.coerceIn(l + 1, frameW)
            val bb = r.bottom.coerceIn(t + 1, frameH)
            val view = m.submat(t, bb, l, rr)
            val copy = view.clone()
            view.release()
            val bmp = Bitmap.createBitmap(rr - l, bb - t, Bitmap.Config.ARGB_8888)
            Utils.matToBitmap(copy, bmp)
            copy.release()
            return bmp
        }
    }

    /** 축소 컬러 프레임 (AI 입력용, RGB) */
    fun resizedRgb(w: Int, h: Int): Mat? {
        synchronized(lock) {
            val m = rgba ?: return null
            if (!hasFrame) return null
            val view = m.submat(0, frameH, 0, frameW)
            val small = Mat()
            Imgproc.resize(view, small, Size(w.toDouble(), h.toDouble()), 0.0, 0.0, Imgproc.INTER_AREA)
            view.release()
            val rgb = Mat()
            Imgproc.cvtColor(small, rgb, Imgproc.COLOR_RGBA2RGB)
            small.release()
            return rgb
        }
    }

    /** 축소 컬러 스크린샷 (학습 데이터 저장용, 가로 320 기준) */
    fun smallBitmap(targetW: Int = 320): Bitmap? {
        synchronized(lock) {
            val m = rgba ?: return null
            if (!hasFrame) return null
            val w = targetW
            val h = (frameH.toDouble() * targetW / frameW).toInt().coerceAtLeast(1)
            val view = m.submat(0, frameH, 0, frameW)
            val small = Mat()
            Imgproc.resize(view, small, Size(w.toDouble(), h.toDouble()), 0.0, 0.0, Imgproc.INTER_AREA)
            view.release()
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            Utils.matToBitmap(small, bmp)
            small.release()
            return bmp
        }
    }

    fun release() {
        synchronized(lock) {
            if (released) return
            released = true
            try { display?.release() } catch (_: Exception) {}
            try { reader?.close() } catch (_: Exception) {}
            display = null
            reader = null
        }
        try { projection.stop() } catch (_: Exception) {}
        thread.quitSafely()
    }
}
