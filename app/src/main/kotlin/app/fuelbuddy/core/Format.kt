package app.fuelbuddy.core

import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

object Format {
    /** 754_000 → "12:34"; ab einer Stunde "1:02:34". */
    fun mmss(ms: Long): String {
        val totalSec = (abs(ms) + 999) / 1000
        val h = totalSec / 3600
        val m = (totalSec % 3600) / 60
        val s = totalSec % 60
        val sign = if (ms < 0) "-" else ""
        return if (h > 0) String.format(Locale.ROOT, "%s%d:%02d:%02d", sign, h, m, s) else String.format(Locale.ROOT, "%s%d:%02d", sign, m, s)
    }

    fun km(m: Double): String = String.format(Locale.GERMANY, "%.1f km", m / 1000.0)

    fun meters(m: Double): String = if (m >= 1000) km(m) else "${m.roundToInt()} m"

    /** ml → "650 ml" bzw. "1,2 l". */
    fun volume(ml: Double): String = if (ml >= 1000) String.format(Locale.GERMANY, "%.1f l", ml / 1000.0) else "${ml.roundToInt()} ml"

    fun int(v: Double): String = v.roundToInt().toString()

    fun duration(ms: Long): String {
        val min = ms / 60_000
        return if (min >= 60) String.format(Locale.ROOT, "%d h %02d min", min / 60, min % 60) else "$min min"
    }
}
