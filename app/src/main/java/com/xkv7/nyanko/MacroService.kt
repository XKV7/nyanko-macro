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
import android.graphics.PointF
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
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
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
import kotlinx.coroutines.withContext
import org.opencv.android.OpenCVLoader
import java.io.FileOutputStream
import kotlin.random.Random

/**
 * 떠있는 버튼 + 화면 캡처 + 매크로 엔진.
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
    private lateinit var matcher: Matcher
    private var capture: Capture? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var job: Job? = null

    private var panel: View? = null
    private var statusView: TextView? = null
    private var runView: TextView? = null
    private var fullView: View? = null
    private val dp by lazy { resources.displayMetrics.density }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this)
        OpenCVLoader.initLocal()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        prefs = Prefs(this)
        matcher = Matcher(this, prefs)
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

    private fun icon(text: String, onClick: () -> Unit) = TextView(this).apply {
        this.text = text
        textSize = 20f
        gravity = Gravity.CENTER
        setTextColor(Color.WHITE)
        layoutParams = LinearLayout.LayoutParams(px(48), px(46))
        setOnClickListener { onClick() }
    }

    private fun chip(text: String, onClick: () -> Unit) = TextView(this).apply {
        this.text = text
        textSize = 14f
        setTextColor(Color.WHITE)
        setPadding(px(14), px(10), px(14), px(10))
        background = GradientDrawable().apply { setColor(0xFF3A3A3A.toInt()); cornerRadius = 8 * dp }
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { setMargins(px(4), px(4), px(4), px(4)) }
        setOnClickListener { onClick() }
    }

    private fun barText(text: String) = TextView(this).apply {
        this.text = text
        textSize = 14f
        setTextColor(Color.rgb(255, 213, 79))
        setPadding(px(10), 0, px(10), 0)
        gravity = Gravity.CENTER_VERTICAL
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT
        )
    }

    // ───────────── 떠있는 패널 ─────────────

    @SuppressLint("ClickableViewAccessibility")
    private fun showPanel() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = GradientDrawable().apply { setColor(0xE61E1E1E.toInt()); cornerRadius = 14 * dp }
            setPadding(px(2), px(2), px(2), px(6))
        }
        val handle = TextView(this).apply {
            text = "⠿"
            textSize = 18f
            gravity = Gravity.CENTER
            setTextColor(0xFFAAAAAA.toInt())
            layoutParams = LinearLayout.LayoutParams(px(48), px(28))
        }
        runView = icon("▶") { toggleRun() }
        statusView = TextView(this).apply {
            text = "대기"
            textSize = 10f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(px(60), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        root.addView(handle)
        root.addView(runView)
        root.addView(icon("📷") { openEditor() })
        root.addView(icon("📍") { openPicker() })
        root.addView(icon("⚙") { openApp() })
        root.addView(icon("✕") { stopAll() })
        root.addView(statusView)

        val lp = overlayLp(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        ).apply { gravity = Gravity.TOP or Gravity.START; x = 0; y = px(60) }

        handle.setOnTouchListener(object : View.OnTouchListener {
            var sx = 0f; var sy = 0f; var ox = 0; var oy = 0
            override fun onTouch(v: View, e: MotionEvent): Boolean {
                when (e.action) {
                    MotionEvent.ACTION_DOWN -> { sx = e.rawX; sy = e.rawY; ox = lp.x; oy = lp.y }
                    MotionEvent.ACTION_MOVE -> {
                        lp.x = ox + (e.rawX - sx).toInt()
                        lp.y = oy + (e.rawY - sy).toInt()
                        wm.updateViewLayout(root, lp)
                    }
                }
                return true
            }
        })
        wm.addView(root, lp)
        panel = root
    }

    private fun openApp() {
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private suspend fun status(s: String) = withContext(Dispatchers.Main) { statusView?.text = s }

    // ───────────── 실행/정지 ─────────────

    private fun toggleRun() {
        if (job?.isActive == true) {
            job?.cancel()
            return
        }
        if (TapService.instance == null) {
            toast("접근성 권한(냥코 매크로)을 켜줘"); return
        }
        val missing = listOf("stage", "attack", "win").filter { !matcher.has(it) }
        if (missing.isNotEmpty()) {
            val names = TEMPLATES.filter { it.first in missing }.joinToString { it.second }
            toast("📷로 먼저 등록해줘: $names"); return
        }
        if (prefs.point("s0") == null) {
            toast("📍로 슬롯 좌표를 먼저 찍어줘"); return
        }
        runView?.text = "⏸"
        job = scope.launch(Dispatchers.Default) {
            try {
                engine()
            } catch (e: kotlinx.coroutines.CancellationException) {
                withContext(NonCancellable) { status("정지됨") }
            } catch (e: Exception) {
                withContext(NonCancellable) { status("오류\n${e.message?.take(30)}") }
            } finally {
                withContext(NonCancellable + Dispatchers.Main) { runView?.text = "▶" }
            }
        }
    }

    /**
     * 화면 상태 기반 엔진:
     *  결과버튼 → 탭 / 승리·패배 → 기록 / 공격개시 → 탭 후 전투 / 스테이지 → 탭 (목표 횟수면 종료)
     *  전투 중엔 승패 화면이 뜰 때까지 슬롯·일꾼·대포 연타
     */
    private suspend fun engine() {
        val cap = capture ?: return
        val tapper = TapService.instance ?: return
        val thr = prefs.threshold.toDouble()
        val repeat = prefs.repeat
        val slotIv = (prefs.slotInterval * 1000).toLong().coerceAtLeast(150)
        val timeout = prefs.battleTimeout * 1000L
        val slots = (0 until 10).filter { prefs.slotOn(it) }
        val slotPts = (0 until 5).map { prefs.point("s$it") }
        val worker = if (prefs.useWorker) prefs.point("worker") else null
        val cannon = if (prefs.useCannon) prefs.point("cannon") else null
        val swap = prefs.point("swap")
        val resultKeys = listOf("r1", "r2", "r3").filter { matcher.has(it) }
        val hasLose = matcher.has("lose")
        val hasSpeed = matcher.has("speed")

        var done = 0
        var wins = 0
        var loses = 0
        var inBattle = false
        var battleStart = 0L
        var speedPending = false
        var afterResult = false
        var row = 1
        var lastSeen = SystemClock.uptimeMillis()
        val lastTap = LongArray(12)

        suspend fun tap(x: Float, y: Float) {
            tapper.tap(x + Random.nextInt(-3, 4), y + Random.nextInt(-3, 4))
        }
        suspend fun tapPt(p: Point) = tap(p.x.toFloat(), p.y.toFloat())
        fun find(key: String) = matcher.find(cap, key, thr)
        fun score() = "승$wins 패$loses"

        status("시작!")
        while (currentCoroutineContext().isActive) {
            if (!cap.grab()) {
                delay(100); continue
            }
            val now = SystemClock.uptimeMillis()

            // ── 전투 중 ──
            if (inBattle) {
                val result = when {
                    find("win") != null -> "win"
                    hasLose && find("lose") != null -> "lose"
                    else -> null
                }
                if (result != null) {
                    inBattle = false
                    afterResult = true
                    done++
                    if (result == "win") wins++ else loses++
                    lastSeen = now
                    status("${done}회 완료\n${score()}")
                    if (result == "lose" && prefs.stopOnLose) {
                        status("패배 → 정지\n${score()}"); return
                    }
                    delay(1000); continue
                }
                if (now - battleStart > timeout) {
                    inBattle = false
                    afterResult = true
                    lastSeen = now
                    status("전투 시간초과"); continue
                }
                if (speedPending && now - battleStart > 800) {
                    val sp = find("speed")
                    if (sp != null) {
                        tap(sp.x, sp.y); speedPending = false
                    } else if (now - battleStart > 5000) {
                        speedPending = false
                    }
                }
                if (worker != null && now - lastTap[10] >= 2500) {
                    tapPt(worker); lastTap[10] = now
                }
                if (cannon != null && now - lastTap[11] >= 1500) {
                    tapPt(cannon); lastTap[11] = now
                }
                for (i in slots) {
                    val p = slotPts[i % 5] ?: continue
                    if (now - lastTap[i] < slotIv) continue
                    val need = if (i < 5) 1 else 2
                    if (need != row) {
                        if (swap == null) continue
                        tapPt(swap); delay(200); row = need
                    }
                    tapPt(p); lastTap[i] = now
                }
                delay(100); continue
            }

            // ── 전투 밖 ──
            val btn = resultKeys.firstNotNullOfOrNull { find(it) }
            if (btn != null) {
                tap(btn.x, btn.y); lastSeen = now
                delay(700); continue
            }
            if (find("win") != null || (hasLose && find("lose") != null)) {
                afterResult = true
                lastSeen = now
                if (prefs.tapEmpty) tap(cap.width / 2f, cap.height / 2f)
                delay(800); continue
            }
            val atk = find("attack")
            if (atk != null) {
                tap(atk.x, atk.y)
                inBattle = true
                battleStart = SystemClock.uptimeMillis()
                speedPending = hasSpeed
                row = 1
                lastTap.fill(0)
                lastSeen = now
                status("⚔ ${done + 1}회차\n${score()}")
                delay(1500); continue
            }
            val stage = find("stage")
            if (stage != null) {
                if (repeat > 0 && done >= repeat) {
                    status("✅ ${done}회 끝\n${score()}"); return
                }
                tap(stage.x, stage.y)
                afterResult = false
                lastSeen = now
                delay(1200); continue
            }
            if (afterResult && prefs.tapEmpty && now - lastSeen > 2000) {
                tap(cap.width / 2f, cap.height / 2f)
                lastSeen = now
            }
            if (now - lastSeen > 60_000) {
                status("1분간 화면\n인식 실패"); return
            }
            delay(250)
        }
    }

    // ───────────── 📷 템플릿 등록 ─────────────

    private fun openEditor() {
        if (job?.isActive == true) {
            toast("⏸ 정지한 뒤에 해줘"); return
        }
        val cap = capture ?: return
        panel?.visibility = View.GONE
        scope.launch {
            delay(400)
            val bmp = withContext(Dispatchers.Default) {
                cap.grab()
                cap.snapshot()
            }
            if (bmp == null) {
                panel?.visibility = View.VISIBLE
                toast("화면을 못 가져왔어. 다시 눌러줘")
                return@launch
            }
            showEditor(bmp)
        }
    }

    private fun showEditor(bmp: Bitmap) {
        closeFull()
        val root = FrameLayout(this)
        val sel = SelectView(this, bmp)
        root.addView(sel, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(0xE6000000.toInt())
            setPadding(px(4), px(2), px(4), px(2))
        }
        val scroll = HorizontalScrollView(this).apply { addView(bar) }
        val barLp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP
        )
        root.addView(scroll, barLp)

        bar.addView(barText("드래그로 감싸고 → 이름 선택"))
        for ((key, label) in TEMPLATES) {
            bar.addView(chip(if (matcher.has(key)) "$label ✓" else label) {
                val r = sel.selection
                if (r == null) {
                    toast("먼저 드래그로 영역을 선택해줘")
                } else {
                    saveTemplate(key, bmp, r)
                    toast("'$label' 저장됨")
                    closeFull()
                }
            })
        }
        bar.addView(chip("↕") {
            barLp.gravity = if (barLp.gravity == Gravity.TOP) Gravity.BOTTOM else Gravity.TOP
            scroll.layoutParams = barLp
        })
        bar.addView(chip("닫기") { closeFull() })

        panel?.visibility = View.GONE
        wm.addView(root, fullLp())
        fullView = root
    }

    private fun saveTemplate(key: String, bmp: Bitmap, r: Rect) {
        val l = r.left.coerceIn(0, bmp.width - 2)
        val t = r.top.coerceIn(0, bmp.height - 2)
        val rr = r.right.coerceIn(l + 1, bmp.width)
        val bb = r.bottom.coerceIn(t + 1, bmp.height)
        val crop = Bitmap.createBitmap(bmp, l, t, rr - l, bb - t)
        val f = matcher.file(key)
        f.parentFile?.mkdirs()
        FileOutputStream(f).use { crop.compress(Bitmap.CompressFormat.PNG, 100, it) }
        prefs.setRect(key, Rect(l, t, rr, bb))
        matcher.invalidate(key)
    }

    // ───────────── 📍 좌표 찍기 ─────────────

    private fun openPicker() {
        if (job?.isActive == true) {
            toast("⏸ 정지한 뒤에 해줘"); return
        }
        closeFull()
        val root = FrameLayout(this)
        val view = SelectView(this, null)
        for ((k, label) in POINTS) {
            prefs.point(k)?.let { view.marks[k] = label to PointF(it.x.toFloat(), it.y.toFloat()) }
        }
        root.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(0xE6000000.toInt())
            setPadding(px(4), px(2), px(4), px(2))
        }
        val info = barText("")
        var idx = 0
        fun refresh() {
            if (idx >= POINTS.size) {
                toast("좌표 저장 완료")
                closeFull()
            } else {
                info.text = "${POINTS[idx].second} 위치를 탭  (${idx + 1}/${POINTS.size})"
            }
        }
        view.onTap = { x, y ->
            if (idx < POINTS.size) {
                val (k, label) = POINTS[idx]
                prefs.setPoint(k, Point(x.toInt(), y.toInt()))
                view.marks[k] = label to PointF(x, y)
                view.invalidate()
                idx++
                refresh()
            }
        }
        bar.addView(info)
        bar.addView(chip("건너뛰기") { idx++; refresh() })
        bar.addView(chip("끝내기") { closeFull() })
        root.addView(
            HorizontalScrollView(this).apply { addView(bar) },
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP)
        )
        refresh()

        panel?.visibility = View.GONE
        wm.addView(root, fullLp())
        fullView = root
    }

    private fun closeFull() {
        fullView?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        fullView = null
        panel?.visibility = View.VISIBLE
    }
}
