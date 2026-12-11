package com.xkv7.nyanko

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * 냥코 게임 데이터 (assets/nyanko_db.json, tools/build_db.py 로 생성).
 * 출처: BCData 14.7.0kr (github.com/fieryhenry/BCData)
 * - 적: 이름·체력·속성 / 스테이지: 이름·적 성 체력·나오는 적(보스 여부) / 캐릭터: 형태별 능력치·상대 속성·특수능력
 */
object NyankoDb {
    data class Enemy(val id: Int, val name: String, val hp: Int, val traits: List<String>)
    data class StageEnemy(val id: Int, val boss: Boolean, val mag: Int)
    data class Stage(val type: String, val map: Int, val no: Int, val name: String, val castle: Int, val enemies: List<StageEnemy>) {
        val key get() = "$type-$map-$no"
    }
    data class Form(
        val name: String, val hp: Int, val atk: Int, val tba: Int, val rng: Int, val cost: Int,
        val traits: List<String>, val abil: List<String>,
    )
    data class Cat(val id: Int, val forms: List<Form>) {
        val best get() = forms.last()
    }
    data class Rec(val cat: Cat, val score: Float, val why: Set<String>)
    data class Advice(val counters: List<Rec>, val walls: List<Cat>, val dealers: List<Cat>)

    val TRAIT_KO = mapOf(
        "red" to "빨간", "float" to "떠있는", "black" to "검은", "metal" to "메탈", "white" to "무속성",
        "angel" to "천사", "alien" to "에일리언", "zombie" to "좀비", "relic" to "고대", "aku" to "악마",
    )
    val ABIL_KO = mapOf(
        "strong" to "엄청 강함", "massive" to "초데미지", "resist" to "맷집", "kb" to "넉백",
        "freeze" to "멈춤", "slow" to "느리게",
    )

    @Volatile private var loaded = false
    var enemies: Map<Int, Enemy> = emptyMap(); private set
    var stages: List<Stage> = emptyList(); private set
    var cats: List<Cat> = emptyList(); private set

    private fun strs(a: JSONArray?) = if (a == null) emptyList() else List(a.length()) { a.getString(it) }

    @Synchronized
    fun load(ctx: Context) {
        if (loaded) return
        val o = JSONObject(ctx.assets.open("nyanko_db.json").bufferedReader().readText())
        val eo = o.getJSONObject("enemies")
        enemies = eo.keys().asSequence().associate { k ->
            val e = eo.getJSONObject(k)
            k.toInt() to Enemy(k.toInt(), e.getString("n"), e.optInt("hp"), strs(e.optJSONArray("t")))
        }
        val sa = o.getJSONArray("stages")
        stages = List(sa.length()) { i ->
            val s = sa.getJSONObject(i)
            val ea = s.getJSONArray("e")
            Stage(
                s.getString("type"), s.getInt("map"), s.getInt("no"), s.getString("n"), s.optInt("hp"),
                List(ea.length()) { j ->
                    val e = ea.getJSONObject(j)
                    StageEnemy(e.getInt("id"), e.optBoolean("boss"), e.optInt("mag", 100))
                }
            )
        }
        val ca = o.getJSONArray("cats")
        cats = List(ca.length()) { i ->
            val c = ca.getJSONObject(i)
            val fa = c.getJSONArray("f")
            Cat(c.getInt("id"), List(fa.length()) { j ->
                val f = fa.getJSONObject(j)
                Form(
                    f.getString("n"), f.optInt("hp"), f.optInt("atk"), f.optInt("tba", 1), f.optInt("rng"), f.optInt("cost"),
                    strs(f.optJSONArray("t")), strs(f.optJSONArray("a"))
                )
            })
        }
        loaded = true
    }

    fun norm(s: String) = s.replace(Regex("[\\s,.!?·・~\\-'\"]"), "")

    /** 화면에서 읽은 스테이지 이름 → 스테이지 (레전드 스토리 우선) */
    fun findStage(read: String): Stage? {
        val n = norm(read)
        if (n.length < 2) return null
        val exact = stages.filter { norm(it.name) == n }
        if (exact.isNotEmpty()) return exact.firstOrNull { it.type == "N" } ?: exact.first()
        if (n.length < 3) return null
        val near = stages.filter { val s = norm(it.name); s.length >= 3 && (s.contains(n) || n.contains(s)) }
        return near.firstOrNull { it.type == "N" } ?: near.firstOrNull()
    }

    fun search(q: String, limit: Int = 15): List<Stage> {
        val n = norm(q)
        if (n.isEmpty()) return emptyList()
        return stages.filter { norm(it.name).contains(n) }
            .sortedBy { if (it.type == "N") 0 else 1 }
            .take(limit)
    }

    fun stageByKey(key: String) = stages.firstOrNull { it.key == key }

    /**
     * 덱 추천.
     *  상성: 적 속성과 캐릭터 대상 속성이 겹치면 점수 (보스 2.5배), 엄청 강함·초데미지·맷집·방해 능력이면 가산
     *  벽: 비용 300원 이하 중 체력/비용 높은 순
     *  딜러: 초당 공격력 / √비용 높은 순
     */
    fun recommend(st: Stage, owned: Set<Int>?): Advice {
        val pool = cats.filter { owned == null || it.id in owned }
        val counters = pool.mapNotNull { c ->
            val f = c.best
            var s = 0f
            val why = HashSet<String>()
            for (e in st.enemies) {
                val en = enemies[e.id] ?: continue
                val hit = f.traits.filter { it in en.traits }
                if (hit.isEmpty()) continue
                val w = if (e.boss) 2.5f else 1f
                val m = 1f + (if ("strong" in f.abil) 1.5f else 0f) + (if ("massive" in f.abil) 1.5f else 0f) +
                    (if ("resist" in f.abil) 1f else 0f) +
                    (if (f.abil.any { it == "freeze" || it == "slow" || it == "kb" }) 0.7f else 0f)
                s += w * m
                why.addAll(hit)
            }
            if (s > 0) Rec(c, s, why) else null
        }.sortedByDescending { it.score }.take(5)
        val walls = pool.filter { it.best.cost in 1..300 }
            .sortedByDescending { it.best.hp.toFloat() / it.best.cost }.take(2)
        val dealers = pool.filter { it.best.cost > 0 }
            .sortedByDescending { it.best.atk * 30f / it.best.tba.coerceAtLeast(1) / kotlin.math.sqrt(it.best.cost.toFloat()) }
            .take(3)
        return Advice(counters, walls, dealers)
    }

    /** 한 줄 요약: "적: 멍뭉이·낼름이 / 보스: 메탈 하마양(메탈)" */
    fun summary(st: Stage): String {
        val normal = st.enemies.filter { !it.boss }.mapNotNull { enemies[it.id]?.name }
        val boss = st.enemies.filter { it.boss }.mapNotNull { e ->
            enemies[e.id]?.let { en -> en.name + en.traits.filter { it != "white" }.joinToString("", "(", ")") { TRAIT_KO[it] ?: it }.let { if (it == "()") "" else it } }
        }
        return "적: " + normal.joinToString("·") + (if (boss.isNotEmpty()) " / 보스: " + boss.joinToString("·") else "")
    }
}
