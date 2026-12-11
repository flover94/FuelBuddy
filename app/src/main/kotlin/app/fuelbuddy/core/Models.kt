package app.fuelbuddy.core

import kotlinx.serialization.Serializable

/** Art einer Aufnahme bzw. Erinnerung. */
@Serializable
enum class IntakeKind { FOOD, DRINK }

/** Basis eines Erinnerungsintervalls. */
@Serializable
enum class IntervalBasis { TIME, DISTANCE }

/**
 * Wie das KH-Ziel bestimmt wird: fest, aus der Leistung (Powermeter, Fallback Herzfrequenz)
 * oder aus der Herzfrequenz (Kalorienschätzung des Karoo). Siehe [CarbBurn].
 */
@Serializable
enum class TargetMode { FIXED, POWER, HEART_RATE }

/** Ein vordefiniertes Verpflegungsprodukt. */
@Serializable
data class Product(
    val id: String,
    val name: String,
    val emoji: String = "",
    val carbsG: Double = 0.0,
    val fluidMl: Double = 0.0,
    val sodiumMg: Double = 0.0,
) {
    /** Setzt die Essens-Erinnerung zurück: nennenswert KH oder reines Essen (ohne Flüssigkeit). */
    val resetsFood: Boolean get() = carbsG >= FOOD_RESET_MIN_CARBS || (fluidMl <= 0.0 && carbsG > 0.0)

    /** Setzt die Trink-Erinnerung zurück: alles mit Flüssigkeit. */
    val resetsDrink: Boolean get() = fluidMl > 0.0

    fun resets(kind: IntakeKind) = when (kind) {
        IntakeKind.FOOD -> resetsFood
        IntakeKind.DRINK -> resetsDrink
    }

    val label: String get() = if (emoji.isBlank()) name else "$emoji $name"

    companion object {
        const val FOOD_RESET_MIN_CARBS = 15.0
    }
}

@Serializable
data class IntervalSetting(
    val enabled: Boolean = true,
    val basis: IntervalBasis = IntervalBasis.TIME,
    val minutes: Int,
    val km: Double,
)

@Serializable
data class Settings(
    val carbsPerHour: Int = 60,
    val fluidPerHour: Int = 500,
    /** 0 = Natrium-Ziel aus. */
    val sodiumPerHour: Int = 0,
    val food: IntervalSetting = IntervalSetting(minutes = 30, km = 15.0),
    val drink: IntervalSetting = IntervalSetting(minutes = 20, km = 8.0),
    /** Keine Erinnerung vor Ablauf dieser Fahrzeit. */
    val startDelayMin: Int = 20,
    /** Ignorierte Erinnerung nach X min wiederholen; 0 = erst nach vollem Intervall. */
    val repeatAfterMin: Int = 0,
    val soundEnabled: Boolean = true,
    val alertDurationSec: Int = 10,
    /** Essens-Erinnerung vor langem Anstieg vorziehen (nur bei Navigation mit Route). */
    val climbPreempt: Boolean = true,
    val writeFit: Boolean = true,
    val targetMode: TargetMode = TargetMode.FIXED,
    /** Obergrenze des dynamischen KH-Ziels (Darm-Aufnahme). */
    val maxCarbsPerHour: Int = 90,
    /** Warnung ab diesem KH-Defizit (Verbrauch − Aufnahme); 0 = aus. Nur in den dynamischen Modi. */
    val deficitWarnG: Int = 200,
    val products: List<Product> = DEFAULT_PRODUCTS,
    val defaultFoodId: String = "gel",
    val defaultDrinkId: String = "sip",
) {
    fun interval(kind: IntakeKind) = when (kind) {
        IntakeKind.FOOD -> food
        IntakeKind.DRINK -> drink
    }

    fun product(id: String?): Product? = products.firstOrNull { it.id == id }

    val defaultFood: Product? get() = product(defaultFoodId) ?: products.firstOrNull { it.resetsFood }
    val defaultDrink: Product? get() = product(defaultDrinkId) ?: products.firstOrNull { it.resetsDrink }

    /** Werte in sinnvolle Grenzen bringen (Schutz vor Tippfehlern im Einstellungs-Screen). */
    fun sanitized(): Settings = copy(
        carbsPerHour = carbsPerHour.coerceIn(0, 200),
        fluidPerHour = fluidPerHour.coerceIn(0, 2000),
        sodiumPerHour = sodiumPerHour.coerceIn(0, 3000),
        food = food.copy(minutes = food.minutes.coerceIn(5, 180), km = food.km.coerceIn(1.0, 100.0)),
        drink = drink.copy(minutes = drink.minutes.coerceIn(5, 180), km = drink.km.coerceIn(1.0, 100.0)),
        startDelayMin = startDelayMin.coerceIn(0, 120),
        repeatAfterMin = repeatAfterMin.coerceIn(0, 60),
        alertDurationSec = alertDurationSec.coerceIn(3, 60),
        maxCarbsPerHour = maxCarbsPerHour.coerceIn(30, 150),
        deficitWarnG = deficitWarnG.coerceIn(0, 600),
    )

    companion object {
        val DEFAULT_PRODUCTS = listOf(
            Product("gel", "Gel", carbsG = 25.0, sodiumMg = 50.0),
            Product("bar", "Riegel", carbsG = 40.0, sodiumMg = 100.0),
            Product("banana", "Banane", carbsG = 25.0),
            Product("sip", "Schluck Iso", carbsG = 12.0, fluidMl = 150.0, sodiumMg = 100.0),
            Product("bottle", "Flasche Iso", carbsG = 40.0, fluidMl = 500.0, sodiumMg = 350.0),
            Product("water", "Wasser 150 ml", fluidMl = 150.0),
        )
    }
}

/** Eine geloggte Aufnahme. Zeiten/Distanzen beziehen sich auf die Fahrt (ohne Pausen). */
@Serializable
data class Intake(
    val productId: String,
    val name: String,
    val carbsG: Double,
    val fluidMl: Double,
    val sodiumMg: Double,
    val rideTimeMs: Long,
    val distanceM: Double,
    val wallClock: Long,
    val resetsFood: Boolean,
    val resetsDrink: Boolean,
) {
    fun resets(kind: IntakeKind) = when (kind) {
        IntakeKind.FOOD -> resetsFood
        IntakeKind.DRINK -> resetsDrink
    }

    companion object {
        fun of(p: Product, rideTimeMs: Long, distanceM: Double, wallClock: Long) = Intake(
            productId = p.id,
            name = p.label,
            carbsG = p.carbsG,
            fluidMl = p.fluidMl,
            sodiumMg = p.sodiumMg,
            rideTimeMs = rideTimeMs,
            distanceM = distanceM,
            wallClock = wallClock,
            resetsFood = p.resetsFood,
            resetsDrink = p.resetsDrink,
        )
    }
}

/** Zeitpunkt einer ausgelösten Erinnerung. */
@Serializable
data class ReminderMark(val rideTimeMs: Long, val distanceM: Double)

/** Zustand der laufenden Fahrt; wird lokal gespeichert, damit ein Neustart des Dienstes nichts verliert. */
@Serializable
data class RideRecord(
    val startedAt: Long,
    val rideTimeMs: Long = 0,
    val distanceM: Double = 0.0,
    val intakes: List<Intake> = emptyList(),
    val lastFoodReminder: ReminderMark? = null,
    val lastDrinkReminder: ReminderMark? = null,
    /** Startdistanzen (m, gerundet) von Anstiegen, für die schon vorgezogen erinnert wurde. */
    val climbsAlerted: Set<Long> = emptySet(),
    // ---- Stufe 2 (nur in den dynamischen Modi gefüllt)
    /** Geschätzt verbrannte KH (g). */
    val carbsBurned: Double = 0.0,
    /** Aufsummiertes Soll mit dem jeweils gültigen dynamischen Ziel (g). */
    val carbsExpected: Double = 0.0,
    /** Geglättete Verbrauchsrate (g/h). */
    val burnRatePerHour: Double? = null,
    /** Aktuelles dynamisches KH-Ziel (g/h) und wann es gesetzt wurde (Fahrzeit). */
    val dynamicCarbsPerHour: Double? = null,
    val targetSetAtMs: Long? = null,
    /** Letzter kumulierter Energiewert der Quelle (kJ bzw. kcal), für die Differenz pro Tick. */
    val lastEnergy: Double? = null,
    val burnSource: BurnSource? = null,
    /** Defizit beim letzten Warn-Alert (g); 0 = noch keiner bzw. zurückgesetzt. */
    val lastDeficitAlertG: Double = 0.0,
) {
    val totalCarbs: Double get() = intakes.sumOf { it.carbsG }
    val carbsDeficit: Double get() = carbsBurned - totalCarbs
    val hasBurnData: Boolean get() = burnSource != null
    val totalFluid: Double get() = intakes.sumOf { it.fluidMl }
    val totalSodium: Double get() = intakes.sumOf { it.sodiumMg }

    fun lastReminder(kind: IntakeKind) = when (kind) {
        IntakeKind.FOOD -> lastFoodReminder
        IntakeKind.DRINK -> lastDrinkReminder
    }

    fun withReminder(kind: IntakeKind, mark: ReminderMark) = when (kind) {
        IntakeKind.FOOD -> copy(lastFoodReminder = mark)
        IntakeKind.DRINK -> copy(lastDrinkReminder = mark)
    }
}

/** Gespeicherte Zusammenfassung einer beendeten Fahrt. */
@Serializable
data class RideSummary(
    val startedAt: Long,
    val endedAt: Long,
    val rideTimeMs: Long,
    val distanceM: Double,
    val totalCarbs: Double,
    val totalFluid: Double,
    val totalSodium: Double,
    val carbsPerHour: Double,
    val fluidPerHour: Double,
    val sodiumPerHour: Double,
    val targetCarbsPerHour: Int,
    val targetFluidPerHour: Int,
    val intakes: List<Intake>,
    /** Stufe 2: geschätzt verbrannte KH; 0 im festen Modus. */
    val carbsBurned: Double = 0.0,
) {
    companion object {
        fun from(r: RideRecord, s: Settings, endedAt: Long): RideSummary {
            val h = r.rideTimeMs / 3_600_000.0
            fun perH(v: Double) = if (h > 0) v / h else 0.0
            return RideSummary(
                startedAt = r.startedAt,
                endedAt = endedAt,
                rideTimeMs = r.rideTimeMs,
                distanceM = r.distanceM,
                totalCarbs = r.totalCarbs,
                totalFluid = r.totalFluid,
                totalSodium = r.totalSodium,
                carbsPerHour = perH(r.totalCarbs),
                fluidPerHour = perH(r.totalFluid),
                sodiumPerHour = perH(r.totalSodium),
                targetCarbsPerHour = r.dynamicCarbsPerHour?.toInt() ?: s.carbsPerHour,
                targetFluidPerHour = s.fluidPerHour,
                intakes = r.intakes,
                carbsBurned = r.carbsBurned,
            )
        }
    }
}
