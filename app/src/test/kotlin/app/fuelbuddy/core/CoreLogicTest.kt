package app.fuelbuddy.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreLogicTest {
    private val min = 60_000L
    private val s = Settings() // Essen 30 min, Trinken 20 min, Start 20 min, 60 g/h, 500 ml/h
    private val gel = s.product("gel")!!
    private val sip = s.product("sip")!!

    private fun ride(t: Long, d: Double = 0.0, intakes: List<Intake> = emptyList()) =
        RideRecord(startedAt = 0, rideTimeMs = t, distanceM = d, intakes = intakes)

    @Test
    fun firstReminderRespectsStartDelay() {
        val food = ReminderPlanner.nextDue(IntakeKind.FOOD, s, ride(0))!!
        val drink = ReminderPlanner.nextDue(IntakeKind.DRINK, s, ride(0))!!
        assertEquals(30 * min, food.timeMs)
        assertEquals(20 * min, drink.timeMs) // max(20 Intervall, 20 Verzögerung)
        val longDelay = s.copy(startDelayMin = 45)
        assertEquals(45 * min, ReminderPlanner.nextDue(IntakeKind.FOOD, longDelay, ride(0))!!.timeMs)
    }

    @Test
    fun intakeShiftsNextReminder() {
        val r = ride(40 * min, intakes = listOf(Intake.of(gel, 25 * min, 0.0, 0)))
        assertEquals(55 * min, ReminderPlanner.nextDue(IntakeKind.FOOD, s, r)!!.timeMs)
    }

    @Test
    fun smallSipDoesNotResetFood() {
        assertFalse(sip.resetsFood)
        assertTrue(sip.resetsDrink)
        assertTrue(gel.resetsFood)
        assertFalse(gel.resetsDrink)
    }

    @Test
    fun ignoredReminderWaitsFullIntervalOrRepeat() {
        val r = ride(31 * min).withReminder(IntakeKind.FOOD, ReminderMark(30 * min, 0.0))
        assertEquals(60 * min, ReminderPlanner.nextDue(IntakeKind.FOOD, s, r)!!.timeMs)
        val nag = s.copy(repeatAfterMin = 5)
        assertEquals(35 * min, ReminderPlanner.nextDue(IntakeKind.FOOD, nag, r)!!.timeMs)
    }

    @Test
    fun distanceBasis() {
        val ds = s.copy(food = s.food.copy(basis = IntervalBasis.DISTANCE, km = 15.0))
        val due = ReminderPlanner.nextDue(IntakeKind.FOOD, ds, ride(10 * min, 16_000.0))!!
        assertEquals(15_000.0, due.distanceM!!, 0.1)
        assertFalse("Startverzögerung gilt auch bei Distanz", due.isReached(10 * min, 16_000.0))
        assertTrue(due.isReached(21 * min, 16_000.0))
    }

    @Test
    fun disabledIntervalHasNoReminder() {
        val off = s.copy(drink = s.drink.copy(enabled = false))
        assertNull(ReminderPlanner.nextDue(IntakeKind.DRINK, off, ride(0)))
    }

    @Test
    fun trafficLight() {
        // 80 min Fahrt, 20 min Verzögerung → Soll 60 g
        val t = 80 * min
        assertEquals(FuelStatus.OK, TargetEvaluator.status(55.0, 60.0, t, 20))
        assertEquals(FuelStatus.WARN, TargetEvaluator.status(45.0, 60.0, t, 20))
        assertEquals(FuelStatus.BAD, TargetEvaluator.status(30.0, 60.0, t, 20))
        // vor Ende der Startverzögerung keine Bewertung
        assertEquals(FuelStatus.NEUTRAL, TargetEvaluator.status(0.0, 60.0, 10 * min, 20))
    }

    @Test
    fun suggestedAmountCoversDeficitButIsCapped() {
        val targets = FixedTargetStrategy.targets(s, IntensityContext(0))
        assertEquals(30, ReminderPlanner.suggestedAmount(IntakeKind.FOOD, s, targets, ride(50 * min)))
        // 2 h ohne Essen: Defizit 100 g, aber gedeckelt auf 2 × 30 g
        assertEquals(60, ReminderPlanner.suggestedAmount(IntakeKind.FOOD, s, targets, ride(120 * min)))
    }

    @Test
    fun snapshotPicksOverdueFirst() {
        val r = ride(25 * min, intakes = listOf(Intake.of(gel, 1 * min, 0.0, 0)))
        val snap = FuelSnapshot.compute(s, r, RideStatus.RECORDING, null)
        assertNotNull(snap.next)
        val next = snap.next!!
        assertEquals(IntakeKind.DRINK, next.kind)
        assertTrue(next.overdue)
        assertEquals(25.0, snap.carbs.total, 0.01)
        assertEquals(gel.id, snap.activeProduct?.id)
    }

    @Test
    fun format() {
        assertEquals("12:30", Format.mmss(750_000))
        assertEquals("1:02:03", Format.mmss(3_723_000))
        assertEquals("1,2 l", Format.volume(1200.0))
    }
}
