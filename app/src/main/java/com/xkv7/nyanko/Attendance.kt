package com.xkv7.nyanko

import android.app.Activity
import android.app.AlarmManager
import android.app.KeyguardManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * 출석 자동 받기.
 * 매일 정한 시간에 화면을 켜고 → 냥코 실행 → 타이틀 탭 → 잠시 뒤 홈으로.
 * (화면 잠금이 PIN·패턴이면 앱이 풀 수 없음)
 */
object Attendance {
    /** 한국판 우선, 없으면 다른 지역판 */
    val PACKAGES = listOf(
        "jp.co.ponos.battlecatskr",
        "jp.co.ponos.battlecatsen",
        "jp.co.ponos.battlecatstw",
        "jp.co.ponos.battlecats",
    )

    fun findGame(ctx: Context): String? =
        PACKAGES.firstOrNull { ctx.packageManager.getLaunchIntentForPackage(it) != null }

    private fun pending(ctx: Context): PendingIntent =
        PendingIntent.getBroadcast(
            ctx, 77, Intent(ctx, AttendanceReceiver::class.java).setAction(ACTION),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    const val ACTION = "com.xkv7.nyanko.ATTEND"

    /** 다음 출석 시각으로 예약 (꺼져 있으면 취소) */
    fun schedule(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val prefs = Prefs(ctx)
        am.cancel(pending(ctx))
        if (!prefs.attendOn) return
        val m = prefs.attendMinute
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, m / 60)
            set(Calendar.MINUTE, m % 60)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= System.currentTimeMillis() + 30_000) add(Calendar.DAY_OF_YEAR, 1)
        }
        // 정확 알람 권한 없이도 되는 방식 (최대 몇 분 오차)
        am.setWindow(AlarmManager.RTC_WAKEUP, cal.timeInMillis, 5 * 60_000L, pending(ctx))
    }

    fun nextText(ctx: Context): String {
        val p = Prefs(ctx)
        if (!p.attendOn) return "꺼짐"
        return String.format(Locale.KOREA, "매일 %02d:%02d", p.attendMinute / 60, p.attendMinute % 60)
    }

    fun run(ctx: Context) {
        ctx.startActivity(
            Intent(ctx, AttendanceActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    fun stamp() = SimpleDateFormat("MM/dd HH:mm", Locale.KOREA).format(Date())
}

class AttendanceReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        when (intent.action) {
            Attendance.ACTION -> {
                Attendance.run(ctx)
                Attendance.schedule(ctx) // 다음 날 예약
            }
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> Attendance.schedule(ctx)
        }
    }
}

/** 화면을 켜고 잠금(스와이프)을 넘긴 뒤 게임 실행 */
class AttendanceActivity : Activity() {
    private var launched = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                    WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val km = getSystemService(KeyguardManager::class.java)
        if (km.isKeyguardLocked) {
            km.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
                override fun onDismissSucceeded() = go()
                override fun onDismissError() = fail("화면 잠금을 못 풀었어")
                override fun onDismissCancelled() = fail("화면 잠금(PIN·패턴) 때문에 실패")
            })
        } else {
            go()
        }
    }

    private fun fail(msg: String) {
        Prefs(this).lastAttend = "${Attendance.stamp()} ❌ $msg"
        finish()
    }

    private fun go() {
        if (launched) return
        launched = true
        val prefs = Prefs(this)
        val pkg = Attendance.findGame(this)
        val launch = pkg?.let { packageManager.getLaunchIntentForPackage(it) }
        if (launch == null) {
            fail("냥코가 설치돼 있지 않아"); return
        }
        val tapper = TapService.instance
        if (tapper == null) {
            prefs.lastAttend = "${Attendance.stamp()} ⚠ 실행만 함 (접근성 꺼짐)"
        } else {
            prefs.lastAttend = "${Attendance.stamp()} ✅ 실행 + 타이틀 통과"
            tapper.runAttendance()
        }
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(launch)
        Toast.makeText(this, "냥코 매크로: 출석 받는 중", Toast.LENGTH_SHORT).show()
        finish()
    }
}
