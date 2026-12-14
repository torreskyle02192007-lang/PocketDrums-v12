package com.example.drumpad

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.util.TypedValue
import android.widget.ScrollView
import android.widget.TextView
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter

object CrashViewer {
    fun setup(a: Activity): Boolean {
        val f = File(a.filesDir, "crash.txt")
        val old = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try {
                val sw = StringWriter()
                e.printStackTrace(PrintWriter(sw))
                f.writeText(sw.toString())
            } catch (_: Throwable) {
            }
            old?.uncaughtException(t, e)
        }
        if (!f.exists()) return false
        val report = try { f.readText() } catch (_: Throwable) { "" }
        f.delete()
        val tv = TextView(a)
        tv.text = "CRASH REPORT - screenshot this\n\n" + report
        tv.setTextColor(Color.WHITE)
        tv.setBackgroundColor(Color.BLACK)
        tv.typeface = Typeface.MONOSPACE
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
        tv.setPadding(24, 48, 24, 24)
        val sv = ScrollView(a)
        sv.addView(tv)
        a.setContentView(sv)
        return true
    }
}
