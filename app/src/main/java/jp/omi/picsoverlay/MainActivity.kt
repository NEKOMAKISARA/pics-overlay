package jp.omi.picsoverlay

import android.Manifest
import android.app.Activity
import android.bluetooth.BluetoothManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView

// 設定と状態の確認の画面（札そのものは ScanService が出す）
class MainActivity : Activity() {
    private val h = Handler(Looper.getMainLooper())
    private lateinit var status: TextView
    private lateinit var list: TextView
    private lateinit var onSw: Switch

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun perms(): Array<String> = if (Build.VERSION.SDK_INT >= 31) {
        val a = mutableListOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT,
            Manifest.permission.ACCESS_FINE_LOCATION)
        if (Build.VERSION.SDK_INT >= 33) a += Manifest.permission.POST_NOTIFICATIONS
        a.toTypedArray()
    } else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)

    private fun hasPerms() = Build.VERSION.SDK_INT < 23 || perms().filter { it != Manifest.permission.POST_NOTIFICATIONS }
        .all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    private fun canOverlay() = Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(this)

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val sp = Prefs.get(this)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(16), dp(20), dp(24)) }
        fun title(t: String) = root.addView(TextView(this).apply {
            text = t; textSize = 16f; setTypeface(typeface, Typeface.BOLD); setPadding(0, dp(18), 0, dp(6)) })
        fun note(t: String) = root.addView(TextView(this).apply { text = t; textSize = 13f; alpha = 0.75f })
        fun btn(t: String, f: () -> Unit) = Button(this).apply { text = t; setOnClickListener { f() } }.also { root.addView(it) }

        root.addView(TextView(this).apply { text = "信号オーバーレイ"; textSize = 22f; setTypeface(typeface, Typeface.BOLD) })
        note("高度化PICSの交差点が流している歩行者用信号の電波を拾い、画面の隅に小さく重ねて出します。対応交差点の近く（数十m）に来た時だけ出ます。")

        // いちばん上に ON/OFF。OFFにすると受信をやめ、本体が起動しても始めない
        onSw = Switch(this).apply {
            text = "信号の表示"; textSize = 20f; setTypeface(typeface, Typeface.BOLD)
            setPadding(0, dp(16), 0, dp(8)); isChecked = sp.getBoolean("on", true)
            setOnCheckedChangeListener { _, v ->
                sp.edit().putBoolean("on", v).apply()
                if (v) { if (!ScanService.running) Prefs.start(this@MainActivity) }
                else Prefs.send(this@MainActivity, ScanService.ACTION_STOP)
                h.postDelayed({ refresh() }, 400)
            }
        }
        root.addView(onSw)

        status = TextView(this).apply { textSize = 14f; setPadding(0, dp(12), 0, 0) }
        root.addView(status)

        title("はじめに")
        btn("① Bluetoothと位置情報を許可") { if (Build.VERSION.SDK_INT >= 23) requestPermissions(perms(), 1) }
        btn("② 他のアプリの上に重ねて表示を許可") {
            if (Build.VERSION.SDK_INT >= 23)
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        note("許可が終わったら、上の「信号の表示」をONにしてください。")

        title("札の位置")
        val corners = listOf("tr" to "右上", "tl" to "左上", "br" to "右下", "bl" to "左下")
        root.addView(RadioGroup(this).apply {
            orientation = RadioGroup.HORIZONTAL
            corners.forEachIndexed { k, (key, label) ->
                addView(RadioButton(this@MainActivity).apply {
                    id = 100 + k; text = label; isChecked = sp.getString("corner", "tr") == key })
            }
            setOnCheckedChangeListener { _, id ->
                sp.edit().putString("corner", corners[id - 100].first).apply(); Prefs.send(this@MainActivity, ScanService.ACTION_REFRESH) }
        })
        title("札の大きさ")
        val sizes = listOf(0.8f to "小", 1f to "中", 1.3f to "大", 1.7f to "特大")
        root.addView(RadioGroup(this).apply {
            orientation = RadioGroup.HORIZONTAL
            sizes.forEachIndexed { k, (v, label) ->
                addView(RadioButton(this@MainActivity).apply {
                    id = 200 + k; text = label; isChecked = sp.getFloat("scale", 1f) == v })
            }
            setOnCheckedChangeListener { _, id ->
                sp.edit().putFloat("scale", sizes[id - 200].first).apply(); Prefs.send(this@MainActivity, ScanService.ACTION_REFRESH) }
        })

        title("そのほか")
        root.addView(CheckBox(this).apply {
            text = "デモ（架空の信号を出して札の見た目を確かめる）"; isChecked = sp.getBoolean("demo", false)
            setOnCheckedChangeListener { _, v -> sp.edit().putBoolean("demo", v).apply()
                if (!v) ScanService.inters.remove("00000001") }
        })

        title("受信した交差点")
        list = TextView(this).apply { textSize = 13f; typeface = Typeface.MONOSPACE }
        root.addView(list)
        note("\n札の見方：赤い目盛りが車の赤の残りの目安です。減っていき、なくなるとまもなく青です。対応交差点の近くでだけ出ます。表示は目安なので、発進は実際の信号を見てください。走っている間は動画を見ないでください。")

        setContentView(ScrollView(this).apply { addView(root) })
    }

    override fun onResume() {
        super.onResume()
        onSw.isChecked = Prefs.get(this).getBoolean("on", true) // 通知から止めた時に合わせる
        if (Prefs.get(this).getBoolean("on", true) && !ScanService.running && hasPerms() && canOverlay()) Prefs.start(this)
        h.post(loop)
    }
    override fun onPause() { h.removeCallbacks(loop); super.onPause() }
    override fun onRequestPermissionsResult(rc: Int, p: Array<out String>, r: IntArray) { refresh() }

    private val loop = object : Runnable { override fun run() { refresh(); h.postDelayed(this, 1000) } }

    private fun refresh() {
        val bt = try { getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled == true } catch (_: Exception) { false }
        val lm = getSystemService(LocationManager::class.java)
        val loc = try { if (Build.VERSION.SDK_INT >= 28) lm.isLocationEnabled else true } catch (_: Exception) { true }
        val ok = "○"; val ng = "×"
        val lines = mutableListOf(
            "${if (hasPerms()) ok else ng} Bluetoothと位置情報の許可",
            "${if (canOverlay()) ok else ng} 重ねて表示の許可",
            "${if (bt) ok else ng} BluetoothがON",
        )
        if (Build.VERSION.SDK_INT < 31) lines += "${if (loc) ok else ng} 位置情報がON（Android 11以前は、ONでないと電波を拾えません）"
        lines += if (ScanService.running) "● 受信中（受け取った電波 ${ScanService.packets} 件）" else "○ 停止中"
        ScanService.lastErr?.let { lines += "！ $it" }
        status.text = lines.joinToString("\n")

        val now = SystemClock.elapsedRealtime()
        val xs = ScanService.inters.values.sortedByDescending { it.seenT }
        list.text = if (xs.isEmpty()) "まだありません" else xs.joinToString("\n") { x ->
            val ago = (now - x.seenT) / 1000
            val sig = x.sigs.mapIndexedNotNull { k, s ->
                val c = when (s.state) { Pics.St.RED -> "赤"; Pics.St.GREEN -> "青"; Pics.St.BLINK -> "点滅"; else -> null }
                c?.let { "${k + 1}:$it${if (s.remain > 0) s.remain else "-"}" }
            }.joinToString(" ")
            "${x.name ?: x.id}  ${x.rssi}dBm  ${ago}秒前  $sig"
        }
    }
}
