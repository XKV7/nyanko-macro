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
import org.opencv.android.OpenCVLoader
import java.io.File

class MainActivity : Activity() {

    private lateinit var prefs: Prefs
    private lateinit var tvPerm: TextView
    private lateinit var tvReg: TextView
    private lateinit var etRepeat: EditText
    private lateinit var etInterval: EditText
    private lateinit var etThr: EditText
    private lateinit var etTimeout: EditText
    private lateinit var cbWorker: CheckBox
    private lateinit var cbCannon: CheckBox
    private lateinit var cbLose: CheckBox
    private lateinit var cbEmpty: CheckBox
    private val slotChecks = ArrayList<CheckBox>()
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

        // 2. 설정
        root.addView(header("2. 설정"))
        etRepeat = field(root, "반복 횟수 (0 = 무한)", prefs.repeat.toString(), false)
        etInterval = field(root, "출격 간격 (초)", prefs.slotInterval.toString(), true)
        etThr = field(root, "인식 정확도 (0.6~0.95)", prefs.threshold.toString(), true)
        etTimeout = field(root, "전투 제한 시간 (초)", prefs.battleTimeout.toString(), false)

        root.addView(small("사용할 슬롯 (6~10은 2번째 줄, '줄 전환' 좌표 필요)"))
        for (r in 0 until 2) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (c in 0 until 5) {
                val i = r * 5 + c
                val cb = CheckBox(this).apply { text = "${i + 1}"; isChecked = prefs.slotOn(i) }
                slotChecks.add(cb)
                row.addView(cb, LinearLayout.LayoutParams(px(72), ViewGroup.LayoutParams.WRAP_CONTENT))
            }
            root.addView(row)
        }
        cbWorker = check(root, "일꾼 레벨업 자동", prefs.useWorker)
        cbCannon = check(root, "냥코 대포 자동", prefs.useCannon)
        cbLose = check(root, "패배하면 정지", prefs.stopOnLose)
        cbEmpty = check(root, "결과창에서 버튼 없으면 화면 가운데 탭", prefs.tapEmpty)

        // 3. 사용법
        root.addView(header("3. 사용법"))
        root.addView(small(
            "① 매크로 시작 → '전체 화면' 녹화 허용 → 냥코 실행\n" +
            "② 📷 : 화면을 찍고 버튼을 드래그로 감싸서 이름 지정\n" +
            "     필수 = 스테이지, 공격 개시, 승리  /  권장 = 패배, 결과버튼(OK 등)\n" +
            "③ 📍 : 전투 화면에서 일꾼 → 대포 → 슬롯1~5 → 줄 전환 순서로 탭\n" +
            "④ ▶ : 스테이지가 보이는 화면에서 누르면 자동 반복  (⏸ = 정지, ✕ = 종료)\n\n" +
            "팁: 숫자·배경이 바뀌지 않는 글자/아이콘만 작게 감싸야 잘 인식돼.\n" +
            "     패널은 ⠿ 를 잡고 끌어서 게임 버튼을 가리지 않는 곳에 둬."
        ))
        root.addView(btn("등록한 이미지·좌표 전부 지우기") {
            prefs.clearRegistered()
            refresh()
            toast("초기화했어")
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
    }

    override fun onPause() {
        save()
        super.onPause()
    }

    private fun refresh() {
        val acc = accOn()
        val ovl = Settings.canDrawOverlays(this)
        tvPerm.text = "${if (acc) "✅" else "❌"} 접근성     ${if (ovl) "✅" else "❌"} 다른 앱 위에 표시"
        val tpl = TEMPLATES.joinToString("  ") { (k, l) ->
            (if (File(filesDir, "tpl/$k.png").exists()) "✅" else "▫️") + l
        }
        val pts = POINTS.joinToString("  ") { (k, l) -> (if (prefs.point(k) != null) "✅" else "▫️") + l }
        tvReg.text = "이미지: $tpl\n좌표: $pts" + if (MacroService.running) "\n🟢 실행 중 — 냥코로 돌아가서 떠있는 버튼을 써" else ""
    }

    private fun accOn(): Boolean {
        if (TapService.instance != null) return true
        val s = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        return s.contains("$packageName/")
    }

    private fun save() {
        prefs.repeat = etRepeat.text.toString().toIntOrNull()?.coerceAtLeast(0) ?: 0
        prefs.slotInterval = (etInterval.text.toString().toFloatOrNull() ?: 1f).coerceIn(0.15f, 30f)
        prefs.threshold = (etThr.text.toString().toFloatOrNull() ?: 0.8f).coerceIn(0.5f, 0.99f)
        prefs.battleTimeout = (etTimeout.text.toString().toIntOrNull() ?: 300).coerceIn(10, 3600)
        slotChecks.forEachIndexed { i, cb -> prefs.setSlotOn(i, cb.isChecked) }
        prefs.useWorker = cbWorker.isChecked
        prefs.useCannon = cbCannon.isChecked
        prefs.stopOnLose = cbLose.isChecked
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
