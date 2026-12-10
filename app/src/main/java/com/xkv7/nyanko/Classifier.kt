package com.xkv7.nyanko

import android.content.Context
import android.net.Uri
import org.opencv.core.Core
import org.opencv.core.Mat
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.dnn.Dnn
import org.opencv.dnn.Net
import java.io.File

/**
 * PC에서 학습한 ONNX 화면 분류 모델 (OpenCV DNN으로 실행).
 * 입력: 224x224 RGB (0~1), 정규화는 모델 안에 포함 / 출력: 클래스별 확률
 */
class Classifier private constructor(private val net: Net) {

    data class Result(val label: String, val prob: Float)

    fun classify(cap: Capture): Result? {
        val rgb = cap.resizedRgb(224, 224) ?: return null
        val blob = Dnn.blobFromImage(rgb, 1.0 / 255.0, Size(224.0, 224.0), Scalar(0.0, 0.0, 0.0), false, false)
        rgb.release()
        net.setInput(blob)
        val out: Mat = net.forward()
        blob.release()
        val flat = out.reshape(1, 1)
        val mm = Core.minMaxLoc(flat)
        out.release()
        val i = mm.maxLoc.x.toInt()
        val label = Dataset.CLASSES.getOrNull(i) ?: return null
        return Result(label, mm.maxVal.toFloat())
    }

    companion object {
        fun file(ctx: Context) = File(ctx.filesDir, "model.onnx")
        fun has(ctx: Context) = file(ctx).exists()

        fun load(ctx: Context): Classifier? {
            val f = file(ctx)
            if (!f.exists()) return null
            return try {
                Classifier(Dnn.readNetFromONNX(f.path))
            } catch (e: Throwable) {
                null
            }
        }

        /** 사용자가 고른 파일을 앱 안으로 복사 후 로드 가능한지 확인 */
        fun import(ctx: Context, uri: Uri): Boolean {
            val tmp = File(ctx.filesDir, "model_tmp.onnx")
            ctx.contentResolver.openInputStream(uri)?.use { input ->
                tmp.outputStream().use { input.copyTo(it) }
            } ?: return false
            val ok = try {
                Dnn.readNetFromONNX(tmp.path); true
            } catch (e: Throwable) {
                false
            }
            if (ok) tmp.renameTo(file(ctx)) else tmp.delete()
            return ok
        }

        fun remove(ctx: Context) {
            file(ctx).delete()
        }
    }
}
