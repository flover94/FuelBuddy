package app.fuelbuddy.extension

import android.app.PendingIntent
import android.content.Context
import android.util.TypedValue
import android.os.Build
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

/**
 * Die Datenfelder der Extension. typeId muss zu res/xml/extension_info.xml passen.
 * tapAction null = reines Anzeigefeld (kein Tipp, keine Produktleiste).
 */
enum class FieldKind(val typeId: String, val tapAction: FuelAction?) {
    CARBS("carbs", FuelAction.LOG_FOOD),
    FLUID("fluid", FuelAction.LOG_DRINK),
    NEXT("next", FuelAction.LOG_NEXT),
    DEFICIT("deficit", null),
    COMPACT("compact", FuelAction.LOG_NEXT),
}

/** Darstellungsmodell einer Zelle: reine Werte, damit unveränderte Views nicht neu gesendet werden. */
data class Cell(val text: String, val sub: String?, val status: FuelStatus)

/**
 * @param product Name des gewählten Produkts (Produktleiste), null = keine Leiste
 * @param cycle Aktion der Produktleiste (Essens- oder Trinkprodukt wechseln)
 */
data class FieldModel(
    val cells: List<Cell>,
    val small: Boolean,
    val product: String? = null,
    val cycle: FuelAction? = null,
)

/**
 * Zeichnet die Felder wie in der HTML-Attrappe: Karoo-Header (vom System), darunter die
 * Ampelfläche mit Wert in schmaler, fetter Schrift; Ausrichtung wie im Karoo-Profil eingestellt.
 * Große Einzelfelder haben unten links eine Produktleiste als zweite Tippzone.
 */
object FieldRenderer {

    /** Höhe der Unterzeile in Feldern ohne Produktleiste (Karoo 3; ältere Geräte behalten die Leistenhöhe). */
    private const val SUB_ONLY_HEIGHT_DP = 18f

    /** Feldhöhe unter einem Viertel des Rasters (60) → nur eine Zeile, keine Produktleiste. */
    fun isSmall(config: ViewConfig) = config.gridSize.second < 15

    fun model(kind: FieldKind, s: FuelSnapshot, config: ViewConfig): FieldModel {
        val small = isSmall(config)
        val idle = s.status == RideStatus.IDLE
        return when (kind) {
            FieldKind.CARBS -> FieldModel(
                listOf(if (idle) idleCell() else metricCell(s.carbs, "g")),
                small,
                s.foodProduct?.label,
                FuelAction.CYCLE_FOOD,
            )
            FieldKind.FLUID -> FieldModel(
                listOf(if (idle) idleCell() else metricCell(s.fluid, "ml")),
                small,
                s.drinkProduct?.label,
                FuelAction.CYCLE_DRINK,
            )
            FieldKind.NEXT -> {
                val nextKind = s.next?.kind ?: IntakeKind.FOOD
                FieldModel(
                    listOf(if (idle) idleCell() else nextCell(s.next, s.status)),
                    small,
                    s.product(nextKind)?.label,
                    if (nextKind == IntakeKind.FOOD) FuelAction.CYCLE_FOOD else FuelAction.CYCLE_DRINK,
                )
            }
            FieldKind.DEFICIT -> FieldModel(
                listOf(if (idle) idleCell() else deficitCell(s)),
                small,
            )
            FieldKind.COMPACT -> when {
                idle -> FieldModel(listOf(Cell("FuelBuddy", "keine Fahrt", FuelStatus.NEUTRAL)), true)
                small -> {
                    // Eine Zeile: "62/70 · 410 · 12:30"
                    val worst = listOf(s.carbs.status, s.fluid.status).maxByOrNull { it.ordinal } ?: FuelStatus.NEUTRAL
                    val next = s.next?.let { nextText(it) } ?: "–"
                    FieldModel(listOf(Cell("${shortRate(s.carbs)} · ${Format.int(s.fluid.perHour ?: s.fluid.total)} · $next", null, worst)), true)
                }
                else -> FieldModel(
                    listOf(
                        columnCell(s.carbs, "g"),
                        columnCell(s.fluid, "ml"),
                        nextCell(s.next, s.status).let { it.copy(text = listOfNotNull(it.text, it.sub).joinToString(" · ")) },
                    ),
                    false,
                )
            }
        }
    }

    fun render(context: Context, kind: FieldKind, m: FieldModel, config: ViewConfig): RemoteViews {
        val pkg = context.packageName
        // Im Seiten-Editor keine Tipp-Ziele: sonst fängt das Feld Langdruck/Ziehen ab und lässt sich nicht verschieben.
        val tap = !config.preview
        val views = if (kind == FieldKind.COMPACT && !m.small && m.cells.size == 3) {
            RemoteViews(pkg, R.layout.view_compact).apply {
                val (carbs, fluid, next) = m.cells
                column(context, R.id.col_carbs, R.id.carbs_value, R.id.carbs_sub, carbs, FuelAction.LOG_FOOD, tap)
                column(context, R.id.col_fluid, R.id.fluid_value, R.id.fluid_sub, fluid, FuelAction.LOG_DRINK, tap)
                val fg = textColor(context, next.status)
                setTextViewText(R.id.txt_next, next.text)
                setTextColor(R.id.txt_next, fg)
                setInt(R.id.ico_next, "setColorFilter", fg)
                setInt(R.id.row_next, "setBackgroundResource", bgRes(next.status))
                if (tap) setOnClickPendingIntent(R.id.row_next, pending(context, FuelAction.LOG_NEXT))
            }
        } else {
            val cell = m.cells.first()
            val fg = textColor(context, cell.status)
            RemoteViews(pkg, R.layout.view_metric).apply {
                setTextViewText(R.id.value, cell.text)
                setTextColor(R.id.value, fg)
                setInt(R.id.value, "setGravity", gravity(config.alignment))
                if (m.small) {
                    setViewVisibility(R.id.bottom, View.GONE)
                } else {
                    setViewVisibility(R.id.bottom, View.VISIBLE)
                    setTextViewText(R.id.sub, cell.sub ?: "")
                    setTextColor(R.id.sub, fg)
                    if (m.product != null && m.cycle != null) {
                        setViewVisibility(R.id.product, View.VISIBLE)
                        setTextViewText(R.id.product_label, m.product)
                        setTextColor(R.id.product_label, fg)
                        setInt(R.id.product_icon, "setColorFilter", fg)
                        if (tap) setOnClickPendingIntent(R.id.product, pending(context, m.cycle))
                    } else {
                        // Ohne Leiste: Unterzeile über die ganze Breite und niedriger, damit der Wert mehr Platz hat
                        setViewVisibility(R.id.product, View.GONE)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            setViewLayoutHeight(R.id.bottom, SUB_ONLY_HEIGHT_DP, TypedValue.COMPLEX_UNIT_DIP)
                        }
                    }
                }
                setInt(R.id.root, "setBackgroundResource", bgRes(cell.status))
                val action = kind.tapAction
                if (tap && action != null) setOnClickPendingIntent(R.id.root, pending(context, action))
            }
        }
        return views
    }

    private fun RemoteViews.column(context: Context, col: Int, value: Int, sub: Int, cell: Cell, action: FuelAction, tap: Boolean) {
        val fg = textColor(context, cell.status)
        setTextViewText(value, cell.text)
        setTextColor(value, fg)
        setTextViewText(sub, cell.sub ?: "")
        setTextColor(sub, fg)
        setInt(col, "setBackgroundResource", bgRes(cell.status))
        if (tap) setOnClickPendingIntent(col, pending(context, action))
    }

    // ------------------------------------------------------------------ Zellen

    private fun idleCell() = Cell("--", "keine Fahrt", FuelStatus.NEUTRAL)

    private fun shortRate(m: Metric): String {
        val target = Format.int(m.targetPerHour)
        return m.perHour?.let { "${Format.int(it)}/$target" } ?: "${Format.int(m.total)} g"
    }

    private fun totalText(m: Metric, unit: String) = if (unit == "ml") Format.volume(m.total) else "${Format.int(m.total)} $unit"

    /** Großes Feld: "62 / 60" mit "gesamt 98 g"; in den ersten 15 min "12 g" mit "Ziel 60 g/h". */
    private fun metricCell(m: Metric, unit: String): Cell {
        val total = totalText(m, unit)
        return if (m.perHour != null) {
            Cell("${Format.int(m.perHour)} / ${Format.int(m.targetPerHour)}", "gesamt $total", m.status)
        } else {
            Cell(total, "Ziel ${Format.int(m.targetPerHour)} $unit/h", m.status)
        }
    }

    /** Kompakt-Spalte: großer Wert, darunter Einheit und Ziel. */
    private fun columnCell(m: Metric, unit: String): Cell {
        val label = if (unit == "g") "g KH" else "ml"
        return if (m.perHour != null) {
            Cell(Format.int(m.perHour), "$label/h · Ziel ${Format.int(m.targetPerHour)}", m.status)
        } else {
            Cell(Format.int(m.total), "$label gesamt", m.status)
        }
    }

    /** "−180 g" mit "verbrannt 420 · gegessen 240"; bei HF-Schätzung mit „~“. */
    private fun deficitCell(s: FuelSnapshot): Cell {
        val b = s.burn ?: return Cell("–", "Modus in der App: Leistung/HF", FuelStatus.NEUTRAL)
        if (b.waiting) return Cell("–", "warte auf Leistung/HF", FuelStatus.NEUTRAL)
        val tilde = if (b.estimated) "~" else ""
        val value = if (b.deficit >= 0) "−${Format.int(b.deficit)} g" else "+${Format.int(-b.deficit)} g"
        return Cell(tilde + value, "verbrannt ${Format.int(b.burned)} g · gegessen ${Format.int(s.carbs.total)} g", b.status)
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
