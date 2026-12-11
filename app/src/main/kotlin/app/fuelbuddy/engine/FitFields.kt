package app.fuelbuddy.engine

import app.fuelbuddy.core.RideRecord
import app.fuelbuddy.core.TargetEvaluator
import io.hammerhead.karooext.models.DeveloperField
import io.hammerhead.karooext.models.FieldValue
import io.hammerhead.karooext.models.WriteToRecordMesg
import io.hammerhead.karooext.models.WriteToSessionMesg

/**
 * FIT-Developer-Fields von FuelBuddy.
 *
 * Record (1 Hz): kumulierte Summen → in intervals.icu u. a. als Verlauf darstellbar.
 * Session (Fahrtende): Summen, Stundenraten und Anzahl Aufnahmen.
 */
object FitFields {
    private const val FLOAT32: Short = 136
    private const val UINT16: Short = 132

    val carbsTotal = DeveloperField(0, FLOAT32, "carbs_total", "g")
    val fluidTotal = DeveloperField(1, FLOAT32, "fluid_total", "ml")
    val sodiumTotal = DeveloperField(2, FLOAT32, "sodium_total", "mg")
    val carbsPerHour = DeveloperField(3, FLOAT32, "carbs_per_hour", "g/h")
    val fluidPerHour = DeveloperField(4, FLOAT32, "fluid_per_hour", "ml/h")
    val sodiumPerHour = DeveloperField(5, FLOAT32, "sodium_per_hour", "mg/h")
    val intakeCount = DeveloperField(6, UINT16, "intake_count", "")

    /** Stufe 2: geschätzt verbrannte KH (nur im Leistungs-/HF-Modus). */
    val carbsBurned = DeveloperField(7, FLOAT32, "carbs_burned_est", "g")

    fun record(r: RideRecord) = WriteToRecordMesg(
        listOf(
            FieldValue(carbsTotal, r.totalCarbs),
            FieldValue(fluidTotal, r.totalFluid),
            FieldValue(sodiumTotal, r.totalSodium),
        ) + burned(r),
    )

    private fun burned(r: RideRecord) = if (r.hasBurnData) listOf(FieldValue(carbsBurned, r.carbsBurned)) else emptyList()

    fun session(r: RideRecord): WriteToSessionMesg {
        fun perH(v: Double) = TargetEvaluator.perHour(v, r.rideTimeMs) ?: 0.0
        return WriteToSessionMesg(
            listOf(
                FieldValue(carbsTotal, r.totalCarbs),
                FieldValue(fluidTotal, r.totalFluid),
                FieldValue(sodiumTotal, r.totalSodium),
                FieldValue(carbsPerHour, perH(r.totalCarbs)),
                FieldValue(fluidPerHour, perH(r.totalFluid)),
                FieldValue(sodiumPerHour, perH(r.totalSodium)),
                FieldValue(intakeCount, r.intakes.size.toDouble()),
            ) + burned(r),
        )
    }
}
