package jp.omi.picsoverlay

// 高度化PICS（歩行者用信号の情報をBLEで流している交差点）の電波を読み解く。
// 読み解き方は ble-pics-viewer（MIT License, Copyright (c) 2025 Tsubasa Yumura）と同じ。
//   メーカーID 0x01CE の中身：[2]=種類 [6..9]=交差点ID
//   種類0：[10..23]=交差点の名前（UTF-8）
//   種類1：[10..13]=緯度 [14..17]=経度（1/1000000度、符号付き）
//   種類2：[10..15]=歩行者信号6つぶん。下4ビット=状態、上4ビット=残りの目盛り（0〜7→1〜8、8以上は不明）
object Pics {
    const val MANUFACTURER_ID = 0x01CE

    enum class St { NO_SIGNAL, RED, BLINK, GREEN, NA, UNKNOWN }

    data class Sig(val state: St, val remain: Int) // remain：1〜8、不明は-1

    class Inter(val id: String) {
        @Volatile var name: String? = null
        @Volatile var lat = Double.NaN
        @Volatile var lon = Double.NaN
        @Volatile var sigs: List<Sig> = emptyList()
        @Volatile var sigT = 0L   // 信号を最後に受け取った時刻
        @Volatile var seenT = 0L  // 何か受け取った時刻
        @Volatile var rssi = -127 // 電波の強さ
        @Volatile var count = 0
    }

    private fun i32(b: ByteArray, o: Int): Int =
        ((b[o].toInt() and 0xff) shl 24) or ((b[o + 1].toInt() and 0xff) shl 16) or
            ((b[o + 2].toInt() and 0xff) shl 8) or (b[o + 3].toInt() and 0xff)

    fun parse(b: ByteArray, now: Long, rssi: Int, map: MutableMap<String, Inter>): Inter? {
        if (b.size < 10) return null
        val type = b[2].toInt() and 0xff
        val min = when (type) { 0 -> 24; 1 -> 18; 2 -> 11; else -> 10 }
        if (b.size < min) return null
        val id = (6 until 10).joinToString("") { "%02X".format(b[it].toInt() and 0xff) }
        val x = map.getOrPut(id) { Inter(id) }
        x.seenT = now
        x.rssi = rssi
        x.count++
        when (type) {
            0 -> x.name = String(b, 10, 14, Charsets.UTF_8).replace("�", "").trim('\u0000', ' ')
            1 -> { x.lat = i32(b, 10) / 1e6; x.lon = i32(b, 14) / 1e6 }
            2 -> {
                val n = minOf(6, b.size - 10)
                x.sigs = (0 until n).map { k ->
                    val v = b[10 + k].toInt() and 0xff
                    val st = when (v and 0x0f) {
                        0 -> St.NO_SIGNAL; 1 -> St.RED; 2 -> St.BLINK; 3 -> St.GREEN; 4 -> St.NA
                        else -> St.UNKNOWN
                    }
                    Sig(st, if ((v shr 4) >= 8) -1 else (v shr 4) + 1)
                }
                x.sigT = now
            }
        }
        return x
    }

    // 動作確認用の架空の交差点（受け取った電波と同じ読み解き方を通す）
    fun demoPackets(step: Int): List<ByteArray> {
        fun header(type: Int, len: Int) = ByteArray(len).also {
            it[2] = type.toByte(); it[3] = (step % 256).toByte()
            it[6] = 0; it[7] = 0; it[8] = 0; it[9] = 0x01
        }
        val name = header(0, 24)
        "DEMO".toByteArray().copyInto(name, 10)
        val sig = header(2, 16)
        val phase = step % 24
        val ew = if (phase < 8) 3 else if (phase < 12) 2 else 1
        val ns = if (phase < 12) 1 else if (phase < 20) 3 else 2
        val remain = (7 - (step % 8)) shl 4
        sig[10] = (remain or ew).toByte(); sig[11] = (remain or ns).toByte()
        for (k in 12 until 16) sig[k] = 0x84.toByte()
        return listOf(name, sig)
    }
}
