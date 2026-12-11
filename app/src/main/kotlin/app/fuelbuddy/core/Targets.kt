package app.fuelbuddy.core

import kotlin.math.max

/** Zielraten pro Stunde. */
data class Targets(
    val carbsPerHour: Double,
    val fluidPerHour: Double,
    val sodiumPerHour: Double,
)

/**
 * Momentane Belastungsdaten. In Stufe 1 nur Fahrzeit; Stufe 2 füllt Leistung/HF
 * aus den SDK-Streams (POWER, HEART_RATE) und dem UserProfile (FTP, HFmax).
 */
data class IntensityContext(
    val rideTimeMs: Long,
    val avgPowerW: Double? = null,
    val workKj: Double? = null,
    val ftp: Int? = null,
    val avgHeartRate: Double? = null,
    val maxHr: Int? = null,
)

/**
 * Erweiterungspunkt für Stufe 2: liefert die aktuelle Zielrate.
 * Neue Strategien (leistungs-/HF-basiert) implementieren dieses Interface,
 * die Engine und alle Datenfelder bleiben unverändert.
 */
fun interface TargetStrategy {
    fun targets(settings: Settings, ctx: IntensityContext): Targets
}

/** Stufe 1: feste Ziele aus den Einstellungen. */
object FixedTargetStrategy : TargetStrategy {
    override fun targets(settings: Settings, ctx: IntensityContext) = Targets(
        carbsPerHour = settings.carbsPerHour.toDouble(),
        fluidPerHour = settings.fluidPerHour.toDouble(),
        sodiumPerHour = settings.sodiumPerHour.toDouble(),
    )
}

/** Ampelstatus eines Werts gegenüber dem Soll. */
enum class FuelStatus { NEUTRAL, OK, WARN, BAD }

object TargetEvaluator {
    /** Ab diesem Anteil des Solls: grün. */
    const val OK_RATIO = 0.9

    /** Ab diesem Anteil des Solls: gelb, darunter rot. */
    const val WARN_RATIO = 0.7

    /** Soll-Menge bis jetzt: Zielrate × Fahrzeit nach der Startverzögerung. */
    fun expected(ratePerHour: Double, rideTimeMs: Long, startDelayMin: Int): Double {
        val effectiveMs = max(0L, rideTimeMs - startDelayMin * 60_000L)
        return ratePerHour * effectiveMs / 3_600_000.0
    }

    /**
     * Bewertet die kumulierte Aufnahme gegen das Soll bis jetzt. Das ist robuster als die
     * reine Stundenrate, die direkt nach einem Gel kurz extrem hoch ist.
     */
    fun status(actual: Double, ratePerHour: Double, rideTimeMs: Long, startDelayMin: Int): FuelStatus {
        if (ratePerHour <= 0) return FuelStatus.NEUTRAL
        val expected = expected(ratePerHour, rideTimeMs, startDelayMin)
        // Erst bewerten, wenn das Soll mindestens einer Viertelstunde entspricht.
        if (expected < ratePerHour * 0.25) return if (actual > 0) FuelStatus.OK else FuelStatus.NEUTRAL
        val ratio = actual / expected
        return when {
            ratio >= OK_RATIO -> FuelStatus.OK
            ratio >= WARN_RATIO -> FuelStatus.WARN
            else -> FuelStatus.BAD
        }
    }

    /** Stundenrate; erst ab 15 min Fahrzeit sinnvoll, vorher null. */
    fun perHour(total: Double, rideTimeMs: Long): Double? =
        if (rideTimeMs < 15 * 60_000L) null else total / (rideTimeMs / 3_600_000.0)
}
