package app.fuelbuddy.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CarbBurnTest {
    private val power = Settings(targetMode = TargetMode.POWER, startDelayMin = 0)
    private val profile = RiderProfile(ftp = 250, maxHr = 190)

    @Test
    fun carbFractionInterpolates() {
        assertEquals(0.45, CarbBurn.carbFraction(0.4), 1e-9)
        assertEquals(0.625, CarbBurn.carbFraction(0.70), 1e-9)
        assertEquals(0.95, CarbBurn.carbFraction(1.2), 1e-9)
    }

    @Test
    fun targetIsClampedToMinAndMax() {
        assertEquals(30.0, CarbBurn.target(20.0, 90), 1e-9)
        assertEquals(60.0, CarbBurn.target(100.0, 90), 1e-9)
        assertEquals(90.0, CarbBurn.target(250.0, 90), 1e-9)
        assertEquals(60.0, CarbBurn.target(250.0, 60), 1e-9)
    }

    @Test
    fun hrIntensityNeedsProfile() {
        assertNull(CarbBurn.hrIntensity(150.0, 0))
        assertEquals(0.65, CarbBurn.hrIntensity(152.0, 190)!!, 1e-9) // 80 % HFmax
    }

    /** Eine Stunde bei 200 W (IF 0,8) mit 1-s-Ticks simulieren. */
    private fun rideOneHour(s: Settings, src: (Int) -> EnergySample): RideRecord {
        var r = RideRecord(startedAt = 0)
        for (sec in 0..3600) {
            r = BurnTracker.step(r, s, src(sec), profile, if (sec == 0) 0 else 1000, recording = true)
            r = r.copy(rideTimeMs = sec * 1000L)
        }
        return r
    }

    @Test
    fun powerModeEstimatesBurnAndTarget() {
        // 200 W ⇒ 0,2 kJ/s ⇒ 720 kJ/h; IF 0,8 ⇒ KH-Anteil 77,5 % ⇒ ~139 g/h
        val r = rideOneHour(power) { sec -> EnergySample(sec * 0.2, null, 200.0, 140.0) }
        assertEquals(139.5, r.carbsBurned, 1.0)
        assertEquals(BurnSource.POWER, r.burnSource)
        assertEquals(139.5, r.burnRatePerHour!!, 2.0)
        // Ziel = 60 % von ~139 = ~84 g/h (unter der Obergrenze 90)
        assertEquals(83.7, r.dynamicCarbsPerHour!!, 1.5)
        // Soll: erste 5 min Startwert 60 g/h, danach ~84 g/h
        assertEquals(81.7, r.carbsExpected, 3.0)
    }

    @Test
    fun powerModeFallsBackToHeartRateWithoutPowermeter() {
        val r = rideOneHour(power) { sec -> EnergySample(null, sec * 0.25, null, 152.0) }
        assertEquals(BurnSource.HEART_RATE, r.burnSource)
        // 900 kcal/h, IF 0,65 ⇒ 55 % ⇒ ~124 g/h
        assertEquals(123.75, r.carbsBurned, 1.0)
    }

    @Test
    fun heartRateOnlyEstimatesWorkFromFtp() {
        // Karoo liefert ohne Powermeter keine Kalorien: 80 % HFmax ⇒ IF 0,65 ⇒ 162,5 W ⇒ 585 kJ/h ⇒ 55 % ⇒ ~80 g/h
        val r = rideOneHour(power) { EnergySample(null, null, null, 152.0) }
        assertEquals(BurnSource.HEART_RATE, r.burnSource)
        assertEquals(80.4, r.carbsBurned, 1.0)
        assertEquals(48.3, r.dynamicCarbsPerHour!!, 1.0)
    }

    @Test
    fun fixedModeDoesNothing() {
        val r = rideOneHour(Settings()) { sec -> EnergySample(sec * 0.2, null, 200.0, 140.0) }
        assertEquals(0.0, r.carbsBurned, 0.0)
        assertNull(r.burnSource)
    }

    @Test
    fun pauseAndJumpsAreNotCounted() {
        val s = power
        var r = RideRecord(startedAt = 0)
        r = BurnTracker.step(r, s, EnergySample(100.0, null, 200.0, null), profile, 0, true)
        // Pause: Baseline wird nachgeführt, aber nichts verbucht
        r = BurnTracker.step(r, s, EnergySample(150.0, null, 200.0, null), profile, 1000, recording = false)
        assertEquals(0.0, r.carbsBurned, 0.0)
        assertEquals(150.0, r.lastEnergy!!, 0.0)
        // Sprung um 500 kJ in 1 s (Neustart) wird verworfen
        r = BurnTracker.step(r, s, EnergySample(650.0, null, 200.0, null), profile, 1000, recording = true)
        assertEquals(0.0, r.carbsBurned, 0.0)
    }

    @Test
    fun snapshotUsesDynamicTargetAndDeficit() {
        val r = rideOneHour(power) { sec -> EnergySample(sec * 0.2, null, 200.0, 140.0) }
            .copy(intakes = listOf(Intake.of(Settings.DEFAULT_PRODUCTS[0], 0, 0.0, 0)))
        val snap = FuelSnapshot.compute(power, r, RideStatus.RECORDING)
        assertEquals(r.dynamicCarbsPerHour!!, snap.carbs.targetPerHour, 1e-9)
        assertEquals(FuelStatus.BAD, snap.carbs.status) // 25 g von ~80 g Soll
        val burn = snap.burn!!
        assertEquals(r.carbsBurned - 25.0, burn.deficit, 1e-9)
        assertEquals(FuelStatus.WARN, burn.status) // ~115 g: über der Hälfte von 200 g
    }
}
