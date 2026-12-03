package jp.omi.picsoverlay

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings

// 車のエンジンをかけて本体が起動したら、自動で受信を始める（設定でON/OFF）
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (!Prefs.get(c).getBoolean("auto", true)) return
        if (Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(c)) return
        if (ScanService.running) return
        try { Prefs.start(c) } catch (_: Exception) {}
    }
}
