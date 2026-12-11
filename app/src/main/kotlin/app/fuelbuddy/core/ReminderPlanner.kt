package app.fuelbuddy.core

import kotlin.math.max

/**
 * Fälligkeit einer Erinnerung. Fällig, sobald [timeMs] ODER [distanceM] erreicht ist –
 * aber nie vor [minTimeMs] (Startverzögerung).
 */
data class Due(
    val timeMs: Long?,
    val distanceM: Double?,
    val minTimeMs: Long = 0,
) {
    fun isReached(rideTimeMs: Long, distanceM: Double): Boolean {
        if (rideTimeMs < minTimeMs) return false
        return (timeMs != null && rideTimeMs >= timeMs) ||
            (this.distanceM != null && distanceM >= this.distanceM)
    }

    /** Restzeit (ms), falls zeitbasiert. Negativ = überfällig. */
    fun remainingMs(rideTimeMs: Long): Long? = timeMs?.let { it - rideTimeMs }

    /** Restdistanz (m), falls distanzbasiert. Negativ = überfällig. */
    fun remainingM(distanceM: Double): Double? = this.distanceM?.let { it - distanceM }
}

/** Reine Logik: wann ist die nächste Essens-/Trinkerinnerung fällig? */
object ReminderPlanner {

    fun nextDue(kind: IntakeKind, s: Settings, r: RideRecord): Due? {
        val iv = s.interval(kind)
        if (!iv.enabled) return null
        val startDelayMs = s.startDelayMin * 60_000L
        val lastIntake = r.intakes.lastOrNull { it.resets(kind) }
        val lastRem = r.lastReminder(kind)
        // Wurde nach der letzten passenden Aufnahme schon erinnert (und nicht reagiert)?
        val ignoredReminder = lastRem != null && (lastIntake == null || lastRem.rideTimeMs > lastIntake.rideTimeMs)

        if (ignoredReminder && s.repeatAfterMin > 0) {
            return Due(timeMs = lastRem!!.rideTimeMs + s.repeatAfterMin * 60_000L, distanceM = null, minTimeMs = startDelayMs)
        }

        return when (iv.basis) {
            IntervalBasis.TIME -> {
                val ivMs = iv.minutes * 60_000L
                val due = when {
                    ignoredReminder -> lastRem!!.rideTimeMs + ivMs
                    lastIntake != null -> lastIntake.rideTimeMs + ivMs
                    else -> max(ivMs, startDelayMs)
                }
                Due(timeMs = max(due, startDelayMs), distanceM = null, minTimeMs = startDelayMs)
            }
            IntervalBasis.DISTANCE -> {
                val ivM = iv.km * 1000.0
                val due = when {
                    ignoredReminder -> lastRem!!.distanceM + ivM
                    lastIntake != null -> lastIntake.distanceM + ivM
                    else -> ivM
                }
                Due(timeMs = null, distanceM = due, minTimeMs = startDelayMs)
            }
        }
    }

    /**
     * Restzeit bis zur Fälligkeit; bei Distanzbasis über die bisherige Durchschnittsgeschwindigkeit geschätzt.
     * null, wenn keine Schätzung möglich ist.
     */
    fun estimatedRemainingMs(due: Due, r: RideRecord): Long? {
        due.remainingMs(r.rideTimeMs)?.let { return max(it, due.minTimeMs - r.rideTimeMs) }
        val remM = due.remainingM(r.distanceM) ?: return null
        val speed = averageSpeedMps(r) ?: return null
        val byDistance = (remM / speed * 1000).toLong()
        return max(byDistance, due.minTimeMs - r.rideTimeMs)
    }

    fun averageSpeedMps(r: RideRecord): Double? {
        if (r.rideTimeMs < 120_000 || r.distanceM < 200) return null
        return r.distanceM / (r.rideTimeMs / 1000.0)
    }

    /** Vorgeschlagene Menge für eine Erinnerung (g KH bzw. ml), gerundet auf 5. */
    fun suggestedAmount(kind: IntakeKind, s: Settings, targets: Targets, r: RideRecord): Int {
        val iv = s.interval(kind)
        val intervalHours = when (iv.basis) {
            IntervalBasis.TIME -> iv.minutes / 60.0
            IntervalBasis.DISTANCE -> averageSpeedMps(r)?.let { iv.km * 1000.0 / it / 3600.0 } ?: 0.5
        }
        val (rate, actual) = when (kind) {
            IntakeKind.FOOD -> targets.carbsPerHour to r.totalCarbs
            IntakeKind.DRINK -> targets.fluidPerHour to r.totalFluid
        }
        val perInterval = rate * intervalHours
        // Rückstand gegenüber dem Soll; im dynamischen Modus das aufsummierte Soll.
        val expected = if (kind == IntakeKind.FOOD && s.targetMode != TargetMode.FIXED && r.hasBurnData) {
            r.carbsExpected
        } else {
            TargetEvaluator.expected(rate, r.rideTimeMs, s.startDelayMin)
        }
        val deficit = expected - actual
        val amount = max(perInterval, deficit).coerceAtMost(perInterval * 2)
        return (Math.round(amount / 5.0) * 5).toInt()
    }
}
