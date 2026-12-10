package com.xkv7.nyanko

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.opencv.android.OpenCVLoader

class MainActivity : Activity() {

    private lateinit var prefs: Prefs
    private lateinit var tvPerm: TextView
    private lateinit var tvReg: TextView
    private lateinit var etRepeat: EditText
    private lateinit var etInterval: EditText
    private lateinit var etThr: EditText
    private lateinit var etTimeout: EditText
    private lateinit var cbEmpty: CheckBox
    private lateinit var tvUpdate: TextView
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var updateChecked = false
    private var pendingUpdate: Updater.Release? = null
    private var updating = false
    private val dp by lazy { resources.displayMetrics.density }

    private fun px(v: Int) = (v * dp).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashLog.install(this)
        try { OpenCVLoader.initLocal() } catch (_: Throwable) {}
        prefs = Prefs(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(24), px(16), px(24), px(32))
            setBackgroundColor(Color.rgb(250, 247, 240))
        }

        root.addView(TextView(this).apply {
            text = "🐱 냥코 매크로"
            textSize = 26f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.rgb(40, 40, 40))
        })

        tvUpdate = small("버전 #${Updater.currentBuild(this)} · 업데이트 확인 중…").also { root.addView(it) }
        tvUpdate.setOnClickListener { pendingUpdate?.let { runUpdate(it) } }

        // 시작 버튼 (맨 위에 크게)
        root.addView(Button(this).apply {
            text = "▶  매크로 시작"
            textSize = 20f
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply { setColor(Color.rgb(255, 143, 0)); cornerRadius = 14 * dp }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(64)).apply {
                topMargin = px(12)
            }
            setOnClickListener { start() }
        })
        tvReg = small("").also { root.addView(it) }
        CrashLog.read(this)?.let { log ->
            root.addView(TextView(this).apply {
                text = "⚠ 지난번에 오류로 꺼졌어 (길게 눌러 복사 가능, 이 화면을 캡처해서 보내줘)\n\n$log"
                textSize = 11f
                setTextIsSelectable(true)
                setTextColor(Color.rgb(183, 28, 28))
                setBackgroundColor(Color.rgb(255, 235, 238))
                setPadding(px(10), px(10), px(10), px(10))
            })
            root.addView(btn("오류 기록 지우기") { CrashLog.clear(this); recreate() })
        }

        // 1. 권한
        root.addView(header("1. 권한 (처음 한 번)"))
        val permRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        permRow.addView(btn("접근성 켜기") { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) })
        permRow.addView(btn("다른 앱 위에 표시") {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        })
        permRow.addView(btn("제한된 설정 허용") {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        })
        root.addView(permRow)
        tvPerm = small("").also { root.addView(it) }
        root.addView(small("접근성이 회색으로 막혀 있으면: '제한된 설정 허용' → 오른쪽 위 ⋮ → 제한된 설정 허용 후 다시 켜기"))

        // 2. 사용법
        root.addView(header("2. 사용법"))
        root.addView(small(
            "① 위의 ▶ 매크로 시작 → 화면 녹화 '전체 화면' 허용 → 냥코에서 반복할 스테이지 화면으로\n" +
            "② 떠있는 패널의 ⏺ → 평소처럼 한 판 플레이\n" +
            "     1. 스테이지 → 공격 개시\n" +
            "     2. 전투가 시작되면 위쪽 [⚔ 전투 시작]\n" +
            "     3. 전투 중엔 평소처럼 슬롯·일꾼·대포 누르기 (누른 곳을 기억해서 연타)\n" +
            "     4. 이기면 [⚔ 전투 끝] → 결과창 버튼들 누르기\n" +
            "     5. 스테이지 화면으로 돌아오면 [■ 저장]\n" +
            "③ ▶ = 반복 시작 / ⏸ = 정지 / ⚙ = 이 화면 / ✕ = 종료\n\n" +
            "• 녹화는 저장돼. 다른 스테이지를 돌릴 때만 다시 녹화하면 돼.\n" +
            "• 녹화 중엔 탭만 기록돼 (드래그·스크롤 X). 잘못 누르면 [↩].\n" +
            "• 패널은 ⠿ 를 잡고 끌어서 게임 버튼을 가리지 않는 곳에 둬.\n" +
            "• 업데이트는 앱을 열 때 자동 확인 (맨 위 버전 줄을 누르면 다시 시도).\n\n" +
            "문제 해결\n" +
            "• 아무것도 안 누름 / 인식 실패 → 인식 정확도 0.7로 낮추거나 다시 녹화\n" +
            "• 엉뚱한 곳을 누름 → 인식 정확도 0.85로 올리기\n" +
            "• 앱이 꺼짐 → 다시 켜면 빨간 상자에 오류가 떠. 캡처해서 보내줘"
        ))
        root.addView(btn("자세한 사용법 (웹)") {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/XKV7/nyanko-macro#readme")))
        })

        // 3. 설정
        root.addView(header("3. 설정"))
        etRepeat = field(root, "반복 횟수 (0 = 무한)", prefs.repeat.toString(), false)
        etInterval = field(root, "전투 연타 간격 (초)", prefs.tapInterval.toString(), true)
        etThr = field(root, "인식 정확도 (0.6~0.95)", prefs.threshold.toString(), true)
        etTimeout = field(root, "전투 제한 시간 (초)", prefs.battleTimeout.toString(), false)
        cbEmpty = check(root, "결과창에서 막히면 화면 가운데 탭", prefs.tapEmpty)

        root.addView(btn("녹화 지우기") {
            RecStore.clear(this)
            refresh()
            toast("녹화를 지웠어")
        })

        setContentView(ScrollView(this).apply { addView(root) })

        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 2)
        }
    }

    override fun onResume() {
        super.onResume()
        refresh()
        val p = pendingUpdate
        if (p != null && !updating && packageManager.canRequestPackageInstalls()) {
            runUpdate(p)
        } else if (!updateChecked) {
            updateChecked = true
            checkUpdate()
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun checkUpdate() {
        scope.launch {
            val cur = Updater.currentBuild(this@MainActivity)
            val r = try {
                Updater.check(this@MainActivity)
            } catch (e: Exception) {
                null
            }
            if (r == null) {
                tvUpdate.text = "버전 #$cur · 최신 버전"
            } else {
                pendingUpdate = r
                runUpdate(r)
            }
        }
    }

    private fun runUpdate(r: Updater.Release) {
        if (updating) return
        if (!packageManager.canRequestPackageInstalls()) {
            tvUpdate.text = "🔔 새 버전 #${r.build} — 이 앱의 '설치 허용'을 켜고 돌아오면 자동으로 업데이트돼 (처음 한 번만)"
            toast("'이 출처 허용'을 켜고 뒤로 가기")
            startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
            return
        }
        updating = true
        tvUpdate.text = "⬇ 새 버전 #${r.build} 받는 중…"
        scope.launch {
            try {
                val apk = Updater.download(this@MainActivity, r.url) { pct ->
                    tvUpdate.text = "⬇ 새 버전 #${r.build} 받는 중… $pct%"
                }
                tvUpdate.text = "📦 설치 중… (확인 창이 뜨면 '업데이트')"
                Updater.install(this@MainActivity, apk)
            } catch (e: Exception) {
                tvUpdate.text = "업데이트 실패 (눌러서 다시 시도): ${e.message?.take(60)}"
                updating = false
            }
        }
    }

    override fun onPause() {
        save()
        super.onPause()
    }

    private fun refresh() {
        val acc = accOn()
        val ovl = Settings.canDrawOverlays(this)
        tvPerm.text = "${if (acc) "✅" else "❌"} 접근성     ${if (ovl) "✅" else "❌"} 다른 앱 위에 표시"
        val steps = RecStore.load(this)
        val rec = if (steps.isEmpty()) "▫️ 녹화 없음 — 시작 후 ⏺로 한 판 녹화해줘"
        else "✅ 녹화됨: ${steps.size}단계 (전투 ${steps.count { it.battle }}번, 전투 중 누른 곳 ${steps.sumOf { it.points.size }}개)"
        tvReg.text = rec + if (MacroService.running) "\n🟢 실행 중 — 냥코로 돌아가서 떠있는 버튼을 써" else ""
    }

    private fun accOn(): Boolean {
        if (TapService.instance != null) return true
        val s = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        return s.contains("$packageName/")
    }

    private fun save() {
        prefs.repeat = etRepeat.text.toString().toIntOrNull()?.coerceAtLeast(0) ?: 0
        prefs.tapInterval = (etInterval.text.toString().toFloatOrNull() ?: 0.8f).coerceIn(0.1f, 30f)
        prefs.threshold = (etThr.text.toString().toFloatOrNull() ?: 0.78f).coerceIn(0.5f, 0.99f)
        prefs.battleTimeout = (etTimeout.text.toString().toIntOrNull() ?: 300).coerceIn(10, 3600)
        prefs.tapEmpty = cbEmpty.isChecked
    }

    private fun start() {
        save()
        if (!Settings.canDrawOverlays(this)) {
            toast("'다른 앱 위에 표시' 권한을 켜줘"); return
        }
        if (!accOn()) {
            toast("'접근성 켜기'에서 냥코 매크로를 켜줘"); return
        }
        if (MacroService.running) {
            toast("이미 실행 중이야. 냥코로 가서 써")
            moveTaskToBack(true); return
        }
        val mpm = getSystemService(MediaProjectionManager::class.java)
        val intent = if (Build.VERSION.SDK_INT >= 34) {
            mpm.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
        } else {
            mpm.createScreenCaptureIntent()
        }
        startActivityForResult(intent, REQ_CAPTURE)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_CAPTURE) return
        if (resultCode != RESULT_OK || data == null) {
            toast("화면 녹화를 허용해야 쓸 수 있어"); return
        }
        val svc = Intent(this, MacroService::class.java)
            .putExtra(MacroService.EXTRA_CODE, resultCode)
            .putExtra(MacroService.EXTRA_DATA, data)
        startForegroundService(svc)
        toast("냥코를 열고 떠있는 버튼을 써!")
        moveTaskToBack(true)
    }

    // ───────── UI 헬퍼 ─────────

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    private fun header(s: String) = TextView(this).apply {
        text = s
        textSize = 18f
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(Color.rgb(230, 81, 0))
        setPadding(0, px(22), 0, px(6))
    }

    private fun small(s: String) = TextView(this).apply {
        text = s
        textSize = 13f
        setTextColor(Color.rgb(90, 90, 90))
        setPadding(0, px(6), 0, px(2))
    }

    private fun btn(s: String, onClick: () -> Unit) = Button(this).apply {
        text = s
        isAllCaps = false
        setOnClickListener { onClick() }
    }

    private fun field(parent: LinearLayout, label: String, value: String, decimal: Boolean): EditText {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        row.addView(TextView(this).apply {
            text = label
            textSize = 15f
            setTextColor(Color.rgb(50, 50, 50))
        }, LinearLayout.LayoutParams(px(220), ViewGroup.LayoutParams.WRAP_CONTENT))
        val et = EditText(this).apply {
            setText(value)
            inputType = if (decimal) InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            else InputType.TYPE_CLASS_NUMBER
            setSingleLine()
        }
        row.addView(et, LinearLayout.LayoutParams(px(120), ViewGroup.LayoutParams.WRAP_CONTENT))
        parent.addView(row)
        return et
    }

    private fun check(parent: LinearLayout, label: String, value: Boolean): CheckBox {
        val cb = CheckBox(this).apply { text = label; isChecked = value; textSize = 15f }
        parent.addView(cb)
        return cb
    }

    companion object {
        private const val REQ_CAPTURE = 1001
    }
}
