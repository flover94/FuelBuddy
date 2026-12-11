# FuelBuddy – Verpflegungs-Extension für Hammerhead Karoo

Eine sideloadbare Karoo-Extension (Karoo 3 und Karoo 2) auf Basis von [karoo-ext](https://github.com/hammerheadnav/karoo-ext) 1.1.10. Sie erinnert während der Fahrt ans Essen und Trinken, zeigt den Stand gegenüber dem Ziel und loggt Aufnahmen mit einem Tipp. Alles läuft lokal, eine Internetverbindung ist nicht nötig.

## Funktionen (Stufe 1)

**Erinnerungen** (InRideAlert + Signalton)
- Essen alle 30 min (Standard) oder alle X km, Trinken alle 20 min oder alle X km.
- Startverzögerung: Standard ist die erste Erinnerung nach 20 min.
- Bei Pause steht alles still. Grundlage ist die Fahrzeit des Karoo (`ELAPSED_TIME`), ohne eigenen Timer.
- Wer vor der Erinnerung schon gegessen hat, verschiebt sie. Eine ignorierte Erinnerung kommt nach dem vollen Intervall oder optional nach X min wieder.
- Sind Essen und Trinken innerhalb von 2 min fällig, kommt ein gemeinsamer Alert.
- Die vorgeschlagene Menge ist die Zielrate × Intervall. Bei Rückstand ist es mehr, höchstens das Doppelte.
- **Anstieg:** Ist eine Route mit Anstiegen geladen, eine Steigung (≥ 2 km oder ≥ 150 Hm) beginnt in < 1,5 km und Essen ist ohnehin in < 12 min fällig, kommt die Erinnerung sofort.

**Datenfelder** (im Profil-Editor unter „FuelBuddy“; alle Größen, Schrift passt sich automatisch an)

| Feld | Anzeige | Tippen |
|---|---|---|
| KH / Stunde | `62 / 70` g/h, darunter gesamt | loggt Standard-Essen |
| Trinken / Stunde | `410 / 500` ml/h, darunter gesamt | loggt Standard-Getränk |
| Nächste Verpflegung | `12:30` bzw. `3,4 km` bzw. `JETZT` | loggt passend zur fälligen Art |
| FuelBuddy kompakt | KH / Trinken / Countdown + Produktleiste | Zeilen wie oben, **+** loggt gewähltes Produkt, **⇄** wechselt Produkt |

Die Ampel bewertet die kumulierte Aufnahme gegenüber dem Soll bis jetzt: grün ab 90 %, gelb ab 70 %, sonst rot. In den ersten 15 min steht statt der Rate die Gesamtmenge da.

**Controller-Tasten (BonusActions):** Essen loggen, Trinken loggen, gewähltes Produkt loggen, nächstes Produkt wählen, letzten Eintrag löschen. Zuweisbar z. B. auf die Karoo-Fernbedienung oder Schaltgriff-Tasten.

**Einstellungen** (App „FuelBuddy“ auf dem Karoo): Ziele g KH/h, ml/h, mg Na/h; Intervalle Zeit/Distanz; Startverzögerung; Wiederholung; Ton; Alert-Dauer; Anstiegs-Option; Produktliste; FIT-Schreiben.

**Nach der Fahrt:** Eine lokale Zusammenfassung (Dauer, Distanz, Summen, Ø pro Stunde, jede Aufnahme mit Zeitpunkt) erscheint im Tab „Fahrten“ und als Karoo-Benachrichtigung. Zusätzlich landen FIT-Developer-Fields in der Aktivität (siehe unten).

## Was das SDK hergibt – und was nicht

| Wunsch | Stand |
|---|---|
| Alert bestätigen → loggen | **Geht nicht.** `InRideAlert` meldet kein Bestätigen oder Schließen zurück. Ersatz: Tipp aufs Datenfeld oder eine Controller-Taste. Der Alert-Text weist darauf hin. |
| Tipp aufs Datenfeld | Geht über RemoteViews + PendingIntent. **Auf dem Gerät noch unbestätigt** (siehe Test-Checkliste). |
| Lang drücken / Wischen | **Geht nicht.** RemoteViews kennen nur Klicks. Einfachste Lösung: Im Kompaktfeld gibt es eigene Tippzonen (**+** loggen, **⇄** wechseln), plus die BonusAction „nächstes Produkt“. |
| FIT-Developer-Fields | **Geht** (ab SDK 1.1.4, `fitFile="true"`). Record-Felder pro Sekunde: `carbs_total` g, `fluid_total` ml, `sodium_total` mg. Session-Felder: dieselben Summen plus `carbs_per_hour`, `fluid_per_hour`, `sodium_per_hour`, `intake_count`. |
| Sichtbar in Strava | **Nein.** Strava zeigt keine Developer-Fields an. |
| Sichtbar in intervals.icu | **Ja.** Unter Settings → Custom Fields die FIT-Feldnamen (z. B. `carbs_total`) als Activity- oder Stream-Feld anlegen. Auch Golden Cheetah und WKO lesen Developer-Fields. |
| Höhenprofil / Anstiege | Geht ab SDK 1.1.6 (`OnNavigationState…climbs`) zusammen mit `DISTANCE_TO_DESTINATION`. Bei umgekehrt gefahrener Route ist das deaktiviert, weil die Semantik nicht dokumentiert ist. |

## Bauen

Voraussetzungen: JDK 17 und Android SDK (Platform 35, Build-Tools). Am einfachsten über Android Studio, alternativ mit den Command-line Tools.

Auf diesem Mac liegt beides projektlokal unter `.toolchain/` (per `.gitignore` ausgeschlossen). Vor dem Bauen im Terminal setzen:

```bash
export JAVA_HOME="$PWD/.toolchain/jdk/Contents/Home" ANDROID_HOME="$PWD/.toolchain/android-sdk"
```

`adb` liegt dann unter `.toolchain/android-sdk/platform-tools/adb`. karoo-ext 1.1.10 ist bereits nach Variante B im lokalen Maven-Repo (`~/.m2`) installiert.

karoo-ext liegt in **GitHub Packages**, und dafür braucht es immer eine Anmeldung, auch für öffentliche Pakete. Zwei Wege:

**A – GitHub-Token (empfohlen).** Auf github.com einen *classic* Personal Access Token nur mit Scope `read:packages` anlegen. Dann in `~/.gradle/gradle.properties` eintragen (nicht ins Projekt):

```properties
gpr.user=DEIN_GITHUB_NAME
gpr.key=ghp_xxx
```

**B – ohne Token: karoo-ext lokal bauen**

```bash
git clone https://github.com/hammerheadnav/karoo-ext.git /tmp/karoo-ext
```

```bash
cd /tmp/karoo-ext && ./gradlew lib:publishToMavenLocal
```

Danach das APK bauen:

```bash
./gradlew assembleRelease
```

Das APK liegt dann unter `app/build/outputs/apk/release/app-release.apk`. Zum Sideloaden ist es mit dem Debug-Key signiert.

Unit-Tests der Kernlogik:

```bash
./gradlew testDebugUnitTest
```

## Installieren (Sideload)

**Per USB / adb**
1. Karoo: Einstellungen → Info → mehrmals auf die Build-Nummer tippen → Entwickleroptionen → USB-Debugging an.
2. Per USB verbinden, dann:

```bash
adb install -r app/build/outputs/apk/release/app-release.apk
```

**Per Companion-App:** Das APK irgendwo per Link erreichbar ablegen, z. B. als GitHub-Release-Asset. Den Link in der Hammerhead-Companion-App über „Teilen“ an den Karoo schicken, der Karoo installiert dann. Updates über die Companion-App würden einen `manifest.json`-Link (Meta-Daten `io.hammerhead.karooext.MANIFEST_URL`) brauchen. Den habe ich bewusst weggelassen, solange es keinen festen Hosting-Ort gibt.

**Einrichten:** Ein Ride-Profil öffnen, ein Datenfeld hinzufügen und unter „FuelBuddy“ ein Feld wählen. Optional unter Einstellungen → Controller die BonusActions belegen.

## Test-Checkliste auf dem Gerät

- [ ] Extension erscheint, alle 4 Felder sind wählbar, die Vorschau zeigt Beispielwerte.
- [ ] **Tipp aufs Feld loggt** (grüner „✔ Gel“-Alert + Piep). Falls nicht: Das ist der wichtigste offene Punkt, bitte melden.
- [ ] Erinnerung nach Startverzögerung bzw. Intervall; bei Pause stoppt der Countdown.
- [ ] Nach dem Speichern der Fahrt: Benachrichtigung + Eintrag in „Fahrten“.
- [ ] FIT-Datei in intervals.icu: Felder `carbs_total` usw. vorhanden.
- [ ] Karoo 2: Layout und Schriftgröße prüfen (kleineres Display).

## Struktur

```
app/src/main/kotlin/app/fuelbuddy/
  core/        reine Logik (Planer, Ampel, Snapshot, Modelle) – unit-getestet, ohne Android
  data/        Einstellungen (SharedPreferences/JSON), Fahrten (JSON-Dateien)
  engine/      FuelEngine: RideState/Streams → Erinnerungen, Logging, FIT
  extension/   KarooExtension-Service, Datenfelder (RemoteViews), Tipp-Empfänger
  ui/          Einstellungs- und Fahrten-Screen (Compose)
docs/STAGE2.md Ansatz für leistungs-/HF-basierte Ziele und Defizit-Anzeige
```
