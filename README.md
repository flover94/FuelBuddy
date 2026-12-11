# FuelBuddy – Verpflegungs-Erinnerung für den Hammerhead Karoo

FuelBuddy ist eine Erweiterung für den **Karoo 3** (und Karoo 2). Sie erinnert dich während der Fahrt ans Essen und Trinken, zeigt in Ampelfarben, ob du im Plan bist, und du loggst Gel, Riegel oder Schluck mit einem Tipp aufs Datenfeld. Optional schätzt sie aus Leistung oder Herzfrequenz, wie viele Kohlenhydrate du verbrennst.

Alles läuft auf dem Karoo selbst. Eine Internetverbindung oder ein Konto ist nicht nötig.

> Inoffizielles Hobby-Projekt, nicht von Hammerhead/SRAM. Die Verbrauchswerte sind Schätzungen und ersetzen keine Ernährungsberatung.

<p align="center">
  <img src="docs/images/felder.png" width="240" alt="Datenfelder mit Ampel, Produktleiste und Countdown">
  &nbsp;
  <img src="docs/images/alert.png" width="240" alt="Trink-Erinnerung auf dem Karoo">
  &nbsp;
  <img src="docs/images/kompakt.png" width="240" alt="Alle Felder inklusive Kompaktfeld">
</p>
<p align="center"><sub>Datenfelder mit Ampel · Erinnerung mit empfohlener Menge · Kompaktfeld (unten) – echte Screenshots vom Karoo 3</sub></p>

## Installieren

1. **APK herunterladen:** auf der Seite [Releases](https://github.com/flover94/FuelBuddy/releases/latest) die Datei `fuelbuddy.apk`.
2. **Auf den Karoo bringen** – zwei Wege:
   - **Companion-App (ohne Kabel):** Den Download-Link von `fuelbuddy.apk` in der Hammerhead-Companion-App auf dem Handy über „Teilen“ an den Karoo schicken. Der Karoo fragt dann, ob er installieren soll. Spätere Updates zeigt der Karoo von selbst an.
   - **USB-Kabel:** Am Karoo *Einstellungen → Über* 7× auf die Build-Nummer tippen, dann unter *Entwickleroptionen* „USB-Debugging“ einschalten. Am Computer:
     ```bash
     adb install -r fuelbuddy.apk
     ```
3. **Felder hinzufügen:** Profil öffnen → Datenseite → Feld hinzufügen → unter **FuelBuddy** ein Feld wählen.
4. **Einstellen:** App **FuelBuddy** auf dem Karoo öffnen (Ziele, Intervalle, Produkte).

<p align="center">
  <img src="docs/images/app_ziele.png" width="180" alt="Einstellungen: Ziele">
  <img src="docs/images/app_erinnern.png" width="180" alt="Einstellungen: Erinnerungen">
  <img src="docs/images/app_produkte.png" width="180" alt="Einstellungen: Produkte">
  <img src="docs/images/app_fahrten.png" width="180" alt="Fahrten-Übersicht">
</p>
<p align="center"><sub>Die Einstellungs-App: Ziele · Erinnerungen · Produkte · Fahrten</sub></p>

## Was es kann

### Erinnerungen
- Essen alle 30 min, Trinken alle 20 min (oder alle X km); erste Erinnerung nach 20 min.
- Alert mit Ton und empfohlener Menge, z. B. „Essen: 30 g KH“.
- Läuft nur während der Aufzeichnung, bei Pause steht alles still.
- Wer vorher schon gegessen hat, verschiebt die Erinnerung.
- Mit geladener Route kommt die Essens-Erinnerung vor einem langen Anstieg früher.

### Datenfelder

| Feld | Zeigt | Tippen |
|---|---|---|
| **KH / Stunde** | `62 / 70` g/h, Ampelfarbe | loggt das gewählte Essen |
| **Trinken / Stunde** | `410 / 500` ml/h, Ampelfarbe | loggt das gewählte Getränk |
| **Nächste Verpflegung** | Countdown `12:30` bzw. `JETZT` | loggt, was fällig ist |
| **KH-Defizit** | verbrannt − gegessen, z. B. `−180 g` | nur Anzeige, kein Tipp |
| **FuelBuddy kompakt** | KH und Trinken nebeneinander + Countdown | links Essen, rechts Trinken |

In den Feldern „KH / Stunde“, „Trinken / Stunde“ und „Nächste Verpflegung“ ist unten links eine **Produktleiste** (`⇄ Gel`): Tippen wechselt das Produkt (Gel → Riegel → Banane …). Der Rest des Felds loggt das gewählte Produkt.

**Ampel:** grün ab 90 % des Solls bis jetzt, gelb ab 70 %, sonst rot.

### KH-Ziel nach Belastung (optional)
Im Tab **Ziele** kannst du statt eines festen Ziels **Leistung** oder **Herzfrequenz** wählen:
- Der Verbrauch kommt aus der Arbeit (kJ) vom Powermeter und der Intensität (20-min-Leistung / FTP aus deinem Karoo-Profil). Ohne Powermeter wird er aus der Herzfrequenz geschätzt (Anzeige mit „~“).
- Das Ziel ersetzt 60 % des Verbrauchs, mindestens 30 g/h, höchstens 90 g/h (einstellbar), und wird alle 5 min angepasst.
- Ab 200 g Defizit (einstellbar) kommt eine Warnung.
- **Wichtig:** FTP und max. Herzfrequenz im Karoo-Profil eintragen.

### Nach der Fahrt
Zusammenfassung im Tab **Fahrten** und als Karoo-Benachrichtigung. Die Werte landen außerdem in der FIT-Datei (`carbs_total`, `fluid_total`, `carbs_burned_est` …) – sichtbar z. B. in **intervals.icu** (Settings → Custom Fields), nicht in Strava.

### Tasten
Über *Einstellungen → Controller* kannst du Karoo- oder Schaltgriff-Tasten belegen: Essen/Trinken loggen, Produkt wechseln, letzten Eintrag löschen.

## Grenzen
- Einen Alert „bestätigen“ kann man nicht – das Karoo-SDK meldet das nicht zurück. Geloggt wird per Tipp aufs Feld oder per Taste.
- Lang drücken oder Wischen auf Feldern geht nicht, deshalb die getrennten Tippzonen.

## Selbst bauen

Voraussetzungen: JDK 17 und Android SDK (Platform 35), z. B. über Android Studio.

Die Bibliothek [karoo-ext](https://github.com/hammerheadnav/karoo-ext) liegt in GitHub Packages und braucht eine Anmeldung. Entweder einen *classic* Token mit Scope `read:packages` in `~/.gradle/gradle.properties` eintragen:

```properties
gpr.user=DEIN_GITHUB_NAME
gpr.key=ghp_xxx
```

… oder karoo-ext einmal lokal bauen:

```bash
git clone https://github.com/hammerheadnav/karoo-ext.git /tmp/karoo-ext && (cd /tmp/karoo-ext && ./gradlew lib:publishToMavenLocal)
```

Dann:

```bash
./gradlew testDebugUnitTest assembleRelease
```

Das APK liegt unter `app/build/outputs/apk/release/app-release.apk`. Ohne `.signing/keystore.properties` ist es mit dem Debug-Key signiert; über ein offizielles Release lässt es sich dann nicht drüberinstallieren (vorher deinstallieren).

### Aufbau

```
app/src/main/kotlin/app/fuelbuddy/
  core/        reine Logik (Planer, Ampel, Verbrauch) – unit-getestet
  data/        Einstellungen und Fahrten (lokal, JSON)
  engine/      FuelEngine: Karoo-Streams → Erinnerungen, Logging, FIT
  extension/   Karoo-Extension, Datenfelder, Tipp-Empfänger
  ui/          Einstellungs-App (Compose)
docs/STAGE2.md Hintergrund zur Verbrauchsschätzung
```

## Änderungen

Was in welcher Version neu ist, steht im [CHANGELOG](CHANGELOG.md) und bei den [Releases](https://github.com/flover94/FuelBuddy/releases).

## Lizenz

[MIT](LICENSE)
