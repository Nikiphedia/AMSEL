# AMSEL — Bedienungsanleitung

## Sonogramm-Analyse und Artenerkennung

Version 0.0.11

---

## 1. Ueberblick

AMSEL (Another Mel Spectrogram Event Locator) ist eine Desktop-Anwendung zur akustischen Bestimmung von Vogelarten, Fledermaeusen und anderen Tiergruppen. Sie erstellt Mel-Spektrogramme aus Audioaufnahmen, erkennt Lautaeusserungen automatisch mit BirdNET V3.0 (ONNX, nativ — kein Python noetig) und unterstuetzt den wissenschaftlichen Workflow von der Aufnahme bis zum Exportbericht.

### Hauptfunktionen
- **Spektrogramm-Darstellung** von WAV, MP3, FLAC und M4A/AAC Dateien
- **Drag & Drop**: Audio-Dateien direkt per Drag & Drop laden
- **BirdNET V3.0 ONNX** (nativ): Automatische Artbestimmung, 11'560 Arten, kein Python noetig
- **Referenzbibliothek** mit herunterladbaren Xeno-Canto Spektrogrammen
- **Annotationen** mit automatischer Berechnung akustischer Messwerte (Peak-Freq, BW, SNR)
- **Datei-Fortschrittsanzeige**: Verifikations-Balken + Counter pro Audio-Datei
- **GPS-Metadaten** pro Aufnahme (manuell, Raven-Import oder GPX-Tracklog)
- **Raven Selection Table Import/Export** (Raven Pro TSV-Format)
- **GPX-Tracklog Import** (automatische GPS-Zuordnung per Zeitstempel-Matching)
- **Export** im wissenschaftlichen Stil: PNG (600 DPI), PDF-Bericht, CSV, Raven-Tabelle
- **Projekt-Verwaltung**: mehrere Audio-Dateien pro Projekt, stabile IDs
- **Signal-Ansicht**: Oszilloskop und Spektrum fuer Detailmessungen (Kapitel 6a)
- **Stapelverarbeitung, Artenuebersicht, Karte, Modellvergleich** (Kapitel 9)
- **Rechnen auf der Grafikkarte** (NVIDIA, optional)

---

## 2. Installation und Erster Start

### Voraussetzungen
- Windows 10/11 (64-bit)
- Java muss nicht installiert sein (die Laufzeit ist im Installer enthalten)
- Internetverbindung fuer Xeno-Canto API (optional, fuer Online-Vergleich und Datenbank-Download)

### Installation
1. Installer `AMSEL-0.0.11.msi` von https://github.com/Nikiphedia/AMSEL/releases/latest herunterladen.
2. Installer ausfuehren und den Anweisungen folgen. Das Programm wird unter `C:\Program Files\AMSEL` installiert und ein Startmenue-Eintrag erstellt.

Der Installer ist nicht mit einem anerkannten Zertifikat signiert. Windows SmartScreen zeigt deshalb beim Start eine Warnung: "Weitere Informationen" und dann "Trotzdem ausfuehren" waehlen.

**Update von einer aelteren Version:** den neuen Installer ueber die bestehende Installation ausfuehren. Einstellungen, Modelle, Referenzen und Projekte unter `Dokumente\AMSEL\` bleiben erhalten. Wer Projekte aus einer Version vor 0.0.10 hat, sollte dort einmal "Messwerte neu berechnen" ausfuehren (Kapitel 7).

### Modelle einrichten

AMSEL benoetigt ein Klassifikationsmodell. Empfohlen wird BirdNET V3.0 ONNX.

**Option 1: BirdNET V3.0 ONNX (empfohlen)**

Nativ in AMSEL integriert — kein Python noetig. Erkennt 11'560 Arten.

1. Modell herunterladen: https://doi.org/10.5281/zenodo.18247420
   - `BirdNET+_V3.0-preview3_Global_11K_FP32.onnx` (516 MB) oder
   - `BirdNET+_V3.0-preview3_Global_11K_FP16.onnx` (259 MB, gleiche Genauigkeit)
2. Labels herunterladen: https://github.com/birdnet-team/birdnet-V3.0-dev
   - `BirdNET+_V3.0-preview3_Global_11K_Labels.csv`
3. Dateien ablegen unter `C:\Users\[NAME]\Documents\AMSEL\models\`
4. AMSEL starten — Modell wird automatisch erkannt

**Zweites Modell: Perch v2 (optional)**

Ueber Einstellungen → Tab "Analyse" → "Modelle verwalten..." laesst sich ein weiteres ONNX-Modell hinzufuegen und als Klassifikator waehlen. Ein Modell, dessen Dateiname "perch" enthaelt, wird als Perch v2 behandelt. In der Kandidatenliste steht bei jedem Kandidaten, von welchem Modell er stammt.

**Option 2: BirdNET V2.4 (Python, optional)**

Benoetigt Python 3.12: `pip install birdnet`

---

## 3. Bildschirmaufbau

```
+--------------------------------------------------+
| Menueleiste, Abspielen/Zoom, Reiter, Position    |
+----------+---------------------------------------+
|          | Uebersicht (gesamte Aufnahme)         |
|          +---------------------------------------+
| Datei-   | Zeitleiste                            |
| liste    +---------------------------------------+
| (links)  | Zoom-Ansicht (Spektrogramm-Detail)    |
|          +---------------------------------------+
|          | Referenz-Sonogramm (DB-Treffer)       |
+----------+---------------------------------------+
| Annot-   | Ergebnisse (gruppiert nach Art)       |
| ationen  |                                       |
+----------+---------------------------------------+
```

- **Oben**: Menueleiste (Datei, Bearbeiten, Ansicht, Wiedergabe, Analyse, Extras), daneben Knoepfe fuer Abspielen, Stopp und Zoom, die Reiter "Bearbeitung", "Darstellung", "Lautstärke" und "Signal" sowie die Abspielposition. Ganz rechts stehen die eingeschalteten Modi (z.B. "Solo", "nicht gespeichert"). Ist das Fenster schmal, laesst sich die Leiste mit Umschalt + Mausrad seitlich schieben
- **Links oben**: Datei-Liste mit Fortschrittsbalken und Verifikations-Counter
- **Links unten**: Annotations-Panel (Markierungen mit Messwerten)
- **Mitte**: Sonogramm (Uebersicht + Zoom + Zeitleiste)
- **Rechts**: Ergebnis-Panel (Kandidaten, Referenzen)

---

## 4. Audio importieren

### Unterstuetzte Formate
- WAV (alle Sampleraten)
- MP3
- FLAC
- M4A / AAC

### Mehrkanal-Aufnahmen
Von einer Aufnahme mit mehreren Kanaelen wird ein Kanal geladen. Einstellungen → Tab "Analyse" → "Kanal beim Import" legt fest, welcher; die Automatik laesst einen Kanal mit deutlich hoeherem Grundrauschen aus. Der geladene Kanal steht in der Dateiliste (z.B. "Kanal 3 von 4") und in den Exporten.

### Lange Aufnahmen
Lange Dateien werden beim Import nicht als Ganzes in den Speicher geladen. Sie werden in Abschnitte (Slices) geteilt, deren Laenge in den Einstellungen festgelegt ist.

### So geht's
1. Menue "Datei" → "Öffnen / Importieren..." oder "Projekt öffnen...": beide zeigen den Dateidialog von Windows
2. Datei waehlen, oder den Pfad ins Feld "Dateiname" eintippen oder einfuegen und mit Enter bestaetigen. Mehrere Dateien lassen sich zusammen waehlen. Fuer eine PIROL-Session das ZIP oder die Datei `session.json` im Session-Ordner waehlen
3. AMSEL erkennt selbst, was gewaehlt wurde, und laedt es. Kennt AMSEL eine Datei nicht, erscheint ein Dialog mit der Meldung dazu
4. Alternativ **Drag & Drop**: Datei oder Ordner vom Explorer ins Programmfenster ziehen
5. AMSEL berechnet automatisch das Uebersichts-Spektrogramm

### Was der Import erkennt
| Quelle | Was geschieht |
|---|---|
| Audiodatei | wird geladen; liegt daneben schon ihr Projekt, wird dieses geoeffnet |
| Ordner mit Aufnahmen | alle Audiodateien werden geladen, danach die Raven-Tabellen des Ordners eingelesen (z.B. Sitta) |
| Ordner mit genau einem AMSEL-Projekt | das Projekt wird geoeffnet |
| PIROL-Session (Ordner mit `session.json`) | alle Aufnahme-Segmente in Aufnahmereihenfolge, danach die Tabelle der Session mit Verifikation |
| PIROL-Session als ZIP | wird neben das Archiv in einen Ordner gleichen Namens entpackt und von dort geladen; vorhandene Dateien werden nicht ueberschrieben |
| AMSEL-Projekt (`*.amsel.json`) | wird geoeffnet |
| Raven-Tabelle (`*.txt`) | Annotationen zu den geladenen Aufnahmen (siehe Abschnitt 11) |
| GPX-Tracklog | Positionen der geladenen Aufnahmen (siehe Abschnitt 12) |
| Sonogramm-Bild (PNG, JPG) | wird ohne Audio geladen |

Im Menue "Datei" gibt es fuer Raven-Tabelle und GPX zusaetzlich eigene Eintraege; sie tun dasselbe wie der Import-Dialog fuer diese Dateien.

Der Frequenzbereich wird automatisch erkannt:
   - **Vogel-Modus**: bis 16 kHz
   - **Fledermaus-Modus**: bis 125 kHz

---

## 5. Navigation im Sonogramm

### Uebersichtsleiste (oben)
- Zeigt die gesamte Aufnahme als kleines Spektrogramm
- Der **blaue Bereich** markiert den aktuell sichtbaren Ausschnitt
- **Klicken und Ziehen** im blauen Bereich verschiebt den Ausschnitt
- Annotationen werden als farbige Markierungen angezeigt

### Zoom-Steuerung
- **Zoom + / Zoom -** in der Leiste oder Menue "Ansicht" → "Hineinzoomen" / "Herauszoomen" (Tasten + und -)
- **Ganze Aufnahme** (Strg+0): zeigt die gesamte Aufnahme
- Menue "Ansicht" → "Frequenz vergrössern" / "Frequenz zurücksetzen": Frequenz-Zoom (vertikale Vergroesserung)

### Spektrogramm-Parameter anpassen
Unter **Einstellungen → Analyse** koennen die Spektrogramm-Parameter live angepasst werden:
- **FFT-Fenstergroesse** (z.B. 1024, 2048, 4096): groesser = mehr Frequenzaufloesung
- **Hop-Groesse**: Ueberlappung der FFT-Fenster (kleiner = mehr Zeitaufloesung)
- **Mel-Bins**: Anzahl Mel-Filterbank-Kanaele
Aenderungen werden sofort neu berechnet — das aktuelle Spektrogramm wird aktualisiert.

---

## 6. Wiedergabe

- **Abspielen/Pausieren**: Knopf "Abspielen" in der Leiste, Menue "Wiedergabe" oder Leertaste; **Stopp** mit Esc, **Schleife** mit L
- Wenn eine **Annotation aktiv** ist, wird nur deren Zeitbereich abgespielt
- Die **rote Linie** zeigt die aktuelle Abspielposition

---

## 6a. Signal-Ansicht (Oszilloskop und Spektrum)

In der Leiste den Reiter **"Signal"** waehlen. Gezeigt wird der Ausschnitt der Zoom-Ansicht (hoechstens 6 Mio. Samples).

**Oszilloskop:**
- Mausrad zoomt bis auf einzelne Samples; ein Teilbereich laesst sich mit der Maus aufziehen
- Cursor A und B mit Zeit- und Pegelabstand
- Huellkurve und Pulserkennung mit Statistik (Anzahl, Periode, Dauer, Rate, Tastgrad), z. B. fuer Heuschrecken
- Bandpass ohne Zeitversatz (vorwaerts und rueckwaerts gefiltert). Ist "von" groesser oder gleich "bis", ist der Bandpass aus
- Waehrend die Aufnahme spielt, laeuft die Wiedergabelinie mit

**Spektrum (Welch):**
- FFT 256 bis 65536, sechs Fensterfunktionen, Ueberlappung, lineare oder logarithmische Frequenzachse
- Kennwerte: Spitze, Band bei -3 und -10 dB, Quartile der Energie
- Mit dem Flat-Top-Fenster sind die Pegel auf 0.1 dB genau

Pulse und Spektrum lassen sich kopieren und als CSV speichern.

---

## 7. Markierungen (Annotationen)

### Manuell markieren
1. Menue "Bearbeiten" → "Bereich auswählen"
2. **Rechteck ziehen** ueber den gewuenschten Bereich im Zoom-Sonogramm
3. Den roten Knopf **"Markieren"** in der Leiste klicken (oder "Bearbeiten" → "Auswahl markieren")
4. Die Annotation erscheint in der Seitenleiste links

### Auto-Erkennung (Event Detection)
Ist kein Klassifikationsmodell eingerichtet, erkennt "Analyse" → "Scan (BirdNET)..." einzelne Lautaeusserungen energiebasiert und legt sie als Annotationen an.

### Gummiband-Editing
1. Annotation auswaehlen (Klick in Seitenleiste)
2. Menue "Bearbeiten" → "Markierung bearbeiten (Ränder ziehen)"
3. **Raender ziehen**: Links/Rechts = Zeitbereich, Oben/Unten = Frequenzbereich
4. **Mitte ziehen**: gesamte Annotation verschieben

### Akustische Messwerte (Metriken-Widget)
Zu jeder Annotation werden automatisch berechnet:
- **Peak-Frequenz** (kHz): Frequenz mit hoechster Energie
- **Bandbreite 3dB** (kHz): Frequenzbereich auf halber Maximalenergie
- **SNR** (dB): Signal-Rausch-Abstand (nur wenn > 0 dB)

Die Werte erscheinen direkt unter dem Frequenzbereich-Text in der Annotationsliste (in Teal-Farbe).

**Woraus gerechnet wird:** immer aus dem ungefilterten Spektrogramm, die Filtereinstellung aendert die Werte nicht. Wird eine Grenze der Annotation verschoben, werden die Werte neu gerechnet.

**Messwerte neu berechnen:** Der Knopf im Kopf der Annotationsliste rechnet die Messwerte aller Annotationen der geladenen Dateien neu und ueberschreibt die vorhandenen. Noetig bei Projekten aus einer Version vor 0.0.10: dort konnten die Werte aus der falschen Stelle der Aufnahme stammen. In Version 0.0.10 selbst gibt ein Scan nur den Annotationen in der sichtbaren Zoom-Ansicht Messwerte; auch dort hilft der Knopf.

**Nach einem Scan** (ab der Version nach 0.0.10) werden die Messwerte aller Annotationen des Scans im Hintergrund gerechnet; die Seitenleiste zeigt "Messwerte... n/m". Die Oberflaeche bleibt dabei bedienbar.

Annotationen, deren Audiodatei nicht geladen ist, behalten ihre Werte; die Statuszeile nennt die Anzahl.

### Verifikation
- **Verifizieren**: Haken-Button neben einer Annotation → Annotation wird als korrekt markiert
- **Ablehnen**: X-Button → Annotation wird als falsch markiert
- Der **Fortschrittsbalken** in der Dateiliste aktualisiert sich automatisch

---

## 8. Datei-Fortschrittsanzeige

Im **Dateipanel links** wird pro Audio-Datei angezeigt:

- **Fortschrittsbalken** (3 dp hoher Balken, gruen): Anteil verifizierter Annotationen
- **"X/Y ✓"**: Numerischer Counter (X verifiziert von Y gesamt)
- **Farbindikator** (kleiner Kreis links neben Dateiname):
  - Gruen: mindestens eine verifizierte Annotation
  - Neutral: Annotationen vorhanden, keine verifiziert
  - Unsichtbar: keine Annotationen

---

## 9. BirdNET Artenerkennung

### Full-File-Scan
1. Audio importieren
2. Menue "Analyse" → "Scan (BirdNET)..." (oder F5)
3. BirdNET analysiert die gesamte Aufnahme in 3-Sekunden-Chunks
4. Erkannte Arten erscheinen als farbige Annotationen im Sonogramm
5. In der Seitenleiste: Arten gruppiert nach hoechster Konfidenz

Der Scan rechnet zuerst den sichtbaren Abschnitt und zeigt dessen Ergebnisse an, danach den Rest. Die Laufzeiten stehen in `Dokumente\AMSEL\perf.log`.

Unter Einstellungen → Tab "Analyse" → "Stille Abschnitte ueberspringen" laesst sich einstellen, ob leise Fenster ausgelassen werden (Vorgabe: aus, jedes Fenster wird gerechnet).

**Nachfrage vor dem Scan:** AMSEL zeigt, welche Erkennungen schon vorhanden sind (je Herkunft), und fragt nach dem Modell. Ein Scan ersetzt nur offene Erkennungen desselben Modells in derselben Datei; importierte, bearbeitete und Erkennungen anderer Modelle bleiben.

**Grafikkarte (NVIDIA):** Einstellungen → Tab "Analyse" → "Auf der Grafikkarte rechnen". Braucht CUDA 13 und cuDNN 9 von NVIDIA (Anleitung im Dialog); AMSEL sucht sie selbst oder nimmt den Ordner aus "Waehlen...". "GPU pruefen" zeigt, worauf gerechnet wird. Fehlt etwas, rechnet AMSEL auf dem Prozessor und nennt den Grund. Gemessen: 30 Minuten Aufnahme rund 5 s statt 26 s.

**Scan im Hintergrund:** Einstellungen → Tab "Analyse". Der Scan rechnet auf dem Prozessor mit halb so vielen Threads und tieferer Prioritaet, der Rechner bleibt fuer anderes bedienbar. Ohne andere Last dauert er bis etwa doppelt so lange. Auf der Grafikkarte ohne Wirkung.

**Mehrkanal-Aufnahmen:** "Mehrkanal-Aufnahmen: alle Kanaele klassifizieren" (Vorgabe: aus) rechnet jeden Kanal einzeln; eine Art gilt als erkannt, wenn sie in der eingestellten Anzahl Kanaele vorkommt. Gestoerte Kanaele werden ausgelassen. Dauert etwa so viel laenger, wie Kanaele vorhanden sind.

### Stapelverarbeitung
Menue "Analyse" → "Stapelverarbeitung...": PIROL-Sessions, Aufnahmen und Sitta-Aufnahmen in einem Durchgang scannen (Sitta-Tabellen werden eingelesen). Je Eintrag entsteht ein Projekt und eine Tabelle `<Name>.amsel.selections.txt` neben der Aufnahme. Die naechste Datei wird schon gelesen, waehrend die aktuelle rechnet. Die Liste zeigt Datum und Dauer je Eintrag.

### Artenuebersicht (viele Projekte)
Menue "Analyse" → "Artenübersicht (viele Projekte)...": alle Arten aus mehreren Projekten, je Art bestaetigen oder verwerfen, nach Tag, Geraet und Ort. CSV-Export und Karte.

### Modellvergleich
Menue "Ansicht" → "Modellvergleich": stellt die Ergebnisse verschiedener Modelle (z. B. BirdNET und Perch) je Stelle nebeneinander, mit Artenuebersicht, CSV, Sonogramm und Karte nach Quelle.

### Karte
Menue "Ansicht" → "Karte" (eigenes Fenster): OpenStreetMap, swisstopo Landeskarte oder Luftbild, Weg aus `track.gpx`, Erkennungen nach Status. Klick auf eine Erkennung springt ins Sonogramm, Leertaste spielt ab. Kacheln werden unter `Dokumente\AMSEL\kartencache` zwischengespeichert.

### Einzelsegment-Analyse
1. Rechtsklick auf die Annotation im Sonogramm
2. "BirdNET analysieren" waehlen
3. BirdNET klassifiziert nur diesen Zeitbereich

### Standort-Filter
In den Einstellungen (Menue "Extras" → "Einstellungen...") → Tab "Allgemein" koennen Sie Ihren Standort eingeben. BirdNET filtert dann auf regional vorkommende Arten.

---

## 10. GPS-Metadaten

GPS-Koordinaten koennen auf drei Wegen pro Aufnahme gesetzt werden:

### A) Manuell im AudioMetadataDialog
1. Im Dateipanel rechtsklicken auf eine Datei → "Metadaten bearbeiten"
2. GPS-Felder ausfuellen: Breitengrad, Laengengrad, Hoehe
3. Bestaetigen mit "OK"

### B) Raven Selection Table Import (mit GPS-Spalten)
Wenn die importierte Raven-Tabelle die Spalten `Latitude`, `Longitude` (oder `Lat`, `Lon`) und `Altitude (m)` enthaelt, werden die GPS-Daten automatisch in die Aufnahme-Metadaten uebernommen (erste gueltige Zeile).
Siehe Abschnitt 11.

### C) GPX-Tracklog Import
Laedt eine GPX-Datei und matcht alle geladenen Audio-Dateien per Zeitstempel.
Siehe Abschnitt 12.

---

## 11. Raven Selection Table Import/Export

AMSEL unterstuetzt das Raven Pro TSV-Format fuer Annotationstabellen.

### Export (Raven Selection Table)
1. Menue "Datei" → "Report exportieren (PDF + CSV)"
2. Nacheinander fragt AMSEL nach dem Speicherort fuer PDF, CSV und Raven-Tabelle; was nicht gebraucht wird, mit "Abbrechen" ueberspringen
3. Die Raven-Tabelle wird als `<Name>.selections.txt` gespeichert
- Format: Tab-getrennt, Spalten: `Selection`, `Begin Time (s)`, `End Time (s)`, `Low Freq (Hz)`, `High Freq (Hz)`, `Species`, `Confidence` usw.

### Import (Raven Selection Table)
1. Menue "Datei" → "Raven Selection Table importieren..." (oder ueber "Öffnen / Importieren...")
   - Der Eintrag ist nur aktiv, wenn eine Audio-Datei geladen ist
2. .txt Datei waehlen (Raven Pro TSV-Format)
3. AMSEL importiert alle gueltigen Zeilen als Annotationen
4. Falls die Tabelle GPS-Spalten enthaelt (`Latitude`, `Longitude`, `Altitude (m)`), werden diese als Aufnahme-Metadaten gesetzt

**Pflicht-Spalten:**
- `Begin Time (s)`, `End Time (s)`, `Low Freq (Hz)`, `High Freq (Hz)`

**Optionale Spalten:**
- `Species`, `Scientific Name`, `Confidence`, `Status`, `Corrected Species`, `Notes`
- `Latitude`, `Longitude`, `Altitude (m)` (fuer GPS-Import); `Lat` und `Lon` werden ebenso gelesen
- `Begin File`: nennt die Tabelle je Zeile eine Datei, geht die Zeile an die geladene Datei dieses Namens

### Tabellen aus PIROL (Android-App)
PIROL legt in jeder Session die Datei `recording.selections.txt` ab. Vorgehen:
1. Alle Audiodateien der Session laden (`recording.wav`, `recording-002.wav`, ...)
2. Die Tabelle ueber den Raven-Import einlesen

AMSEL uebernimmt dabei:
- **Zuordnung:** Jede Erkennung kommt in die Datei, in der sie liegt. Zeilen von Dateien, die nicht geladen sind, werden ausgelassen; die Statuszeile nennt die Anzahl
- **Verifikation aus dem Feld:** bestaetigt, unsicher und abgelehnt erscheinen als Status der Annotation. Abgelehnte Erkennungen werden importiert und als abgelehnt markiert, nicht verworfen
- **Korrigierte Art:** wird als bestaetigte Art eingetragen, die urspruenglich erkannte als abgelehnt. PIROL schreibt die Korrektur als freien Text (meist den Landesnamen); findet AMSEL dazu keine Art, bleibt der Text als Label stehen
- **Sprach-Memos:** Der Pfad der Memo-Datei steht in der Notiz der Annotation. Ein Session-Memo erscheint als Markierung "Memo". Der Knopf mit dem Sprecher-Symbol in der Annotationsliste spielt das Memo ab
- **Aufnahme-Metadaten:** Datum, Startzeit und Position jeder Datei werden aus der Tabelle gesetzt; bereits eingetragenes Datum und Uhrzeit bleiben
- **Zusatzangaben** (Uhrzeit, Position je Erkennung, Fensterzahl, Zweitmodell, Session-Bemerkung): bleiben an der Annotation erhalten, stehen in der Annotationsliste und im Raven-Export

- **Stueckzahl, Atlascode und Bemerkung** (Tabellen ab PIROL 0.1.5): Die Bemerkung steht in der Notiz der Annotation, Stueckzahl und Atlascode in der Annotationsliste und im Raven-Export
- **Von Hand eingetragene Beobachtungen:** erscheinen als bestaetigte Art ohne Konfidenz, mit dem Vermerk "Manueller Eintrag in PIROL". Ohne Stelle in der Aufnahme liegen sie bei Sekunde 0 mit Laenge 0

- **Weitere Kandidaten und GPS-Genauigkeit:** Liegt `detections.jsonl` in der Session, uebernimmt AMSEL daraus die weiteren Kandidaten je Erkennung (unterhalb der Konfidenz der Erkennung) und die GPS-Genauigkeit ("± N m" in der Annotationsliste)

**Ganze Session laden:** Ueber "Öffnen / Importieren..." den Session-Ordner oder das ZIP waehlen: AMSEL laedt Aufnahmen, Tabelle und `track.gpx` in einem Schritt. Hat die Session Rescan-Varianten (`recording.rescan-<id>.selections.txt`), fragt AMSEL, welche Tabelle geladen wird. Vorgeschlagen ist das Original; fehlt es, die neueste vollstaendige Variante.

Wissenschaftliche Namen, die sich zwischen Modellversionen geaendert haben, erkennt AMSEL ueber eine Alias-Liste in beiden Schreibweisen.

---

## 12. GPX-Tracklog Import

Wenn Aufnahmen mit einem GPS-Logger oder Smartphone begleitet werden, koennen die Tracks nachtraeglich zugeordnet werden.

### Voraussetzung
- Die Audio-Dateien muessen Zeitstempel (Datum + Uhrzeit) in den Metadaten enthalten
- GPX-Datei mit `<trkpt>` oder `<wpt>` Elementen (Standard-GPX-Format)
- Zeitstempel im GPX muessen UTC sein (Standard bei GPS-Geraeten)

### Ablauf
1. Alle relevanten Audio-Dateien laden
2. Menue "Datei" → "GPX-Tracklog importieren..."
3. GPX-Datei waehlen
4. AMSEL matcht jede Audio-Datei mit dem zeitlich naechsten GPS-Punkt
5. Statusmeldung: "GPX-Import: GPS fuer X von Y Dateien gesetzt"

Die GPS-Daten werden in den Aufnahme-Metadaten gespeichert und erscheinen im AudioMetadataDialog.

**Hinweise:**
- Der zeitlich naechste Punkt wird immer zugeordnet, auch bei grossem Zeitabstand
- UTC-Annahme: Aufnahmezeitstempel werden als UTC interpretiert. Bei Geraeten die lokale Zeit ohne Timezone-Info speichern entsteht ein Offset.

---

## 13. Rauschfilter

Das Filter-Panel oeffnet der Reiter **"Bearbeitung"** in der Leiste. Ein Doppelklick auf den Reiter schaltet die Filter aus und wieder ein.

### Filter-Kette (Reihenfolge)
1. **Noise-Filter** → 2. **Expander/Gate** → 3. **Limiter** → 4. **Bandpass** → 5. **Median**

Filter werden **live** angewendet (300ms Verzoegerung).

### Noise-Filter
Entfernt leise Anteile unter einem Schwellenwert.

| Parameter | Bereich | Beschreibung |
|-----------|---------|-------------|
| Schwelle | 0-95 dB | Hoeher = mehr wird entfernt |

### Expander/Gate
Unterdrueckt Hintergrundrauschen.

| Parameter | Bereich | Beschreibung |
|-----------|---------|-------------|
| Schwelle | -30 bis +10 dB | Relativ zum Median |
| Ratio | 1:1.5 bis 1:8 | Staerke der Absenkung (nur Expander) |

**Typische Einstellungen:**

| Szenario | Schwelle | Range | Knee |
|----------|----------|-------|------|
| Leichtes Entrauschen | -10 dB | -40 dB | 6 dB |
| Moderates Gate | -5 dB | -60 dB | 3 dB |
| Aggressives Gate | 0 dB | -80 dB | 0 dB |

### Bandpass
Begrenzt den sichtbaren Frequenzbereich.

**Typische Vogelgesang-Bereiche:**
- Amsel: 1.5-8 kHz
- Blaumeise: 3-10 kHz
- Zaunkoenig: 2-12 kHz
- Goldhaehnchen: 5-10 kHz

### Filter-Presets
Filtereinstellungen koennen als benannte Presets gespeichert und geladen werden (Speichern-Symbol im Filter-Panel).

---

## 14. Export

### Sonogramm-PNG
1. Annotation auswaehlen (oder Zoom-Bereich nutzen)
2. Menue "Datei" → "Ausschnitt exportieren (Bild / Audio)..."
3. Format: PNG mit 600 DPI und eingebetteten Metadaten
4. S/W-Modus umschalten fuer Publikationen

### Audio-Export
- WAV, MP3, FLAC (ffmpeg erforderlich fuer non-WAV)
- Angewendete Filter werden eingerechnet

### PDF-Bericht
- Zusammenfassung + Annotationstabelle mit akustischen Messwerten
- Menue "Datei" → "Report exportieren (PDF + CSV)"

### CSV-Artenliste
- Zeitstempel, BirdNET-Konfidenz, Peak-Frequenz, Bandbreite, SNR
- Menue "Datei" → "Arten-CSV exportieren..."

### Raven Selection Table
- Tab-getrenntes TSV, kompatibel mit Raven Pro
- Menue "Datei" → "Report exportieren (PDF + CSV)", dritter Speicherdialog (Abschnitt 11)

---

## 15. Projekt-Verwaltung

### Projekt speichern
- **Strg+S** oder Menue "Datei" → "Projekt speichern"
- Format: `.amsel.json` (JSON, lesbar)
- Auto-Save alle 5 Minuten

Beim ersten Speichern einer Sitzung legt AMSEL den vorherigen Stand als Sicherungskopie neben die Projektdatei (`<Name>.amsel.json.bak`). Ist ein Projekt beschaedigt oder versehentlich ueberschrieben, laesst sich diese Datei umbenennen und oeffnen.

Wird eine Audiodatei importiert, zu der im selben Ordner bereits ein Projekt liegt, oeffnet AMSEL dieses Projekt.

### Projekt laden
- Menue "Datei" → "Projekt öffnen..."
- Oder: Letzte Projekte im Startmenue

### Mehrere Audio-Dateien
- Mehrere Dateien koennen gleichzeitig in ein Projekt geladen werden
- Umschalten im Datei-Panel links
- Annotationen werden pro Datei separat gespeichert

---

## 16. Einstellungen

Einstellungen oeffnen: Menue "Extras" → "Einstellungen...".

### Tab: Allgemein
- Standort (Lat/Lon) fuer BirdNET-Filterung
- Sprache fuer Artnamen
- Fenster-Layout

### Tab: Analyse
- BirdNET-Modell auswaehlen
- Konfidenz-Schwelle
- Spektrogramm-Parameter: FFT-Fenstergroesse, Hop-Groesse, Mel-Bins
- Min./Max. Frequenz fuer Analyse
- Grafikkarte, Scan im Hintergrund, Mehrkanal-Aufnahmen (Kapitel 9)

### Tab: Datenbank
- Referenz-Bibliothek Pfad
- Artenset waehlen (CH Brutvoegel, Mitteleuropa, Global)
- Referenzen herunterladen

### Tab: Export
- Achsen-Konfiguration fuer Spektrogramm-PNG
- Standard-Exportformat

---

## 17. Tastaturkuerzel

| Taste | Funktion |
|-------|----------|
| Leertaste | Abspielen / Pausieren |
| Escape | Wiedergabe stoppen, Auswahlmodus beenden |
| L | Schleife ein/aus |
| + / - | Hinein- / Herauszoomen |
| Strg+0 | Ganze Aufnahme |
| F5 | Scan (BirdNET) |
| Strg+S | Projekt speichern |
| Strg+Z | Rueckgaengig |
| Strg+A | Alle Markierungen waehlen |
| F2 | Markierung umbenennen |
| Entf | Markierung loeschen |
| S + Pfeil | Wiedergabe springen |

---

## 18. Daten und Speicherorte

| Pfad | Inhalt |
|------|--------|
| `~/Documents/AMSEL/settings.json` | App-Einstellungen, Filter-Presets |
| `~/Documents/AMSEL/models/` | ONNX-Modelle, Labels, Python-Skripte |
| `~/Documents/AMSEL/references/` | Xeno-Canto Referenz-Sonogramme |
| `~/Documents/AMSEL/species/` | species_master.json, region_sets.json |
| `~/Documents/AMSEL/kartencache/` | Zwischengespeicherte Kartenkacheln |
| `~/Documents/AMSEL/perf.log` | Laufzeiten der Scans (wird ab 1 MB neu begonnen) |
| `*.amsel.json` | Projektdatei (frei waehlbarer Speicherort) |
| `*.amsel.json.bak` | Sicherungskopie des vorherigen Projektstands |

---

## 19. Fehlerbehebung

### "Kein Modell gefunden"
→ BirdNET V3.0 ONNX-Datei und Labels unter `~/Documents/AMSEL/models/` ablegen

### "BirdNET Python nicht verfuegbar"
→ Optional: `pip install birdnet` (nur fuer V2.4 noetig, V3.0 laeuft nativ)

### Audio wird nicht geladen
→ Format pruefen: WAV, MP3, FLAC, M4A unterstuetzt. OGG nicht unterstuetzt.
→ ffmpeg installieren (muss im PATH liegen) fuer FLAC/M4A/MP3-Export und fuer zuverlaessigen M4A-Import

### GPX-Import setzt kein GPS
→ Zeitstempel der Audio-Dateien pruefen (Einstellungen → Metadaten bearbeiten)
→ GPX-Datei muss Standard-UTC-Zeitstempel enthalten (`<time>` in ISO 8601)

### Spektrogramm sieht anders aus nach Einstellungen-Aenderung
→ Normal: Spektrogramm-Parameter wurden neu berechnet. Kein Duplikat in der Dateiliste.

### Windows warnt beim Installieren ("Der Computer wurde durch Windows geschuetzt")
→ Der Installer ist nicht mit einem anerkannten Zertifikat signiert. "Weitere Informationen" → "Trotzdem ausfuehren".

### Messwerte (Peak, SNR) fehlen oder wirken falsch
→ "Messwerte neu berechnen" im Kopf der Annotationsliste ausfuehren (Kapitel 7).

### Programm reagiert langsam
→ Zoomen Sie nicht zu weit hinein (max. ~30 Sekunden Ausschnitt empfohlen)
→ Filter-Kette: weniger aktive Filter = schneller
→ Bremst ein Scan andere Programme: "Scan im Hintergrund" einschalten (Kapitel 9)

---

## 20. Technische Details

- **FFT:** Mel-Spektrogramm (Anzeige), lineares STFT fuer Export
- **Export-FFT:** 16384 Punkte bei 48 kHz → ~2.93 Hz Aufloesung
- **Voegel:** Standard 100-16 kHz, 256 Mel-Bins
- **Fledermaeusse:** 15-125 kHz (automatische Erkennung)
- **BirdNET V3.0:** 3-Sekunden Chunks, Modellrate 32 kHz (Aufnahmen werden umgetaktet), ONNX Runtime 1.31.0
- **GPS-Import:** UTC-Annahme fuer GPX-Zeitstempel und Aufnahme-Zeitstempel
- **Framework:** Kotlin 2.4.21, Compose Multiplatform 1.12.2, Material 3

---

*AMSEL — Akustische Analyse fuer Vogelkundler und Biowissenschaftler.*
