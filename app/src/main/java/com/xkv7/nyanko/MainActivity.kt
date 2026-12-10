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
    private lateinit var cbAuto: CheckBox
    private lateinit var cbLoseStop: CheckBox
    private lateinit var cbProgress: CheckBox
    private lateinit var etTries: EditText
    private lateinit var tvUpdate: TextView
    private lateinit var cbAttend: CheckBox
    private lateinit var etAttendTime: EditText
    private lateinit var tvAttend: TextView
    private lateinit var cbCollect: CheckBox
    private lateinit var tvAi: TextView
    private lateinit var cbLearn: CheckBox
    private lateinit var tvLearn: TextView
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
            "【자동 모드 — 기본】 녹화 필요 없음\n" +
            "① 위의 ▶ 매크로 시작 → 화면 녹화 '전체 화면' 허용\n" +
            "② 냥코에서 돌릴 스테이지의 '스테이지 선택' 화면으로 가기\n" +
            "③ 떠있는 패널의 ▶ → 끝! 전투개시 → 전투 → 승리/패배 → OK 를 알아서 반복\n" +
            "     • 진행 모드 켜면 깬 스테이지는 다음으로 넘어감\n" +
            "     • 스스로 학습 켜면 전투 전략을 AI가 판 거듭하며 개선\n\n" +
            "【녹화 모드】 자동 모드를 끄면 ⏺로 한 판 녹화한 그대로 반복 (냥코 말고 다른 게임용)\n" +
            "     전투개시 → [⚔ 전투 시작] → 전투 → [⚔ 전투 끝] → 결과창 → [■ 저장]\n\n" +
            "패널: ▶ 시작 / ⏸ 정지 / ⏺ 녹화 / ⚙ 이 화면 / ✕ 종료 (⠿ 잡고 끌면 이동)\n" +
            "업데이트는 앱을 열 때 자동 확인 (맨 위 버전 줄을 누르면 다시 시도)\n\n" +
            "문제 해결\n" +
            "• 1분간 아는 화면이 안 나와서 정지 → 통솔력 부족·이벤트 팝업 등. 직접 닫고 다시 ▶\n" +
            "• 앱이 꺼짐 → 다시 켜면 빨간 상자에 오류가 떠. 캡처해서 보내줘"
        ))
        root.addView(btn("자세한 사용법 (웹)") {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/XKV7/nyanko-macro#readme")))
        })

        // 3. 설정
        root.addView(header("3. 설정"))
        cbAuto = check(root, "✨ 자동 모드 (녹화 없이 냥코 화면을 알아서 인식)", prefs.autoMode)
        cbLoseStop = check(root, "패배하면 정지 (자동 모드, 진행·학습 모드가 아닐 때)", prefs.stopOnLoseAuto)
        etRepeat = field(root, "반복 횟수 (0 = 무한)", prefs.repeat.toString(), false)
        etInterval = field(root, "전투 연타 간격 (초)", prefs.tapInterval.toString(), true)
        etThr = field(root, "인식 정확도 (0.6~0.95)", prefs.threshold.toString(), true)
        etTimeout = field(root, "전투 제한 시간 (초)", prefs.battleTimeout.toString(), false)
        cbEmpty = check(root, "결과창에서 막히면 화면 가운데 탭", prefs.tapEmpty)
        cbProgress = check(root, "🚀 진행 모드: 깬 스테이지면 다음 스테이지로 자동 이동", prefs.progressMode)
        etTries = field(root, "같은 스테이지 최대 도전 (회)", prefs.maxTries.toString(), false)
        root.addView(small(
            "진행 모드: 스테이지 선택 화면에서 가운데 스테이지에 CLEAR! 가 붙어 있으면 오른쪽 다음 스테이지로 넘기고, " +
            "안 깬 스테이지면 전투개시. 같은 스테이지에서 정한 횟수만큼 못 깨면 멈춰 (편성을 바꿔줘야 하는 곳).\n" +
            "※ 녹화 모드로 쓸 땐 녹화 첫 단계가 '전투개시!!' 버튼이어야 해."
        ))

        root.addView(btn("녹화 지우기") {
            RecStore.clear(this)
            refresh()
            toast("녹화를 지웠어")
        })

        // 4. 출석 자동 받기
        root.addView(header("4. 출석 자동 받기"))
        cbAttend = check(root, "매일 자동으로 냥코 켜서 출석", prefs.attendOn)
        etAttendTime = field(
            root, "시간 (24시간, 예 09:00)",
            String.format(java.util.Locale.KOREA, "%02d:%02d", prefs.attendMinute / 60, prefs.attendMinute % 60),
            false
        ).apply { inputType = InputType.TYPE_CLASS_DATETIME or InputType.TYPE_DATETIME_VARIATION_TIME }
        tvAttend = small("").also { root.addView(it) }
        root.addView(btn("지금 한 번 테스트") {
            save()
            Attendance.run(this)
        })
        root.addView(small(
            "• 정한 시간에 화면을 켜고 냥코 실행 → 타이틀 탭 → 30초 뒤 홈으로 나와.\n" +
            "• 화면 잠금이 PIN·패턴·지문이면 앱이 못 풀어. 스와이프 잠금이나 '없음'이어야 해.\n" +
            "• 몇 분 정도 늦게 실행될 수 있어. 첫날엔 보상이 실제로 들어왔는지 확인해줘."
        ))

        // 5. AI 화면 인식
        root.addView(header("5. AI 화면 인식 (실험)"))
        cbCollect = check(root, "▶ 반복 중에 학습용 화면 자동 수집", prefs.collectData)
        tvAi = small("").also { root.addView(it) }
        val aiRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        aiRow.addView(btn("데이터 내보내기 (zip)") {
            toast("내보내는 중…")
            scope.launch {
                val where = try {
                    kotlinx.coroutines.withContext(Dispatchers.IO) { Dataset.export(this@MainActivity) }
                } catch (e: Exception) {
                    "실패: ${e.message}"
                }
                toast(where)
                tvAi.text = tvAi.text.toString() + "\n📦 $where"
            }
        })
        aiRow.addView(btn("모델 불러오기 (.onnx)") {
            val i = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
            startActivityForResult(i, REQ_MODEL)
        })
        root.addView(aiRow)
        val aiRow2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        aiRow2.addView(btn("수집 데이터 지우기") {
            Dataset.clear(this); refresh(); toast("지웠어")
        })
        aiRow2.addView(btn("모델 삭제") {
            Classifier.remove(this); refresh(); toast("모델을 지웠어")
        })
        root.addView(aiRow2)
        root.addView(small(
            "① ▶ 반복을 돌리면 화면이 '스테이지 선택·출격 준비·전투·결과'로 자동 분류돼서 저장돼.\n" +
            "② 충분히 모이면 (종류별 200장 이상 권장) 내보내기 → zip을 PC로 옮겨.\n" +
            "③ PC에서 training/train.py 실행 → model.onnx 생성 → 태블릿으로 옮겨서 '모델 불러오기'.\n" +
            "④ 매크로 패널 아래에 🧠 로 AI가 판단한 지금 화면이 표시돼.\n" +
            "자세한 방법은 '자세한 사용법 (웹)'에 있어."
        ))

        // 6. 스스로 학습
        root.addView(header("6. 🧠 스스로 학습하는 전투 AI"))
        cbLearn = check(root, "전투를 AI가 직접 판단 + 결과로 전략을 스스로 개선", prefs.learnMode)
        tvLearn = TextView(this).apply {
            textSize = 13f
            setTextColor(Color.rgb(30, 30, 30))
            setBackgroundColor(Color.rgb(232, 245, 233))
            setPadding(px(12), px(10), px(12), px(10))
        }
        root.addView(tvLearn)
        root.addView(btn("학습 기록 초기화") {
            Learner(this).reset(); refresh(); toast("학습 기록을 지웠어")
        })
        root.addView(small(
            "AI가 보는 것: 슬롯 밝기(낼 수 있는지), 대포 '발사 OK!!', 전투 화면인지\n" +
            "AI가 정하는 것: 어떤 슬롯을 쓸지, 각 슬롯 출격 간격, 처음 몇 초 기다릴지, 일꾼 레벨업 횟수, 대포 타이밍\n" +
            "학습 방법: 최고 전략을 조금씩 바꿔가며 전투 → 이기면(빨리 이길수록) 높은 점수 → 더 좋은 전략으로 교체 (진화 전략)\n\n" +
            "• 자동 모드에선 녹화 필요 없음. 승리/패배 화면을 보고 결과를 기록해.\n" +
            "• 진행 모드와 같이 켜면: 깬 스테이지는 넘어가고, 막히면 그 스테이지에서 학습. 학습할 땐 '최대 도전'을 20~30으로 올려줘.\n" +
            "• 스테이지 하나에 수십 판 정도 지나면 전략이 눈에 띄게 달라져."
        ))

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
        val rec = if (prefs.autoMode) "✨ 자동 모드 — 녹화 없이 ▶만 누르면 돼"
        else if (steps.isEmpty()) "▫️ 녹화 없음 — 시작 후 ⏺로 한 판 녹화해줘"
        else "✅ 녹화됨: ${steps.size}단계 (전투 ${steps.count { it.battle }}번, 전투 중 누른 곳 ${steps.sumOf { it.points.size }}개)"
        tvReg.text = rec + if (MacroService.running) "\n🟢 실행 중 — 냥코로 돌아가서 떠있는 버튼을 써" else ""
        val game = Attendance.findGame(this)
        tvAttend.text = "예약: ${Attendance.nextText(this)}" +
            (if (game == null) "  ⚠ 냥코가 설치돼 있지 않음" else "") +
            (if (prefs.lastAttend.isNotEmpty()) "\n마지막: ${prefs.lastAttend}" else "")
        val c = Dataset.counts(this)
        tvAi.text = "수집: " + Dataset.CLASSES.joinToString("  ") { "${Dataset.NAMES[it]} ${c[it]}" } +
            "\n모델: " + if (Classifier.has(this)) "✅ 불러옴" else "없음"
        tvLearn.text = Learner(this).summary()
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
        prefs.progressMode = cbProgress.isChecked
        prefs.autoMode = cbAuto.isChecked
        prefs.stopOnLoseAuto = cbLoseStop.isChecked
        prefs.learnMode = cbLearn.isChecked
        prefs.maxTries = (etTries.text.toString().toIntOrNull() ?: 3).coerceIn(1, 99)
        prefs.collectData = cbCollect.isChecked
        val t = etAttendTime.text.toString().trim().split(":", ".", " ").mapNotNull { it.toIntOrNull() }
        if (t.isNotEmpty()) {
            val h = t[0].coerceIn(0, 23)
            val m = t.getOrElse(1) { 0 }.coerceIn(0, 59)
            prefs.attendMinute = h * 60 + m
        }
        prefs.attendOn = cbAttend.isChecked
        Attendance.schedule(this)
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
        if (requestCode == REQ_MODEL) {
            val uri = data?.data
            if (resultCode == RESULT_OK && uri != null) {
                val ok = try { Classifier.import(this, uri) } catch (e: Exception) { false }
                toast(if (ok) "모델 불러옴! 매크로를 다시 시작하면 적용돼" else "이 파일은 모델로 못 읽었어 (.onnx 맞아?)")
                refresh()
            }
            return
        }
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
        private const val REQ_MODEL = 1002
    }
}
