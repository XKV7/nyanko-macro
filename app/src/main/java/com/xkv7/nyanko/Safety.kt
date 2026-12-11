package com.xkv7.nyanko

import android.accessibilityservice.AccessibilityService
import android.os.SystemClock

/**
 * 돈이 드는 화면 안전장치 (어떤 모드든 공통).
 *  - 결제·스토어 앱 창(구글 플레이 결제 등)이 뜨면 → 즉시 뒤로 + 정지
 *  - 게임이 아닌 다른 앱(광고·브라우저 등)이 8초 넘게 앞에 있으면 → 정지
 * 접근성 서비스가 알려주는 "지금 앞에 있는 앱"으로 판단하니 화면 모양과 상관없이 동작.
 */
class Safety(private val tapper: TapService, private val ownPkg: String) {
    companion object {
        val PAY_PKGS = setOf(
            "com.android.vending",               // 구글 플레이 (결제창 포함)
            "com.sec.android.app.samsungapps",   // 갤럭시 스토어
            "com.samsung.android.spay",          // 삼성페이
            "com.samsung.android.samsungpay.gear",
        )
        private val IGNORE = setOf("com.android.systemui", "android")
    }

    private var target: String? = null
    private var foreignSince = 0L

    /** 문제가 있으면 이유를 반환 (이미 뒤로 가기는 눌러둠) */
    fun check(): String? {
        val p = tapper.fgPkg ?: return null
        if (p in PAY_PKGS) {
            tapper.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
            return "결제·스토어 화면 감지"
        }
        // 우리 앱·시스템 UI·런처·키보드는 무시
        if (p == ownPkg || p in IGNORE || "launcher" in p || "inputmethod" in p || "honeyboard" in p) {
            foreignSince = 0L; return null
        }
        val t = target
        if (t == null) { target = p; return null }   // 처음 본 앱 = 매크로 돌리는 게임
        if (p == t) { foreignSince = 0L; return null }
        val now = SystemClock.uptimeMillis()
        if (foreignSince == 0L) foreignSince = now
        if (now - foreignSince > 8000) return "게임이 아닌 앱이 떠 있음 ($p)"
        return null
    }
}
