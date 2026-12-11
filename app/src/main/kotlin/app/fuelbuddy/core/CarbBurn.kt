package app.fuelbuddy.core

import kotlinx.serialization.Serializable
import kotlin.math.max
import kotlin.math.min

/**
 * Stufe 2: Schätzung des Kohlenhydrat-Verbrauchs aus Energie und Intensität.
 *
 * Energie kommt vom Karoo: mechanische Arbeit in kJ (Powermeter) oder dessen
 * Kalorienschätzung in kcal (ohne Powermeter über die Herzfrequenz).
 * Bei ~24 % Wirkungsgrad entspricht 1 kJ Arbeit ungefähr 1 kcal Verbrauch.
 */
object CarbBurn {
    /** Anteil des Verbrauchs, den das Ziel ersetzen soll (der Rest kommt aus dem Glykogenspeicher). */
    const val REPLACE_FRACTION = 0.6

    /** Untergrenze des dynamischen Ziels (g/h). */
    const val MIN_TARGET = 30.0

    /** Wie lange das Ziel mindestens gilt, bevor es neu berechnet wird (gegen Flackern der Ampel). */
    const val TARGET_HOLD_MS = 5 * 60_000L

    /** Glättung der Verbrauchsrate (Zeitkonstante). */
    const val RATE_TAU_MS = 10 * 60_000L

    /** Annahme, solange keine Intensität bekannt ist (lockere Ausfahrt). */
    const val DEFAULT_INTENSITY = 0.65

    private const val KCAL_PER_G_CARBS = 4.0

    /** Intensität (IF) → KH-Anteil am Energieverbrauch, Näherung aus Substrat-Studien. */
    private val FRACTION_TABLE = listOf(0.55 to 0.45, 0.65 to 0.55, 0.75 to 0.70, 0.85 to 0.85, 0.95 to 0.95)

    /** Anteil der max. Herzfrequenz → Intensität (IF), grobe Zuordnung für den HF-Modus. */
    private val HR_TABLE = listOf(0.45 to 0.20, 0.55 to 0.40, 0.60 to 0.50, 0.70 to 0.55, 0.80 to 0.65, 0.87 to 0.75, 0.92 to 0.85, 0.97 to 0.95)

    fun carbFraction(intensity: Double): Double = interpolate(FRACTION_TABLE, intensity)

    fun hrIntensity(heartRate: Double, maxHr: Int): Double? =
        if (maxHr <= 0 || heartRate <= 0) null else interpolate(HR_TABLE, heartRate / maxHr)

    /** Geschätzte Arbeit (kJ) aus Intensität und FTP, wenn der Karoo keine Energie liefert (nur HF). */
    fun workFromIntensity(intensity: Double, ftpW: Double, dtMs: Long): Double = intensity * ftpW * dtMs / 1_000_000.0

    fun powerIntensity(power: Double, ftp: Int): Double? =
        if (ftp <= 0 || power <= 0) null else power / ftp

    /** Verbrannte KH (g) für einen Energiebetrag (kcal ≈ kJ Arbeit). */
    fun carbsFromEnergy(kcal: Double, intensity: Double): Double =
        max(0.0, kcal) * carbFraction(intensity) / KCAL_PER_G_CARBS

    /** Dynamisches Ziel aus der Verbrauchsrate, begrenzt auf [MIN_TARGET, maxPerHour]. */
    fun target(burnPerHour: Double, maxPerHour: Int): Double {
        val cap = maxPerHour.toDouble()
        return (burnPerHour * REPLACE_FRACTION).coerceIn(min(MIN_TARGET, cap), cap)
    }

    /** Exponentiell geglättete Rate: [previous] (g/h) wird um die neue Messung über [dtMs] ergänzt. */
    fun smoothRate(previous: Double?, grams: Double, dtMs: Long): Double? {
        if (dtMs <= 0) return previous
        val instant = grams / (dtMs / 3_600_000.0)
        if (previous == null) return instant
        val alpha = dtMs.toDouble() / (RATE_TAU_MS + dtMs)
        return previous + alpha * (instant - previous)
    }

    private fun interpolate(table: List<Pair<Double, Double>>, x: Double): Double {
        if (x <= table.first().first) return table.first().second
        if (x >= table.last().first) return table.last().second
        val i = table.indexOfFirst { it.first >= x }
        val (x0, y0) = table[i - 1]
        val (x1, y1) = table[i]
        return y0 + (y1 - y0) * (x - x0) / (x1 - x0)
    }
}

/** Quelle der Verbrauchsschätzung. HEART_RATE ist ungenauer und wird mit „~“ angezeigt. */
@Serializable
enum class BurnSource { POWER, HEART_RATE }

/** Rohwerte vom Karoo für einen Tick (alle optional). */
data class EnergySample(
    /** Kumulierte Arbeit in kJ (Powermeter). */
    val workKj: Double?,
    /** Kumulierte Kalorien des Karoo in kcal. */
    val calories: Double?,
    /** 20-min-Durchschnittsleistung in W. */
    val power20m: Double?,
    val heartRate: Double?,
)

/** Fahrerprofil aus dem Karoo. */
data class RiderProfile(val ftp: Int, val maxHr: Int, val weightKg: Double = 0.0) {
    /** FTP für die HF-Schätzung; ohne Eintrag grob 3 W/kg bzw. 200 W. */
    val ftpOrEstimate: Double get() = when {
        ftp > 0 -> ftp.toDouble()
        weightKg > 0 -> weightKg * 3.0
        else -> 200.0
    }
}

/**
 * Ein Verbrauchsschritt: liefert den neuen Stand der Fahrt nach [dtMs] Fahrzeit.
 * Reine Funktion, damit sie ohne Gerät testbar ist.
 */
object BurnTracker {
    fun step(
        r: RideRecord,
        s: Settings,
        sample: EnergySample,
        profile: RiderProfile?,
        dtMs: Long,
        recording: Boolean,
    ): RideRecord {
        if (s.targetMode == TargetMode.FIXED) return r
        // Quelle wählen: Leistung, wenn gewünscht und vorhanden, sonst Herzfrequenz.
        val powerOk = s.targetMode == TargetMode.POWER && (sample.workKj ?: 0.0) > 0.0
        val source = if (powerOk) BurnSource.POWER else BurnSource.HEART_RATE
        val hrIntensity = sample.heartRate?.let { hr -> profile?.let { CarbBurn.hrIntensity(hr, it.maxHr) } }
        // Kumulierter Energiewert vom Karoo (Arbeit bzw. Kalorien); ohne Powermeter gibt es
        // auf dem Karoo meist keine Kalorien – dann wird die Arbeit aus der HF geschätzt.
        val energy = if (powerOk) sample.workKj else sample.calories
        if (energy == null && (source == BurnSource.POWER || hrIntensity == null)) return r

        val last = r.lastEnergy.takeIf { r.burnSource == source && energy != null }
        var next = r.copy(lastEnergy = energy, burnSource = source)
        if (!recording || dtMs <= 0) return next
        val intensity = when (source) {
            BurnSource.POWER -> sample.power20m?.let { p -> profile?.let { CarbBurn.powerIntensity(p, it.ftp) } }
            BurnSource.HEART_RATE -> hrIntensity
        } ?: CarbBurn.DEFAULT_INTENSITY
        val delta: Double
        val measured: Boolean
        if (energy != null) {
            // Differenz zum letzten Stand; der erste Wert ist nur Ausgangspunkt und darf die Rate nicht auf 0 ziehen.
            delta = if (last == null || energy < last) 0.0 else energy - last
            // Sprünge (z. B. nach Neustart des Dienstes) nicht als Verbrauch werten: max. 2 kcal/s.
            measured = last != null && delta <= max(2.0, dtMs / 1000.0 * 2.0)
        } else {
            delta = CarbBurn.workFromIntensity(intensity, profile?.ftpOrEstimate ?: 200.0, dtMs)
            measured = true
        }
        val grams = if (measured) CarbBurn.carbsFromEnergy(delta, intensity) else 0.0
        val rate = if (measured) CarbBurn.smoothRate(r.burnRatePerHour, grams, dtMs) else r.burnRatePerHour
        next = next.copy(carbsBurned = r.carbsBurned + grams, burnRatePerHour = rate)

        // Ziel höchstens alle 5 min neu setzen, frühestens nach 5 min Daten.
        val t = r.rideTimeMs + dtMs
        val due = r.targetSetAtMs == null || t - r.targetSetAtMs >= CarbBurn.TARGET_HOLD_MS
        if (rate != null && due && t >= CarbBurn.TARGET_HOLD_MS) {
            next = next.copy(dynamicCarbsPerHour = CarbBurn.target(rate, s.maxCarbsPerHour), targetSetAtMs = t)
        }

        // Soll aufsummieren (nach der Startverzögerung) – mit dem jeweils gültigen Ziel.
        val target = next.dynamicCarbsPerHour ?: s.carbsPerHour.toDouble()
        val countedMs = (t - max(r.rideTimeMs, s.startDelayMin * 60_000L)).coerceAtLeast(0)
        return next.copy(carbsExpected = r.carbsExpected + target * countedMs / 3_600_000.0)
    }
}
