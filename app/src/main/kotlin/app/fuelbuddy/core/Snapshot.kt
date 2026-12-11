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

/**
 * Stufe 2: Verbrauchsschätzung.
 * @param estimated true bei Schätzung über die Herzfrequenz (ungenauer, Anzeige mit „~“)
 * @param waiting Modus ist aktiv, aber vom Karoo kommen noch keine Energiedaten
 */
data class BurnInfo(
    val burned: Double,
    val deficit: Double,
    val ratePerHour: Double?,
    val estimated: Boolean,
    val warnG: Int,
    val waiting: Boolean = false,
) {
    val status: FuelStatus
        get() = when {
            waiting || warnG <= 0 -> FuelStatus.NEUTRAL
            deficit < warnG * 0.5 -> FuelStatus.OK
            deficit < warnG -> FuelStatus.WARN
            else -> FuelStatus.BAD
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
    /** Gewähltes Produkt je Art (= Standardprodukt aus den Einstellungen). */
    val foodProduct: Product?,
    val drinkProduct: Product?,
    val intakeCount: Int,
    val lastIntake: Intake?,
    /** null im festen Modus. */
    val burn: BurnInfo? = null,
) {
    fun product(kind: IntakeKind) = if (kind == IntakeKind.FOOD) foodProduct else drinkProduct

    /** Produkt der als Nächstes fälligen Art. */
    val activeProduct: Product? get() = product(next?.kind ?: IntakeKind.FOOD)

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
            strategy: TargetStrategy = AdaptiveTargetStrategy,
        ): FuelSnapshot {
            val ride = r ?: RideRecord(startedAt = 0)
            val t = strategy.targets(s, IntensityContext(ride.rideTimeMs, ride.dynamicCarbsPerHour))
            val dynamic = s.targetMode != TargetMode.FIXED && ride.hasBurnData
            fun metric(total: Double, rate: Double, expected: Double? = null) = Metric(
                total = total,
                perHour = TargetEvaluator.perHour(total, ride.rideTimeMs),
                targetPerHour = rate,
                status = when {
                    r == null -> FuelStatus.NEUTRAL
                    expected != null -> TargetEvaluator.statusVsExpected(total, expected, rate)
                    else -> TargetEvaluator.status(total, rate, ride.rideTimeMs, s.startDelayMin)
                },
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
                carbs = metric(ride.totalCarbs, t.carbsPerHour, ride.carbsExpected.takeIf { dynamic }),
                fluid = metric(ride.totalFluid, t.fluidPerHour),
                sodium = metric(ride.totalSodium, t.sodiumPerHour),
                nextFood = next(IntakeKind.FOOD),
                nextDrink = next(IntakeKind.DRINK),
                foodProduct = s.defaultFood,
                drinkProduct = s.defaultDrink,
                intakeCount = ride.intakes.size,
                lastIntake = ride.intakes.lastOrNull(),
                burn = if (r != null && s.targetMode != TargetMode.FIXED) {
                    BurnInfo(
                        burned = ride.carbsBurned,
                        deficit = ride.carbsDeficit,
                        ratePerHour = ride.burnRatePerHour,
                        estimated = ride.burnSource == BurnSource.HEART_RATE,
                        warnG = s.deficitWarnG,
                        waiting = !ride.hasBurnData,
                    )
                } else {
                    null
                },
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
            foodProduct = s.defaultFood,
            drinkProduct = s.defaultDrink,
            intakeCount = 6,
            lastIntake = null,
            burn = BurnInfo(burned = 260.0, deficit = 162.0, ratePerHour = 150.0, estimated = false, warnG = s.deficitWarnG),
        )
    }
}
