package com.xkv7.nyanko

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Path
import android.hardware.display.DisplayManager
import android.util.DisplayMetrics
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/** 접근성 서비스 — 실제 화면 탭을 담당 */
class TapService : AccessibilityService() {

    override fun onServiceConnected() {
        instance = this
    }

    /** 지금 앞에 떠 있는 앱 (안전장치용) */
    @Volatile var fgPkg: String? = null
        private set

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            event.packageName?.toString()?.let { fgPkg = it }
        }
    }
    override fun onInterrupt() {}

    override fun onUnbind(intent: Intent?): Boolean {
        instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        instance = null
        scope.cancel()
        super.onDestroy()
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var attendJob: Job? = null

    /** 출석: 게임 로딩 대기 → 타이틀 화면 가운데 탭 → 접속 보상 처리 대기 → 홈 */
    fun runAttendance() {
        attendJob?.cancel()
        attendJob = scope.launch {
            delay(25_000)
            val m = DisplayMetrics()
            @Suppress("DEPRECATION")
            getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY).getRealMetrics(m)
            tap(m.widthPixels / 2f, m.heightPixels / 2f)
            delay(30_000)
            performGlobalAction(GLOBAL_ACTION_HOME)
        }
    }

    suspend fun tap(x: Float, y: Float): Boolean = withTimeoutOrNull(600) {
        suspendCancellableCoroutine<Boolean> { cont ->
            val path = Path().apply { moveTo(x.coerceAtLeast(0f), y.coerceAtLeast(0f)) }
            val gesture = GestureDescription.Builder()
                .addStroke(GestureDescription.StrokeDescription(path, 0, 40))
                .build()
            val ok = dispatchGesture(gesture, object : GestureResultCallback() {
                override fun onCompleted(d: GestureDescription?) {
                    if (cont.isActive) cont.resume(true)
                }

                override fun onCancelled(d: GestureDescription?) {
                    if (cont.isActive) cont.resume(false)
                }
            }, null)
            if (!ok && cont.isActive) cont.resume(false)
        }
    } ?: false

    /** 드래그(스크롤용) */
    suspend fun swipe(x1: Float, y1: Float, x2: Float, y2: Float, durMs: Long = 350): Boolean = withTimeoutOrNull(durMs + 800) {
        suspendCancellableCoroutine<Boolean> { cont ->
            val path = Path().apply { moveTo(x1, y1); lineTo(x2, y2) }
            val gesture = GestureDescription.Builder()
                .addStroke(GestureDescription.StrokeDescription(path, 0, durMs))
                .build()
            val ok = dispatchGesture(gesture, object : GestureResultCallback() {
                override fun onCompleted(d: GestureDescription?) {
                    if (cont.isActive) cont.resume(true)
                }

                override fun onCancelled(d: GestureDescription?) {
                    if (cont.isActive) cont.resume(false)
                }
            }, null)
            if (!ok && cont.isActive) cont.resume(false)
        }
    } ?: false

    companion object {
        @Volatile
        var instance: TapService? = null
    }
}
