package com.xkv7.nyanko

import android.content.Context
import android.graphics.Rect
import android.os.SystemClock
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import org.opencv.core.Core
import java.io.File
import kotlin.coroutines.resume
import kotlin.random.Random

/**
 * 녹화 없이 돌아가는 냥코 전용 자동 엔진.
 * 고양이 기지 → 전투개시 → 챕터(전설의 시작) → 스테이지 선택까지도 알아서 들어감.
 * 앱에 내장된 기준 이미지(실제 스크린샷에서 잘라냄)로 화면을 알아보고 상황에 맞게 행동:
 *   스테이지 선택 → (진행 모드면 CLEAR! 확인) → 전투개시
 *   전투 → 전략(기본 or 학습 AI)대로 슬롯·일꾼·대포
 *   승리/패배 → 결과 기록 → OK
 *   그 밖의 팝업(재료 획득, 컨티뉴 불가 등) → 화면 가운데 탭
 * 좌표는 기준 화면 1920x1200 → 실제 화면 크기로 환산.
 */
class AutoEngine(
    private val ctx: Context,
    private val cap: Capture,
    private val tapper: TapService,
    private val matcher: Matcher,
    private val prefs: Prefs,
    private val status: suspend (String) -> Unit,
    private val aiStatus: suspend (String) -> Unit,
) {
    private fun asset(name: String) = File(ctx.filesDir, "builtin_$name").also { f ->
        if (!f.exists()) ctx.assets.open(name).use { i -> f.outputStream().use { i.copyTo(it) } }
    }

    private val tStart = asset("start_btn.png")
    private val tWin = asset("win.png")
    private val tLose = asset("lose.png")
    private val tOk = asset("ok_btn.png")
    private val tLevel = asset("battle_level.png")
    private val tCannon = asset("cannon_ok.png")
    private val tClear = asset("clear.png")
    private val tBase = asset("base_start.png")
    private val tChapter = asset("chapter_legend1.png")

    // ── 화면 비율 대응 ──
    // 냥코는 높이에 맞춰 UI 크기를 정하고, 버튼을 왼쪽·오른쪽·가운데 기준으로 배치함.
    // 긴 화면(폰)에선 게임 영역이 최대 약 1.946:1 이고 양옆은 나무 테두리.
    // (태블릿 1920x1200 기준 좌표 → 폰 2316x1080 변환을 실제 스크린샷으로 확인함)
    enum class A { L, C, R }

    private val s get() = cap.height / 1200f
    private val gameW get() = minOf(cap.width.toFloat(), cap.height * 1.946f)
    private val gameL get() = (cap.width - gameW) / 2f
    private val gameR get() = gameL + gameW

    /** 기준 화면 x → 실제 x (a = 어느 쪽 기준 버튼인지) */
    private fun ax(x: Int, a: A) = when (a) {
        A.L -> gameL + x * s
        A.R -> gameR - (1920 - x) * s
        A.C -> cap.width / 2f + (x - 960) * s
    }

    private fun ay(y: Int) = y * s
    private fun ref(x0: Int, y0: Int, x1: Int, y1: Int, a: A) =
        Rect(ax(x0, a).toInt(), ay(y0).toInt(), ax(x1, a).toInt(), ay(y1).toInt())

    /** 기준 이미지가 원래 자리 근처에 보이는지 */
    private fun seen(f: File, r: Rect, thr: Double = 0.75) =
        matcher.find(cap, f, r, thr, cap.height / 1200.0, roiOnly = true)

    private fun inBattle() = seen(tLevel, ref(6, 955, 132, 1008, A.L), 0.7) != null
    private fun isWin() = seen(tWin, ref(905, 370, 1400, 548, A.C)) != null
    private fun isLose() = seen(tLose, ref(690, 285, 1030, 452, A.C)) != null
    private fun okButton() = seen(tOk, ref(860, 1072, 1060, 1158, A.C))

    /** 승리·패배 화면 오른쪽 위 지도 버튼 → 누르면 바로 스테이지 선택으로 (OK·보상 팝업 건너뜀) */
    private val tMap = asset("map_btn.png")
    private fun mapButton() = seen(tMap, ref(1772, 22, 1898, 150, A.R))
    private fun startButton() = seen(tStart, ref(1440, 800, 1785, 885, A.R))
    private fun centerCleared() = seen(tClear, ref(719, 116, 827, 149, A.C), 0.7) != null
    private fun cannonOk() = seen(tCannon, ref(1678, 1108, 1912, 1172, A.R), 0.7) != null

    /** 🚨 뽑기 화면 ("뽑기!!" 버튼 글자, 폰 스크린샷 기준이라 높이 1080 기준 배율) */
    private val tGachaA = asset("gacha_a.png")
    private val tGachaB = asset("gacha_b.png")
    fun isGacha(): Boolean {
        val sc = cap.height / 1080.0
        val full = Rect(0, 0, cap.width, cap.height)
        return matcher.find(cap, tGachaA, full, 0.8, sc) != null || matcher.find(cap, tGachaB, full, 0.8, sc) != null
    }

    // ── 슬롯 준비 판정: 못 내는 슬롯은 약 0.61배로 어두워짐 → 최대 밝기의 0.8배 이상이면 준비 ──
    private val slotX = intArrayOf(461, 705, 949, 1192, 1436)
    private val slotY = intArrayOf(922, 1100)
    private val maxBright = FloatArray(11)

    private fun brightness(x0: Int, y0: Int, x1: Int, y1: Int, a: A): Float {
        val g = cap.gray
        val sc = cap.scale
        val r = org.opencv.core.Rect(
            (ax(x0, a) * sc).toInt(), (ay(y0) * sc).toInt(),
            ((ax(x1, a) - ax(x0, a)) * sc).toInt().coerceAtLeast(1), ((ay(y1) - ay(y0)) * sc).toInt().coerceAtLeast(1)
        )
        if (g.empty() || r.x + r.width > g.cols() || r.y + r.height > g.rows()) return 0f
        val sub = g.submat(r)
        val m = Core.mean(sub).`val`[0].toFloat()
        sub.release()
        return m
    }

    private fun ready(k: Int, b: Float): Boolean {
        if (b > maxBright[k]) maxBright[k] = b
        return b >= maxBright[k] * 0.8f
    }

    private fun slotReady(i: Int): Boolean {
        val c = slotX[i % 5]
        val y0 = if (i < 5) 853 else 1030
        return ready(i, brightness(c - 93, y0, c + 93, y0 + 85, A.C))
    }

    private fun workerReady() = ready(10, brightness(0, 1010, 260, 1140, A.L))

    private suspend fun tap(x: Float, y: Float) {
        tapper.tap(x + Random.nextInt(-3, 4), y + Random.nextInt(-3, 4))
    }

    private suspend fun tapCenter() = tap(cap.width / 2f, cap.height / 2f)

    // ── 📖 스테이지 이름 읽기 (가운데 카드) → DB에서 적 구성 찾기 ──
    private val reader by lazy {
        com.google.mlkit.vision.text.TextRecognition.getClient(
            com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions.Builder().build()
        )
    }

    private suspend fun readStage(): NyankoDb.Stage? {
        val bmp = cap.crop(ref(733, 125, 1187, 270, A.C)) ?: return null
        val text = kotlinx.coroutines.withTimeoutOrNull(4000) {
            kotlinx.coroutines.suspendCancellableCoroutine<String?> { c ->
                reader.process(com.google.mlkit.vision.common.InputImage.fromBitmap(bmp, 0))
                    .addOnSuccessListener { t -> if (c.isActive) c.resume(t.text) }
                    .addOnFailureListener { if (c.isActive) c.resume(null) }
            }
        }
        bmp.recycle()
        text ?: return null
        try { NyankoDb.load(ctx) } catch (_: Exception) { return null }
        // 줄마다 시도 (카드에 '통솔력' 같은 다른 글자가 섞일 수 있음)
        return text.lines().map { it.trim() }.filter { it.length >= 2 }
            .firstNotNullOfOrNull { NyankoDb.findStage(it) } ?: NyankoDb.findStage(text)
    }

    private fun keep(label: String) {
        if (prefs.collectData) Dataset.save(ctx, label) { cap.smallBitmap() }
    }

    suspend fun run() {
        val resolver = if (prefs.resolveUnknown) ScreenResolver(ctx, cap, tapper) else null
        try {
            runInner(resolver)
        } finally {
            resolver?.close()
            try { reader.close() } catch (_: Exception) {}
        }
    }

    private suspend fun runInner(resolver: ScreenResolver?) {
        val repeat = prefs.repeat
        val timeoutMs = prefs.battleTimeout * 1000L
        val progress = prefs.progressMode
        val maxTries = prefs.maxTries.coerceAtLeast(1)
        // 스테이지를 인식하면 그 스테이지 전용 학습 기록으로 바꿈
        var learner: Learner? = if (prefs.learnMode) Learner(ctx) else null
        var stageKey = ""
        var stageReadAt = 0L
        val ai = Classifier.load(ctx)
        var aiAt = 0L

        var battles = 0
        var wins = 0
        var loses = 0
        var pending = false      // 결과 화면을 기다리는 중
        var pendingSec = 0
        var afterBattle = false
        // 🔒 안전장치: 승리/패배 화면을 본 시각. 이 뒤 20초 안에서만 OK·가운데 탭 허용
        var lastResultSeen = 0L
        val SAFE_WINDOW = 20_000L
        var lastAct = SystemClock.uptimeMillis()
        var stageTries = 0
        var moveTries = 0
        var newClears = 0
        var navUntil = 0L       // 기지에서 전투개시 누른 뒤 챕터 목록을 찾는 중
        var swipes = 0
        var lastSwipe = 0L

        fun score() = "승$wins 패$loses"
        suspend fun resolve(result: String) {
            if (!pending) return
            pending = false
            if (result == "win") wins++ else loses++
            val l = learner
            if (l != null) {
                l.report(result, pendingSec)
                val mark = when (result) { "win" -> "🟢"; "timeout" -> "🟡"; else -> "🔴" }
                status("🧠 G${l.gen} $mark ${pendingSec}초\n최근승률 ${(l.recentWinRate() * 100).toInt()}%")
            } else {
                status("${battles}판 · ${score()}")
            }
        }
        suspend fun aiTick() {
            if (ai == null) return
            val t = SystemClock.uptimeMillis()
            if (t < aiAt) return
            aiAt = t + 1500
            val r = ai.classify(cap) ?: return
            aiStatus("🧠 ${Dataset.NAMES[r.label]}\n${(r.prob * 100).toInt()}%")
        }

        val safety = Safety(tapper, ctx.packageName)
        // 🔎 처음 보는 화면 해결 상태
        var pendingAct: ScreenResolver.Action? = null
        var unknownTries = 0
        var resolveAt = 0L
        fun known() {   // 아는 화면에 도착 = 직전에 누른 버튼이 통했음
            pendingAct?.let { resolver?.feedback(it, true) }
            pendingAct = null
            unknownTries = 0
        }
        var lastWinSeen = 0L
        var loseSince = 0L
        var lastBack = 0L

        status("자동 시작!")
        while (currentCoroutineContext().isActive) {
            if (!cap.grab()) { delay(100); continue }
            safety.check()?.let { reason -> status("🚨 $reason\n정지"); return }
            if (isGacha()) {
                tapper.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
                status("🚨 뽑기 화면 감지\n뒤로 가고 정지"); return
            }
            aiTick()
            val now = SystemClock.uptimeMillis()

            // ── 전투 ──
            if (inBattle()) {
                known()
                val ln = learner
                val g = ln?.next() ?: Genome()
                battles++
                status(
                    if (ln != null) "🧠 G${ln.gen + 1} 전투\n최근승률 ${(ln.recentWinRate() * 100).toInt()}%"
                    else "⚔ ${battles}판째\n${score()}"
                )
                val sec = battle(g, timeoutMs)
                pending = true
                pendingSec = sec
                afterBattle = true
                lastAct = SystemClock.uptimeMillis()
                if (sec * 1000L >= timeoutMs) resolve("timeout")
                continue
            }

            // ── 승리 / 패배 ──
            val win = isWin()
            val lose = !win && isLose()
            if (win || lose) {
                known()
                lastResultSeen = now
                if (win) lastWinSeen = now
                keep("result")
                resolve(if (win) "win" else "lose")
                if (lose && prefs.stopOnLoseAuto && learner == null && !progress) {
                    status("패배 → 정지\n${score()}"); return
                }
                val map = mapButton()
                val ok = if (map == null) okButton() else null
                if (map != null) {
                    tap(map.x, map.y); loseSince = 0L   // 지도 버튼 = 바로 스테이지 선택
                } else if (ok != null) {
                    tap(ok.x, ok.y); loseSince = 0L
                } else if (win) {
                    tapCenter()          // '승리' 글자가 보이는 동안만 (보상 팝업도 승리 화면 위에 뜸)
                } else {
                    // 🔒 패배 화면에선 가운데 탭 금지 (통조림 컨티뉴 '예' 방지) → 기다렸다가 뒤로 가기
                    if (loseSince == 0L) loseSince = now
                    if (now - loseSince > 8000 && now - lastBack > 5000) {
                        tapper.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
                        lastBack = now
                    }
                }
                lastAct = now
                delay(1200)
                continue
            }
            loseSince = 0L

            // ── OK 버튼만 있는 화면 ── (🔒 승리/패배 직후의 결과창에서만. 뽑기 확인창 OK 방지)
            if (now - lastResultSeen < SAFE_WINDOW) {
                val map = mapButton()
                if (map != null) {
                    known()
                    tap(map.x, map.y)
                    lastAct = now
                    delay(1200)
                    continue
                }
                val ok = okButton()
                if (ok != null) {
                    keep("result")
                    tap(ok.x, ok.y)
                    lastAct = now
                    delay(1000)
                    continue
                }
            }

            // ── 스테이지 선택 ──
            val start = startButton()
            if (start != null) {
                known()
                keep("stage_select")
                if (pending) {
                    // 결과 화면을 못 봤으면 진행 모드에선 CLEAR! 로 판정
                    if (progress) resolve(if (centerCleared()) "win" else "lose") else pending = false
                }
                afterBattle = false
                if (progress) {
                    if (centerCleared()) {
                        if (stageTries > 0) {
                            newClears++
                        }
                        stageTries = 0
                        moveTries++
                        if (moveTries > 4) {
                            status("🏁 다음 스테이지 없음\n(새로 ${newClears}개 깸)"); return
                        }
                        if (moveTries <= 2) tap(ax(1425, A.C), ay(185)) else tap(ax(1780, A.R), ay(200))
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
                // 📖 스테이지 이름 읽기 (도착할 때마다 한 번)
                if (now - stageReadAt > 4000) {
                    stageReadAt = now
                    val st = readStage()
                    if (st != null) {
                        prefs.lastStageKey = st.key
                        if (st.key != stageKey) {
                            stageKey = st.key
                            if (prefs.learnMode) learner = Learner(ctx, st.key)
                        }
                        status("📖 ${st.name}\n" + NyankoDb.summary(st).take(40))
                        delay(800)
                    }
                }
                if (repeat > 0 && battles >= repeat) {
                    status("✅ ${battles}판 끝\n${score()}"); return
                }
                tap(start.x, start.y)
                lastAct = now
                delay(2500)
                continue
            }

            // ── 고양이 기지 → 전투개시 ── (같은 '전투개시' 글자라 위치로 기지/스테이지 선택 구분)
            val base = seen(tBase, ref(215, 312, 575, 404, A.L), 0.8)
            if (base != null) {
                known()
                status("🏠 기지 → 전투개시")
                tap(base.x, base.y)
                lastAct = now
                navUntil = now + 20_000
                swipes = 0
                delay(2000)
                continue
            }

            // ── 챕터 목록 → 전설의 시작 ── (목록이 스크롤되니까 화면 전체에서 찾기)
            val chapter = matcher.find(cap, tChapter, ref(215, 852, 575, 942, A.L), 0.8, cap.height / 1200.0, roiOnly = false)
            if (chapter != null) {
                known()
                status("📜 전설의 시작")
                tap(chapter.x, chapter.y)
                lastAct = now
                navUntil = 0L
                delay(2500)
                continue
            }
            // 목록에 안 보이면 위아래로 넘겨가며 찾기
            if (now < navUntil && now - lastSwipe > 1500 && swipes < 8) {
                val down = swipes < 4
                tapper.swipe(ax(400, A.L), ay(if (down) 900 else 400), ax(400, A.L), ay(if (down) 400 else 950))
                swipes++
                lastSwipe = now
                lastAct = now
                delay(900)
                continue
            }

            // ── 모르는 화면 ──
            // 🔒 화이트리스트 원칙: 확실히 아는 화면(기준 이미지로 확인된 화면)에서만 누름.
            //    모르는 화면은 글자를 읽어서 '확인·닫기·다음'류만 누름 (위험 단어가 보이면 '취소·아니오'류만).
            if (resolver != null && now - lastAct > 2500 && now >= resolveAt && now >= navUntil) {
                resolveAt = now + 3000
                val prev = pendingAct
                val th = resolver.thumb()
                if (prev != null && th != null && resolver.similarity(prev.thumb, th) > 0.93f) {
                    resolver.feedback(prev, false)   // 눌렀는데 화면이 그대로 → 실패로 기억
                }
                pendingAct = null
                if (unknownTries < 6) {
                    val act = resolver.resolve()
                    if (act != null) {
                        unknownTries++
                        pendingAct = act
                        keep("other")
                        status("🔎 '${act.label}' 누름" + when {
                            act.fromMemory -> "\n(기억한 방법)"
                            act.danger -> "\n(위험 화면→취소)"
                            else -> "\n(처음 보는 화면)"
                        })
                        lastAct = now
                        delay(1500)
                        continue
                    }
                }
            }
            if (now - lastAct > 30_000) {
                status("모르는 화면이라\n멈췄어 (30초)"); return
            }
            delay(250)
        }
    }

    /** 전투 화면이 사라질 때까지 전략대로 플레이. 반환: 걸린 시간(초) */
    private suspend fun battle(g: Genome, timeoutMs: Long): Int {
        val start = SystemClock.uptimeMillis()
        val lastT = LongArray(10)
        var lastW = 0L
        var workerUps = 0
        var okSince = 0L
        var miss = 0
        var keepAt = 0L
        while (currentCoroutineContext().isActive) {
            val now = SystemClock.uptimeMillis()
            if (now - start > timeoutMs) break
            cap.grab()
            if (!inBattle()) {
                miss++
                if (miss >= 5) break     // 전투 화면이 0.5초 넘게 안 보임 = 전투 끝
                delay(100); continue
            }
            miss = 0
            if (now > keepAt && now - start > 3000) { keep("battle"); keepAt = now + 1500 }
            val tSec = (now - start) / 1000f
            for (i in 0 until 10) {
                if (!g.on[i] || tSec < g.start[i]) continue
                if (now - lastT[i] < (g.gap[i] * 1000).toLong()) continue
                if (!slotReady(i)) continue
                tap(ax(slotX[i % 5], A.C), ay(slotY[i / 5]))
                lastT[i] = now
            }
            if (workerUps < g.workerMax && now - lastW > 1500 && workerReady()) {
                tap(ax(130, A.L), ay(1100)); workerUps++; lastW = now
            }
            if (g.cannonDelay >= 0f) {
                if (cannonOk()) {
                    if (okSince == 0L) okSince = now
                    if (now - okSince >= (g.cannonDelay * 1000).toLong()) {
                        tap(ax(1790, A.R), ay(1110)); okSince = 0L
                    }
                } else okSince = 0L
            }
            delay(120)
        }
        return ((SystemClock.uptimeMillis() - start) / 1000).toInt()
    }
}
