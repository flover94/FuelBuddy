package app.fuelbuddy.extension

import app.fuelbuddy.BuildConfig
import app.fuelbuddy.FuelBuddyApp
import app.fuelbuddy.engine.FuelAction
import io.hammerhead.karooext.KarooSystemService
import io.hammerhead.karooext.extension.KarooExtension
import io.hammerhead.karooext.internal.Emitter
import io.hammerhead.karooext.models.FitEffect
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import timber.log.Timber

/** Vom Karoo-System gebundener Dienst: Datenfelder, Aktionen, FIT-Felder. */
class FuelBuddyExtension : KarooExtension(EXTENSION_ID, BuildConfig.VERSION_NAME) {

    private val karooSystem by lazy { KarooSystemService(this) }
    private var engineJob: Job? = null

    override val types by lazy { FieldKind.entries.map { FuelDataType(extension, it) } }

    override fun onCreate() {
        super.onCreate()
        karooSystem.connect { connected -> Timber.i("Karoo verbunden: $connected") }
        engineJob = FuelBuddyApp.instance.engine.start(karooSystem)
    }

    override fun startFit(emitter: Emitter<FitEffect>) {
        val job = CoroutineScope(Dispatchers.Default).launch {
            FuelBuddyApp.instance.engine.fitEffects.collect { emitter.onNext(it) }
        }
        emitter.setCancellable { job.cancel() }
    }

    override fun onBonusAction(actionId: String) {
        FuelAction.fromId(actionId)?.let { FuelBuddyApp.instance.engine.handle(it) }
            ?: Timber.w("Unbekannte Aktion $actionId")
    }

    override fun onDestroy() {
        engineJob?.cancel()
        engineJob = null
        FuelBuddyApp.instance.engine.stop()
        karooSystem.disconnect()
        super.onDestroy()
    }

    companion object {
        const val EXTENSION_ID = "fuelbuddy"
    }
}
