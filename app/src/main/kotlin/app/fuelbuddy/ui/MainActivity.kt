package app.fuelbuddy.ui

import android.graphics.Typeface
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.fuelbuddy.FuelBuddyApp
import app.fuelbuddy.R
import app.fuelbuddy.core.Format
import app.fuelbuddy.core.IntervalBasis
import app.fuelbuddy.core.IntervalSetting
import app.fuelbuddy.core.Product
import app.fuelbuddy.core.RideSummary
import app.fuelbuddy.core.Settings
import app.fuelbuddy.core.TargetMode
import app.fuelbuddy.data.RideStore
import app.fuelbuddy.data.SettingsRepository
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.roundToInt

/**
 * Konfigurations-Screen der Extension, gestaltet wie die Karoo-Oberfläche:
 * schwarzer Grund, umrandete Kacheln, schmale fette Schrift, große Tippflächen
 * (das Display ist nur ~256 dp breit und wird oft mit Handschuhen bedient).
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as FuelBuddyApp
        setContent {
            KarooTheme {
                Surface(Modifier.fillMaxSize(), color = K.background) { MainScreen(app.settings, app.rides) }
            }
        }
    }
}

// ------------------------------------------------------------------ Stil

private object K {
    val background = Color.Black
    val tile = Color(0xFF16181A)
    val border = Color(0xFF4A4F55)
    val accent = Color(0xFFE65100)
    val green = Color(0xFF3DDC97)
    val text = Color.White
    val muted = Color(0xFF9AA0A6)
    val button = Color(0xFF2A2E33)
    val danger = Color(0xFFEF5350)
    val shape = RoundedCornerShape(10.dp)
    val condensed = FontFamily(Typeface.create("sans-serif-condensed", Typeface.NORMAL))
}

@Composable
private fun KarooTheme(content: @Composable () -> Unit) {
    val base = Typography()
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = K.accent,
            onPrimary = Color.White,
            background = K.background,
            surface = K.tile,
            onSurface = K.text,
            surfaceVariant = K.button,
        ),
        typography = base.copy(
            bodyLarge = base.bodyLarge.copy(fontFamily = K.condensed, fontSize = 18.sp),
            bodyMedium = base.bodyMedium.copy(fontFamily = K.condensed, fontSize = 16.sp),
            bodySmall = base.bodySmall.copy(fontFamily = K.condensed, fontSize = 14.sp),
            titleLarge = base.titleLarge.copy(fontFamily = K.condensed, fontWeight = FontWeight.Bold),
            labelLarge = base.labelLarge.copy(fontFamily = K.condensed, fontWeight = FontWeight.Bold, fontSize = 16.sp),
        ),
        content = content,
    )
}

private val labelStyle = TextStyle(fontFamily = K.condensed, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = K.muted, letterSpacing = 0.5.sp)
private val valueStyle = TextStyle(fontFamily = K.condensed, fontWeight = FontWeight.Bold, fontSize = 28.sp, color = K.text)

// ------------------------------------------------------------------ Gerüst

private data class Page(val title: String, val icon: Int)

private val pages = listOf(
    Page("Ziele", R.drawable.ic_row_target),
    Page("Erinnerungen", R.drawable.ic_row_timer),
    Page("Produkte", R.drawable.ic_row_carbs),
    Page("Fahrten", R.drawable.ic_row_list),
)

@Composable
private fun MainScreen(repo: SettingsRepository, store: RideStore) {
    val settings by repo.settings.collectAsState()
    var page by rememberSaveable { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        // Kopfzeile wie im Karoo: Titel links, Seiten als Symbolknöpfe
        Text(
            pages[page].title.uppercase(),
            style = TextStyle(fontFamily = K.condensed, fontWeight = FontWeight.Bold, fontSize = 26.sp, color = K.text),
            modifier = Modifier.padding(start = 12.dp, top = 10.dp, bottom = 6.dp),
        )
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            pages.forEachIndexed { i, p ->
                val selected = i == page
                Box(
                    Modifier
                        .weight(1f)
                        .height(48.dp)
                        .clip(K.shape)
                        .background(if (selected) K.accent else K.button)
                        .clickable { page = i },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(painterResource(p.icon), contentDescription = p.title, tint = Color.White, modifier = Modifier.size(26.dp))
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        when (page) {
            0 -> TargetsPage(settings, repo)
            1 -> RemindersPage(settings, repo)
            2 -> ProductsPage(settings, repo)
            else -> RidesPage(store)
        }
    }
}

// ------------------------------------------------------------------ Ziele

@Composable
private fun TargetsPage(s: Settings, repo: SettingsRepository) {
    ScrollPage {
        Section("KH-Ziel")
        Choice("Fest", "Immer gleiches Ziel", s.targetMode == TargetMode.FIXED) { repo.update { it.copy(targetMode = TargetMode.FIXED) } }
        Choice("Leistung", "Aus Powermeter und FTP, ohne Powermeter über die HF", s.targetMode == TargetMode.POWER) {
            repo.update { it.copy(targetMode = TargetMode.POWER) }
        }
        Choice("Herzfrequenz", "Aus HF und FTP geschätzt, Anzeige mit „~“", s.targetMode == TargetMode.HEART_RATE) {
            repo.update { it.copy(targetMode = TargetMode.HEART_RATE) }
        }
        if (s.targetMode == TargetMode.FIXED) {
            Stepper("Kohlenhydrate", s.carbsPerHour, "g/h", 5) { v -> repo.update { it.copy(carbsPerHour = v) } }
        } else {
            Stepper("Höchstens", s.maxCarbsPerHour, "g/h", 5) { v -> repo.update { it.copy(maxCarbsPerHour = v) } }
            Stepper("Startwert", s.carbsPerHour, "g/h", 5) { v -> repo.update { it.copy(carbsPerHour = v) } }
            Stepper("Warnung bei Defizit", s.deficitWarnG, "g", 25, zeroLabel = "aus") { v -> repo.update { it.copy(deficitWarnG = v) } }
            Hint("Ziel = 60 % des geschätzten Verbrauchs, alle 5 min angepasst. Startwert gilt, bis Daten da sind. Defizit = verbrannt − gegessen.")
        }
        Section("Trinken & Natrium")
        Stepper("Flüssigkeit", s.fluidPerHour, "ml/h", 50) { v -> repo.update { it.copy(fluidPerHour = v) } }
        Stepper("Natrium", s.sodiumPerHour, "mg/h", 50, zeroLabel = "aus") { v -> repo.update { it.copy(sodiumPerHour = v) } }
        Hint("Ampel: grün ab 90 % des Solls bis jetzt, gelb ab 70 %, sonst rot.")
        Section("Aufzeichnung")
        Toggle("In FIT-Datei schreiben", "Sichtbar z. B. in intervals.icu", s.writeFit) { v -> repo.update { it.copy(writeFit = v) } }
        Spacer(Modifier.height(8.dp))
        ActionButton("Alles zurücksetzen", color = K.danger) { repo.reset() }
    }
}

// ------------------------------------------------------------------ Erinnerungen

@Composable
private fun RemindersPage(s: Settings, repo: SettingsRepository) {
    ScrollPage {
        IntervalEditor("Essen", R.drawable.ic_row_carbs, s.food) { iv -> repo.update { it.copy(food = iv) } }
        IntervalEditor("Trinken", R.drawable.ic_row_drink, s.drink) { iv -> repo.update { it.copy(drink = iv) } }
        Section("Allgemein")
        Stepper("Erste nach", s.startDelayMin, "min", 5) { v -> repo.update { it.copy(startDelayMin = v) } }
        Stepper("Wiederholen nach", s.repeatAfterMin, "min", 1, zeroLabel = "aus") { v -> repo.update { it.copy(repeatAfterMin = v) } }
        Stepper("Alert-Dauer", s.alertDurationSec, "s", 1) { v -> repo.update { it.copy(alertDurationSec = v) } }
        Toggle("Signalton", null, s.soundEnabled) { v -> repo.update { it.copy(soundEnabled = v) } }
        Toggle("Vor Anstieg vorziehen", "Nur mit Route: Anstieg ≥ 2 km oder ≥ 150 Hm in < 1,5 km", s.climbPreempt) { v ->
            repo.update { it.copy(climbPreempt = v) }
        }
    }
}

@Composable
private fun IntervalEditor(title: String, icon: Int, iv: IntervalSetting, onChange: (IntervalSetting) -> Unit) {
    Section(title, icon)
    Toggle("Erinnern", null, iv.enabled) { onChange(iv.copy(enabled = it)) }
    if (!iv.enabled) return
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        IntervalBasis.entries.forEach { b ->
            Pill(if (b == IntervalBasis.TIME) "Nach Zeit" else "Nach km", iv.basis == b, Modifier.weight(1f)) { onChange(iv.copy(basis = b)) }
        }
    }
    if (iv.basis == IntervalBasis.TIME) {
        Stepper("Alle", iv.minutes, "min", 5) { onChange(iv.copy(minutes = it)) }
    } else {
        Stepper("Alle", iv.km.roundToInt(), "km", 1) { onChange(iv.copy(km = it.toDouble())) }
    }
}

// ------------------------------------------------------------------ Produkte

@Composable
private fun ProductsPage(s: Settings, repo: SettingsRepository) {
    var editing by remember { mutableStateOf<Product?>(null) }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 8.dp)) {
        item { Hint("Tippe ein Produkt zum Bearbeiten. ★ = wird beim Tipp aufs Feld geloggt (auch im Feld über ⇄ wählbar).") }
        items(s.products, key = { it.id }) { p ->
            Tile(Modifier.clickable { editing = p }) {
                Text(p.label, style = valueStyle.copy(fontSize = 22.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(productLine(p), style = MaterialTheme.typography.bodySmall, color = K.muted)
                Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (p.resetsFood) {
                        Pill("★ Essen", s.defaultFoodId == p.id, Modifier.weight(1f)) { repo.update { it.copy(defaultFoodId = p.id) } }
                    }
                    if (p.resetsDrink) {
                        Pill("★ Trinken", s.defaultDrinkId == p.id, Modifier.weight(1f)) { repo.update { it.copy(defaultDrinkId = p.id) } }
                    }
                }
            }
        }
        item {
            ActionButton("+ Produkt") { editing = Product(id = UUID.randomUUID().toString().take(8), name = "Neu", carbsG = 25.0) }
            Spacer(Modifier.height(12.dp))
        }
    }
    editing?.let { p ->
        ProductDialog(
            initial = p,
            canDelete = s.products.any { it.id == p.id } && s.products.size > 1,
            onDismiss = { editing = null },
            onSave = { saved ->
                repo.update { st ->
                    val list = if (st.products.any { it.id == saved.id }) {
                        st.products.map { if (it.id == saved.id) saved else it }
                    } else {
                        st.products + saved
                    }
                    st.copy(products = list)
                }
                editing = null
            },
            onDelete = {
                repo.update { st -> st.copy(products = st.products.filterNot { it.id == p.id }) }
                editing = null
            },
        )
    }
}

private fun productLine(p: Product) = buildList {
    if (p.carbsG > 0) add("${p.carbsG.roundToInt()} g KH")
    if (p.fluidMl > 0) add("${p.fluidMl.roundToInt()} ml")
    if (p.sodiumMg > 0) add("${p.sodiumMg.roundToInt()} mg Na")
}.joinToString(" · ")

@Composable
private fun ProductDialog(
    initial: Product,
    canDelete: Boolean,
    onDismiss: () -> Unit,
    onSave: (Product) -> Unit,
    onDelete: () -> Unit,
) {
    var name by remember { mutableStateOf(initial.name) }
    var carbs by remember { mutableStateOf(initial.carbsG.roundToInt().toString()) }
    var fluid by remember { mutableStateOf(initial.fluidMl.roundToInt().toString()) }
    var sodium by remember { mutableStateOf(initial.sodiumMg.roundToInt().toString()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = K.tile,
        title = { Text("Produkt", style = valueStyle.copy(fontSize = 22.sp)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(name, { name = it.take(20) }, label = { Text("Name") }, singleLine = true)
                NumberField("KH (g)", carbs) { carbs = it }
                NumberField("Flüssigkeit (ml)", fluid) { fluid = it }
                NumberField("Natrium (mg)", sodium) { sodium = it }
                Hint("Ab ${Product.FOOD_RESET_MIN_CARBS.roundToInt()} g KH zählt es als Essen, mit Flüssigkeit als Trinken.")
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(
                    initial.copy(
                        name = name.ifBlank { "Produkt" },
                        emoji = "",
                        carbsG = carbs.toDoubleOrNull()?.coerceIn(0.0, 500.0) ?: 0.0,
                        fluidMl = fluid.toDoubleOrNull()?.coerceIn(0.0, 2000.0) ?: 0.0,
                        sodiumMg = sodium.toDoubleOrNull()?.coerceIn(0.0, 5000.0) ?: 0.0,
                    ),
                )
            }) { Text("Speichern") }
        },
        dismissButton = {
            Row {
                if (canDelete) TextButton(onClick = onDelete) { Text("Löschen", color = K.danger) }
                TextButton(onClick = onDismiss) { Text("Abbrechen", color = K.muted) }
            }
        },
    )
}

@Composable
private fun NumberField(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = { v -> onChange(v.filter { it.isDigit() }.take(4)) },
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
    )
}

// ------------------------------------------------------------------ Fahrten

@Composable
private fun RidesPage(store: RideStore) {
    val rides by store.summaries.collectAsState()
    var expanded by remember { mutableStateOf<Long?>(null) }
    if (rides.isEmpty()) {
        Column(Modifier.fillMaxSize().padding(12.dp)) { Hint("Noch keine Fahrten. Nach jeder Aufzeichnung erscheint hier die Zusammenfassung.") }
        return
    }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 8.dp)) {
        items(rides, key = { it.startedAt }) { r ->
            RideTile(r, expanded == r.startedAt, onClick = { expanded = if (expanded == r.startedAt) null else r.startedAt }, onDelete = { store.deleteSummary(r.startedAt) })
        }
    }
}

@Composable
private fun RideTile(r: RideSummary, open: Boolean, onClick: () -> Unit, onDelete: () -> Unit) {
    val df = SimpleDateFormat("EE dd.MM.yy · HH:mm", Locale.GERMANY)
    Tile(Modifier.clickable(onClick = onClick)) {
        Text(df.format(Date(r.startedAt)).uppercase(), style = labelStyle)
        Text("${Format.duration(r.rideTimeMs)} · ${Format.km(r.distanceM)}", style = valueStyle.copy(fontSize = 22.sp))
        Stat("KH", "${r.totalCarbs.roundToInt()} g", "${r.carbsPerHour.roundToInt()} / ${r.targetCarbsPerHour} g/h")
        Stat("Trinken", Format.volume(r.totalFluid), "${r.fluidPerHour.roundToInt()} / ${r.targetFluidPerHour} ml/h")
        if (r.carbsBurned > 0) Stat("Verbrannt", "~${r.carbsBurned.roundToInt()} g", "Defizit ${(r.carbsBurned - r.totalCarbs).roundToInt()} g")
        if (r.totalSodium > 0) Stat("Natrium", "${r.totalSodium.roundToInt()} mg", "${r.sodiumPerHour.roundToInt()} mg/h")
        if (open) {
            Spacer(Modifier.height(6.dp))
            r.intakes.forEach { i ->
                Text("${Format.mmss(i.rideTimeMs)}  ${i.name}", style = MaterialTheme.typography.bodySmall, color = K.muted)
            }
            Spacer(Modifier.height(6.dp))
            ActionButton("Fahrt löschen", color = K.danger, onClick = onDelete)
        }
    }
}

@Composable
private fun Stat(label: String, value: String, detail: String) {
    Row(Modifier.fillMaxWidth().padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = K.muted, modifier = Modifier.weight(1f))
        Column(horizontalAlignment = Alignment.End) {
            Text(value, style = valueStyle.copy(fontSize = 18.sp))
            Text(detail, style = MaterialTheme.typography.bodySmall, color = K.muted)
        }
    }
}

// ------------------------------------------------------------------ Bausteine

@Composable
private fun ScrollPage(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 8.dp)
            .padding(bottom = 16.dp),
        content = content,
    )
}

/** Kachel wie ein Karoo-Datenfeld: dunkel, umrandet, abgerundet. */
@Composable
private fun Tile(modifier: Modifier = Modifier, border: Color = K.border, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .padding(vertical = 3.dp)
            .fillMaxWidth()
            .clip(K.shape)
            .border(BorderStroke(1.5.dp, border), K.shape)
            .background(K.tile)
            .then(modifier)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        content = content,
    )
}

@Composable
private fun Section(title: String, icon: Int? = null) {
    Row(Modifier.padding(top = 14.dp, bottom = 4.dp, start = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) {
            Icon(painterResource(icon), contentDescription = null, tint = K.green, modifier = Modifier.size(20.dp))
            Spacer(Modifier.size(6.dp))
        }
        Text(title.uppercase(), style = labelStyle.copy(color = K.text, fontSize = 17.sp))
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = K.muted, modifier = Modifier.padding(horizontal = 2.dp, vertical = 4.dp))
}

/** Auswahl als ganze Kachel; die gewählte ist orange umrandet. */
@Composable
private fun Choice(title: String, detail: String, selected: Boolean, onClick: () -> Unit) {
    Tile(Modifier.clickable(onClick = onClick), border = if (selected) K.accent else K.border) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = valueStyle.copy(fontSize = 20.sp), modifier = Modifier.weight(1f))
            if (selected) Text("✓", style = valueStyle.copy(fontSize = 20.sp, color = K.accent))
        }
        Text(detail, style = MaterialTheme.typography.bodySmall, color = K.muted)
    }
}

/**
 * Zahlenwert mit − / +: Beschriftung oben, Wert groß in der Mitte. Keine Tastatur nötig,
 * auch mit Handschuhen bedienbar.
 */
@Composable
private fun Stepper(label: String, value: Int, unit: String, step: Int, zeroLabel: String? = null, onChange: (Int) -> Unit) {
    Tile {
        Text(label.uppercase(), style = labelStyle)
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            StepButton("−") { onChange((value - step).coerceAtLeast(0)) }
            Text(
                if (value == 0 && zeroLabel != null) zeroLabel else "$value $unit",
                style = valueStyle,
                textAlign = TextAlign.Center,
                maxLines = 1,
                modifier = Modifier.weight(1f),
            )
            StepButton("+") { onChange(value + step) }
        }
    }
}

@Composable
private fun StepButton(symbol: String, onClick: () -> Unit) {
    Box(
        Modifier
            .size(52.dp)
            .clip(K.shape)
            .background(K.button)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(symbol, style = valueStyle.copy(fontSize = 30.sp)) }
}

@Composable
private fun Toggle(label: String, detail: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Tile(Modifier.clickable { onChange(!checked) }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(label, style = valueStyle.copy(fontSize = 18.sp))
                if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall, color = K.muted)
            }
            Switch(
                checked = checked,
                onCheckedChange = onChange,
                colors = SwitchDefaults.colors(checkedTrackColor = K.accent, uncheckedTrackColor = K.button),
            )
        }
    }
}

@Composable
private fun Pill(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .height(44.dp)
            .clip(K.shape)
            .background(if (selected) K.accent else K.button)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(text, style = labelStyle.copy(color = Color.White, fontSize = 16.sp), maxLines = 1) }
}

@Composable
private fun ActionButton(text: String, color: Color = K.accent, onClick: () -> Unit) {
    Box(
        Modifier
            .padding(vertical = 4.dp)
            .fillMaxWidth()
            .height(52.dp)
            .clip(K.shape)
            .border(BorderStroke(1.5.dp, color), K.shape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(text.uppercase(), style = labelStyle.copy(color = color, fontSize = 17.sp)) }
}
