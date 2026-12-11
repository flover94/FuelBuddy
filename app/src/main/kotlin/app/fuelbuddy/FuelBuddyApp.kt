package app.fuelbuddy

import android.app.Application
import app.fuelbuddy.data.RideStore
import app.fuelbuddy.data.SettingsRepository
import app.fuelbuddy.engine.FuelEngine
import timber.log.Timber

class FuelBuddyApp : Application() {
    val settings by lazy { SettingsRepository(this) }
    val rides by lazy { RideStore(this) }
    val engine by lazy { FuelEngine(this, settings, rides) }

    override fun onCreate() {
        super.onCreate()
        instance = this
        if (BuildConfig.DEBUG) Timber.plant(Timber.DebugTree())
    }

    companion object {
        lateinit var instance: FuelBuddyApp
            private set
    }
}
