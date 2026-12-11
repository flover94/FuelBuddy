package app.fuelbuddy.core

enum class RideStatus { IDLE, RECORDING, PAUSED }

data class Metric(
    val total: Double,
    val perHour: Double?,
    val targetPerHour: Double,
    val status: FuelStatus,
)

data class NextReminder(
    val kind: IntakeKind,
    /** Restzeit (ms) – exakt bei Zeitbasis, geschätzt bei Distanzbasis (falls möglich). */
    val remainingMs: Long?,
    /** Restdistanz (m) bei Distanzbasis. */
    val remainingM: Double?,
    val basis: IntervalBasis,
) {
    val overdue: Boolean
        get() = when (basis) {
            IntervalBasis.TIME -> (remainingMs ?: 1) <= 0
            IntervalBasis.DISTANCE -> (remainingM ?: 1.0) <= 0.0
        }
}

/** Alles, was die Datenfelder anzeigen. Wird aus Einstellungen + Fahrtzustand berechnet. */
data class FuelSnapshot(
    val status: RideStatus,
    val rideTimeMs: Long,
    val distanceM: Double,
    val carbs: Metric,
    val fluid: Metric,
    val sodium: Metric,
    val nextFood: NextReminder?,
    val nextDrink: NextReminder?,
    val activeProduct: Product?,
    val intakeCount: Int,
    val lastIntake: Intake?,
) {
    /** Die als Nächstes fällige Erinnerung (Essen oder Trinken). */
    val next: NextReminder?
        get() {
            val candidates = listOfNotNull(nextFood, nextDrink)
            if (candidates.isEmpty()) return null
            candidates.firstOrNull { it.overdue }?.let { return it }
            return candidates.minByOrNull { it.remainingMs ?: Long.MAX_VALUE }
        }

    companion object {
        fun compute(
            s: Settings,
            r: RideRecord?,
            status: RideStatus,
            activeProductId: String?,
            strategy: TargetStrategy = FixedTargetStrategy,
        ): FuelSnapshot {
            val ride = r ?: RideRecord(startedAt = 0)
            val t = strategy.targets(s, IntensityContext(ride.rideTimeMs))
            fun metric(total: Double, rate: Double) = Metric(
                total = total,
                perHour = TargetEvaluator.perHour(total, ride.rideTimeMs),
                targetPerHour = rate,
                status = if (r == null) FuelStatus.NEUTRAL else TargetEvaluator.status(total, rate, ride.rideTimeMs, s.startDelayMin),
            )
            fun next(kind: IntakeKind): NextReminder? {
                if (r == null) return null
                val due = ReminderPlanner.nextDue(kind, s, ride) ?: return null
                return NextReminder(
                    kind = kind,
                    remainingMs = ReminderPlanner.estimatedRemainingMs(due, ride),
                    remainingM = due.remainingM(ride.distanceM),
                    basis = s.interval(kind).basis,
                )
            }
            return FuelSnapshot(
                status = if (r == null) RideStatus.IDLE else status,
                rideTimeMs = ride.rideTimeMs,
                distanceM = ride.distanceM,
                carbs = metric(ride.totalCarbs, t.carbsPerHour),
                fluid = metric(ride.totalFluid, t.fluidPerHour),
                sodium = metric(ride.totalSodium, t.sodiumPerHour),
                nextFood = next(IntakeKind.FOOD),
                nextDrink = next(IntakeKind.DRINK),
                activeProduct = s.product(activeProductId) ?: s.defaultFood,
                intakeCount = ride.intakes.size,
                lastIntake = ride.intakes.lastOrNull(),
            )
        }

        /** Beispielwerte für die Vorschau im Profil-Editor des Karoo. */
        fun preview(s: Settings): FuelSnapshot = FuelSnapshot(
            status = RideStatus.RECORDING,
            rideTimeMs = 95 * 60_000L,
            distanceM = 48_000.0,
            carbs = Metric(98.0, 62.0, s.carbsPerHour.toDouble(), FuelStatus.OK),
            fluid = Metric(650.0, 410.0, s.fluidPerHour.toDouble(), FuelStatus.WARN),
            sodium = Metric(400.0, 250.0, s.sodiumPerHour.toDouble(), FuelStatus.NEUTRAL),
            nextFood = NextReminder(IntakeKind.FOOD, 12 * 60_000L + 30_000, null, IntervalBasis.TIME),
            nextDrink = NextReminder(IntakeKind.DRINK, 4 * 60_000L + 5_000, null, IntervalBasis.TIME),
            activeProduct = s.defaultFood,
            intakeCount = 6,
            lastIntake = null,
        )
    }
}
