package app.fuelbuddy.data

import android.content.Context
import app.fuelbuddy.core.RideRecord
import app.fuelbuddy.core.RideSummary
import app.fuelbuddy.core.Settings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import timber.log.Timber
import java.io.File

internal val StoreJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

/** Einstellungen als JSON in SharedPreferences; Änderungen sind sofort als Flow sichtbar. */
class SettingsRepository(context: Context) {
    private val prefs = context.getSharedPreferences("fuelbuddy", Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<Settings> = _settings.asStateFlow()

    val current: Settings get() = _settings.value

    @Synchronized
    fun update(transform: (Settings) -> Settings) {
        val next = transform(_settings.value).sanitized()
        _settings.value = next
        prefs.edit().putString(KEY, StoreJson.encodeToString(next)).apply()
    }

    fun reset() = update { Settings() }

    private fun load(): Settings = prefs.getString(KEY, null)?.let {
        try {
            StoreJson.decodeFromString<Settings>(it)
        } catch (e: Exception) {
            Timber.w(e, "Einstellungen unlesbar, nutze Standard")
            null
        }
    } ?: Settings()

    private companion object {
        const val KEY = "settings_v1"
    }
}

/** Laufende Fahrt + gespeicherte Zusammenfassungen als JSON-Dateien im App-Speicher. */
class RideStore(context: Context) {
    private val dir = context.filesDir
    private val currentFile = File(dir, "current_ride.json")
    private val ridesDir = File(dir, "rides").apply { mkdirs() }

    private val _summaries = MutableStateFlow(loadSummaries())
    val summaries: StateFlow<List<RideSummary>> = _summaries.asStateFlow()

    fun loadCurrent(): RideRecord? = read(currentFile)

    @Synchronized
    fun saveCurrent(record: RideRecord?) {
        if (record == null) {
            currentFile.delete()
        } else {
            writeAtomic(currentFile, StoreJson.encodeToString(record))
        }
    }

    @Synchronized
    fun saveSummary(summary: RideSummary) {
        writeAtomic(File(ridesDir, "ride_${summary.startedAt}.json"), StoreJson.encodeToString(summary))
        _summaries.value = loadSummaries()
    }

    @Synchronized
    fun deleteSummary(startedAt: Long) {
        File(ridesDir, "ride_$startedAt.json").delete()
        _summaries.value = loadSummaries()
    }

    private fun loadSummaries(): List<RideSummary> =
        (ridesDir.listFiles { f -> f.name.endsWith(".json") } ?: emptyArray())
            .mapNotNull { read<RideSummary>(it) }
            .sortedByDescending { it.startedAt }

    private inline fun <reified T> read(file: File): T? {
        if (!file.exists()) return null
        return try {
            StoreJson.decodeFromString<T>(file.readText())
        } catch (e: Exception) {
            Timber.w(e, "Datei ${file.name} unlesbar")
            null
        }
    }

    private fun writeAtomic(target: File, text: String) {
        val tmp = File(target.parentFile, target.name + ".tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(target)) {
            target.writeText(text)
            tmp.delete()
        }
    }
}
