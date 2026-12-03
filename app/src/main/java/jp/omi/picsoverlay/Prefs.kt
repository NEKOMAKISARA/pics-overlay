package jp.omi.picsoverlay

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Build

object Prefs {
    fun get(c: Context): SharedPreferences = c.getSharedPreferences("p", Context.MODE_PRIVATE)

    fun start(c: Context) {
        val i = Intent(c, ScanService::class.java)
        if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i) else c.startService(i)
    }

    fun send(c: Context, action: String) {
        if (!ScanService.running) return
        c.startService(Intent(c, ScanService::class.java).setAction(action))
    }
}
