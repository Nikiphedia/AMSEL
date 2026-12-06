# AMSEL — Bedienungsanleitung

## Sonogramm-Analyse und Artenerkennung

Version 0.0.16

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
- **Signal-Ansicht**: Oszilloskop mit Zeitbasis und Spektrum in eigenem Fenster (Kapitel 6a)
- **Stapelverarbeitung, Artenuebersicht, Karte, Modellvergleich** (Kapitel 9)
- **Rechnen auf der Grafikkarte** (NVIDIA, optional)

---

## 2. Installation und Erster Start

### Voraussetzungen
- Windows 10/11 (64-bit)
- Java muss nicht installiert sein (die Laufzeit ist im Installer enthalten)
- Internetverbindung fuer Xeno-Canto API (optional, fuer Online-Vergleich und Datenbank-Download)

### Installation
1. Installer `AMSEL-0.0.16.msi` von https://github.com/Nikiphedia/AMSEL/releases/latest herunterladen. Ab Version 0.0.17 gibt es zwei Fassungen: `AMSEL-<Version>.msi` (mit GPU-Paket, rund 520 MB, rechnet mit einer NVIDIA-Karte auf der Grafikkarte, sonst auf dem Prozessor) und `AMSEL-<Version>-cpu.msi` (deutlich kleiner, rechnet immer auf dem Prozessor). Ohne NVIDIA-Karte reicht die CPU-Fassung. Beide installieren dasselbe Programm; die eine ersetzt die andere.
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

Ueber Einstellungen → "Erkennung" → "Modelle verwalten..." laesst sich ein weiteres ONNX-Modell hinzufuegen und als Klassifikator waehlen. Ein Modell, dessen Dateiname "perch" enthaelt, wird als Perch v2 behandelt. In der Kandidatenliste steht bei jedem Kandidaten, von welchem Modell er stammt.

**Eigene Modelle aus PIROL (z. B. Nighthawk)**

Das Modell ist nicht im Installer (Lizenz) und laesst sich nicht direkt herunterladen: die Dateien kommen aus PIROL (vom Tablet kopieren oder dort mit `tools/convert_model.py` erzeugen). AMSEL liest dasselbe Modellprofil wie PIROL (`pirol-model/1`): `<id>.onnx`, `<id>.pirol.json` und die Label-Datei(en), die das Profil nennt. Am einfachsten: "Modelle verwalten..." → "Modell hinzufuegen..." und die ONNX-Datei oder das Profil `<id>.pirol.json` waehlen; AMSEL kopiert Modell, Profil und Labels in den Modellordner. Von Hand geht es auch: die Dateien zusammen in den Modellordner kopieren. Danach erscheint das Modell unter "Modelle verwalten..." mit dem Namen aus dem Profil. Beim Aktivieren prueft AMSEL die Pruefsummen, den Eingang und den Ausgang. Fenster und Abtastrate kommen aus dem Profil (Nighthawk: 1 s bei 22'050 Hz), die Einstellung "neues Fenster alle ... s" gilt nur fuer laengere Fenster. Erzeugt werden die Dateien mit `tools/convert_model.py` von PIROL. Nighthawk steht unter CC BY-NC 4.0 (nur nicht-kommerziell) und ist auf amerikanische Nachtzugrufe trainiert.

**Option 2: BirdNET V2.4 (Python, optional)**

Benoetigt Python 3.12: `pip install birdnet`

**Modell-Labels fehlen?** Meldet AMSEL beim Scan "Label-Datei fehlt", liegt die Label-CSV nicht neben dem Modell. Die Labels sind nicht im Installer, sie gehoeren zum Modell. Abhilfe: die CSV in denselben Ordner wie die ONNX-Datei kopieren, oder unter Einstellungen → "Erkennung" → "Modelle verwalten..." → "Modell hinzufuegen..." erst die ONNX-Datei und danach die Labels-CSV waehlen. Fuer BirdNET V3 erkennt AMSEL jede CSV mit "BirdNET", "V3" und "Label" im Namen.

### Grafikkarte einrichten (NVIDIA, optional)

Mit einer NVIDIA-Grafikkarte rechnet der Scan etwa viermal schneller (30 Minuten Aufnahme rund 5 s statt 26 s) und belastet den Prozessor weniger. AMD- und Intel-Grafik rechnen auf dem Prozessor. AMSEL liefert CUDA und cuDNN nicht mit; die Installation von NVIDIA bleibt so aktualisierbar.

1. NVIDIA-Treiber aktuell halten (NVIDIA App).
2. CUDA Toolkit 13 installieren: https://developer.nvidia.com/cuda-downloads (der Installer setzt `CUDA_PATH`).
3. cuDNN 9 fuer CUDA 13 installieren: https://developer.nvidia.com/cudnn (Windows, x86_64, Installer).
4. AMSEL neu starten. Einstellungen → "Grafikkarte" → Schalter "Auf der Grafikkarte rechnen".
5. Feld "Ordner mit cudnn64_9.dll" leer lassen: AMSEL sucht cuDNN unter `C:\Program Files\NVIDIA\CUDNN` und nimmt die neueste Version, auch nach einem Update. Liegt cuDNN anderswo (z.B. aus dem ZIP-Archiv), den Ordner mit `cudnn64_9.dll` eintragen oder mit "Waehlen..." aussuchen.
6. "GPU pruefen" klicken. Steht dort "GPU (CUDA)", rechnet der naechste Scan auf der Grafikkarte.

Fehlt etwas oder passt die Version nicht, rechnet AMSEL wie bisher auf dem Prozessor und nennt unter "GPU pruefen" den Grund. Die gleiche Anleitung steht aufklappbar im Einstellungsdialog.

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

- **Oben**: Menueleiste (Datei, Bearbeiten, Ansicht, Wiedergabe, Analyse, Extras, Hilfe), daneben Knoepfe fuer Abspielen, Stopp und Zoom, die Reiter "Bearbeitung", "Darstellung", "Lautstärke" und "Signal" sowie die Abspielposition. Ganz rechts stehen die eingeschalteten Modi (z.B. "Solo", "nicht gespeichert"). Ist das Fenster schmal, laesst sich die Leiste mit Umschalt + Mausrad seitlich schieben
- **Links oben**: Datei-Liste mit Fortschrittsbalken und Verifikations-Counter
- **Links unten**: Annotations-Panel (Markierungen mit Messwerten)
- **Mitte**: Sonogramm (Uebersicht + Zoom + Zeitleiste)
- **Rechts**: Ergebnis-Panel (Kandidaten, Referenzen)

**Hilfe:** Menue "Hilfe" (oder Taste F1) oeffnet diese Anleitung in einem eigenen Fenster, auch ohne Internet: Kapitel links, Suche oben (Treffer werden markiert). "Tastenkürzel" springt direkt zur Tastenliste, "Neu in dieser Version" zeigt die Aenderungen der installierten Version, "Anleitung online" die neueste Fassung auf GitHub. "Über AMSEL" nennt Version, Lizenz und Speicherorte.

---

## 4. Audio importieren

### Unterstuetzte Formate
- WAV (alle Sampleraten)
- MP3
- FLAC
- M4A / AAC

### Mehrkanal-Aufnahmen
Von einer Aufnahme mit mehreren Kanaelen wird ein Kanal geladen. Einstellungen → "Sonogramm" → "Mehrkanal-Aufnahmen beim Laden" legt fest, welcher; die Automatik laesst einen Kanal mit deutlich hoeherem Grundrauschen aus. Der geladene Kanal steht in der Dateiliste (z.B. "Kanal 3 von 4") und in den Exporten.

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
Unter **Einstellungen → Sonogramm** → "Spektrogramm":
- **Fensterfunktion** (Hann, Hamming, Blackman, Gauss): Blackman unterdrueckt Nebenkeulen am staerksten
- **FFT-Groesse** (1024 bis 8192): groesser = feinere Frequenz, groebere Zeit
- **Schritt (Hop)**: Anteil der FFT-Groesse zwischen zwei Spalten (kleiner = feinere Zeit)
Nach "Speichern" wird das Sonogramm neu berechnet.

---

## 6. Wiedergabe

- **Abspielen/Pausieren**: Knopf "Abspielen" in der Leiste, Menue "Wiedergabe" oder Leertaste; **Stopp** mit Esc (auch bei Pause), **Schleife** mit L
- Gespielt wird der sichtbare Ausschnitt. Wenn eine **Annotation aktiv** ist, wird nur deren Zeitbereich abgespielt
- Die **rote Linie** zeigt die aktuelle Abspielposition
- **Wiedergabelinie versetzen:** in die Zeitachse unter dem Sonogramm klicken (dort erscheint "Klick: ab hier abspielen"); die Wiedergabe laeuft ab dieser Stelle. Ebenso Leertaste gedrueckt halten und ins Sonogramm klicken, oder S + Pfeil fuer Spruenge
- **Nach einem Sprung** zu einer anderen Erkennung (Liste, J/N, Karte, Artenuebersicht) oder Datei beginnt die Leertaste dort neu, auch wenn vorher pausiert war. Fortgesetzt wird nur, wenn die Pause im sichtbaren Ausschnitt liegt

---

## 6a. Signal-Ansicht (Oszilloskop und Spektrum)

Reiter **"Signal"** in der Leiste oeffnet ein eigenes Fenster (nochmals klicken oder Fenster schliessen = zu). Gezeigt wird die Auswahl, sonst die gewaehlte Markierung, sonst die Zoom-Ansicht (hoechstens 60 s bzw. 6 Mio. Samples). Leertaste im Fenster spielt im Hauptfenster ab, die Wiedergabelinie laeuft mit.

**Oszilloskop** (wie ein Messgeraet: 10 Teilungen waagrecht, 8 senkrecht):
- **Zeitbasis** in s/div, ms/div oder µs/div, **Amplitude** in FS/div (FS = Vollaussteuerung, mit dBFS), beide in 1-2-5-Stufen: Pfeile in der Leiste oder Mausrad (Zeitbasis, um den Mauszeiger) bzw. Strg+Mausrad (Amplitude). Umschalt+Mausrad oder der Schieber darunter verschiebt.
- **Wiedergabe folgen** (Vorgabe an): laeuft die Wiedergabelinie aus dem Schirm, blaettert das Oszilloskop zur naechsten Seite. Laeuft nur die Ansicht im Hauptfenster weiter, bleiben Zeitbasis, Amplitude und Lage erhalten.
- **Auto** (oder Doppelklick): Zeitbasis fuer den ganzen Ausschnitt, Amplitude nach dem Pegel ohne einzelne Knackser (99.9 %).
- **AC-Kopplung** (Vorgabe an): zieht den Gleichanteil ab; viele Rekorder haben einen kleinen Versatz.
- Teilbereich mit der Maus aufziehen (Spektrum und Pulse nur dort), Klick setzt Cursor A, dann B (Abstand und 1/dt).
- Huellkurve und Pulserkennung mit Statistik (Anzahl, Periode, Dauer, Rate, Tastgrad), z. B. fuer Heuschrecken. Beide auf Wunsch: im Rauschen liefert die Schwelle sonst Scheinpulse.
- Bandpass ohne Zeitversatz (vorwaerts und rueckwaerts gefiltert). Ist "von" groesser oder gleich "bis", ist der Bandpass aus.

**Spektrum** (Achse in dBFS: ein Sinus mit voller Aussteuerung = 0 dBFS):
- **Ausschnitt gemittelt** (Welch ueber den Ausschnitt bzw. Teilbereich) oder **An Wiedergabe/Cursor**: Momentanspektrum an der Wiedergabeposition (beim Abspielen laufend) bzw. an Cursor A, mit **Spitzen halten**.
- **Glaettung** 1/24 bis 1/3 Oktave (Vorgabe 1/12) nur fuer die Anzeige; FFT 256 bis 32768, sechs Fensterfunktionen, Dynamik, "Oben 0 dBFS" fuer eine feste Skala, lineare oder logarithmische Frequenzachse.
- Kennwerte aus dem ungeglaetteten Spektrum: Spitze, Band bei -3 und -10 dB, Quartile der Energie; im Band, sonst ab 150 Hz (Brummen und Wind verdecken sonst die Stimme). Mit dem Flat-Top-Fenster sind die Pegel auf 0.1 dB genau.

Messzeile (mit Spitze und Effektivwert in dBFS), Pulse und Spektrum lassen sich kopieren und als CSV speichern.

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

### Schnellkontrolle und Listenfilter
Oben in der Erkennungsliste waehlt das Menue mit dem Filter-Symbol eine feste Vorlage: Alle, Offene, Sicher (ab 70 %), Mittel (40 bis 70 %), Unsicher (unter 40 %), Offen und unsicher (unter 50 %), Haeufige Arten (ab 5 Erkennungen), Einzelfunde (1 bis 2), Bestaetigte, Verworfene. Das Regler-Symbol daneben klappt die Einstellungen auf: Konfidenz von/bis, Erkennungen je Art von/bis (ganz rechts = beliebig), Status, Sortierung der Arten (Konfidenz, Haeufigkeit, Name). Die Kopfzeile zeigt "(von N)", solange ein Filter Erkennungen ausblendet.

- **J** bestaetigt die gewaehlte Erkennung, **N** verwirft sie; danach springt AMSEL zur naechsten Erkennung, die zum Filter passt, und zeigt sie mit Vor- und Nachlauf. Leertaste spielt ab.
- **Strg+Pfeil links/rechts** blaettert durch die gefilterten Erkennungen.
- Mit Mehrfachauswahl (Strg+Klick) gelten J und N fuer alle gewaehlten, ohne Sprung.
- Die Haeufigkeit zaehlt alle Erkennungen der Art in der Aufnahme, unabhaengig von Konfidenz und Status. Erkennungen ohne Konfidenz (manuell, PIROL-Episoden ohne Wert) fallen bei einem Konfidenzfilter weg.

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

**Fortschritt:** Waehrend des Scans zeigt die Seitenleiste einen Balken mit Anteil, geschaetzter Restzeit, Abschnitt und Anzahl Treffer, dazu "Abbrechen" (bereits gefundene Erkennungen bleiben). Die Liste der Erkennungen wird waehrend des Scans hoechstens alle paar Sekunden nachgefuehrt, damit das Fenster auch bei langen Aufnahmen bedienbar bleibt.

Unter Einstellungen → "Erkennung" → "Stille Abschnitte ueberspringen" laesst sich einstellen, ob leise Fenster ausgelassen werden (Vorgabe: aus, jedes Fenster wird gerechnet).

**Standard-Vorfilter wie PIROL:** Einstellungen → "Erkennung", Vorgabe an. Vor dem Modell laeuft ein Hochpass 200 Hz (gegen Wind und Trittschall), danach wird jedes Fenster auf gleichen Pegel gebracht (Spitze 0.95; Perch behaelt seine eigene Normierung). Wirkt nur auf die Kopie fuer das Modell, nicht auf Anzeige, Wiedergabe oder Export. Gleich wie in PIROL, damit Erkennungen beider Programme vergleichbar sind.

**Neues Fenster alle x Sekunden:** Einstellungen → "Erkennung". Vorgabe "Fensterlaenge": die Fenster (BirdNET 3 s, Perch 5 s) liegen aneinander. Mit 2 s, 1,5 s oder 1 s ueberlappen sie, wie bei Merlin und PIROL: ein Ruf an der Fenstergrenze liegt ganz in einem Fenster. Ueberlappende Treffer derselben Art und desselben Modells werden zu einer Erkennung ueber die ganze Spanne zusammengefasst, mit der hoechsten Konfidenz. Die Rechenzeit steigt mit Fenster durch Schritt (3 s mit 1 s Schritt: dreifach). Gilt fuer den ONNX-Scan, nicht fuer die Python-Bruecke.

**Alle geladenen Dateien scannen:** Menue "Analyse" → "Alle geladenen Dateien scannen..." (ab zwei geladenen Dateien). Gleiche Nachfrage wie oben, die vorhandenen Erkennungen ueber alle Dateien gezaehlt. Die Dateien werden nacheinander im Hintergrund gerechnet; die Seitenleiste zeigt "Datei 2/5" mit Fortschritt und "Abbrechen". Waehrenddessen lassen sich Dateien wechseln, anhoeren und bearbeiten. Gleichzeitig rechnen waere nicht schneller: das Modell nutzt schon alle Prozessorkerne. Fuer viele Stunden Material bleibt die Stapelverarbeitung der bessere Weg (sie haelt nicht alles gleichzeitig im Speicher).

**Datei wechseln waehrend eines Scans** geht: der Scan rechnet die Datei fertig, mit der er begonnen hat.

**Nachfrage vor dem Scan:** AMSEL zeigt, welche Erkennungen schon vorhanden sind (je Herkunft), und fragt nach dem Modell. Ein Scan ersetzt nur offene Erkennungen desselben Modells in derselben Datei; importierte, bearbeitete und Erkennungen anderer Modelle bleiben.

**Grafikkarte (NVIDIA):** Einstellungen → "Grafikkarte" → "Auf der Grafikkarte rechnen". Braucht CUDA 13 und cuDNN 9 von NVIDIA (Einrichten: Kapitel 2, "Grafikkarte einrichten"); AMSEL sucht sie selbst oder nimmt den Ordner aus "Waehlen...". "GPU pruefen" zeigt, worauf gerechnet wird. Fehlt etwas, rechnet AMSEL auf dem Prozessor und nennt den Grund. Gemessen: 30 Minuten Aufnahme rund 5 s statt 26 s.

**Scan im Hintergrund:** Einstellungen → "Erkennung" → "Rechner". Der Scan rechnet auf dem Prozessor mit halb so vielen Threads und tieferer Prioritaet, der Rechner bleibt fuer anderes bedienbar. Ohne andere Last dauert er bis etwa doppelt so lange. Auf der Grafikkarte ohne Wirkung.

**Mehrkanal-Aufnahmen:** "Mehrkanal-Aufnahmen: alle Kanaele klassifizieren" (Vorgabe: aus) rechnet jeden Kanal einzeln; eine Art gilt als erkannt, wenn sie in der eingestellten Anzahl Kanaele vorkommt. Gestoerte Kanaele werden ausgelassen. Dauert etwa so viel laenger, wie Kanaele vorhanden sind.

### Stapelverarbeitung
**Viele Aufnahmen gehoeren in den Stapel, nicht ins Hauptfenster.** Laedt man viele oder lange Aufnahmen auf einmal (ab 6 Dateien oder ab 3 Stunden zusammen), fragt AMSEL nach: "Stapelverarbeitung oeffnen" uebernimmt genau die gewaehlten Aufnahmen in den Stapel, "Trotzdem laden" laedt alles ins Hauptfenster. Dort bleiben alle Aufnahmen gleichzeitig geladen; Scannen und Bearbeiten werden dann zaeh.

Menue "Analyse" → "Stapelverarbeitung...": PIROL-Sessions, Aufnahmen und Sitta-Aufnahmen in einem Durchgang scannen (Sitta-Tabellen werden eingelesen). Je Eintrag entsteht ein Projekt und eine Tabelle `<Name>.amsel.selections.txt` neben der Aufnahme. Die naechste Datei wird schon gelesen, waehrend die aktuelle rechnet. Die Liste zeigt Datum und Dauer je Eintrag; unter dem Gesamtbalken steht der Fortschritt der laufenden Datei mit Restzeit.

### Artenuebersicht (viele Projekte)
Menue "Analyse" → "Artenübersicht (viele Projekte)...": alle Arten aus mehreren Projekten, je Art bestaetigen oder verwerfen, nach Tag, Geraet und Ort. CSV-Export und Karte.

Filter unter der Statuszeile: **Konfidenz von/bis** blendet einzelne Erkennungen aus (Tage ohne verbleibende Erkennung fallen weg), **Erkennungen je Art von/bis** zaehlt alle eingelesenen Erkennungen der Art ueber den ganzen Ordner (ganz rechts = beliebig). Sortieren nach Name, Haeufigkeit oder bester Konfidenz. Bestaetigen und Verwerfen, CSV und Karte gelten fuer das, was der Filter zeigt: z. B. Konfidenz ab 80 % einstellen und je Art "Bestätigen" bestaetigt nur diese Erkennungen.

### Artenlisten bearbeiten (Listeneditor)
Menue "Analyse" → "Artenlisten bearbeiten..." (eigenes Fenster).

- **Links** die eigenen Listen und die mitgelieferten (z. B. Schweizer Brutvoegel). Mitgelieferte lassen sich nur lesen; "Kopieren" macht daraus eine eigene. "Neu" legt eine leere an, "Importieren" liest eine Listendatei (z. B. aus PIROL oder dem Listen-Editor, auch mit mehreren Listen), "Ordner" oeffnet den Ordner der eigenen Listen, "Loeschen" entfernt eine eigene endgueltig (mit Rueckfrage).
- **Mitte** die Liste in Arbeit: Name, Beschreibung, "Art hinzufuegen" (deutscher, englischer oder wissenschaftlicher Name, Vorschlaege aus der Artenliste von AMSEL), Suche in der Liste, Entfernen mit x. Ein Klick auf einen Vorschlag zeigt die Art in der Liste (auch wenn sie schon drin ist). Ungespeicherte Aenderungen sind mit * markiert; beim Wechseln oder Schliessen fragt AMSEL nach. Eine Liste braucht mindestens eine Art.
- **Saison je Art** (Jahreszeitfilter): Klick auf "ganzjaehrig" bzw. den Zeitraum oder das Kalender-Symbol. Monate antippen (zusammenhaengende werden ein Zeitraum, auch ueber den Jahreswechsel) oder Zeitraeume tagesgenau eingeben, z. B. `04-20..08-31` oder `11..02`. Leer = ganzjaehrig.
- **"Als Artfilter verwenden"** setzt die gespeicherte Liste als Artenset fuer Scan und Referenz-Downloads (gleich wie Einstellungen → Erkennung → "Artenset"). "Filter aus" = alle Arten. **"Saison beim Scan beachten"** (Vorgabe an): eine Art der Liste wird ausserhalb ihrer Zeitraeume ausgefiltert. Massgebend ist das Datum der Erkennung: Datum und Zeit der Aufnahme (Metadaten, z. B. aus dem Dateinamen, PIROL oder von Hand) plus Zeit in der Aufnahme. Ohne Aufnahmedatum gilt die Art als in der Saison.
- **Rechts "Gegen Aufnahme pruefen"**: stellt die Liste in Arbeit (auch ungespeichert) gegen die Erkennungen der aktiven Aufnahme oder des ganzen Projekts. Gruppen: erkannt, aber nicht auf der Liste (mit + direkt aufnehmen); auf der Liste, aber nur ausserhalb der Saison erkannt (Saison mit dem Kalender-Symbol anpassen); erkannt und auf der Liste; auf der Liste, aber nicht erkannt (mit x entfernen). Je Art Anzahl, bestaetigt/offen/verworfen und beste Konfidenz; Klick zeigt die beste Erkennung im Hauptfenster (bestaetigte zuerst), Leertaste im Hauptfenster spielt ab. "Verworfene zaehlen nicht": eine Art mit nur verworfenen Erkennungen gilt als nicht erkannt. Alte und neue wissenschaftliche Namen derselben Art werden zusammengefasst. Nach neuen Bestaetigungen "Neu pruefen".

**Listen von PIROL direkt bearbeiten:** Links unter "PIROL-Ordner" → "Wählen..." den Ordner `lists/` von PIROL (z. B. synchronisiert oder vom Tablet kopiert) oder ein Listen-Repo wählen; Unterordner werden mitgelesen. Diese Listen werden dort bearbeitet und gespeichert (`<id>.json` am selben Ort, kanonisch wie der Listen-Editor von PIROL) und stehen auch als Artfilter zur Wahl. "Neu lesen" holt Änderungen von aussen. "Exportieren..." schreibt die Liste in einen beliebigen Ordner.

- **Weitere Angaben** (unter der Beschreibung aufklappen): Name englisch, Tiergruppe (Vögel, Heuschrecken, Fledermäuse ...), Autor, Quelle.
- **Je Art** (Stift-Symbol): Saison, Name in der Liste (Rückfall, z. B. für Nicht-Vögel), Bemerkung, abweichende Tiergruppe.
- **"Liste prüfen"** wie im Listen-Editor von PIROL: Schreibweise `Gattung_art`, Arten, die AMSEL nicht kennt (kein Modell erkennt sie), unbekannte Tiergruppen. Nur Hinweise, gespeichert wird trotzdem.

**Dateien und Austausch mit PIROL:** Jede eigene Liste ist eine Datei `Dokumente\AMSEL\species\listen\<id>.json` im gemeinsamen Artenlisten-Format v4 (wie PIROL). Zum Uebertragen die Datei in den Ordner `lists` von PIROL kopieren bzw. eine PIROL-Liste hier importieren. Felder, die AMSEL nicht kennt (Autor, Taxonomie, Artnamen, Notizen), bleiben beim Speichern erhalten. Die Listen bleiben bei einem Update von AMSEL erhalten.

### Modellvergleich
Menue "Ansicht" → "Modellvergleich": stellt die Ergebnisse verschiedener Modelle (z. B. BirdNET und Perch) je Stelle nebeneinander, mit Artenuebersicht, CSV, Sonogramm und Karte nach Quelle.

### Karte
Menue "Ansicht" → "Karte" (eigenes Fenster): OpenStreetMap, swisstopo Landeskarte oder Luftbild, Weg aus `track.gpx`, Erkennungen nach Status. Klick auf eine Erkennung springt ins Sonogramm, Leertaste spielt ab. Kacheln werden unter `Dokumente\AMSEL\kartencache` zwischengespeichert.

Die Karte zeigt die Erkennungen mit demselben Filter wie die Erkennungsliste (Vorlagen, Konfidenz, Erkennungen je Art, Status). Er laesst sich in der Karte oder in der Liste aendern und gilt fuer beide. Die Haeufigkeit zaehlt in der Karte ueber alle geladenen Dateien, in der Liste nur in der aktiven Aufnahme.

### Einzelsegment-Analyse
1. Rechtsklick auf die Annotation im Sonogramm
2. "BirdNET analysieren" waehlen
3. BirdNET klassifiziert nur diesen Zeitbereich

### Standort-Filter
In den Einstellungen (Menue "Extras" → "Einstellungen...") → "Allgemein" steht der Standort. Er ist die Vorgabe fuer neue Projekte und Bild-Exporte; BirdNET V2.4 (Python) filtert damit auf regional vorkommende Arten. Die ONNX-Modelle (BirdNET V3, Perch) filtern ueber das Artenset (Einstellungen → "Erkennung").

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

Mitgeliefert (oben im Preset-Menue, nicht loeschbar, nur im Vogel-Modus): Vogelstimmen (1 bis 10 kHz), Tiefe Rufe/Eulen (150 Hz bis 4 kHz), Hohe Stimmen (4 bis 12 kHz), Rauschen daempfen (1 bis 12 kHz mit Spectral Gate). Ist "Bearbeitetes Material analysieren" an, gilt der Filter auch fuer den Scan: ein Bandpass blendet Arten ausserhalb des Bands aus.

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

Links stehen die Bereiche, rechts deren Einstellungen. Alles wird zusammen mit "Speichern" uebernommen; "Abbrechen" oder Escape verwirft die Aenderungen. Zahlen duerfen mit Punkt oder Komma eingegeben werden.

| Bereich | Inhalt |
|---------|--------|
| Allgemein | Standort, Sprache der Artnamen, Bearbeiter und Aufnahmegeraet fuer Exporte |
| Erkennung | Modell und "Modelle verwalten...", Mindest-Konfidenz, Artenset, neues Fenster alle x Sekunden, Vorfilter, bearbeitetes Material, Lautstaerke-Kurve in der Analyse, Stille, Mehrkanal-Aufnahmen, Scan im Hintergrund |
| Grafikkarte | Rechnen auf der NVIDIA-Grafikkarte, Ordner von cuDNN, "GPU pruefen", Anleitung |
| Sonogramm | Fensterfunktion, FFT-Groesse, Schritt; Lautstaerke-Kurve im Sonogramm zeigen; Zoom beim Anklicken (Vor-/Nachlauf, Solo); Abschnittslaenge langer Aufnahmen; Kanal beim Laden; kurze Aufnahmen |
| Export | Frequenz- und Zeitachse der Bilder, Darstellungsfrequenz, Sortierung im Report |
| Referenzen | Xeno-Canto API-Key (verdeckt, mit Auge zum Zeigen), Vergleichsverfahren, Qualitaet, Referenzen und Audio herunterladen |
| Ordner | Modelle, Projekte, Audio-Import, Exporte (leer = Vorgabe); Datenordner von AMSEL oeffnen |

**Lautstaerke-Kurve:** Die Kurve aus dem Reiter "Lautstärke" (-60 bis 0 dB) wirkt immer im Audio-Export. Im Sonogramm und vor dem Scan wirkt sie nur, wenn der jeweilige Schalter an ist (Sonogramm → "Kurve im Sonogramm zeigen", Erkennung → "Lautstärke-Kurve in der Analyse anwenden"). Vorgabe: beide aus, Anzeige und Scan sehen das Original. Die Abspiel-Lautstaerke (0 bis +40 dB) wirkt nur auf das Abhoeren.

---

## 17. Tastaturkuerzel

| Taste | Funktion |
|-------|----------|
| F1 | Hilfe (diese Anleitung) |
| Leertaste | Abspielen / Pausieren (nach einem Sprung: neu ab der Ansicht) |
| Klick in die Zeitachse | Wiedergabe ab dieser Stelle |
| Escape | Wiedergabe stoppen (auch pausierte), Markierung bzw. Auswahl aufheben |
| L | Schleife ein/aus |
| + / - | Hinein- / Herauszoomen |
| Strg+0 | Ganze Aufnahme |
| F5 | Scan (BirdNET) |
| Strg+S | Projekt speichern |
| Strg+Z | Rueckgaengig |
| Strg+A | Alle Markierungen waehlen |
| F2 | Markierung umbenennen |
| J | Erkennung bestaetigen, weiter zur naechsten im Filter |
| N | Erkennung verwerfen, weiter zur naechsten im Filter |
| Strg + Pfeil links/rechts | Vorherige/naechste Erkennung im Filter |
| Entf | Markierung loeschen |
| S + Pfeil | Wiedergabe springen |

---

## 18. Daten und Speicherorte

| Pfad | Inhalt |
|------|--------|
| `~/Documents/AMSEL/settings.json` | App-Einstellungen, Filter-Presets |
| `~/Documents/AMSEL/models/` | ONNX-Modelle, Labels, Python-Skripte |
| `~/Documents/AMSEL/references/` | Xeno-Canto Referenz-Sonogramme |
| `~/Documents/AMSEL/species/` | species_master.json, region_sets.json, `listen/` (eigene Artenlisten, Format v4) |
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
