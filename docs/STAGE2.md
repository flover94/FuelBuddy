# Stufe 2 – Leistungs-/HF-basierte Ziele

**Status: umgesetzt** (`core/CarbBurn.kt`, `AdaptiveTargetStrategy`, Feld `deficit`). Entscheidungen:

- Defizit = geschätzt verbrannte KH − gegessene KH; Warnung ab 200 g (einstellbar, 0 = aus), danach erst wieder 50 g später.
- Erinnerungen bleiben feste Intervalle; die empfohlene Menge folgt dem dynamischen Ziel.
- Ziel = 60 % des Verbrauchs, mind. 30 g/h, höchstens 90 g/h (einstellbar), Anpassung alle 5 min.
- Energie: Arbeit (kJ) vom Powermeter. Ohne Powermeter liefert der Karoo keine Kalorien (auf dem Karoo 3 geprüft),
  daher wird die Arbeit aus HF-Intensität × FTP geschätzt (Anzeige mit „~“).

Die folgende Skizze war die Planungsgrundlage; Abweichungen siehe oben.

## Andockpunkte im Code

| Stelle | Heute (Stufe 1) | Stufe 2 |
|---|---|---|
| `core/Targets.kt` → `TargetStrategy` | `FixedTargetStrategy` | `PowerTargetStrategy`, `HeartRateTargetStrategy` |
| `core/Targets.kt` → `IntensityContext` | nur Fahrzeit | Ø-Leistung, Arbeit (kJ), FTP, Ø-HF, HFmax |
| `Settings.targetMode` | immer `FIXED` | Schalter im Tab „Ziele“ |
| `FuelEngine.strategy` | feste Zuweisung | Auswahl nach `targetMode`, mit Fallback POWER → HR → FIXED |
| `FuelEngine.tickFlow` | Fahrzeit + Distanz | zusätzlich `DataType.Type.POWER` und `HEART_RATE` (nur bei Modus ≠ FIXED abonnieren) |
| `UserProfile` (SDK-Event) | ungenutzt | liefert `ftp`, `maxHr`, `powerZones`, `heartRateZones` |

Datenfelder, Alerts, FIT-Felder und Speicherung lesen nur `Targets` und `FuelSnapshot`. Sie bleiben deshalb unverändert.

## Leistungsbasiert

1. **Energie:** `kJ += P[W] · Δt[s] / 1000`, integriert im 1-Hz-Tick. Die mechanische Arbeit in kJ entspricht bei ~22–25 % Wirkungsgrad ungefähr den verbrauchten kcal.
2. **Intensität:** IF = gleitender Ø (z. B. 10–20 min, Normalized Power) / FTP.
3. **KH-Anteil an der Energie** (Näherung aus Substrat-Studien), linear interpoliert:

   | IF | KH-Anteil |
   |---|---|
   | ≤ 0,55 | 45 % |
   | 0,65 | 55 % |
   | 0,75 | 70 % |
   | 0,85 | 85 % |
   | ≥ 0,95 | 95 % |

4. **Verbrauch:** KH [g/h] = kcal/h · Anteil / 4.
5. **Zielrate:** Nicht 1:1 ersetzen (der Darm schafft ~60–90 g/h). Ziel = clamp(Anteil des Verbrauchs, 30, Maximalwert aus den Einstellungen). Grobe Orientierung: Zone 2 ≈ 40–60 g/h, Tempo/Schwelle ≈ 80–90 g/h.
6. **Glättung:** Die Zielrate wird höchstens alle 5 min angepasst, damit die Ampel nicht flackert.

## HF-basiert (Fallback ohne Powermeter)

- Intensität aus %HFmax bzw. HF-Zonen aus dem `UserProfile`. Grobe Zuordnung: < 70 % → IF 0,55; 70–80 % → 0,65; 80–87 % → 0,75; 87–92 % → 0,85; > 92 % → 0,95.
- Ab dort dieselbe Tabelle wie oben. Leistung wird über das Körpergewicht aus dem `UserProfile` grob geschätzt, ein HF-Drift-Abschlag ist nach 2 h sinnvoll.
- Das ist deutlich ungenauer. Ich würde im Feld „~“ vor den Wert setzen.

## Defizit-Anzeige

- `deficit = geschätzter Verbrauch – Aufnahme`, kumuliert.
- Ein neues Datenfeld `deficit` (typeId) bzw. eine vierte Zeile im Kompaktfeld.
- Warnung (InRideAlert) bei einem Defizit > X g, z. B. 150 g, oder wenn das Defizit in 30 min um > Y g wächst.
- Zusätzliches FIT-Feld `carbs_burned_est` (Record) für die Auswertung.

## Offene Punkte

- Der Text der Anforderung bricht bei „Warnung bei …“ ab. Die Schwellen für die Defizit-Warnung sind noch festzulegen.
- Gelten bei aktivem Leistungsmodus weiter feste Intervall-Erinnerungen, oder richten sie sich nach dem Defizit?
