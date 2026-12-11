package app.fuelbuddy.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.lightColorScheme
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.fuelbuddy.FuelBuddyApp
import app.fuelbuddy.core.Format
import app.fuelbuddy.core.IntervalBasis
import app.fuelbuddy.core.IntervalSetting
import app.fuelbuddy.core.Product
import app.fuelbuddy.core.RideSummary
import app.fuelbuddy.core.Settings
import app.fuelbuddy.core.TargetMode
import app.fuelbuddy.data.RideStore
import app.fuelbuddy.data.SettingsRepository
import java.text.DateFormat
import java.util.Date
import java.util.UUID
import kotlin.math.roundToInt

/** Konfigurations-Screen der Extension (auf dem Karoo über die App-Liste erreichbar). */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as FuelBuddyApp
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFFE65100), secondary = Color(0xFF0D47A1))) {
                Surface(Modifier.fillMaxSize()) { MainScreen(app.settings, app.rides) }
            }
        }
    }
}

@Composable
private fun MainScreen(repo: SettingsRepository, store: RideStore) {
    val settings by repo.settings.collectAsState()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val tabs = listOf("Ziele", "Erinnern", "Produkte", "Fahrten")
    Column(Modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = tab) {
            tabs.forEachIndexed { i, title ->
                Tab(selected = tab == i, onClick = { tab = i }, text = { Text(title, maxLines = 1) })
            }
        }
        when (tab) {
            0 -> TargetsTab(settings, repo)
            1 -> RemindersTab(settings, repo)
            2 -> ProductsTab(settings, repo)
            else -> RidesTab(store)
        }
    }
}

// ------------------------------------------------------------------ Ziele

@Composable
private fun TargetsTab(s: Settings, repo: SettingsRepository) {
    ScrollColumn {
        Section("KH-Ziel")
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            TargetMode.entries.forEachIndexed { i, m ->
                SegmentedButton(
                    selected = s.targetMode == m,
                    onClick = { repo.update { it.copy(targetMode = m) } },
                    shape = SegmentedButtonDefaults.itemShape(i, TargetMode.entries.size),
                ) {
                    Text(
                        when (m) {
                            TargetMode.FIXED -> "Fest"
                            TargetMode.POWER -> "Leistung"
                            TargetMode.HEART_RATE -> "Herzfrequenz"
                        },
                    )
                }
            }
        }
        when (s.targetMode) {
            TargetMode.FIXED -> Hint("Festes Ziel, unabhängig von der Belastung.")
            TargetMode.POWER -> Hint(
                "Ziel aus dem geschätzten KH-Verbrauch: Arbeit (kJ) vom Powermeter, Intensität = 20-min-Leistung / FTP aus deinem Karoo-Profil. " +
                    "Ohne Powermeter automatisch über die Herzfrequenz. Das Ziel ersetzt 60 % des Verbrauchs, wird alle 5 min angepasst und ist nach oben begrenzt.",
            )
            TargetMode.HEART_RATE -> Hint(
                "Ziel aus dem geschätzten KH-Verbrauch: Kalorien des Karoo, Intensität aus der Herzfrequenz (% der max. HF aus deinem Karoo-Profil). " +
                    "Ungenauer als mit Powermeter, Werte werden mit „~“ angezeigt.",
            )
        }
        if (s.targetMode == TargetMode.FIXED) {
            Stepper("Kohlenhydrate", s.carbsPerHour, "g/h", step = 5) { v -> repo.update { it.copy(carbsPerHour = v) } }
        } else {
            Stepper("Startwert, bis Daten da sind", s.carbsPerHour, "g/h", step = 5) { v -> repo.update { it.copy(carbsPerHour = v) } }
            Stepper("Höchstens (Darm-Aufnahme)", s.maxCarbsPerHour, "g/h", step = 5) { v -> repo.update { it.copy(maxCarbsPerHour = v) } }
            Stepper("Warnung bei KH-Defizit (0 = aus)", s.deficitWarnG, "g", step = 25) { v -> repo.update { it.copy(deficitWarnG = v) } }
            Hint("Defizit = geschätzt verbrannte KH − gegessene KH. Etwa 400–500 g sind im Körper gespeichert. Nach einer Warnung kommt die nächste erst 50 g später.")
        }
        Section("Weitere Zielraten pro Stunde")
        Stepper("Flüssigkeit", s.fluidPerHour, "ml/h", step = 50) { v -> repo.update { it.copy(fluidPerHour = v) } }
        Stepper("Natrium (0 = aus)", s.sodiumPerHour, "mg/h", step = 50) { v -> repo.update { it.copy(sodiumPerHour = v) } }
        Hint("Ampel in den Datenfeldern: grün ≥ 90 % des Solls bis jetzt, gelb ≥ 70 %, sonst rot. Das Soll beginnt nach der Startverzögerung.")
        Section("Aufzeichnung")
        Toggle("Werte in FIT-Datei schreiben", s.writeFit) { v -> repo.update { it.copy(writeFit = v) } }
        Hint("Developer-Fields carbs_total, fluid_total, sodium_total (pro Sekunde) und Summen/Raten in der Session. Sichtbar z. B. in intervals.icu, nicht in Strava.")
        Spacer(Modifier.padding(8.dp))
        TextButton(onClick = { repo.reset() }) { Text("Alle Einstellungen zurücksetzen") }
    }
}

// ------------------------------------------------------------------ Erinnerungen

@Composable
private fun RemindersTab(s: Settings, repo: SettingsRepository) {
    ScrollColumn {
        IntervalEditor("🍌 Essen", s.food) { iv -> repo.update { it.copy(food = iv) } }
        HorizontalDivider()
        IntervalEditor("💧 Trinken", s.drink) { iv -> repo.update { it.copy(drink = iv) } }
        HorizontalDivider()
        Section("Allgemein")
        Stepper("Erste Erinnerung frühestens nach", s.startDelayMin, "min", step = 5) { v -> repo.update { it.copy(startDelayMin = v) } }
        Stepper("Ignorierte Erinnerung wiederholen (0 = aus)", s.repeatAfterMin, "min", step = 1) { v -> repo.update { it.copy(repeatAfterMin = v) } }
        Stepper("Anzeigedauer Alert", s.alertDurationSec, "s", step = 1) { v -> repo.update { it.copy(alertDurationSec = v) } }
        Toggle("Signalton", s.soundEnabled) { v -> repo.update { it.copy(soundEnabled = v) } }
        Toggle("Vor langem Anstieg vorziehen", s.climbPreempt) { v -> repo.update { it.copy(climbPreempt = v) } }
        Hint("Nur mit geladener Route: Beginnt in < 1,5 km ein Anstieg (≥ 2 km oder ≥ 150 Hm) und ist Essen ohnehin in < 12 min fällig, kommt die Erinnerung sofort.")
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun IntervalEditor(title: String, iv: IntervalSetting, onChange: (IntervalSetting) -> Unit) {
    Toggle(title, iv.enabled) { onChange(iv.copy(enabled = it)) }
    if (!iv.enabled) return
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        IntervalBasis.entries.forEachIndexed { i, b ->
            SegmentedButton(
                selected = iv.basis == b,
                onClick = { onChange(iv.copy(basis = b)) },
                shape = SegmentedButtonDefaults.itemShape(i, IntervalBasis.entries.size),
            ) { Text(if (b == IntervalBasis.TIME) "Zeit" else "Distanz") }
        }
    }
    if (iv.basis == IntervalBasis.TIME) {
        Stepper("Alle", iv.minutes, "min", step = 5) { onChange(iv.copy(minutes = it)) }
    } else {
        Stepper("Alle", iv.km.roundToInt(), "km", step = 1) { onChange(iv.copy(km = it.toDouble())) }
    }
}

// ------------------------------------------------------------------ Produkte

@Composable
private fun ProductsTab(s: Settings, repo: SettingsRepository) {
    var editing by remember { mutableStateOf<Product?>(null) }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        item { Hint("Tipp auf KH-Feld = Standard-Essen, auf Trink-Feld = Standard-Getränk. Im Kompaktfeld wählt ⇄ das Produkt, + loggt es.") }
        items(s.products, key = { it.id }) { p ->
            Card(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
                    .clickable { editing = p },
            ) {
                Column(Modifier.padding(10.dp)) {
                    Text(p.label, fontWeight = FontWeight.Bold)
                    Text(productLine(p), style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val isFood = s.defaultFoodId == p.id
                        val isDrink = s.defaultDrinkId == p.id
                        TextButton(onClick = { repo.update { it.copy(defaultFoodId = p.id) } }, enabled = !isFood) {
                            Text(if (isFood) "★ Standard Essen" else "Als Essen")
                        }
                        TextButton(onClick = { repo.update { it.copy(defaultDrinkId = p.id) } }, enabled = !isDrink) {
                            Text(if (isDrink) "★ Standard Trinken" else "Als Getränk")
                        }
                    }
                }
            }
        }
        item {
            FilledTonalButton(
                onClick = { editing = Product(id = UUID.randomUUID().toString().take(8), name = "Neu", carbsG = 25.0) },
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            ) { Text("+ Produkt hinzufügen") }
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
    add("${p.carbsG.roundToInt()} g KH")
    if (p.fluidMl > 0) add("${p.fluidMl.roundToInt()} ml")
    if (p.sodiumMg > 0) add("${p.sodiumMg.roundToInt()} mg Na")
    if (p.resetsFood) add("zählt als Essen")
    if (p.resetsDrink) add("zählt als Trinken")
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
    var emoji by remember { mutableStateOf(initial.emoji) }
    var carbs by remember { mutableStateOf(initial.carbsG.roundToInt().toString()) }
    var fluid by remember { mutableStateOf(initial.fluidMl.roundToInt().toString()) }
    var sodium by remember { mutableStateOf(initial.sodiumMg.roundToInt().toString()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Produkt") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(name, { name = it.take(20) }, label = { Text("Name") }, singleLine = true)
                OutlinedTextField(emoji, { emoji = it.take(4) }, label = { Text("Emoji (optional)") }, singleLine = true)
                NumberField("Kohlenhydrate (g)", carbs) { carbs = it }
                NumberField("Flüssigkeit (ml)", fluid) { fluid = it }
                NumberField("Natrium (mg)", sodium) { sodium = it }
                Hint("Ab ${Product.FOOD_RESET_MIN_CARBS.roundToInt()} g KH setzt das Produkt die Essens-Erinnerung zurück, mit Flüssigkeit die Trink-Erinnerung.")
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(
                    initial.copy(
                        name = name.ifBlank { "Produkt" },
                        emoji = emoji.trim(),
                        carbsG = carbs.toDoubleOrNull()?.coerceIn(0.0, 500.0) ?: 0.0,
                        fluidMl = fluid.toDoubleOrNull()?.coerceIn(0.0, 2000.0) ?: 0.0,
                        sodiumMg = sodium.toDoubleOrNull()?.coerceIn(0.0, 5000.0) ?: 0.0,
                    ),
                )
            }) { Text("Speichern") }
        },
        dismissButton = {
            Row {
                if (canDelete) TextButton(onClick = onDelete) { Text("Löschen", color = Color(0xFFC62828)) }
                TextButton(onClick = onDismiss) { Text("Abbrechen") }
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
private fun RidesTab(store: RideStore) {
    val rides by store.summaries.collectAsState()
    var expanded by remember { mutableStateOf<Long?>(null) }
    if (rides.isEmpty()) {
        Column(Modifier.fillMaxSize().padding(16.dp)) { Hint("Noch keine Fahrten. Nach jeder Aufzeichnung erscheint hier die Zusammenfassung.") }
        return
    }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        items(rides, key = { it.startedAt }) { r ->
            RideCard(r, expanded == r.startedAt, onClick = { expanded = if (expanded == r.startedAt) null else r.startedAt }, onDelete = { store.deleteSummary(r.startedAt) })
        }
    }
}

@Composable
private fun RideCard(r: RideSummary, open: Boolean, onClick: () -> Unit, onDelete: () -> Unit) {
    val df = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
    Card(Modifier.fillMaxWidth().padding(vertical = 4.dp).clickable(onClick = onClick)) {
        Column(Modifier.padding(10.dp)) {
            Text(df.format(Date(r.startedAt)), fontWeight = FontWeight.Bold)
            Text("${Format.duration(r.rideTimeMs)} · ${Format.km(r.distanceM)}", style = MaterialTheme.typography.bodySmall)
            Text("KH ${r.totalCarbs.roundToInt()} g (${r.carbsPerHour.roundToInt()}/${r.targetCarbsPerHour} g/h)")
            Text("Trinken ${Format.volume(r.totalFluid)} (${r.fluidPerHour.roundToInt()}/${r.targetFluidPerHour} ml/h)")
            if (r.carbsBurned > 0) Text("Verbrannt ~${r.carbsBurned.roundToInt()} g KH · Defizit ${(r.carbsBurned - r.totalCarbs).roundToInt()} g")
            if (r.totalSodium > 0) Text("Natrium ${r.totalSodium.roundToInt()} mg (${r.sodiumPerHour.roundToInt()} mg/h)")
            if (open) {
                HorizontalDivider(Modifier.padding(vertical = 6.dp))
                r.intakes.forEach { i ->
                    Text("${Format.mmss(i.rideTimeMs)}  ${i.name}  ${i.carbsG.roundToInt()} g / ${i.fluidMl.roundToInt()} ml", style = MaterialTheme.typography.bodySmall)
                }
                TextButton(onClick = onDelete) { Text("Fahrt löschen", color = Color(0xFFC62828)) }
            }
        }
    }
}

// ------------------------------------------------------------------ Bausteine

@Composable
private fun ScrollColumn(content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) { content() }
}

@Composable
private fun Section(title: String) {
    Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
}

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = Color(0xFF616161), modifier = Modifier.padding(vertical = 4.dp))
}

/** +/- statt Tastatur: auf dem Karoo-Touchscreen auch mit Handschuhen bedienbar. */
@Composable
private fun Stepper(label: String, value: Int, unit: String, step: Int, onChange: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        FilledTonalButton(onClick = { onChange((value - step).coerceAtLeast(0)) }) { Text("−") }
        Text("$value $unit", Modifier.width(84.dp).padding(horizontal = 4.dp), fontWeight = FontWeight.Bold, maxLines = 1)
        FilledTonalButton(onClick = { onChange(value + step) }) { Text("+") }
    }
}

@Composable
private fun Toggle(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
