package app.fuelbuddy.extension

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.view.Gravity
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

/**
 * Zeichnet die Felder wie in der HTML-Attrappe: Karoo-Header (vom System), darunter die
 * Ampelfläche mit Wert in schmaler, fetter Schrift; Ausrichtung wie im Karoo-Profil eingestellt.
 */
object FieldRenderer {

    /** Feldhöhe unter einem Viertel des Rasters (60) → nur eine Zeile. */
    fun isSmall(config: ViewConfig) = config.gridSize.second < 15

    fun model(kind: FieldKind, s: FuelSnapshot, config: ViewConfig): FieldModel {
        val small = isSmall(config)
        val idle = s.status == RideStatus.IDLE
        return when (kind) {
            FieldKind.CARBS -> FieldModel(listOf(if (idle) idleCell() else metricCell(s.carbs, "g", "KH", small)), null, small)
            FieldKind.FLUID -> FieldModel(listOf(if (idle) idleCell() else metricCell(s.fluid, "ml", null, small)), null, small)
            FieldKind.NEXT -> FieldModel(listOf(if (idle) idleCell() else nextCell(s.next, s.status)), null, small)
            FieldKind.COMPACT -> when {
                idle -> FieldModel(listOf(Cell("FuelBuddy", "keine Fahrt", FuelStatus.NEUTRAL)), null, small)
                small -> {
                    // Eine Zeile: "62/70 · 410 · 12:30"
                    val worst = listOf(s.carbs.status, s.fluid.status).maxByOrNull { it.ordinal } ?: FuelStatus.NEUTRAL
                    val next = s.next?.let { nextText(it) } ?: "–"
                    FieldModel(listOf(Cell("${shortRate(s.carbs)} · ${Format.int(s.fluid.perHour ?: s.fluid.total)} · $next", null, worst)), null, true)
                }
                else -> FieldModel(
                    listOf(
                        metricCell(s.carbs, "g", "KH", small = true),
                        metricCell(s.fluid, "ml", null, small = true),
                        nextCell(s.next, s.status).let { it.copy(text = listOfNotNull(it.text, it.sub).joinToString(" · ")) },
                    ),
                    s.activeProduct?.label,
                    false,
                )
            }
        }
    }

    fun render(context: Context, kind: FieldKind, m: FieldModel, config: ViewConfig): RemoteViews {
        val pkg = context.packageName
        return if (kind == FieldKind.COMPACT && !m.small && m.cells.size == 3) {
            RemoteViews(pkg, R.layout.view_compact).apply {
                val rows = listOf(
                    Triple(R.id.row_carbs, R.id.txt_carbs, R.id.ico_carbs),
                    Triple(R.id.row_fluid, R.id.txt_fluid, R.id.ico_fluid),
                    Triple(R.id.row_next, R.id.txt_next, R.id.ico_next),
                )
                val actions = listOf(FuelAction.LOG_FOOD, FuelAction.LOG_DRINK, FuelAction.LOG_NEXT)
                m.cells.forEachIndexed { i, cell ->
                    val (row, text, icon) = rows[i]
                    val fg = textColor(context, cell.status)
                    setTextViewText(text, cell.text)
                    setTextColor(text, fg)
                    setInt(icon, "setColorFilter", fg)
                    setInt(row, "setBackgroundResource", bgRes(cell.status))
                    setOnClickPendingIntent(row, pending(context, actions[i]))
                }
                setTextViewText(R.id.btn_log, "+ ${m.productLabel ?: "–"}")
                setOnClickPendingIntent(R.id.btn_log, pending(context, FuelAction.LOG_ACTIVE))
                setOnClickPendingIntent(R.id.btn_cycle, pending(context, FuelAction.NEXT_PRODUCT))
            }
        } else {
            val cell = m.cells.first()
            val fg = textColor(context, cell.status)
            val gravity = gravity(config.alignment)
            RemoteViews(pkg, R.layout.view_metric).apply {
                setTextViewText(R.id.value, cell.text)
                setTextColor(R.id.value, fg)
                setInt(R.id.value, "setGravity", gravity)
                if (m.small || cell.sub == null) {
                    setViewVisibility(R.id.sub, View.GONE)
                } else {
                    setViewVisibility(R.id.sub, View.VISIBLE)
                    setTextViewText(R.id.sub, cell.sub)
                    setTextColor(R.id.sub, fg)
                    setInt(R.id.sub, "setGravity", gravity)
                }
                setInt(R.id.root, "setBackgroundResource", bgRes(cell.status))
                setOnClickPendingIntent(R.id.root, pending(context, kind.tapAction))
            }
        }
    }

    // ------------------------------------------------------------------ Zellen

    private fun idleCell() = Cell("--", "keine Fahrt", FuelStatus.NEUTRAL)

    private fun shortRate(m: Metric): String {
        val target = Format.int(m.targetPerHour)
        return m.perHour?.let { "${Format.int(it)}/$target" } ?: "${Format.int(m.total)} g"
    }

    private fun totalText(m: Metric, unit: String) = if (unit == "ml") Format.volume(m.total) else "${Format.int(m.total)} $unit"

    /** Wie in der Attrappe: "62 / 60", darunter "g/h KH · gesamt 98 g"; im Kompaktfeld "KH 62 / 60". */
    private fun metricCell(m: Metric, unit: String, label: String?, small: Boolean): Cell {
        val total = totalText(m, unit)
        val main = m.perHour?.let { "${Format.int(it)} / ${Format.int(m.targetPerHour)}" } ?: total
        val text = if (small && label != null) "$label $main" else main
        val sub = if (m.perHour != null) {
            "$unit/h${label?.let { " $it" } ?: ""} · gesamt $total"
        } else {
            "gesamt · Ziel ${Format.int(m.targetPerHour)} $unit/h"
        }
        return Cell(text, sub, m.status)
    }

    private fun nextText(n: NextReminder): String = when {
        n.overdue -> "JETZT"
        n.basis == IntervalBasis.DISTANCE && n.remainingM != null -> Format.km(n.remainingM)
        n.remainingMs != null -> Format.mmss(n.remainingMs)
        else -> "–"
    }

    /** Countdown; Unterzeile "Essen"/"Trinken", bei Pause mit Zusatz. */
    private fun nextCell(n: NextReminder?, status: RideStatus): Cell {
        if (n == null) return Cell("–", "Erinnerungen aus", FuelStatus.NEUTRAL)
        val what = if (n.kind == IntakeKind.FOOD) "Essen" else "Trinken"
        val fieldStatus = when {
            n.overdue -> FuelStatus.BAD
            (n.remainingMs ?: Long.MAX_VALUE) <= 2 * 60_000 -> FuelStatus.WARN
            else -> FuelStatus.NEUTRAL
        }
        val paused = if (status == RideStatus.PAUSED) " (Pause)" else ""
        return Cell(nextText(n), "$what$paused", fieldStatus)
    }

    // ------------------------------------------------------------------ Stil & Aktionen

    private fun gravity(alignment: ViewConfig.Alignment) = when (alignment) {
        ViewConfig.Alignment.LEFT -> Gravity.START or Gravity.CENTER_VERTICAL
        ViewConfig.Alignment.CENTER -> Gravity.CENTER
        ViewConfig.Alignment.RIGHT -> Gravity.END or Gravity.CENTER_VERTICAL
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
