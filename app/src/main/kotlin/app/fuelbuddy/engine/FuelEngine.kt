package app.fuelbuddy.engine

import android.content.Context
import app.fuelbuddy.R
import app.fuelbuddy.core.Format
import app.fuelbuddy.core.FuelSnapshot
import app.fuelbuddy.core.Intake
import app.fuelbuddy.core.IntakeKind
import app.fuelbuddy.core.IntensityContext
import app.fuelbuddy.core.IntervalBasis
import app.fuelbuddy.core.Product
import app.fuelbuddy.core.ReminderMark
import app.fuelbuddy.core.ReminderPlanner
import app.fuelbuddy.core.RideRecord
import app.fuelbuddy.core.RideStatus
import app.fuelbuddy.core.RideSummary
import app.fuelbuddy.core.Settings
import app.fuelbuddy.core.TargetStrategy
import app.fuelbuddy.data.RideStore
import app.fuelbuddy.data.SettingsRepository
import io.hammerhead.karooext.KarooSystemService
import io.hammerhead.karooext.models.DataType
import io.hammerhead.karooext.models.FitEffect
import io.hammerhead.karooext.models.InRideAlert
import io.hammerhead.karooext.models.OnNavigationState
import io.hammerhead.karooext.models.PlayBeepPattern
import io.hammerhead.karooext.models.RideState
import io.hammerhead.karooext.models.SystemNotification
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import app.fuelbuddy.core.AdaptiveTargetStrategy
import app.fuelbuddy.core.BurnSource
import app.fuelbuddy.core.BurnTracker
import app.fuelbuddy.core.EnergySample
import app.fuelbuddy.core.RiderProfile
import app.fuelbuddy.core.TargetMode
import io.hammerhead.karooext.models.UserProfile
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChangedBy
import timber.log.Timber
import kotlin.math.roundToInt

/** Aktionen, die über Datenfeld-Tipp oder Controller-Taste (BonusAction) ausgelöst werden. */
enum class FuelAction(val id: String) {
    LOG_FOOD("log-food"),
    LOG_DRINK("log-drink"),
    LOG_ACTIVE("log-active"),
    LOG_NEXT("log-next"),
    NEXT_PRODUCT("next-product"),
    CYCLE_FOOD("cycle-food"),
    CYCLE_DRINK("cycle-drink"),
    UNDO("undo"),
    ;

    companion object {
        fun fromId(id: String?) = entries.firstOrNull { it.id == id }
    }
}

/**
 * Herzstück: verfolgt die Fahrt, löst Erinnerungen aus, nimmt Aufnahmen entgegen
 * und liefert den [snapshot] für alle Datenfelder.
 *
 * Getaktet wird ausschließlich über SDK-Streams (Fahrzeit, Distanz) – kein eigener Timer.
 * Die Streams werden nur abonniert, solange eine Aufzeichnung existiert.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class FuelEngine(
    private val context: Context,
    private val settingsRepo: SettingsRepository,
    private val store: RideStore,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mutex = Mutex()

    /** Stufe 2: hier je nach settings.targetMode eine leistungs-/HF-basierte Strategie wählen. */
    private val strategy: TargetStrategy = AdaptiveTargetStrategy

    /** FTP und max. HF aus dem Karoo-Profil (Stufe 2). */
    @Volatile private var profile: RiderProfile? = null

    private val ride = MutableStateFlow(store.loadCurrent())
    private val status = MutableStateFlow(RideStatus.IDLE)
    private val fit = MutableSharedFlow<FitEffect>(extraBufferCapacity = 32, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    private var karoo: KarooSystemService? = null
    private var lastPersistMs = 0L

    val fitEffects: SharedFlow<FitEffect> = fit

    val snapshot: StateFlow<FuelSnapshot> =
        combine(settingsRepo.settings, ride, status) { s, r, st ->
            FuelSnapshot.compute(s, r, st, strategy)
        }.stateIn(
            scope,
            SharingStarted.Eagerly,
            FuelSnapshot.compute(settingsRepo.current, ride.value, status.value, strategy),
        )

    private val settings: Settings get() = settingsRepo.current

    /** Startet die Verarbeitung; wird vom Extension-Service aufgerufen. */
    fun start(karoo: KarooSystemService): Job {
        this.karoo = karoo
        return scope.launch {
            launch { karoo.consumerFlow<RideState>().collect { onRideState(it) } }
            launch { karoo.consumerFlow<UserProfile>().collect { profile = RiderProfile(it.ftp, it.maxHr, it.weight.toDouble()) } }
            launch {
                // Nur während einer Aufzeichnung abonnieren; Energie-Streams nur im dynamischen Modus.
                combine(
                    status.map { it != RideStatus.IDLE }.distinctUntilChanged(),
                    settingsRepo.settings.map { it.targetMode != TargetMode.FIXED }.distinctUntilChanged(),
                ) { active, dynamic -> active to dynamic }
                    .flatMapLatest { (active, dynamic) -> if (active) tickFlow(karoo, dynamic) else emptyFlow() }
                    .collect { onTick(it) }
            }
            launch { routePositionFlow(karoo).collect { (pos, climbs) -> onRoutePosition(pos, climbs) } }
        }
    }

    fun stop() {
        karoo = null
    }

    // ---------------------------------------------------------------- Streams

    private data class Tick(val rideTimeMs: Long, val distanceM: Double?, val energy: EnergySample?)

    private fun tickFlow(karoo: KarooSystemService, dynamic: Boolean): Flow<Tick> {
        val base = combine(
            // ELAPSED_TIME = "Ride Time" (ms, ohne Pausen)
            karoo.singleValueFlow(DataType.Type.ELAPSED_TIME).mapNotNull { it },
            karoo.singleValueFlow(DataType.Type.DISTANCE).onStart { emit(null) },
        ) { t, d -> Tick(t.toLong(), d, null) }
        if (!dynamic) return base
        val energy = combine(
            karoo.singleValueFlow(DataType.Type.ENERGY_OUTPUT).onStart { emit(null) },
            karoo.singleValueFlow(DataType.Type.CALORIES).onStart { emit(null) },
            karoo.singleValueFlow(DataType.Type.SMOOTHED_20M_AVERAGE_POWER).onStart { emit(null) },
            karoo.singleValueFlow(DataType.Type.HEART_RATE).onStart { emit(null) },
        ) { kj, kcal, p20, hr -> EnergySample(kj, kcal, p20, hr) }
        // Takt bleibt die Fahrzeit: Energie-Updates allein lösen keinen Tick aus.
        return combine(base, energy) { tick, e -> tick.copy(energy = e) }
            .distinctUntilChangedBy { it.rideTimeMs }
    }

    private data class RouteClimbs(val climbs: List<OnNavigationState.NavigationState.Climb>)

    /** Position auf der Route (m) + Anstiege; nur aktiv bei Navigation und eingeschalteter Option. */
    private fun routePositionFlow(karoo: KarooSystemService) =
        combine(settingsRepo.settings.map { it.climbPreempt }.distinctUntilChanged(), karoo.consumerFlow<OnNavigationState>()) { on, nav ->
            if (on) nav.state as? OnNavigationState.NavigationState.NavigatingRoute else null
        }.flatMapLatest { route ->
            // Bei umgekehrter Route ist die Bedeutung von startDistance nicht dokumentiert → auslassen.
            if (route == null || route.reversed || route.climbs.isEmpty()) {
                emptyFlow<Pair<Double, RouteClimbs>>()
            } else {
                karoo.singleValueFlow(DataType.Type.DISTANCE_TO_DESTINATION)
                    .mapNotNull { toDest -> toDest?.let { route.routeDistance - it } }
                    .map { it to RouteClimbs(route.climbs) }
            }
        }

    // ---------------------------------------------------------------- Ereignisse

    private suspend fun onRideState(state: RideState) {
        val newStatus = when (state) {
            is RideState.Idle -> RideStatus.IDLE
            is RideState.Recording -> RideStatus.RECORDING
            is RideState.Paused -> RideStatus.PAUSED
        }
        mutex.withLock {
            val current = ride.value
            if (newStatus == RideStatus.IDLE) {
                current?.let { finishRide(it) }
                ride.value = null
            } else if (current == null) {
                val fresh = RideRecord(startedAt = System.currentTimeMillis())
                ride.value = fresh
                store.saveCurrent(fresh)
            }
            status.value = newStatus
        }
        if (newStatus == RideStatus.PAUSED) ride.value?.let { emitSession(it) }
        Timber.d("RideState $state")
    }

    private suspend fun onTick(tick: Tick) {
        mutex.withLock {
            val r = ride.value ?: return
            val s = settings
            val recording = status.value == RideStatus.RECORDING
            var updated = r
            if (tick.energy != null) {
                val dt = (tick.rideTimeMs - r.rideTimeMs).takeIf { it in 1..MAX_TICK_GAP_MS } ?: 0L
                updated = BurnTracker.step(updated, s, tick.energy, profile, dt, recording)
            }
            updated = updated.copy(rideTimeMs = tick.rideTimeMs, distanceM = tick.distanceM ?: r.distanceM)
            var changed = false
            if (recording) {
                val foodDue = isDue(IntakeKind.FOOD, s, updated)
                val drinkDue = isDue(IntakeKind.DRINK, s, updated)
                if (foodDue || drinkDue) {
                    // Steht die andere Erinnerung ohnehin in < 2 min an, gleich zusammen melden.
                    val food = foodDue || dueSoon(IntakeKind.FOOD, s, updated)
                    val drink = drinkDue || dueSoon(IntakeKind.DRINK, s, updated)
                    remind(food, drink, s, updated, climbNote = null)
                    val mark = ReminderMark(updated.rideTimeMs, updated.distanceM)
                    if (food) updated = updated.withReminder(IntakeKind.FOOD, mark)
                    if (drink) updated = updated.withReminder(IntakeKind.DRINK, mark)
                    changed = true
                }
                deficitWarning(s, updated)?.let { updated = it; changed = true }
                if (s.writeFit) fit.tryEmit(FitFields.record(updated))
            }
            ride.value = updated
            if (changed || tick.rideTimeMs - lastPersistMs > 60_000) persist(updated)
        }
    }

    private suspend fun onRoutePosition(positionM: Double, route: RouteClimbs) {
        mutex.withLock {
            val r = ride.value ?: return
            if (status.value != RideStatus.RECORDING) return
            val s = settings
            val climb = route.climbs.firstOrNull { candidate ->
                val ahead = candidate.startDistance - positionM
                ahead in 0.0..CLIMB_LOOKAHEAD_M &&
                    (candidate.length >= MIN_CLIMB_LENGTH_M || candidate.totalElevation >= MIN_CLIMB_GAIN_M) &&
                    climbKey(candidate) !in r.climbsAlerted
            } ?: return
            val due = ReminderPlanner.nextDue(IntakeKind.FOOD, s, r) ?: return
            val remaining = ReminderPlanner.estimatedRemainingMs(due, r)
            val remainingM = due.remainingM(r.distanceM)
            val soon = (remaining != null && remaining <= CLIMB_PREEMPT_WINDOW_MS) ||
                (remaining == null && remainingM != null && remainingM <= CLIMB_PREEMPT_WINDOW_M)
            var updated = r.copy(climbsAlerted = r.climbsAlerted + climbKey(climb))
            if (soon && r.rideTimeMs >= s.startDelayMin * 60_000L) {
                val note = context.getString(
                    R.string.alert_climb_detail,
                    Format.meters(climb.startDistance - positionM),
                    Format.km(climb.length),
                    climb.grade,
                )
                remind(food = true, drink = false, s = s, r = r, climbNote = Pair(climb.startDistance - positionM, note))
                updated = updated.withReminder(IntakeKind.FOOD, ReminderMark(r.rideTimeMs, r.distanceM))
            }
            ride.value = updated
            persist(updated)
        }
    }

    private fun climbKey(climb: OnNavigationState.NavigationState.Climb) = climb.startDistance.roundToInt().toLong()

    // ---------------------------------------------------------------- Aktionen

    fun handle(action: FuelAction) {
        scope.launch {
            val s = settings
            when (action) {
                FuelAction.LOG_FOOD -> s.defaultFood?.let { log(it) }
                FuelAction.LOG_DRINK -> s.defaultDrink?.let { log(it) }
                FuelAction.LOG_ACTIVE, FuelAction.LOG_NEXT -> snapshot.value.activeProduct?.let { log(it) }
                FuelAction.NEXT_PRODUCT -> cycleProduct(snapshot.value.next?.kind ?: IntakeKind.FOOD)
                FuelAction.CYCLE_FOOD -> cycleProduct(IntakeKind.FOOD)
                FuelAction.CYCLE_DRINK -> cycleProduct(IntakeKind.DRINK)
                FuelAction.UNDO -> undo()
            }
        }
    }

    suspend fun log(product: Product) {
        val logged = mutex.withLock {
            val r = ride.value
            if (r == null || status.value == RideStatus.IDLE) return@withLock null
            val updated = r.copy(intakes = r.intakes + Intake.of(product, r.rideTimeMs, r.distanceM, System.currentTimeMillis()))
            ride.value = updated
            persist(updated)
            updated
        }
        if (logged == null) {
            alert(ID_FEEDBACK, context.getString(R.string.alert_no_ride), null, 3_000, R.color.alert_neutral, R.drawable.ic_row_fuel)
            return
        }
        emitSession(logged)
        alert(
            ID_FEEDBACK,
            context.getString(R.string.alert_logged, product.label),
            context.getString(R.string.alert_logged_detail, Format.int(logged.totalCarbs), Format.volume(logged.totalFluid)),
            2_500,
            R.color.alert_ok,
            R.drawable.ic_row_check,
        )
        beep(BEEP_CONFIRM)
    }

    private suspend fun undo() {
        val removed = mutex.withLock {
            val r = ride.value ?: return@withLock null
            val last = r.intakes.lastOrNull() ?: return@withLock null
            val updated = r.copy(intakes = r.intakes.dropLast(1))
            ride.value = updated
            persist(updated)
            last
        } ?: return
        ride.value?.let { emitSession(it) }
        alert(ID_FEEDBACK, context.getString(R.string.alert_undone, removed.name), null, 2_500, R.color.alert_neutral, R.drawable.ic_row_fuel)
    }

    /** Wechselt das Standardprodukt der Art (bleibt gespeichert, wie in den Einstellungen gewählt). */
    private fun cycleProduct(kind: IntakeKind) {
        val s = settings
        val food = kind == IntakeKind.FOOD
        val products = s.products.filter { if (food) it.resetsFood else it.resetsDrink }
        if (products.isEmpty()) return
        val current = if (food) s.defaultFood else s.defaultDrink
        val next = products[(products.indexOfFirst { it.id == current?.id } + 1).mod(products.size)]
        settingsRepo.update { if (food) it.copy(defaultFoodId = next.id) else it.copy(defaultDrinkId = next.id) }
        alert(ID_FEEDBACK, next.label, describe(next), 1_500, R.color.alert_neutral, if (food) R.drawable.ic_row_carbs else R.drawable.ic_row_drink)
    }

    // ---------------------------------------------------------------- Helfer

    private fun isDue(kind: IntakeKind, s: Settings, r: RideRecord) =
        ReminderPlanner.nextDue(kind, s, r)?.isReached(r.rideTimeMs, r.distanceM) == true

    private fun dueSoon(kind: IntakeKind, s: Settings, r: RideRecord): Boolean {
        val due = ReminderPlanner.nextDue(kind, s, r) ?: return false
        if (r.rideTimeMs < due.minTimeMs) return false
        return when (s.interval(kind).basis) {
            IntervalBasis.TIME -> (due.remainingMs(r.rideTimeMs) ?: Long.MAX_VALUE) <= MERGE_WINDOW_MS
            IntervalBasis.DISTANCE -> (ReminderPlanner.estimatedRemainingMs(due, r) ?: Long.MAX_VALUE) <= MERGE_WINDOW_MS
        }
    }

    private fun remind(food: Boolean, drink: Boolean, s: Settings, r: RideRecord, climbNote: Pair<Double, String>?) {
        val targets = strategy.targets(s, IntensityContext(r.rideTimeMs, r.dynamicCarbsPerHour))
        val carbs = ReminderPlanner.suggestedAmount(IntakeKind.FOOD, s, targets, r)
        val fluid = ReminderPlanner.suggestedAmount(IntakeKind.DRINK, s, targets, r)
        val title = when {
            climbNote != null -> context.getString(R.string.alert_climb_title, carbs)
            food && drink -> context.getString(R.string.alert_both_title, carbs, fluid)
            food -> context.getString(R.string.alert_food_title, carbs)
            else -> context.getString(R.string.alert_drink_title, fluid)
        }
        val detail = climbNote?.second ?: context.getString(
            R.string.alert_status_detail,
            Format.int(r.totalCarbs),
            Format.volume(r.totalFluid),
        )
        alert(
            if (food) ID_FOOD else ID_DRINK,
            title,
            detail,
            s.alertDurationSec * 1000L,
            if (food) R.color.alert_food else R.color.alert_drink,
            if (food) R.drawable.ic_row_carbs else R.drawable.ic_row_drink,
        )
        beep(if (food) BEEP_FOOD else BEEP_DRINK)
    }

    /**
     * Warnt, wenn das KH-Defizit die Schwelle erreicht; danach erst wieder 50 g später.
     * Sinkt das Defizit deutlich unter die Schwelle, ist die nächste Überschreitung wieder neu.
     */
    private fun deficitWarning(s: Settings, r: RideRecord): RideRecord? {
        if (s.targetMode == TargetMode.FIXED || s.deficitWarnG <= 0 || !r.hasBurnData) return null
        val deficit = r.carbsDeficit
        if (r.lastDeficitAlertG > 0 && deficit < s.deficitWarnG - DEFICIT_REARM_G) return r.copy(lastDeficitAlertG = 0.0)
        val threshold = if (r.lastDeficitAlertG > 0) r.lastDeficitAlertG + DEFICIT_REARM_G else s.deficitWarnG.toDouble()
        if (deficit < threshold) return null
        val targets = strategy.targets(s, IntensityContext(r.rideTimeMs, r.dynamicCarbsPerHour))
        val amount = ReminderPlanner.suggestedAmount(IntakeKind.FOOD, s, targets, r)
        val tilde = if (r.burnSource == BurnSource.HEART_RATE) "~" else ""
        alert(
            ID_DEFICIT,
            context.getString(R.string.alert_deficit_title, tilde + Format.int(deficit)),
            context.getString(R.string.alert_deficit_detail, amount),
            s.alertDurationSec * 1000L,
            R.color.alert_bad,
            R.drawable.ic_row_carbs,
        )
        beep(BEEP_FOOD)
        return r.copy(lastDeficitAlertG = deficit)
    }

    private fun describe(p: Product): String = buildList {
        if (p.carbsG > 0) add("${Format.int(p.carbsG)} g KH")
        if (p.fluidMl > 0) add(Format.volume(p.fluidMl))
        if (p.sodiumMg > 0) add("${Format.int(p.sodiumMg)} mg Na")
    }.joinToString(" · ")

    private fun alert(id: String, title: String, detail: String?, durationMs: Long, bg: Int, icon: Int) {
        karoo?.dispatch(
            InRideAlert(
                id = id,
                icon = icon,
                title = title,
                detail = detail,
                autoDismissMs = durationMs,
                backgroundColor = bg,
                textColor = R.color.alert_text,
            ),
        )
    }

    private fun beep(tones: List<PlayBeepPattern.Tone>) {
        if (settings.soundEnabled) karoo?.dispatch(PlayBeepPattern(tones))
    }

    private fun emitSession(r: RideRecord) {
        if (settings.writeFit) fit.tryEmit(FitFields.session(r))
    }

    private fun persist(r: RideRecord) {
        lastPersistMs = r.rideTimeMs
        store.saveCurrent(r)
    }

    private fun finishRide(r: RideRecord) {
        store.saveCurrent(null)
        if (r.intakes.isEmpty() && r.rideTimeMs < 60_000) return
        val summary = RideSummary.from(r, settings, System.currentTimeMillis())
        store.saveSummary(summary)
        karoo?.dispatch(
            SystemNotification(
                id = "fuelbuddy-summary",
                header = context.getString(R.string.app_name),
                message = context.getString(
                    R.string.summary_notification,
                    Format.int(summary.totalCarbs),
                    Format.int(summary.carbsPerHour),
                    Format.volume(summary.totalFluid),
                ),
                subText = Format.duration(summary.rideTimeMs),
                actionIntent = "app.fuelbuddy.MAIN",
            ),
        )
    }

    companion object {
        const val ID_FOOD = "fuelbuddy-food"
        const val ID_DRINK = "fuelbuddy-drink"
        const val ID_FEEDBACK = "fuelbuddy-feedback"
        const val ID_DEFICIT = "fuelbuddy-deficit"

        /** Größere Sprünge der Fahrzeit (z. B. nach Neustart) nicht als Verbrauchszeit werten. */
        private const val MAX_TICK_GAP_MS = 10_000L
        private const val DEFICIT_REARM_G = 50.0

        private const val MERGE_WINDOW_MS = 2 * 60_000L
        private const val CLIMB_LOOKAHEAD_M = 1_500.0
        private const val MIN_CLIMB_LENGTH_M = 2_000.0
        private const val MIN_CLIMB_GAIN_M = 150.0
        private const val CLIMB_PREEMPT_WINDOW_MS = 12 * 60_000L
        private const val CLIMB_PREEMPT_WINDOW_M = 5_000.0

        private val BEEP_FOOD = listOf(
            PlayBeepPattern.Tone(2000, 150),
            PlayBeepPattern.Tone(null, 100),
            PlayBeepPattern.Tone(2000, 150),
            PlayBeepPattern.Tone(null, 100),
            PlayBeepPattern.Tone(2600, 250),
        )
        private val BEEP_DRINK = listOf(
            PlayBeepPattern.Tone(2600, 150),
            PlayBeepPattern.Tone(null, 100),
            PlayBeepPattern.Tone(2000, 250),
        )
        private val BEEP_CONFIRM = listOf(PlayBeepPattern.Tone(3000, 80))
    }
}
