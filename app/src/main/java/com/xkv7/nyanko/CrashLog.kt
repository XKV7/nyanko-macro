package com.xkv7.nyanko

import android.content.Context
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter

/** 앱이 죽으면 오류 내용을 파일에 남겨서 다음 실행 때 보여줌 */
object CrashLog {
    @Volatile private var installed = false

    fun file(ctx: Context) = File(ctx.filesDir, "crash.txt")

    fun install(ctx: Context) {
        if (installed) return
        installed = true
        val app = ctx.applicationContext
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try {
                val sw = StringWriter()
                e.printStackTrace(PrintWriter(sw))
                file(app).writeText("[${t.name}] " + sw.toString().take(4000))
            } catch (_: Throwable) {}
            prev?.uncaughtException(t, e)
        }
    }

    fun read(ctx: Context): String? = file(ctx).takeIf { it.exists() }?.readText()
    fun clear(ctx: Context) { file(ctx).delete() }
}
