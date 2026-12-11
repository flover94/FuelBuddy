package app.fuelbuddy.extension

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import app.fuelbuddy.R
import app.fuelbuddy.core.Format
import app.fuelbuddy.core.FuelSnapshot
import app.fuelbuddy.core.FuelStatus
import app.fuelbuddy.core.IntakeKind
import app.fuelbuddy.core.IntervalBasis
import app.fuelbuddy.core.Metric
import app.fuelbuddy.core.NextReminder
import app.fuelbuddy.core.RideStatus
import app.fuelbuddy.engine.FuelAction
import io.hammerhead.karooext.models.ViewConfig

/** Die Datenfelder der Extension. typeId muss zu res/xml/extension_info.xml passen. */
enum class FieldKind(val typeId: String, val tapAction: FuelAction) {
    CARBS("carbs", FuelAction.LOG_FOOD),
    FLUID("fluid", FuelAction.LOG_DRINK),
    NEXT("next", FuelAction.LOG_NEXT),
    COMPACT("compact", FuelAction.LOG_ACTIVE),
}

/** Darstellungsmodell einer Zelle: reine Werte, damit unveränderte Views nicht neu gesendet werden. */
data class Cell(val text: String, val sub: String?, val status: FuelStatus)

data class FieldModel(val cells: List<Cell>, val productLabel: String?, val small: Boolean)

object FieldRenderer {

    /** Feldhöhe unter einem Viertel des Rasters (60) → nur eine Zeile. */
    fun isSmall(config: ViewConfig) = config.gridSize.second < 15

    fun model(kind: FieldKind, s: FuelSnapshot, config: ViewConfig): FieldModel {
        val small = isSmall(config)
        val idle = s.status == RideStatus.IDLE
        return when (kind) {
            FieldKind.CARBS -> FieldModel(listOf(if (idle) idleCell("g/h KH") else metricCell(s.carbs, "g", "KH", small)), null, small)
            FieldKind.FLUID -> FieldModel(listOf(if (idle) idleCell("ml/h") else fluidCell(s.fluid, small)), null, small)
            FieldKind.NEXT -> FieldModel(listOf(if (idle) idleCell("Nächste Verpflegung") else nextCell(s.next, s.status, small)), null, small)
            FieldKind.COMPACT -> {
                if (idle) {
                    FieldModel(listOf(Cell("FuelBuddy", "wartet auf Fahrt", FuelStatus.NEUTRAL)), null, small)
                } else if (small) {
                    // Eine Zeile: "62/70 · 410 · 12:30"
                    val worst = listOf(s.carbs.status, s.fluid.status).maxByOrNull { it.ordinal } ?: FuelStatus.NEUTRAL
                    val next = s.next?.let { nextText(it) } ?: "–"
                    FieldModel(listOf(Cell("${rateText(s.carbs)} · ${Format.int(s.fluid.perHour ?: s.fluid.total)} · $next", null, worst)), null, true)
                } else {
                    FieldModel(
                        listOf(
                            metricCell(s.carbs, "g", "KH", small = true),
                            fluidCell(s.fluid, small = true),
                            nextCell(s.next, s.status, small = true),
                        ),
                        s.activeProduct?.label,
                        false,
                    )
                }
            }
        }
    }

    fun render(context: Context, kind: FieldKind, m: FieldModel): RemoteViews {
        val pkg = context.packageName
        return if (kind == FieldKind.COMPACT && !m.small && m.cells.size == 3) {
            RemoteViews(pkg, R.layout.view_compact).apply {
                val rows = listOf(R.id.row_carbs, R.id.row_fluid, R.id.row_next)
                val actions = listOf(FuelAction.LOG_FOOD, FuelAction.LOG_DRINK, FuelAction.LOG_NEXT)
                m.cells.forEachIndexed { i, cell ->
                    setTextViewText(rows[i], cell.text)
                    style(context, this, rows[i], rows[i], cell.status)
                    setOnClickPendingIntent(rows[i], pending(context, actions[i]))
                }
                setTextViewText(R.id.btn_log, "+ ${m.productLabel ?: "–"}")
                setOnClickPendingIntent(R.id.btn_log, pending(context, FuelAction.LOG_ACTIVE))
                setOnClickPendingIntent(R.id.btn_cycle, pending(context, FuelAction.NEXT_PRODUCT))
            }
        } else {
            val cell = m.cells.first()
            RemoteViews(pkg, R.layout.view_metric).apply {
                setTextViewText(R.id.value, cell.text)
                if (m.small || cell.sub == null) {
                    setViewVisibility(R.id.sub, View.GONE)
                } else {
                    setViewVisibility(R.id.sub, View.VISIBLE)
                    setTextViewText(R.id.sub, cell.sub)
                }
                style(context, this, R.id.root, R.id.value, cell.status)
                setTextColor(R.id.sub, textColor(context, cell.status))
                setOnClickPendingIntent(R.id.root, pending(context, kind.tapAction))
            }
        }
    }

    // ------------------------------------------------------------------ Zellen

    private fun idleCell(sub: String) = Cell("--", sub, FuelStatus.NEUTRAL)

    private fun rateText(m: Metric): String {
        val target = Format.int(m.targetPerHour)
        return m.perHour?.let { "${Format.int(it)}/$target" } ?: "${Format.int(m.total)} g"
    }

    private fun metricCell(m: Metric, unit: String, label: String, small: Boolean): Cell {
        val main = m.perHour?.let { "${Format.int(it)} / ${Format.int(m.targetPerHour)}" } ?: "${Format.int(m.total)} $unit"
        val text = if (small) "$label $main" else main
        val sub = if (m.perHour != null) "$unit/h $label · gesamt ${Format.int(m.total)} $unit" else "$label gesamt · Ziel ${Format.int(m.targetPerHour)} $unit/h"
        return Cell(text, sub, m.status)
    }

    private fun fluidCell(m: Metric, small: Boolean): Cell {
        val main = m.perHour?.let { "${Format.int(it)} / ${Format.int(m.targetPerHour)}" } ?: Format.volume(m.total)
        val text = if (small) "💧 $main" else main
        val sub = if (m.perHour != null) "ml/h · gesamt ${Format.volume(m.total)}" else "gesamt · Ziel ${Format.int(m.targetPerHour)} ml/h"
        return Cell(text, sub, m.status)
    }

    private fun nextText(n: NextReminder): String = when {
        n.overdue -> "JETZT"
        n.basis == IntervalBasis.DISTANCE && n.remainingM != null -> Format.km(n.remainingM)
        n.remainingMs != null -> Format.mmss(n.remainingMs)
        else -> "–"
    }

    private fun nextCell(n: NextReminder?, status: RideStatus, small: Boolean): Cell {
        if (n == null) return Cell("–", "Erinnerungen aus", FuelStatus.NEUTRAL)
        val icon = if (n.kind == IntakeKind.FOOD) "🍌" else "💧"
        val what = if (n.kind == IntakeKind.FOOD) "Essen" else "Trinken"
        val fieldStatus = when {
            n.overdue -> FuelStatus.BAD
            (n.remainingMs ?: Long.MAX_VALUE) <= 2 * 60_000 -> FuelStatus.WARN
            else -> FuelStatus.NEUTRAL
        }
        val paused = if (status == RideStatus.PAUSED) " (Pause)" else ""
        val text = if (small) "$icon ${nextText(n)}" else nextText(n)
        return Cell(text, "$icon $what$paused", fieldStatus)
    }

    // ------------------------------------------------------------------ Stil & Aktionen

    private fun style(context: Context, rv: RemoteViews, bgId: Int, textId: Int, status: FuelStatus) {
        rv.setInt(bgId, "setBackgroundResource", bgRes(status))
        rv.setTextColor(textId, textColor(context, status))
    }

    private fun bgRes(status: FuelStatus) = when (status) {
        FuelStatus.OK -> R.color.status_ok
        FuelStatus.WARN -> R.color.status_warn
        FuelStatus.BAD -> R.color.status_bad
        FuelStatus.NEUTRAL -> R.color.status_neutral
    }

    private fun textColor(context: Context, status: FuelStatus): Int = context.getColor(
        if (status == FuelStatus.WARN) R.color.text_on_warn else R.color.text_on_status,
    )

    private fun pending(context: Context, action: FuelAction): PendingIntent {
        val intent = Intent(context, ActionReceiver::class.java).setAction(ActionReceiver.ACTION_PREFIX + action.id)
        return PendingIntent.getBroadcast(
            context,
            action.ordinal,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
