package com.xkv7.nyanko

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.random.Random

/**
 * 전투 전략 = 숫자 묶음(유전자).
 *  - 슬롯마다: 사용 여부, 최소 출격 간격(초), 첫 출격까지 대기(초)
 *  - 일꾼 레벨업 횟수, 대포 준비 후 발사까지 대기(초, 음수 = 안 쏨)
 */
data class Genome(
    val on: BooleanArray = BooleanArray(10) { true },
    val gap: FloatArray = FloatArray(10) { 0.5f },
    val start: FloatArray = FloatArray(10) { 0f },
    val workerMax: Int = 3,
    val cannonDelay: Float = 0f,
) {
    fun mutate(rate: Float = 0.25f): Genome {
        val r = Random
        val on2 = on.copyOf()
        val gap2 = gap.copyOf()
        val start2 = start.copyOf()
        for (i in 0 until 10) {
            if (r.nextFloat() < rate * 0.5f) on2[i] = !on2[i]
            if (r.nextFloat() < rate) gap2[i] = (gap2[i] * (0.5f + r.nextFloat() * 1.5f) + r.nextFloat() * 1.5f - 0.5f).coerceIn(0.3f, 30f)
            if (r.nextFloat() < rate) start2[i] = (start2[i] + (r.nextFloat() * 2 - 1) * 15f).coerceIn(0f, 90f)
        }
        if (on2.none { it }) on2[r.nextInt(10)] = true
        val w = if (r.nextFloat() < rate) (workerMax + r.nextInt(-2, 3)).coerceIn(0, 7) else workerMax
        val c = if (r.nextFloat() < rate) {
            if (r.nextFloat() < 0.15f) (if (cannonDelay < 0) 0f else -1f)
            else (cannonDelay.coerceAtLeast(0f) + (r.nextFloat() * 2 - 1) * 5f).coerceIn(0f, 20f)
        } else cannonDelay
        return Genome(on2, gap2, start2, w, c)
    }

    /** 사람이 읽을 수 있는 요약 */
    fun describe(): String {
        val used = (0 until 10).filter { on[it] }
        val slots = used.joinToString(" ") { i ->
            val st = if (start[i] >= 1f) "/${start[i].toInt()}초후" else ""
            "${i + 1}번(${"%.1f".format(gap[i])}초$st)"
        }
        val cannon = if (cannonDelay < 0) "안 씀" else if (cannonDelay < 0.5f) "준비되면 즉시" else "준비 ${cannonDelay.toInt()}초 뒤"
        return "슬롯: $slots\n일꾼 레벨업 ${workerMax}회 · 대포 $cannon"
    }

    fun toJson() = JSONObject().apply {
        put("on", JSONArray(on.toList()))
        put("gap", JSONArray(gap.map { it.toDouble() }))
        put("start", JSONArray(start.map { it.toDouble() }))
        put("workerMax", workerMax)
        put("cannonDelay", cannonDelay.toDouble())
    }

    companion object {
        fun fromJson(o: JSONObject): Genome {
            val a = o.getJSONArray("on")
            val g = o.getJSONArray("gap")
            val s = o.getJSONArray("start")
            return Genome(
                BooleanArray(10) { a.optBoolean(it, true) },
                FloatArray(10) { g.optDouble(it, 0.5).toFloat() },
                FloatArray(10) { s.optDouble(it, 0.0).toFloat() },
                o.optInt("workerMax", 3),
                o.optDouble("cannonDelay", 0.0).toFloat(),
            )
        }
    }

    override fun equals(other: Any?) = other is Genome && toJson().toString() == other.toJson().toString()
    override fun hashCode() = toJson().toString().hashCode()
}

/**
 * (1+1) 진화 전략.
 * 최고 전략을 기억해두고, 매 전투마다 조금 바꾼 전략(후보)을 시험.
 * 후보가 최고 전략의 평균 점수보다 잘하면 교체. 최고 전략도 가끔 다시 시험해서 운으로 얻은 점수를 걸러냄.
 */
/** @param stageKey 스테이지별로 따로 학습 (빈 값이면 공용 기록) */
class Learner(private val ctx: Context, val stageKey: String = "") {

    data class Entry(val gen: Int, val score: Float, val result: String, val sec: Int, val wasBest: Boolean)

    var best = Genome()
        private set
    var bestAvg = 0f
        private set
    var bestN = 0
        private set
    var gen = 0
        private set
    var wins = 0
        private set
    var battles = 0
        private set
    val history = ArrayList<Entry>()

    /** 이번 전투에 쓰는 전략 */
    var current = Genome()
        private set
    private var currentIsBest = true

    private fun file() = File(ctx.filesDir, if (stageKey.isEmpty()) "learn.json" else "learn_${stageKey}.json")

    init {
        load()
    }

    /** 다음 전투에 쓸 전략 고르기 */
    fun next(): Genome {
        currentIsBest = bestN < 2 || Random.nextFloat() < 0.2f
        current = if (currentIsBest) best else best.mutate()
        return current
    }

    fun report(result: String, sec: Int) {
        val score = when (result) {
            "win" -> 1000f + (300 - sec).coerceAtLeast(0) * 2f
            "timeout" -> 300f
            else -> sec.toFloat().coerceAtMost(299f)
        }
        battles++
        if (result == "win") wins++
        gen++
        if (currentIsBest) {
            bestAvg = (bestAvg * bestN + score) / (bestN + 1)
            bestN = (bestN + 1).coerceAtMost(5)
        } else if (score > bestAvg) {
            best = current
            bestAvg = score
            bestN = 1
        }
        history.add(Entry(gen, score, result, sec, currentIsBest))
        while (history.size > 200) history.removeAt(0)
        save()
    }

    /** 새 스테이지: 전략은 이어받고 점수 기준만 초기화 */
    fun newStage() {
        bestAvg = 0f
        bestN = 0
        save()
    }

    fun reset() {
        best = Genome(); bestAvg = 0f; bestN = 0; gen = 0; wins = 0; battles = 0
        history.clear()
        file().delete()
    }

    companion object {
        /** 모든 스테이지 학습 기록 지우기 */
        fun resetAll(ctx: Context) {
            ctx.filesDir.listFiles()?.filter { it.name.startsWith("learn") && it.name.endsWith(".json") }?.forEach { it.delete() }
        }
    }

    /** 최근 n판 승률 */
    fun recentWinRate(n: Int = 10): Float {
        val r = history.takeLast(n)
        return if (r.isEmpty()) 0f else r.count { it.result == "win" }.toFloat() / r.size
    }

    fun summary(): String {
        if (battles == 0) return "아직 학습 기록 없음"
        val recent = history.takeLast(10).joinToString("") {
            when (it.result) { "win" -> "🟢"; "timeout" -> "🟡"; else -> "🔴" }
        }
        return "세대 $gen · 전체 ${battles}판 ${wins}승 · 최근 10판 승률 ${(recentWinRate() * 100).toInt()}%\n" +
            "최근: $recent\n최고 전략 (평균 ${bestAvg.toInt()}점)\n${best.describe()}"
    }

    private fun save() {
        val o = JSONObject()
        o.put("best", best.toJson()); o.put("bestAvg", bestAvg.toDouble()); o.put("bestN", bestN)
        o.put("gen", gen); o.put("wins", wins); o.put("battles", battles)
        val h = JSONArray()
        history.forEach {
            h.put(JSONObject().put("g", it.gen).put("s", it.score.toDouble()).put("r", it.result).put("t", it.sec).put("b", it.wasBest))
        }
        o.put("history", h)
        file().writeText(o.toString())
    }

    private fun load() {
        val f = file()
        if (!f.exists()) return
        try {
            val o = JSONObject(f.readText())
            best = Genome.fromJson(o.getJSONObject("best"))
            bestAvg = o.optDouble("bestAvg", 0.0).toFloat()
            bestN = o.optInt("bestN", 0)
            gen = o.optInt("gen", 0); wins = o.optInt("wins", 0); battles = o.optInt("battles", 0)
            val h = o.optJSONArray("history") ?: JSONArray()
            for (i in 0 until h.length()) {
                val e = h.getJSONObject(i)
                history.add(Entry(e.getInt("g"), e.getDouble("s").toFloat(), e.getString("r"), e.getInt("t"), e.optBoolean("b")))
            }
        } catch (_: Exception) {
        }
    }
}
