package com.xkv7.nyanko

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.Environment
import android.os.SystemClock
import android.provider.MediaStore
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * AI 학습용 화면 데이터.
 * 매크로가 돌면서 "지금 어떤 화면인지" 이미 알고 있으니 그 이름표를 붙여서 자동 저장.
 */
object Dataset {
    /** 학습/추론 공통 클래스 순서 (training/train.py 와 반드시 같아야 함) */
    val CLASSES = listOf("stage_select", "prebattle", "battle", "result", "other")
    val NAMES = mapOf(
        "stage_select" to "스테이지 선택",
        "prebattle" to "출격 준비",
        "battle" to "전투",
        "result" to "결과",
        "other" to "기타",
    )

    private const val MAX_PER_CLASS = 1500
    private const val MIN_GAP_MS = 1500L
    private val lastSave = HashMap<String, Long>()

    fun dir(ctx: Context) = File(ctx.filesDir, "dataset")

    fun counts(ctx: Context): Map<String, Int> =
        CLASSES.associateWith { File(dir(ctx), it).list()?.size ?: 0 }

    /** 같은 클래스는 1.5초에 한 장, 클래스당 최대 1500장 */
    fun save(ctx: Context, label: String, make: () -> Bitmap?) {
        val now = SystemClock.uptimeMillis()
        if (now - (lastSave[label] ?: 0L) < MIN_GAP_MS) return
        lastSave[label] = now
        val d = File(dir(ctx), label)
        d.mkdirs()
        if ((d.list()?.size ?: 0) >= MAX_PER_CLASS) return
        val bmp = make() ?: return
        val f = File(d, "${System.currentTimeMillis()}.jpg")
        FileOutputStream(f).use { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        bmp.recycle()
    }

    fun clear(ctx: Context) {
        dir(ctx).deleteRecursively()
    }

    /** 다운로드 폴더에 zip으로 내보내기. 반환: 사용자에게 보여줄 위치 */
    fun export(ctx: Context): String {
        val name = "nyanko_data_" + SimpleDateFormat("MMdd_HHmm", Locale.KOREA).format(Date()) + ".zip"
        return if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, "application/zip")
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            }
            val uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("다운로드 폴더에 못 만들었어")
            ctx.contentResolver.openOutputStream(uri)?.use { writeZip(ctx, it) }
            "다운로드/$name"
        } else {
            val f = File(ctx.getExternalFilesDir(null), name)
            FileOutputStream(f).use { writeZip(ctx, it) }
            f.path
        }
    }

    private fun writeZip(ctx: Context, out: OutputStream) {
        ZipOutputStream(out.buffered()).use { zip ->
            val root = dir(ctx)
            root.walkTopDown().filter { it.isFile }.forEach { f ->
                zip.putNextEntry(ZipEntry(f.relativeTo(root).path.replace('\\', '/')))
                f.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }
}
