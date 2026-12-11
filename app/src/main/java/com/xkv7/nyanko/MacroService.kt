package com.xkv7.nyanko

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Point
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.opencv.android.OpenCVLoader
import kotlin.math.hypot
import kotlin.random.Random

/**
 * 떠있는 패널 + 화면 캡처 + 녹화기 + 재생 엔진.
 */
class MacroService : Service() {

    companion object {
        const val EXTRA_CODE = "code"
        const val EXTRA_DATA = "data"
        @Volatile
        var running = false
    }

    private lateinit var wm: WindowManager
    private lateinit var prefs: Prefs
    private var capture: Capture? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var job: Job? = null

    private var panel: View? = null
    private var statusView: TextView? = null
    private var runView: TextView? = null
    private var aiView: TextView? = null
    private var fullView: View? = null
    private val dp by lazy { resources.displayMetrics.density }

    // 녹화 상태
    private val recSteps = ArrayList<RecStep>()
    private val recPatches = ArrayList<Bitmap?>()
    private var recBattle: MutableList<Point>? = null
    private val recMutex = Mutex()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this)
        OpenCVLoader.initLocal()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        prefs = Prefs(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForegroundCompat()
        if (capture == null) {
            val code = intent?.getIntExtra(EXTRA_CODE, 0) ?: 0
            val data: Intent? = if (Build.VERSION.SDK_INT >= 33) {
                intent?.getParcelableExtra(EXTRA_DATA, Intent::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent?.getParcelableExtra(EXTRA_DATA)
            }
            if (data == null) {
                stopAll(); return START_NOT_STICKY
            }
            val mpm = getSystemService(MediaProjectionManager::class.java)
            val projection = try {
                mpm.getMediaProjection(code, data)
            } catch (e: Exception) {
                null
            }
            if (projection == null) {
                toast("화면 캡처 권한을 못 받았어")
                stopAll(); return START_NOT_STICKY
            }
            try {
                capture = Capture(this, projection) { scope.launch { stopAll() } }.also { it.start() }
            } catch (e: Exception) {
                toast("화면 캡처 시작 실패: ${e.message}")
                stopAll(); return START_NOT_STICKY
            }
            showPanel()
            running = true
        }
        return START_NOT_STICKY
    }

    private fun startForegroundCompat() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("macro", "냥코 매크로", NotificationManager.IMPORTANCE_LOW))
        val n = Notification.Builder(this, "macro")
            .setContentTitle("냥코 매크로 실행 중")
            .setContentText("떠있는 ✕ 버튼으로 종료")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(1, n)
        }
    }

    override fun onDestroy() {
        cleanup()
        scope.cancel()
        super.onDestroy()
    }

    private fun cleanup() {
        job?.cancel()
        job = null
        closeFull()
        panel?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        panel = null
        val c = capture
        capture = null
        c?.release()
        running = false
    }

    private fun stopAll() {
        cleanup()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    // ───────────── UI 공용 ─────────────

    private fun toast(s: String) {
        scope.launch { Toast.makeText(this@MacroService, s, Toast.LENGTH_SHORT).show() }
    }

    private fun px(v: Int) = (v * dp).toInt()

    private fun overlayLp(w: Int, h: Int, flags: Int) = WindowManager.LayoutParams(
        w, h, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, flags, PixelFormat.TRANSLUCENT
    )

    private fun fullLp() = overlayLp(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
    ).apply {
        if (Build.VERSION.SDK_INT >= 28) {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
    }

    /** 화면 크기에 맞춘 패널 버튼 크기 (태블릿 50dp, 폰 42dp) */
    private val btnDp by lazy { if (resources.configuration.smallestScreenWidthDp >= 600) 50 else 42 }

    private fun icon(text: String, accent: Boolean = false, onClick: () -> Unit) = TextView(this).apply {
        this.text = text
        textSize = if (btnDp >= 50) 19f else 16f
        gravity = Gravity.CENTER
        setTextColor(Color.WHITE)
        background = android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x55FFFFFF),
            GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (accent) Theme.PRIMARY else Theme.PANEL_BTN)
            }, null
        )
        layoutParams = LinearLayout.LayoutParams(px(btnDp - 6), px(btnDp - 6)).apply {
            setMargins(px(3), px(3), px(3), px(3))
        }
        setOnClickListener { onClick() }
    }

    private fun chip(text: String, color: Int = 0xFF3A322B.toInt(), onClick: () -> Unit) = TextView(this).apply {
        this.text = text
        textSize = if (btnDp >= 50) 14f else 12f
        setTextColor(Color.WHITE)
        setPadding(px(12), px(9), px(12), px(9))
        background = GradientDrawable().apply { setColor(color); cornerRadius = 14 * dp }
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { setMargins(px(3), px(3), px(3), px(3)) }
        setOnClickListener { onClick() }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun dragHandle(onMove: (Float, Float) -> Unit) = TextView(this).apply {
        text = "⠿"
        textSize = 18f
        gravity = Gravity.CENTER
        setTextColor(0xFFAAAAAA.toInt())
        setPadding(px(10), 0, px(10), 0)
        var sx = 0f
        var sy = 0f
        setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { sx = e.rawX; sy = e.rawY }
                MotionEvent.ACTION_MOVE -> {
                    onMove(e.rawX - sx, e.rawY - sy)
                    sx = e.rawX; sy = e.rawY
                }
            }
            true
        }
    }

    // ───────────── 떠있는 패널 ─────────────

    private fun showPanel() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = GradientDrawable().apply {
                setColor(Theme.PANEL); cornerRadius = 22 * dp
                setStroke(px(1), 0x33FFB347)
            }
            elevation = 8 * dp
            setPadding(px(3), px(2), px(3), px(8))
        }
        val lp = overlayLp(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        ).apply { gravity = Gravity.TOP or Gravity.START; x = 0; y = px(60) }

        root.addView(dragHandle { dx, dy ->
            lp.x += dx.toInt(); lp.y += dy.toInt(); wm.updateViewLayout(root, lp)
        }.apply { layoutParams = LinearLayout.LayoutParams(px(btnDp), px(24)) })
        runView = icon("▶", accent = true) { toggleRun() }
        root.addView(runView)
        root.addView(icon("⏺") { startRecording() })
        root.addView(icon("⚙") { openApp() })
        root.addView(icon("✕") { stopAll() })
        statusView = TextView(this).apply {
            text = if (prefs.autoMode) "준비됨\n✨자동" else "준비됨\n⏺녹화"
            textSize = 10f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(px(btnDp + 12), ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = px(4) }
        }
        root.addView(statusView)
        aiView = TextView(this).apply {
            text = if (Classifier.has(this@MacroService)) "🧠 대기" else ""
            textSize = 9f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(129, 212, 250))
            layoutParams = LinearLayout.LayoutParams(px(btnDp + 12), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        root.addView(aiView)
        wm.addView(root, lp)
        panel = root
    }

    private fun openApp() {
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private suspend fun status(s: String) = withContext(Dispatchers.Main) { statusView?.text = s }
    private suspend fun aiStatus(s: String) = withContext(Dispatchers.Main) { aiView?.text = s }

    private fun closeFull() {
        fullView?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        fullView = null
        panel?.visibility = View.VISIBLE
    }

    // ───────────── ⏺ 녹화 ─────────────

    @SuppressLint("ClickableViewAccessibility")
    private fun startRecording() {
        if (job?.isActive == true) {
            toast("⏸ 정지한 뒤에 해줘"); return
        }
        val cap = capture ?: return
        if (TapService.instance == null) {
            toast("접근성 권한(냥코 매크로)을 켜줘"); return
        }
        closeFull()
        recSteps.clear()
        recPatches.clear()
        recBattle = null

        val root = FrameLayout(this)
        val lp = fullLp()

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply {
                setColor(Theme.PANEL); cornerRadius = 18 * dp
                setStroke(px(1), 0x33FFB347)
            }
            setPadding(px(4), px(3), px(6), px(3))
        }
        val info = TextView(this).apply {
            textSize = 13f
            setTextColor(Color.rgb(255, 213, 79))
            setPadding(px(6), 0, px(6), 0)
        }
        val btnBattle = chip("⚔ 전투 시작", Theme.RED) {}
        val upd: () -> Unit = {
            val b = recBattle
            info.text = if (b != null) "⚔ 전투 녹화 · 누른 곳 ${b.size}개" else "⏺ 녹화 중 · ${recSteps.size}단계"
            btnBattle.text = if (b != null) "⚔ 전투 끝" else "⚔ 전투 시작"
        }
        btnBattle.setOnClickListener {
            if (recBattle == null) recBattle = ArrayList() else finishBattle()
            upd()
        }
        val barLp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.CENTER_HORIZONTAL
        ).apply { topMargin = px(8) }

        bar.addView(dragHandle { dx, dy ->
            (bar.parent as? View)?.let { it.translationX += dx; it.translationY += dy }
        })
        bar.addView(info)
        bar.addView(btnBattle)
        bar.addView(chip("↩") {
            val b = recBattle
            if (b != null) {
                if (b.isNotEmpty()) b.removeAt(b.size - 1)
            } else if (recSteps.isNotEmpty()) {
                recSteps.removeAt(recSteps.size - 1)
                recPatches.removeAt(recPatches.size - 1)
            }
            upd()
        })
        bar.addView(chip("■ 저장", Theme.GREEN) {
            finishBattle()
            if (recSteps.none { !it.battle }) {
                toast("버튼을 하나 이상 눌러서 녹화해줘")
                upd()
            } else {
                RecStore.save(this, recSteps, recPatches)
                val battles = recSteps.count { it.battle }
                toast("저장! ${recSteps.size}단계" + if (battles == 0) " (⚔ 전투 표시 없음)" else "")
                val cnt = recSteps.size
                scope.launch { status("준비됨\n${cnt}단계") }
                closeFull()
            }
        })
        bar.addView(chip("✕") { closeFull() })
        // 좁은 화면에선 가로 스크롤
        val barScroll = android.widget.HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(bar)
        }
        root.addView(barScroll, barLp)

        // 화면 아무 데나 탭 → 기록 후 게임에 그대로 전달
        var downX = 0f
        var downY = 0f
        root.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { downX = e.rawX; downY = e.rawY }
                MotionEvent.ACTION_UP -> {
                    val x = e.rawX
                    val y = e.rawY
                    if (hypot(x - downX, y - downY) < 30 * dp) {
                        scope.launch { recordTap(root, lp, x, y, upd) }
                    }
                }
            }
            true
        }

        upd()
        scope.launch(Dispatchers.Default) { cap.grab() }
        panel?.visibility = View.GONE
        wm.addView(root, lp)
        fullView = root
        toast("평소처럼 한 판 해줘. 전투 들어가면 ⚔ 전투 시작!")
    }

    private fun finishBattle() {
        recBattle?.let {
            recSteps.add(RecStep(true, points = it.toList()))
            recPatches.add(null)
        }
        recBattle = null
    }

    private suspend fun recordTap(root: View, lp: WindowManager.LayoutParams, x: Float, y: Float, upd: () -> Unit) {
        recMutex.withLock {
            val cap = capture ?: return@withLock
            val b = recBattle
            if (b != null) {
                val p = Point(x.toInt(), y.toInt())
                if (b.none { hypot((it.x - p.x).toFloat(), (it.y - p.y).toFloat()) < 36 * dp }) b.add(p)
            } else {
                val res = withContext(Dispatchers.Default) {
                    cap.grab()
                    val w = cap.width
                    val h = cap.height
                    val side = (maxOf(w, h) * 0.07).toInt().coerceAtMost(minOf(w, h))
                    val l = (x.toInt() - side / 2).coerceIn(0, w - side)
                    val t = (y.toInt() - side / 2).coerceIn(0, h - side)
                    val r = Rect(l, t, l + side, t + side)
                    Pair(r, cap.crop(r))
                }
                val r = res.first
                val bmp = res.second
                if (bmp != null) {
                    recSteps.add(RecStep(false, r, x.toInt() - r.centerX(), y.toInt() - r.centerY()))
                    recPatches.add(bmp)
                }
            }
            upd()
            passTap(root, lp, x, y)
        }
    }

    /** 녹화 화면을 잠깐 통과 가능하게 만들고 게임에 탭 전달 */
    private suspend fun passTap(root: View, lp: WindowManager.LayoutParams, x: Float, y: Float) {
        if (fullView !== root) return
        lp.flags = lp.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        try {
            wm.updateViewLayout(root, lp)
        } catch (_: Exception) {
            return
        }
        delay(80)
        TapService.instance?.tap(x, y)
        delay(60)
        lp.flags = lp.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        if (fullView === root) {
            try { wm.updateViewLayout(root, lp) } catch (_: Exception) {}
        }
    }

    // ───────────── ▶ 재생 ─────────────

    private fun toggleRun() {
        if (job?.isActive == true) {
            job?.cancel()
            return
        }
        if (TapService.instance == null) {
            toast("접근성 권한(냥코 매크로)을 켜줘"); return
        }
        val auto = prefs.autoMode
        if (!auto && RecStore.load(this).isEmpty()) {
            toast("⏺로 한 판 녹화부터 해줘 (또는 ⚙에서 자동 모드 켜기)"); return
        }
        runView?.text = "⏸"
        scope.launch { status(if (auto) "✨ 자동 모드\n시작" else "⏺ 녹화 재생\n시작") }
        job = scope.launch(Dispatchers.Default) {
            val matcher = Matcher()
            try {
                val cap = capture
                val tapper = TapService.instance
                if (auto && cap != null && tapper != null) {
                    AutoEngine(
                        this@MacroService, cap, tapper, matcher, prefs,
                        { status(it) }, { aiStatus(it) }
                    ).run()
                } else {
                    engine(matcher)
                }
            } catch (e: CancellationException) {
                withContext(NonCancellable) { status("정지됨") }
            } catch (e: Exception) {
                withContext(NonCancellable) { status("오류\n${e.message?.take(30)}") }
            } finally {
                matcher.release()
                withContext(NonCancellable + Dispatchers.Main) { runView?.text = "▶" }
            }
        }
    }

    /**
     * 녹화 재생.
     * - 일반 단계: 지금 단계부터 순서대로 화면에 보이는 녹화 이미지를 찾아서 탭 (팝업 등으로 건너뛰어도 따라감)
     * - 전투 단계: 다음 단계 이미지가 보일 때까지 전투 중 누른 곳들을 연타
     */
    private suspend fun engine(matcher: Matcher) {
        val cap = capture ?: return
        val tapper = TapService.instance ?: return
        val steps = RecStore.load(this)
        val n = steps.size
        if (n == 0) return
        val thr = prefs.threshold.toDouble()
        val repeat = prefs.repeat
        val iv = (prefs.tapInterval * 1000).toLong().coerceAtLeast(100)
        val timeout = prefs.battleTimeout * 1000L
        val tapEmpty = prefs.tapEmpty

        // ── 진행 모드: 가운데 스테이지에 CLEAR! 있으면 다음 스테이지로 ──
        val progress = prefs.progressMode
        val maxTries = prefs.maxTries.coerceAtLeast(1)
        val clearFile = java.io.File(filesDir, "clear.png")
        if (progress && !clearFile.exists()) {
            assets.open("clear.png").use { input -> clearFile.outputStream().use { input.copyTo(it) } }
        }
        var stageTries = 0      // 지금 (안 깬) 스테이지에 전투개시 누른 횟수
        var moveTries = 0       // 다음 스테이지로 넘기려고 시도한 횟수
        var newClears = 0       // 진행 모드로 새로 깬 스테이지 수
        // 기준 화면 1920x1200 좌표 → 지금 화면 좌표
        fun rx(x: Int) = x * cap.width / 1920f
        fun ry(y: Int) = y * cap.height / 1200f
        fun centerCleared(): Boolean {
            val r = Rect(rx(719).toInt(), ry(116).toInt(), rx(827).toInt(), ry(149).toInt())
            return matcher.find(cap, clearFile, r, 0.7, tplScale = cap.height / 1200.0, roiOnly = true) != null
        }

        // ── AI: 학습 데이터 자동 수집 + 화면 분류 표시 ──
        val collect = prefs.collectData
        val firstBattle = steps.indexOfFirst { it.battle }
        fun labelOf(i: Int) = when {
            i == 0 -> "stage_select"
            firstBattle < 0 -> "other"
            i < firstBattle -> "prebattle"
            else -> "result"
        }
        fun keep(label: String) {
            if (collect) Dataset.save(this@MacroService, label) { cap.smallBitmap() }
        }
        val ai = Classifier.load(this@MacroService)
        var aiAt = 0L
        suspend fun aiTick() {
            if (ai == null) return
            val t = SystemClock.uptimeMillis()
            if (t < aiAt) return
            aiAt = t + 1500
            val r = ai.classify(cap) ?: return
            aiStatus("🧠 ${Dataset.NAMES[r.label]}\n${(r.prob * 100).toInt()}%")
        }

        var idx = 0
        var done = 0
        var lastAct = SystemClock.uptimeMillis()
        var afterBattle = false
        var battleEndAt = 0L

        suspend fun tap(x: Float, y: Float) {
            tapper.tap(x + Random.nextInt(-3, 4), y + Random.nextInt(-3, 4))
        }
        fun find(i: Int): Matcher.Hit? {
            val s = steps[i]
            if (s.battle) return null
            return matcher.find(cap, RecStore.tplFile(this, i), s.rect, thr)
        }
        fun order(from: Int) = (0 until n).map { (from + it) % n }

        // ── 🧠 학습 모드: 화면을 읽고 AI 전략으로 전투 → 결과로 전략을 스스로 개선 ──
        val learner = if (prefs.learnMode && firstBattle >= 0) Learner(this@MacroService) else null
        fun asset(name: String) = java.io.File(filesDir, name).also { f ->
            if (!f.exists()) assets.open(name).use { i -> f.outputStream().use { i.copyTo(it) } }
        }
        val levelFile = asset("battle_level.png")
        val cannonFile = asset("cannon_ok.png")
        // 기준 화면(1920x1200) 슬롯 중심
        val slotX = intArrayOf(461, 705, 949, 1192, 1436)
        val slotY = intArrayOf(922, 1100)
        val maxBright = FloatArray(11) // 0~9 슬롯, 10 일꾼 — 지금까지 본 가장 밝은 값 (= 준비된 상태)
        var pending = false
        var pendingSec = 0
        fun brightness(x0: Int, y0: Int, x1: Int, y1: Int): Float {
            val g = cap.gray
            val sc = cap.scale
            val r = org.opencv.core.Rect(
                (rx(x0) * sc).toInt(), (ry(y0) * sc).toInt(),
                ((rx(x1) - rx(x0)) * sc).toInt().coerceAtLeast(1), ((ry(y1) - ry(y0)) * sc).toInt().coerceAtLeast(1)
            )
            if (g.empty() || r.x + r.width > g.cols() || r.y + r.height > g.rows()) return 0f
            val sub = g.submat(r)
            val m = org.opencv.core.Core.mean(sub).`val`[0].toFloat()
            sub.release()
            return m
        }
        // 못 내는 슬롯은 약 0.6배로 어두워짐 → 최대 밝기의 0.8배 이상이면 준비됨
        fun isReady(k: Int, b: Float): Boolean {
            if (b > maxBright[k]) maxBright[k] = b
            return b >= maxBright[k] * 0.8f
        }
        fun slotReady(i: Int): Boolean {
            val c = slotX[i % 5]
            val y0 = if (i < 5) 853 else 1030
            return isReady(i, brightness(c - 93, y0, c + 93, y0 + 85))
        }
        fun workerReady() = isReady(10, brightness(0, 1010, 260, 1140))
        fun refRect(x0: Int, y0: Int, x1: Int, y1: Int) =
            Rect(rx(x0).toInt(), ry(y0).toInt(), rx(x1).toInt(), ry(y1).toInt())
        fun inBattleUi() =
            matcher.find(cap, levelFile, refRect(6, 955, 132, 1008), 0.7, cap.height / 1200.0, true) != null
        fun cannonOk() =
            matcher.find(cap, cannonFile, refRect(1678, 1108, 1912, 1172), 0.7, cap.height / 1200.0, true) != null
        suspend fun resolve(result: String) {
            val l = learner ?: return
            if (!pending) return
            pending = false
            l.report(result, pendingSec)
            val mark = when (result) { "win" -> "🟢 승리"; "timeout" -> "🟡 시간초과"; else -> "🔴 패배" }
            status("🧠 G${l.gen} $mark\n최근승률 ${(l.recentWinRate() * 100).toInt()}%")
        }

        // 🚨 뽑기 화면 안전장치 (어떤 모드든 뽑기 화면이 보이면 뒤로 가고 정지)
        val gachaFiles = listOf("gacha_a.png", "gacha_b.png").map { n ->
            java.io.File(filesDir, "builtin_$n").also { f ->
                if (!f.exists()) assets.open(n).use { i -> f.outputStream().use { o -> i.copyTo(o) } }
            }
        }
        var gachaAt = 0L
        val safety = Safety(tapper, packageName)

        status("시작!")
        while (currentCoroutineContext().isActive) {
            if (!cap.grab()) {
                delay(100); continue
            }
            safety.check()?.let { reason -> status("🚨 $reason\n정지"); return }
            val gNow = SystemClock.uptimeMillis()
            if (gNow >= gachaAt) {
                gachaAt = gNow + 500
                val full = Rect(0, 0, cap.width, cap.height)
                if (gachaFiles.any { matcher.find(cap, it, full, 0.8, cap.height / 1080.0) != null }) {
                    tapper.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
                    status("🚨 뽑기 화면 감지\n뒤로 가고 정지"); return
                }
            }
            val step = steps[idx]

            // ── 🧠 AI 전투 (학습 모드) ──
            if (step.battle && learner != null) {
                val g = learner.next()
                status("🧠 G${learner.gen + 1} 전투 중\n최근승률 ${(learner.recentWinRate() * 100).toInt()}%")
                val start = SystemClock.uptimeMillis()
                val lastT = LongArray(10)
                var lastW = 0L
                var workerUps = 0
                var okSince = 0L
                var miss = 0
                var sawUi = false
                var next = -1
                var checkAt = 0L
                var ended = "timeout"
                while (currentCoroutineContext().isActive) {
                    val now = SystemClock.uptimeMillis()
                    if (now - start > timeout) break
                    cap.grab()
                    val ui = inBattleUi()
                    if (ui) {
                        sawUi = true; miss = 0
                    } else if (sawUi || now - start > 8000) {
                        miss++
                        if (miss >= 6) { ended = "end"; break } // 전투 화면이 사라짐 = 전투 끝
                    }
                    if (now >= checkAt) {
                        next = order(idx + 1).firstOrNull { find(it) != null } ?: -1
                        if (next >= 0) { ended = "end"; break }
                        if (now - start > 3000) keep("battle")
                        aiTick()
                        checkAt = now + 400
                    }
                    if (!ui) { delay(150); continue }
                    val tSec = (now - start) / 1000f
                    for (i in 0 until 10) {
                        if (!g.on[i] || tSec < g.start[i]) continue
                        if (now - lastT[i] < (g.gap[i] * 1000).toLong()) continue
                        if (!slotReady(i)) continue
                        tap(rx(slotX[i % 5]), ry(slotY[i / 5]))
                        lastT[i] = now
                    }
                    if (workerUps < g.workerMax && now - lastW > 1500 && workerReady()) {
                        tap(rx(130), ry(1100)); workerUps++; lastW = now
                    }
                    if (g.cannonDelay >= 0f) {
                        if (cannonOk()) {
                            if (okSince == 0L) okSince = now
                            if (now - okSince >= (g.cannonDelay * 1000).toLong()) {
                                tap(rx(1790), ry(1110)); okSince = 0L
                            }
                        } else okSince = 0L
                    }
                    delay(120)
                }
                val sec = ((SystemClock.uptimeMillis() - start) / 1000).toInt()
                done++
                afterBattle = true
                battleEndAt = SystemClock.uptimeMillis()
                lastAct = SystemClock.uptimeMillis()
                pending = true
                pendingSec = sec
                when {
                    ended == "timeout" -> resolve("timeout")
                    next > 0 -> resolve("win") // 이긴 뒤 녹화한 결과창이 바로 보임
                    // 그 외는 다음 화면을 보고 판정
                }
                idx = if (next >= 0) next else (idx + 1) % n
                continue
            }

            // ── 전투 ──
            if (step.battle) {
                status("⚔ ${done + 1}회차")
                val start = SystemClock.uptimeMillis()
                val last = LongArray(step.points.size)
                var next = -1
                var checkAt = 0L
                while (currentCoroutineContext().isActive) {
                    val now = SystemClock.uptimeMillis()
                    if (now - start > timeout) break
                    if (now >= checkAt) {
                        cap.grab()
                        next = order(idx + 1).firstOrNull { find(it) != null } ?: -1
                        if (next >= 0) break
                        if (now - start > 3000) keep("battle")
                        aiTick()
                        checkAt = now + 300
                    }
                    for (i in step.points.indices) {
                        if (now - last[i] >= iv) {
                            val p = step.points[i]
                            tap(p.x.toFloat(), p.y.toFloat())
                            last[i] = now
                        }
                    }
                    delay(60)
                }
                done++
                afterBattle = true
                battleEndAt = SystemClock.uptimeMillis()
                lastAct = SystemClock.uptimeMillis()
                status("${done}회 완료" + if (repeat > 0) "\n/ $repeat" else "")
                idx = if (next >= 0) next else (idx + 1) % n
                continue
            }

            // ── 일반 단계 ──
            aiTick()
            val now = SystemClock.uptimeMillis()
            var found = -1
            var hit: Matcher.Hit? = null
            // 방금 누른 화면이 아직 남아있을 수 있으니, 이전 단계로 되돌아가는 건 4초 지난 뒤에만
            val allowBack = now - lastAct > 4000
            for (i in order(idx)) {
                if (i < idx && !allowBack) continue
                val h = find(i) ?: continue
                found = i
                hit = h
                break
            }
            if (found >= 0 && hit != null) {
                if (found == 0 && repeat > 0 && done >= repeat) {
                    status("✅ ${done}회 끝"); return
                }
                // 학습 모드: 전투 뒤 어떤 화면이 나왔는지로 승패 판정
                if (pending) {
                    val r = when {
                        found > firstBattle -> "win"              // 이긴 뒤 녹화한 결과창
                        found == 0 && progress && centerCleared() -> "win"
                        else -> "lose"
                    }
                    resolve(r)
                }
                if (found == 0 && progress) {
                    if (centerCleared()) {
                        if (stageTries > 0) {
                            newClears++
                            learner?.newStage()
                        }
                        stageTries = 0
                        moveTries++
                        if (moveTries > 4) {
                            status("🏁 다음 스테이지 없음\n(새로 ${newClears}개 깸)"); return
                        }
                        // 1~2번째: 오른쪽 스테이지 카드, 3~4번째: 파란 화살표
                        if (moveTries <= 2) tap(rx(1425), ry(185)) else tap(rx(1780), ry(200))
                        status("➡ 다음 스테이지\n(새로 ${newClears}개 깸)")
                        lastAct = now
                        delay(1500)
                        continue
                    }
                    moveTries = 0
                    if (stageTries >= maxTries) {
                        status("❌ ${maxTries}번 실패\n여기서 막힘"); return
                    }
                    stageTries++
                }
                keep(labelOf(found))
                val s = steps[found]
                tap(hit.x + s.dx, hit.y + s.dy)
                if (found == 0) afterBattle = false
                idx = (found + 1) % n
                lastAct = now
                delay(900)
                continue
            }
            // 🔒 전투 끝난 뒤 20초 안에서만 (기지·뽑기 화면에서 누르는 것 방지)
            if (afterBattle && tapEmpty && now - lastAct > 2500 && now - battleEndAt < 20_000) {
                tap(cap.width / 2f, cap.height / 2f)
                lastAct = now
            }
            if (now - lastAct > 60_000) {
                status("1분간 화면\n인식 실패"); return
            }
            delay(250)
        }
    }
}
