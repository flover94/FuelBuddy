package app.fuelbuddy.extension

import android.content.Context
import app.fuelbuddy.FuelBuddyApp
import app.fuelbuddy.core.FuelSnapshot
import io.hammerhead.karooext.extension.DataTypeImpl
import io.hammerhead.karooext.internal.Emitter
import io.hammerhead.karooext.internal.ViewEmitter
import io.hammerhead.karooext.models.DataPoint
import io.hammerhead.karooext.models.DataType
import io.hammerhead.karooext.models.StreamState
import io.hammerhead.karooext.models.UpdateGraphicConfig
import io.hammerhead.karooext.models.ViewConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Ein grafisches Datenfeld. Die Ansicht folgt dem Snapshot der Engine; gesendet wird
 * nur bei Änderung und höchstens 1×/s (Limit des SDK).
 */
class FuelDataType(
    extension: String,
    private val kind: FieldKind,
) : DataTypeImpl(extension, kind.typeId) {

    private val engine get() = FuelBuddyApp.instance.engine

    /** Numerischer Wert, damit andere Felder/Extensions den Wert konsumieren können. */
    override fun startStream(emitter: Emitter<StreamState>) {
        val job = CoroutineScope(Dispatchers.Default).launch {
            engine.snapshot.map { numeric(it) }.distinctUntilChanged().collect { v ->
                emitter.onNext(StreamState.Streaming(DataPoint(dataTypeId, mapOf(DataType.Field.SINGLE to v))))
            }
        }
        emitter.setCancellable { job.cancel() }
    }

    override fun startView(context: Context, config: ViewConfig, emitter: ViewEmitter) {
        val job = CoroutineScope(Dispatchers.Default).launch {
            // Karoo-Kopfzeile (Name + Icon) nur, wenn Platz ist; das Kompaktfeld braucht sie nicht.
            emitter.onNext(UpdateGraphicConfig(showHeader = kind != FieldKind.COMPACT && !FieldRenderer.isSmall(config)))
            val source: Flow<FuelSnapshot> = if (config.preview) {
                flowOf(FuelSnapshot.preview(FuelBuddyApp.instance.settings.current))
            } else {
                engine.snapshot
            }
            source.map { FieldRenderer.model(kind, it, config) }
                .distinctUntilChanged()
                .conflate()
                .collect { model ->
                    emitter.updateView(FieldRenderer.render(context, kind, model, config))
                    delay(1_000)
                }
        }
        emitter.setCancellable { job.cancel() }
    }

    private fun numeric(s: FuelSnapshot): Double = when (kind) {
        FieldKind.CARBS -> s.carbs.total
        FieldKind.FLUID -> s.fluid.total
        FieldKind.NEXT -> ((s.next?.remainingMs ?: 0L) / 1000L).toDouble()
        FieldKind.DEFICIT -> s.burn?.takeUnless { it.waiting }?.deficit ?: 0.0
        FieldKind.COMPACT -> s.carbs.perHour ?: 0.0
    }
}
