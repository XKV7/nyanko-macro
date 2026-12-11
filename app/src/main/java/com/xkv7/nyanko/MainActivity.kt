package com.xkv7.nyanko

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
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
import android.view.View
import android.view.ViewGroup
import android.widget.CompoundButton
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
    private lateinit var etRepeat: EditText
    private lateinit var etInterval: EditText
    private lateinit var etThr: EditText
    private lateinit var etTimeout: EditText
    private lateinit var cbEmpty: CompoundButton
    private lateinit var cbResolve: CompoundButton
    private lateinit var tvResolve: TextView
    private lateinit var cbAuto: CompoundButton
    private lateinit var cbLoseStop: CompoundButton
    private lateinit var cbProgress: CompoundButton
    private lateinit var etTries: EditText
    private lateinit var tvUpdate: TextView
    private lateinit var cbAttend: CompoundButton
    private lateinit var etAttendTime: EditText
    private lateinit var tvAttend: TextView
    private lateinit var cbCollect: CompoundButton
    private lateinit var tvAi: TextView
    private lateinit var cbLearn: CompoundButton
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
        window.statusBarColor = Theme.HERO_TOP
        window.navigationBarColor = Theme.BG
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
        buildUi()

        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 2)
        }
    }

    /** 화면 회전·크기 변경 → 입력값 저장 후 레이아웃 다시 그리기 */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (built) save()
        val upd = if (built) tvUpdate.text else null
        buildUi()
        if (upd != null) tvUpdate.text = upd
        refresh()
    }

    private var built = false

    private fun buildUi() {
        val ui = Ui(this)
        this.ui = ui
        val widthDp = resources.configuration.screenWidthDp
        val twoCol = widthDp >= 840
        val pad = if (widthDp >= 600) 24 else 14
        val gap = if (widthDp >= 600) 16 else 12

        val page = ui.column(pad, pad).apply { setBackgroundColor(Theme.BG) }

        // ── 히어로 (상단 주황 카드) ──
        page.addView(hero(ui), ui.lp(bottom = gap))

        CrashLog.read(this)?.let { log ->
            val c = ui.card("⚠️", "지난번에 오류로 꺼졌어", "이 카드를 캡처해서 보내줘 (길게 눌러 복사 가능)")
            c.addView(ui.infoBox(log, Theme.RED_SOFT, Theme.RED).apply { textSize = 11f; setTextIsSelectable(true) })
            c.addView(ui.button("오류 기록 지우기") { CrashLog.clear(this); recreate() }, ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, top = 10))
            page.addView(c, ui.lp(bottom = gap))
        }

        val left = ui.column()
        val right = ui.column()
        left.addView(permCard(ui), ui.lp(bottom = gap))
        left.addView(modeCard(ui), ui.lp(bottom = gap))
        left.addView(learnCard(ui), ui.lp(bottom = gap))
        right.addView(settingsCard(ui), ui.lp(bottom = gap))
        right.addView(attendCard(ui), ui.lp(bottom = gap))
        right.addView(aiCard(ui), ui.lp(bottom = gap))
        right.addView(helpCard(ui), ui.lp(bottom = gap))

        if (twoCol) {
            val cols = ui.row().apply { gravity = Gravity.TOP }
            cols.addView(left, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = ui.px(gap / 2) })
            cols.addView(right, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = ui.px(gap / 2) })
            page.addView(cols)
        } else {
            page.addView(left)
            page.addView(right)
        }
        page.addView(ui.text("Made with ❤ by XKV7 · github.com/XKV7/nyanko-macro", 11f, Theme.MUTED).apply {
            gravity = Gravity.CENTER
        }, ui.lp(top = 4, bottom = 8))

        setContentView(ScrollView(this).apply {
            setBackgroundColor(Theme.BG)
            isFillViewport = true
            addView(page)
        })
        built = true
    }

    private lateinit var ui: Ui
    private lateinit var chipAcc: TextView
    private lateinit var chipOvl: TextView
    private lateinit var tvStatus: TextView

    private fun hero(ui: Ui): View {
        val h = ui.column(22, 20).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR, intArrayOf(Theme.HERO_TOP, Theme.HERO_BOTTOM)
            ).apply { cornerRadius = ui.pxf(24f) }
            elevation = ui.pxf(4f)
        }
        val top = ui.row()
        val titles = ui.column()
        titles.addView(ui.text("🐱 냥코 매크로", 26f, Color.WHITE, true))
        tvUpdate = ui.text("버전 #${Updater.currentBuild(this)} · 업데이트 확인 중…", 12f, Color.parseColor("#FFF3D6"))
        tvUpdate.setOnClickListener { pendingUpdate?.let { runUpdate(it) } }
        titles.addView(tvUpdate)
        top.addView(titles, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        h.addView(top)

        val wide = resources.configuration.screenWidthDp >= 600
        val actions = if (wide) ui.row() else ui.column()
        val startBtn = TextView(this).apply {
            text = "▶  매크로 시작"
            textSize = 19f
            gravity = Gravity.CENTER
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(Theme.PRIMARY_DARK)
            background = ui.ripple(ui.round(Color.WHITE, 30f), 0x33FF8A00)
            elevation = ui.pxf(3f)
            isClickable = true
            setOnClickListener { start() }
        }
        tvStatus = ui.text("", 13f, Color.WHITE).apply {
            background = ui.round(0x33FFFFFF, 14f)
            setPadding(ui.px(14), ui.px(10), ui.px(14), ui.px(10))
        }
        if (wide) {
            actions.addView(startBtn, LinearLayout.LayoutParams(ui.px(260), ui.px(58)))
            actions.addView(tvStatus, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = ui.px(16) })
        } else {
            actions.addView(startBtn, ui.lp(h = ui.px(56)))
            actions.addView(tvStatus, ui.lp(top = 10))
        }
        h.addView(actions, ui.lp(top = 16))
        return h
    }

    private fun permCard(ui: Ui): View {
        val c = ui.card("🔑", "권한", "처음 한 번만 켜면 돼")
        fun permRow(name: String, chip: TextView, action: () -> Unit) {
            val r = ui.row().apply { setPadding(0, ui.px(6), 0, ui.px(6)) }
            r.addView(ui.text(name, 15f, Theme.TEXT, true), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            r.addView(chip)
            r.addView(ui.button("열기") { action() }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = ui.px(10) })
            c.addView(r)
        }
        chipAcc = ui.chip("꺼짐", false)
        chipOvl = ui.chip("꺼짐", false)
        permRow("접근성 (자동 탭)", chipAcc) { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        permRow("다른 앱 위에 표시", chipOvl) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        val hint = ui.row().apply { setPadding(0, ui.px(8), 0, 0) }
        hint.addView(ui.text("접근성이 회색으로 막혀 있으면 → 오른쪽 위 ⋮ → '제한된 설정 허용'", 12f, Theme.MUTED),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        hint.addView(ui.button("앱 정보") {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = ui.px(10) })
        c.addView(hint)
        return c
    }

    private fun modeCard(ui: Ui): View {
        val c = ui.card("🎮", "모드", "켜고 끄면 다음 ▶부터 적용")
        cbAuto = ui.switchRow(c, "✨ 자동 모드 (냥코 전용)", "켜면: 녹화 없이 화면을 알아서 인식 · 끄면: ⏺로 녹화한 그대로 재생 (기본)", prefs.autoMode)
        cbProgress = ui.switchRow(c, "🚀 진행 모드", "CLEAR! 붙은 스테이지는 넘기고 다음 스테이지로", prefs.progressMode)
        cbLearn = ui.switchRow(c, "🧠 스스로 학습", "AI가 전투하며 전략을 판마다 개선", prefs.learnMode)
        cbResolve = ui.switchRow(c, "🔎 처음 보는 화면 스스로 해결", "글자를 읽어서 확인·닫기·다음만 누름 (뽑기·구매·통조림 같은 말이 보이면 취소·아니오만)", prefs.resolveUnknown)
        tvResolve = ui.infoBox("", Theme.BLUE_SOFT)
        c.addView(tvResolve, ui.lp(top = 2, bottom = 6))
        c.addView(ui.button("배운 화면 지우기", color = Theme.RED) {
            ScreenResolver.reset(this); refresh(); toast("배운 화면을 지웠어")
        }, ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, bottom = 6))
        cbLoseStop = ui.switchRow(c, "🛑 패배하면 정지", "자동 모드에서 진행·학습 모드가 아닐 때", prefs.stopOnLoseAuto)
        cbEmpty = ui.switchRow(c, "👆 막히면 가운데 탭 (녹화 모드)", "결과창에서 버튼을 못 찾을 때 전투 후 20초 안에서만. 자동 모드는 모르는 화면을 절대 안 누름", prefs.tapEmpty)
        return c
    }

    private fun learnCard(ui: Ui): View {
        val c = ui.card("🧠", "학습 현황", "진화 전략으로 전투 전략을 스스로 개선")
        tvLearn = ui.infoBox("", Theme.GREEN_SOFT)
        c.addView(tvLearn)
        val r = ui.row().apply { setPadding(0, ui.px(10), 0, 0) }
        r.addView(ui.button("학습 기록 초기화", color = Theme.RED) {
            Learner(this).reset(); refresh(); toast("학습 기록을 지웠어")
        })
        c.addView(r)
        c.addView(ui.text(
            "보는 것: 슬롯 밝기 · 대포 발사 OK · 전투 화면\n" +
            "정하는 것: 쓸 슬롯 · 출격 간격 · 첫 대기 · 일꾼 레벨업 · 대포 타이밍\n" +
            "학습 땐 '최대 도전'을 20~30으로 올려줘.", 12f, Theme.MUTED
        ), ui.lp(top = 10))
        return c
    }

    private fun settingsCard(ui: Ui): View {
        val c = ui.card("⚙️", "세부 설정")
        etRepeat = ui.field(c, "반복 횟수 (0 = 무한)", prefs.repeat.toString(), false, "판")
        etTries = ui.field(c, "같은 스테이지 최대 도전", prefs.maxTries.toString(), false, "회")
        etTimeout = ui.field(c, "전투 제한 시간", prefs.battleTimeout.toString(), false, "초")
        etInterval = ui.field(c, "녹화 모드 연타 간격", prefs.tapInterval.toString(), true, "초")
        etThr = ui.field(c, "녹화 모드 인식 정확도", prefs.threshold.toString(), true, "")
        val r = ui.row().apply { setPadding(0, ui.px(8), 0, 0) }
        r.addView(ui.button("녹화 지우기") { RecStore.clear(this); refresh(); toast("녹화를 지웠어") })
        c.addView(r)
        return c
    }

    private fun attendCard(ui: Ui): View {
        val c = ui.card("📅", "출석 자동 받기", "정한 시간에 냥코를 켜서 접속 보상 받기")
        cbAttend = ui.switchRow(c, "매일 자동 출석", null, prefs.attendOn)
        etAttendTime = ui.field(
            c, "시간 (24시간)",
            String.format(java.util.Locale.KOREA, "%02d:%02d", prefs.attendMinute / 60, prefs.attendMinute % 60),
            false
        ).apply { inputType = InputType.TYPE_CLASS_DATETIME or InputType.TYPE_DATETIME_VARIATION_TIME }
        tvAttend = ui.infoBox("", Theme.BLUE_SOFT)
        c.addView(tvAttend, ui.lp(top = 6))
        val r = ui.row().apply { setPadding(0, ui.px(10), 0, 0) }
        r.addView(ui.button("지금 테스트") { save(); Attendance.run(this) })
        c.addView(r)
        c.addView(ui.text("화면 잠금이 PIN·패턴·지문이면 동작 안 해. 몇 분 늦게 실행될 수 있어.", 12f, Theme.MUTED), ui.lp(top = 8))
        return c
    }

    private fun aiCard(ui: Ui): View {
        val c = ui.card("🔬", "AI 화면 인식 (실험)", "직접 모은 데이터로 화면 분류 모델 학습")
        cbCollect = ui.switchRow(c, "학습용 화면 자동 수집", "▶ 실행 중 화면을 종류별로 저장", prefs.collectData)
        tvAi = ui.infoBox("")
        c.addView(tvAi, ui.lp(top = 6))
        val wrap = ui.column()
        val r1 = ui.row().apply { setPadding(0, ui.px(10), 0, 0) }
        r1.addView(ui.button("📦 데이터 내보내기", filled = true) {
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
        r1.addView(ui.button("📂 모델 불러오기") {
            val i = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
            startActivityForResult(i, REQ_MODEL)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = ui.px(8) })
        wrap.addView(r1)
        val r2 = ui.row().apply { setPadding(0, ui.px(8), 0, 0) }
        r2.addView(ui.button("수집 데이터 지우기", color = Theme.RED) { Dataset.clear(this); refresh(); toast("지웠어") })
        r2.addView(ui.button("모델 삭제", color = Theme.RED) { Classifier.remove(this); refresh(); toast("모델을 지웠어") },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = ui.px(8) })
        wrap.addView(r2)
        c.addView(wrap)
        c.addView(ui.text(
            "종류별 200장 이상 모이면 내보내기 → PC의 training 폴더에서 학습하기.bat → model.onnx 를 불러오기",
            12f, Theme.MUTED
        ), ui.lp(top = 8))
        return c
    }

    private fun helpCard(ui: Ui): View {
        val c = ui.card("📖", "사용법")
        val body = ui.text(
            "✨ 자동 모드 (기본)\n" +
            "1. 위의 ▶ 매크로 시작 → 화면 녹화 '전체 화면' 허용\n" +
            "2. 냥코를 켜서 고양이 기지나 스테이지 선택 화면에 두기 (기지면 전설의 시작까지 알아서 들어감)\n" +
            "3. 떠있는 패널의 ▶ → 전투개시 → 전투 → 승리/패배 → OK 를 알아서 반복\n\n" +
            "⏺ 녹화 모드 (자동 모드 끄면, 다른 게임용)\n" +
            "⏺ → 버튼 누르기 → [⚔ 전투 시작] → 전투 → [⚔ 전투 끝] → 결과창 → [■ 저장] → ▶\n\n" +
            "패널: ▶ 시작 · ⏸ 정지 · ⏺ 녹화 · ⚙ 설정 · ✕ 종료 (⠿ 잡고 끌면 이동)\n\n" +
            "문제 해결\n" +
            "• '1분간 아는 화면이 안 나와서 정지' → 통솔력 부족·이벤트 팝업. 직접 닫고 다시 ▶\n" +
            "• 앱이 꺼짐 → 다시 켜면 오류 카드가 떠. 캡처해서 보내줘",
            13f, Theme.TEXT
        ).apply { visibility = View.GONE }
        val toggle = ui.button("펼치기 ▾") {}
        toggle.setOnClickListener {
            val open = body.visibility != View.VISIBLE
            body.visibility = if (open) View.VISIBLE else View.GONE
            toggle.text = if (open) "접기 ▴" else "펼치기 ▾"
        }
        val r = ui.row()
        r.addView(toggle)
        r.addView(ui.button("웹에서 자세히") {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/XKV7/nyanko-macro#readme")))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = ui.px(8) })
        c.addView(r)
        c.addView(body, ui.lp(top = 10))
        return c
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
                tvUpdate.text = "📦 설치 화면에서 '업데이트'를 눌러줘 (안 뜨면 여기를 눌러 다시)"
                Updater.install(this@MainActivity, apk)
                updating = false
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
        if (!built) return
        val acc = accOn()
        val ovl = Settings.canDrawOverlays(this)
        ui.setChip(chipAcc, if (acc) "켜짐" else "꺼짐", acc)
        ui.setChip(chipOvl, if (ovl) "켜짐" else "꺼짐", ovl)
        val steps = RecStore.load(this)
        val mode = when {
            prefs.autoMode -> "✨ 자동 모드 — 녹화 없이 ▶만 누르면 돼"
            steps.isEmpty() -> "⏺ 녹화 모드 — 아직 녹화 없음"
            else -> "⏺ 녹화 모드 — ${steps.size}단계 녹화됨"
        }
        val extras = listOfNotNull(
            if (prefs.progressMode) "🚀 진행" else null,
            if (prefs.learnMode) "🧠 학습" else null,
        ).joinToString(" · ")
        val run = when {
            !acc || !ovl -> "⚠ 아래 권한부터 켜줘"
            MacroService.running -> "🟢 실행 중 — 냥코로 돌아가서 떠있는 패널을 써"
            else -> "준비 완료"
        }
        tvStatus.text = mode + (if (extras.isNotEmpty()) "\n$extras" else "") + "\n" + run
        val game = Attendance.findGame(this)
        tvAttend.text = "예약: ${Attendance.nextText(this)}" +
            (if (game == null) "\n⚠ 냥코가 설치돼 있지 않음" else "") +
            (if (prefs.lastAttend.isNotEmpty()) "\n마지막: ${prefs.lastAttend}" else "")
        val c = Dataset.counts(this)
        tvAi.text = "수집: " + Dataset.CLASSES.joinToString(" · ") { "${Dataset.NAMES[it]} ${c[it]}" } +
            "\n모델: " + if (Classifier.has(this)) "✅ 불러옴" else "없음"
        tvLearn.text = Learner(this).summary()
        val (memN, memOk) = ScreenResolver.stats(this)
        tvResolve.text = if (memN == 0) "아직 배운 화면 없음 — 처음 보는 화면을 해결할 때마다 기억해"
        else "배운 화면 ${memN}개 · 통한 횟수 ${memOk}회 (다음엔 기억한 버튼을 먼저 누름)"
    }

    private fun accOn(): Boolean {
        if (TapService.instance != null) return true
        val s = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        return s.contains("$packageName/")
    }

    private fun save() {
        if (!built) return
        prefs.repeat = etRepeat.text.toString().toIntOrNull()?.coerceAtLeast(0) ?: 0
        prefs.tapInterval = (etInterval.text.toString().toFloatOrNull() ?: 0.8f).coerceIn(0.1f, 30f)
        prefs.threshold = (etThr.text.toString().toFloatOrNull() ?: 0.78f).coerceIn(0.5f, 0.99f)
        prefs.battleTimeout = (etTimeout.text.toString().toIntOrNull() ?: 300).coerceIn(10, 3600)
        prefs.tapEmpty = cbEmpty.isChecked
        prefs.progressMode = cbProgress.isChecked
        prefs.autoMode = cbAuto.isChecked
        prefs.resolveUnknown = cbResolve.isChecked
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

    companion object {
        private const val REQ_CAPTURE = 1001
        private const val REQ_MODEL = 1002
    }
}
