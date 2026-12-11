package com.xkv7.nyanko

import android.content.Context

class Prefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("macro", Context.MODE_PRIVATE)

    init {
        // v14: 자동 모드가 기본으로 켜져 있던 문제 → 한 번 꺼서 녹화 재생이 기본이 되게
        if (!sp.getBoolean("migr_auto_v14", false)) {
            sp.edit().putBoolean("autoMode", false).putBoolean("migr_auto_v14", true).apply()
        }
    }

    var repeat: Int
        get() = sp.getInt("repeat", 0)
        set(v) = sp.edit().putInt("repeat", v).apply()

    /** 전투 중 각 지점 연타 간격(초) */
    var tapInterval: Float
        get() = sp.getFloat("tapInterval", 0.8f)
        set(v) = sp.edit().putFloat("tapInterval", v).apply()

    var threshold: Float
        get() = sp.getFloat("threshold", 0.78f)
        set(v) = sp.edit().putFloat("threshold", v).apply()

    var battleTimeout: Int
        get() = sp.getInt("battleTimeout", 300)
        set(v) = sp.edit().putInt("battleTimeout", v).apply()

    var tapEmpty: Boolean
        get() = sp.getBoolean("tapEmpty", false)
        set(v) = sp.edit().putBoolean("tapEmpty", v).apply()

    // ── 출석 ──
    var attendOn: Boolean
        get() = sp.getBoolean("attendOn", false)
        set(v) = sp.edit().putBoolean("attendOn", v).apply()

    /** 하루 중 분 (예: 9:30 → 570) */
    var attendMinute: Int
        get() = sp.getInt("attendMinute", 9 * 60)
        set(v) = sp.edit().putInt("attendMinute", v).apply()

    var lastAttend: String
        get() = sp.getString("lastAttend", "") ?: ""
        set(v) = sp.edit().putString("lastAttend", v).apply()

    // ── AI ──
    var collectData: Boolean
        get() = sp.getBoolean("collectData", true)
        set(v) = sp.edit().putBoolean("collectData", v).apply()

    // ── 진행 모드 ──
    /** 클리어하면 다음 스테이지로 자동 이동 */
    var progressMode: Boolean
        get() = sp.getBoolean("progressMode", false)
        set(v) = sp.edit().putBoolean("progressMode", v).apply()

    /** 같은 스테이지 최대 도전 횟수 (넘으면 정지) */
    var maxTries: Int
        get() = sp.getInt("maxTries", 3)
        set(v) = sp.edit().putInt("maxTries", v).apply()

    // ── 학습 모드 ──
    /** 전투를 녹화 연타 대신 AI 전략으로, 결과에 따라 전략을 스스로 개선 */
    var learnMode: Boolean
        get() = sp.getBoolean("learnMode", false)
        set(v) = sp.edit().putBoolean("learnMode", v).apply()

    // ── 자동 모드 (녹화 없이) ──
    var autoMode: Boolean
        get() = sp.getBoolean("autoMode", false)
        set(v) = sp.edit().putBoolean("autoMode", v).apply()

    var stopOnLoseAuto: Boolean
        get() = sp.getBoolean("stopOnLoseAuto", false)
        set(v) = sp.edit().putBoolean("stopOnLoseAuto", v).apply()

    /** 처음 보는 화면을 글자 인식으로 스스로 해결 (자동 모드) */
    var resolveUnknown: Boolean
        get() = sp.getBoolean("resolveUnknown", true)
        set(v) = sp.edit().putBoolean("resolveUnknown", v).apply()

    // ── 스테이지 인식·덱 추천 ──
    /** 자동 모드가 마지막으로 읽은 스테이지 (NyankoDb.Stage.key) */
    var lastStageKey: String
        get() = sp.getString("lastStageKey", "") ?: ""
        set(v) = sp.edit().putString("lastStageKey", v).apply()

    /** ♥ 보유 캐릭터 id */
    var owned: Set<Int>
        get() = (sp.getStringSet("owned", emptySet()) ?: emptySet()).mapNotNull { it.toIntOrNull() }.toSet()
        set(v) = sp.edit().putStringSet("owned", v.map { it.toString() }.toSet()).apply()

    var ownedOnly: Boolean
        get() = sp.getBoolean("ownedOnly", false)
        set(v) = sp.edit().putBoolean("ownedOnly", v).apply()
}
