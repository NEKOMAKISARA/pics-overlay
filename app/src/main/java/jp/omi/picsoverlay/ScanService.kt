package jp.omi.picsoverlay

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothManager
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import java.util.concurrent.ConcurrentHashMap

// 裏で電波を拾い続け、近くの交差点の信号を札に出す
class ScanService : Service() {
    companion object {
        const val ACTION_STOP = "stop"
        const val ACTION_REFRESH = "refresh"
        @Volatile var running = false
        @Volatile var packets = 0
        @Volatile var lastErr: String? = null
        @Volatile var scanning = false
        val inters = ConcurrentHashMap<String, Pics.Inter>()
        const val SHOW_MS = 6000L   // これだけ受け取れなければ札を消す
        const val STALE_MS = 2500L  // これだけ受け取れなければ「更新なし」
    }

    private val h = Handler(Looper.getMainLooper())
    private lateinit var wm: WindowManager
    private var view: OverlayView? = null
    private var lp: WindowManager.LayoutParams? = null
    private var scanner: BluetoothLeScanner? = null
    private var scanStartT = 0L
    private var demoStep = 0
    // 車の速さ（GPS）。止まっている時だけ札を出す。取れない時は止まっている扱い
    @Volatile private var speedKmh = -1f
    @Volatile private var speedT = 0L
    private val locL = object : LocationListener {
        override fun onLocationChanged(l: Location) {
            speedKmh = if (l.hasSpeed()) l.speed * 3.6f else -1f; speedT = SystemClock.elapsedRealtime()
        }
        @Deprecated("") override fun onStatusChanged(p: String?, s: Int, b: android.os.Bundle?) {}
        override fun onProviderEnabled(p: String) {}
        override fun onProviderDisabled(p: String) {}
    }
    // 交差点ごとの「横の歩行者信号（自分の前を横切る横断歩道）」の番号と、それが赤になった時刻
    private class Watch { var cross = -1; var redT = 0L }
    private val watch = HashMap<String, Watch>()

    private val cb = object : ScanCallback() {
        override fun onScanResult(type: Int, r: ScanResult) = handle(r)
        override fun onBatchScanResults(list: MutableList<ScanResult>) { list.forEach { handle(it) } }
        override fun onScanFailed(code: Int) { lastErr = "スキャンに失敗しました（code=$code）"; scanning = false }
    }

    private fun handle(r: ScanResult) {
        val d = r.scanRecord?.getManufacturerSpecificData(Pics.MANUFACTURER_ID) ?: return
        packets++
        Pics.parse(d, SystemClock.elapsedRealtime(), r.rssi, inters)
    }

    override fun onBind(i: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        running = true
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        goForeground()
        addOverlay()
        startScan()
        startGps()
        h.post(tick)
    }

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        when (i?.action) {
            ACTION_STOP -> { stopSelf(); return START_NOT_STICKY }
            ACTION_REFRESH -> applyPrefs()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        h.removeCallbacksAndMessages(null)
        stopScan()
        try { getSystemService(LocationManager::class.java)?.removeUpdates(locL) } catch (_: Exception) {}
        view?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        view = null
        running = false
        super.onDestroy()
    }

    private fun goForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        val b = if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(NotificationChannel("run", "受信中", NotificationManager.IMPORTANCE_MIN))
            Notification.Builder(this, "run")
        } else @Suppress("DEPRECATION") Notification.Builder(this)
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = b.setSmallIcon(R.drawable.ic_launcher).setContentTitle("信号オーバーレイ")
            .setContentText("信号の電波を受信しています").setContentIntent(open).setOngoing(true).build()
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
            else startForeground(1, n)
        } catch (e: Exception) { lastErr = "常駐を始められません：${e.message}" }
    }

    private fun addOverlay() {
        if (Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(this)) {
            lastErr = "「他のアプリの上に重ねて表示」が許可されていません"; return
        }
        val type = if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE
        // タッチは下のアプリ（dアニメストアなど）にそのまま通す
        val p = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT)
        // Android 12以降は、不透明すぎる札があると下のアプリにタッチが届かないので少し透かす
        if (Build.VERSION.SDK_INT >= 31) p.alpha = 0.8f
        val v = OverlayView(this)
        v.visibility = View.GONE
        lp = p; view = v
        applyPrefs(false)
        try { wm.addView(v, p) } catch (e: Exception) { lastErr = "札を出せません：${e.message}"; view = null }
    }

    private fun applyPrefs(update: Boolean = true) {
        val sp = Prefs.get(this)
        val p = lp ?: return
        val m = (16 * resources.displayMetrics.density).toInt()
        p.gravity = when (sp.getString("corner", "tr")) {
            "tl" -> Gravity.TOP or Gravity.START
            "bl" -> Gravity.BOTTOM or Gravity.START
            "br" -> Gravity.BOTTOM or Gravity.END
            else -> Gravity.TOP or Gravity.END
        }
        p.x = m; p.y = m
        view?.scale = sp.getFloat("scale", 1f)
        if (update) view?.let { try { wm.updateViewLayout(it, p) } catch (_: Exception) {} }
    }

    @SuppressLint("MissingPermission")
    private fun startScan() {
        try {
            val bm = getSystemService(BluetoothManager::class.java)
            val ad = bm?.adapter
            if (ad == null) { lastErr = "Bluetoothがありません"; return }
            if (!ad.isEnabled) { lastErr = "BluetoothがOFFです"; scanning = false; return }
            val sc = ad.bluetoothLeScanner ?: run { lastErr = "BLEのスキャンが使えません"; return }
            // PICSのメーカーIDだけに絞る（画面が消えていても拾いやすく、余計な処理もしない）
            val f = ScanFilter.Builder().setManufacturerData(Pics.MANUFACTURER_ID, ByteArray(0)).build()
            val s = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).setReportDelay(0).build()
            sc.startScan(listOf(f), s, cb)
            scanner = sc; scanning = true; scanStartT = SystemClock.elapsedRealtime(); lastErr = null
        } catch (e: SecurityException) {
            lastErr = "Bluetoothの許可がありません"; scanning = false
        } catch (e: Exception) {
            lastErr = "スキャンを始められません：${e.message}"; scanning = false
        }
    }

    @SuppressLint("MissingPermission")
    private fun startGps() {
        try {
            val lm = getSystemService(LocationManager::class.java) ?: return
            if (lm.allProviders.contains(LocationManager.GPS_PROVIDER))
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, locL, Looper.getMainLooper())
        } catch (_: Exception) {}
    }

    @SuppressLint("MissingPermission")
    private fun stopScan() {
        try { scanner?.stopScan(cb) } catch (_: Exception) {}
        scanner = null; scanning = false
    }

    private var tickN = 0
    private val tick = object : Runnable {
        override fun run() {
            tickN++
            val now = SystemClock.elapsedRealtime()
            // デモ：架空の交差点を1秒ごとに流す
            if (Prefs.get(this@ScanService).getBoolean("demo", false) && tickN % 4 == 0) {
                for (pk in Pics.demoPackets(demoStep++)) Pics.parse(pk, now, -50, inters)
            }
            // 長時間スキャンしていると端末によっては止められるので、10分ごとにかけ直す。
            // Bluetoothを後からONにした時も、ここで始める
            if (tickN % 8 == 0 && (!scanning || now - scanStartT > 10 * 60_000L)) { stopScan(); startScan() }
            render(now)
            h.postDelayed(this, 250)
        }
    }

    private fun render(now: Long) {
        val v = view ?: return
        val sp = Prefs.get(this)
        // 走っている間は出さない（GPSの速さが10km/hを超えたら。デモの時は常に出す）
        val demo = sp.getBoolean("demo", false)
        val moving = !demo && speedKmh > 10f && now - speedT < 5000
        // 信号を受け取っている交差点のうち、電波が一番強い所（＝一番近い所）
        val best = inters.values.filter { now - it.sigT < SHOW_MS && it.sigs.isNotEmpty() }.maxByOrNull { it.rssi }
        val active = best?.sigs?.mapIndexedNotNull { k, s ->
            if (s.state == Pics.St.RED || s.state == Pics.St.GREEN || s.state == Pics.St.BLINK) (k + 1) to s else null
        } ?: emptyList()
        if (best == null || active.isEmpty() || moving) { if (v.visibility != View.GONE) v.visibility = View.GONE; return }

        // 車の青までを、横の歩行者信号から出す：
        //  自分が赤で止まっている時、前を横切る横断歩道は青（横の道の車と一緒に動く）。
        //  それが 青 → 点滅 → 赤 になると、横の道の車が黄・赤になり、数秒で自分が青になる。
        val w = watch.getOrPut(best.id) { Watch() }
        val goes = active.filter { it.second.state != Pics.St.RED }
        val car: OverlayView.Car = when {
            goes.size == 1 && w.cross > 0 && w.redT > 0 && goes[0].first != w.cross ->
                // 横が赤になった後に、別の歩行者信号が青になった ＝ 自分の向きが青になった
                OverlayView.Car(OverlayView.Phase.GO, -1)
            goes.size == 1 -> {           // 青（点滅）が1つだけ ＝ それが横の歩行者信号
                w.cross = goes[0].first; w.redT = 0L
                val s = goes[0].second
                OverlayView.Car(if (s.state == Pics.St.BLINK) OverlayView.Phase.BLINK else OverlayView.Phase.GREEN, s.remain)
            }
            goes.isEmpty() && w.cross > 0 -> { // 横が赤になった ＝ もうすぐ自分が青
                if (w.redT == 0L) w.redT = now
                if (now - w.redT < 40_000) OverlayView.Car(OverlayView.Phase.SOON, -1) // 右折矢印の間も待つ
                else OverlayView.Car(OverlayView.Phase.UNKNOWN, -1)
            }
            else -> OverlayView.Car(OverlayView.Phase.UNKNOWN, -1) // 両方青・両方赤（歩車分離など）は分からない
        }
        v.set(best.name, car, if (sp.getBoolean("raw", false)) active else emptyList(), now - best.sigT > STALE_MS)
        if (v.visibility != View.VISIBLE) v.visibility = View.VISIBLE
    }
}
