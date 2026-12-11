package com.xkv7.nyanko

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import org.opencv.core.Mat
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import java.io.File
import kotlin.coroutines.resume
import kotlin.math.sqrt

/**
 * 처음 보는 화면 스스로 해결하기.
 *
 * 1) 글자 인식 (ML Kit 한국어, 오프라인): 화면의 글자를 읽고
 *    - 위험 단어(뽑기·구매·통조림·결제·광고·종료·사용 …)가 하나라도 있으면 → '취소·아니오·닫기'류만 누름
 *    - 없으면 → '확인·OK·닫기·다음·계속·스킵'류만 누름
 *    - 그 밖의 글자는 절대 누르지 않음 (문장 속 단어도 무시)
 * 2) 기억 (경험 학습): 해결한 화면의 축소 이미지 + 누른 버튼 글자를 저장.
 *    누른 뒤 아는 화면으로 넘어가면 점수 +1, 같은 화면에 그대로 있으면 -1.
 *    다음에 비슷한 화면이 나오면 점수 높은 버튼을 먼저 누름. 점수가 -2 이하로 떨어지면 잊음.
 */
class ScreenResolver(private val ctx: Context, private val cap: Capture, private val tapper: TapService) {

    companion object {
        val SAFE = listOf("확인", "OK", "닫기", "다음", "계속", "스킵", "SKIP", "터치", "돌아가기", "받기", "수령", "X", "×")
        val CANCEL = listOf("취소", "아니오", "아니요", "닫기", "X", "×", "돌아가기", "나중에")
        val DANGER = listOf(
            "뽑기", "구매", "구입", "결제", "통조림", "충전", "샵", "상점", "판매", "티켓", "유료", "₩", "패스",
            "광고", "동영상", "리뷰", "평가", "공유", "SNS", "종료", "삭제", "초기화", "사용", "교환", "소비", "레어", "강화",
        )

        fun norm(t: String) = t.replace(" ", "").replace("!", "").replace("\n", "").uppercase()

        /** 버튼 글자 판정: 영문은 정확히 같아야, 한글은 앞뒤로 2글자까지 붙어도 인정 */
        fun matches(t: String, a: String): Boolean {
            if (t == a) return true
            val ascii = a.all { it.code < 128 }
            return a.length >= 2 && !ascii && (t.startsWith(a) || t.endsWith(a)) && t.length <= a.length + 2
        }

        fun memFile(ctx: Context) = File(ctx.filesDir, "learned_screens.json")

        /** 앱 화면 표시용: (기억한 화면 수, 성공 횟수 합) */
        fun stats(ctx: Context): Pair<Int, Int> = try {
            val a = JSONArray(memFile(ctx).readText())
            var ok = 0
            for (i in 0 until a.length()) ok += a.getJSONObject(i).optInt("score", 0).coerceAtLeast(0)
            a.length() to ok
        } catch (e: Exception) {
            0 to 0
        }

        fun reset(ctx: Context) {
            memFile(ctx).delete()
        }
    }

    data class Action(val label: String, val thumb: FloatArray, val fromMemory: Boolean, val danger: Boolean)

    private data class Mem(val thumb: FloatArray, val label: String, var score: Int)

    private val recognizer = TextRecognition.getClient(KoreanTextRecognizerOptions.Builder().build())
    private val mems = ArrayList<Mem>()

    init {
        load()
    }

    fun close() = recognizer.close()

    // ── 화면 지문: 32x20 회색조 축소 이미지 (평균 0, 분산 1로 정규화) ──
    fun thumb(): FloatArray? {
        val g = cap.gray
        if (g.empty()) return null
        val small = Mat()
        Imgproc.resize(g, small, Size(32.0, 20.0), 0.0, 0.0, Imgproc.INTER_AREA)
        val buf = ByteArray(32 * 20)
        small.get(0, 0, buf)
        small.release()
        val f = FloatArray(buf.size) { (buf[it].toInt() and 0xFF).toFloat() }
        val mean = f.average().toFloat()
        var v = 0f
        for (i in f.indices) { f[i] -= mean; v += f[i] * f[i] }
        val sd = sqrt(v / f.size).coerceAtLeast(1f)
        for (i in f.indices) f[i] /= sd
        return f
    }

    fun similarity(a: FloatArray, b: FloatArray): Float {
        if (a.size != b.size) return 0f
        var s = 0f
        for (i in a.indices) s += a[i] * b[i]
        return s / a.size
    }

    private suspend fun ocr(bmp: Bitmap): Text? = withTimeoutOrNull(5000) {
        suspendCancellableCoroutine<Text?> { c ->
            recognizer.process(InputImage.fromBitmap(bmp, 0))
                .addOnSuccessListener { if (c.isActive) c.resume(it) }
                .addOnFailureListener { if (c.isActive) c.resume(null) }
        }
    }

    private data class Line(val t: String, val box: Rect)

    /** 화면을 읽고 안전한 버튼 하나를 누름. 누른 게 없으면 null */
    suspend fun resolve(): Action? {
        val th = thumb() ?: return null
        val bmp = cap.smallBitmap(1280) ?: return null
        val sx = cap.width / bmp.width.toFloat()
        val sy = cap.height / bmp.height.toFloat()
        val text = ocr(bmp)
        bmp.recycle()
        text ?: return null

        val lines = text.textBlocks.flatMap { it.lines }.mapNotNull { l ->
            l.boundingBox?.let { Line(norm(l.text), it) }
        }
        val danger = lines.any { l -> DANGER.any { l.t.contains(it) } }
        val allowed = if (danger) CANCEL else SAFE
        val cands = lines.filter { l ->
            l.t.length <= 8 && allowed.any { matches(l.t, it) } && DANGER.none { l.t.contains(it) }
        }
        if (cands.isEmpty()) return null

        // 기억: 비슷한 화면에서 성공했던 버튼이 지금 후보에 있으면 그걸 먼저
        val mem = mems.filter { it.score > 0 && similarity(it.thumb, th) > 0.93f }
            .sortedByDescending { it.score }
            .firstOrNull { m -> cands.any { it.t == m.label } }
        val pick = if (mem != null) cands.first { it.t == mem.label }
        else cands.minByOrNull { c -> allowed.indexOfFirst { matches(c.t, it) } }!!

        tapper.tap(pick.box.exactCenterX() * sx, pick.box.exactCenterY() * sy)
        return Action(pick.t, th, mem != null, danger)
    }

    /** 누른 결과 반영: ok = 아는 화면으로 넘어감 */
    fun feedback(a: Action, ok: Boolean) {
        val m = mems.firstOrNull { it.label == a.label && similarity(it.thumb, a.thumb) > 0.93f }
        if (m == null) {
            if (ok) mems.add(Mem(a.thumb, a.label, 1))
        } else {
            m.score += if (ok) 1 else -1
            if (m.score <= -2) mems.remove(m)
        }
        while (mems.size > 150) mems.removeAt(mems.indexOf(mems.minByOrNull { it.score }!!))
        save()
    }

    private fun save() {
        val a = JSONArray()
        mems.forEach { m ->
            a.put(JSONObject().put("label", m.label).put("score", m.score)
                .put("thumb", JSONArray(m.thumb.map { (it * 100).toInt() / 100.0 })))
        }
        memFile(ctx).writeText(a.toString())
    }

    private fun load() {
        try {
            val a = JSONArray(memFile(ctx).readText())
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                val t = o.getJSONArray("thumb")
                mems.add(Mem(FloatArray(t.length()) { t.getDouble(it).toFloat() }, o.getString("label"), o.optInt("score", 0)))
            }
        } catch (_: Exception) {
        }
    }
}
