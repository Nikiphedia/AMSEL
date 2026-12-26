# Changelog

Alle relevanten Änderungen an AMSEL werden in dieser Datei dokumentiert.

## [Unveröffentlicht]

### Behoben
- PIROL-Sessions vor PIROL 0.2.1: Die Uhrzeit der Erkennungen und der Anfang der Aufnahme lagen um Vorlauf und Startdauer zu spät, weil PIROL die Wanduhrzeit damals ab dem Startdruck rechnete. AMSEL bestimmt den Versatz beim Import aus `detections.jsonl` und korrigiert ihn; die Statuszeile nennt ihn (gemessen an zwei Beispiel-Sessions: 1.9 s und 0.4 s). Neue Sessions bleiben unverändert

## [0.0.18] — 2026-12-07

### Geändert
- PIROL-Modelle (z. B. Nighthawk) liefern nur noch Treffer über der eingestellten Schwelle. Bisher füllte AMSEL wie bei BirdNET jedes Fenster auf 3 Kandidaten auf, auch mit Werten unter 0.01 (gemessen 20 min Aufnahme: 3600 Treffer, jetzt 5 bei Schwelle 0.25). BirdNET und Perch bleiben unverändert

### Behoben
- Der eigene Dateidialog von AMSEL (Adresszeile, Listenansicht) ließ sich seit 0.0.11 nicht mehr übersetzen; AMSEL nahm jedes Mal den einfacheren .NET-Dialog und schrieb eine Warnung ins Protokoll

## [0.0.17] — 2026-12-06

### Neu
- Zwei Installer: `AMSEL-<Version>.msi` mit GPU-Paket wie bisher und `AMSEL-<Version>-cpu.msi` ohne (deutlich kleiner, rechnet immer auf dem Prozessor). Die CPU-Fassung sagt das unter Einstellungen → Grafikkarte
- Lautstaerke-Kurve: wirkt immer im Export; im Sonogramm und vor dem Scan nur mit den neuen Schaltern "Kurve im Sonogramm zeigen" (Sonogramm) und "Lautstärke-Kurve in der Analyse anwenden" (Erkennung), Vorgabe beide aus. Bisher wirkte sie immer auf Anzeige und Scan
- "Modell hinzufuegen..." nimmt PIROL-Modelle (z. B. Nighthawk): die ONNX-Datei oder das Profil `<id>.pirol.json` waehlen, AMSEL kopiert Modell, Profil und Labels mit

### Behoben
- Bricht man einen erneuten Scan ab, bleiben die offenen Erkennungen des frueheren Scans in den noch nicht gerechneten Abschnitten (vorher waren sie nach dem ersten Abschnitt in der ganzen Datei weg)
- "Abbrechen" auch waehrend der Nachbearbeitung eines Scans (beim Scan aller Dateien rund 7 s zwischen zwei Dateien ohne Knopf)
- "Lade Abschnitt..." blieb nach dem Abspielen in der Seitenleiste stehen
- Leertaste waehrend "Lade Abschnitt..." startete ein zweites Laden; Esc waehrend des Ladens verhindert jetzt auch den Start
- Hauptfenster bei vielen Erkennungen: jede Aenderung (Zoom, Blaettern, Statuszeile) filterte und zaehlte alle Erkennungen neu; gemessen 100'000 Erkennungen in 50 Dateien 462 ms je Aenderung, jetzt nur noch beim Aendern der Erkennungen (22 ms)
- "Modell hinzufuegen..." mit einer Datei, die schon im Modellordner liegt, loeschte sie; "Entfernen" liess weitere Label-Dateien eines PIROL-Profils liegen
- Scheitert die Wiedergabe (kein Audio-Ausgabegeraet, Geraet belegt), steht das jetzt in der Seitenleiste; vorher startete die Wiedergabe einfach nicht

## [0.0.16] — 2026-12-04

### Neu
- Analyse > "Alle geladenen Dateien scannen": die geladenen Dateien nacheinander im Hintergrund scannen, mit Nachfrage (Modell, vorhandene Erkennungen ueber alle Dateien), Fortschritt "Datei 2/5" und Abbrechen. Die Oberflaeche bleibt frei
- Klick in die Zeitachse unter dem Sonogramm spielt ab dieser Stelle (Hinweis beim Darueberfahren). Bisher liess sich die Wiedergabelinie nur mit Leertaste + Klick versetzen

### Behoben
- Es spielte immer die gleiche Stelle: nach einer Pause setzte die Leertaste die alte Stelle fort, auch nach einem Sprung zu einer anderen Erkennung; die rote Linie blieb ausserhalb der Ansicht. Jetzt beginnt die Wiedergabe neu in der Ansicht, wenn die Pause nicht darin liegt; Esc beendet auch eine pausierte Wiedergabe
- "Abspielen" im Rechtsklick-Menue und "Ab hier abspielen" sprangen bei laufender Wiedergabe nur mit der Ansicht, der Ton lief an der alten Stelle weiter
- Waehrend eines Scans liess sich keine andere Datei oeffnen (nur ein Hinweis in der Statuszeile). Der Scan haelt seine Datei jetzt beim Start fest; wechseln und anhoeren geht waehrenddessen

## [0.0.15] — 2026-12-04

### Behoben
- Escape hob die aktive Markierung nicht auf (es loeschte nur die Bereichsauswahl)
- Scan-Nachfrage zaehlt vorhandene Erkennungen neu, wenn sie sich aendern (vorher einmal beim Oeffnen: waehrend ein Projekt lud, stand dort "noch keine Erkennungen")

## [0.0.14] — 2026-12-04

### Neu
- Menue "Hilfe" (F1): Bedienungsanleitung im Programm (offline, mit Kapiteln und Suche), Tastenkuerzel, Neuerungen der installierten Version, Anleitung online, "Über AMSEL" (Version, Lizenz, Speicherorte)
- Bedienungsanleitung: Grafikkarte einrichten (CUDA 13, cuDNN 9) Schritt fuer Schritt in Kapitel 2, dazu was bei fehlenden Modell-Labels zu tun ist
- Scan-Fortschritt: Balken mit Anteil, geschaetzter Restzeit, Abschnitt und Treffern in der Seitenleiste, waehrend des ersten Abschnitts im Wartefenster und in der Stapelverarbeitung (laufende Datei); Scan abbrechen, Gefundenes bleibt
- Viele oder lange Aufnahmen auf einmal laden (ab 6 Dateien oder 3 Stunden): AMSEL schlaegt die Stapelverarbeitung vor und uebernimmt genau die gewaehlten Aufnahmen; "Trotzdem laden" wie bisher
- Einstellungen: Ordner (Modelle, Projekte, Audio-Import, Exporte) aenderbar, bisher nur bei der Ersteinrichtung; Vergleichsverfahren fuer Referenzen waehlbar, bisher nicht erreichbar; Datenordner oeffnen

### Geaendert
- Einstellungen neu gegliedert: Navigation links mit Allgemein, Erkennung, Grafikkarte, Sonogramm, Export, Referenzen, Ordner; Schalter statt Haken, Regler fuer die Mindest-Konfidenz, API-Key verdeckt, Escape bricht ab. Die Vorlagen "Vögel/Fledermäuse" im Analyse-Teil sind weg (sie setzten still Abschnittslaenge, Vorlauf und ein Vergleichsverfahren)
- Waehrend des Scans wird die Liste der Erkennungen hoechstens alle 4 s nachgefuehrt statt nach jedem Abschnitt (bei vielen Stunden Audio wurde jedes Mal alles neu aufgebaut)

### Behoben
- Scan abbrechen wirkt nach dem laufenden Abschnitt, auch bei kurzen Dateien; ein abgeloester oder abgebrochener Scan schreibt nicht mehr in Fortschritt und Zustand eines neuen Scans
- Stapel aus dem Vorschlag: nimmt genau die gewaehlten Aufnahmen (PIROL-Session als ein Eintrag, Aufnahmen auf verschiedenen Laufwerken), statt einen ganzen Ordner oder ein Laufwerk zu durchsuchen; ein neuer Vorschlag bricht einen laufenden Stapel nicht mehr ab
- Stapel: eine Session mit mehreren Aufnahmen wird gespeichert, auch wenn eine davon scheitert; Ladefehler zaehlen in der Zusammenfassung; Modellwahl ist waehrend der Modellpruefung gesperrt
- Einstellungen > Export: Zeitachse nimmt Komma als Dezimalzeichen
- Scan (F5 / Analyse > Scan) rechnete nur den Bereich der aktiven Markierung, obwohl die Nachfrage "Scan: <Datei>" zeigt; nach jedem Scan ist eine Markierung aktiv, ein zweiter Scan rechnete so 3 s statt der ganzen Aufnahme. Jetzt immer die ganze Datei; nur eine Markierung scannt weiterhin der Rechtsklick "BirdNET analysieren"
- Stapelverarbeitung meldete "gescannt", auch wenn der Scan scheiterte (z. B. BirdNET V3 ohne Labels und kein Python): es entstanden leere Projekte, am Schluss fehlten alle Ergebnisse. Jetzt meldet jede Datei, wie viele Erkennungen sie bekam oder warum keine; rechnet kein Modell, hält der Stapel nach der ersten Datei mit Begründung an. Vor dem Start prüft der Stapel, ob das gewählte Modell rechnet (auch Python)
- Stapelverarbeitung: am Schluss eine Zusammenfassung (Dateien, Erkennungen, Fehler, wo die Ergebnisse liegen) und "Artenübersicht", die gleich den Stapelordner einliest
- Stapelverarbeitung: bei vier und mehr Modellen bricht die Modellwahl um, statt den letzten Namen senkrecht zu quetschen
- Einstellungen: auf Rechnern mit Komma als Dezimalzeichen gingen Zahleneingaben (Konfidenz, Vor-/Nachlauf, Zeitachse) still verloren; jetzt gelten Punkt und Komma
- BirdNET-Labels: gesucht wird im Ordner des gewaehlten Modells; ausser den bekannten Namen gilt jede CSV mit "BirdNET", "V3" und "Label" im Namen. Die Meldung "Label-Datei fehlt" nennt Ordner und erwarteten Dateinamen

## [0.0.13] — 2026-12-03

### Neu
- Artenuebersicht: Filter nach Konfidenz der Erkennung und Erkennungen je Art (von/bis), Sortierung nach Name, Haeufigkeit oder Konfidenz; Bestaetigen, Verwerfen, CSV und Karte gelten fuer das Gefilterte
- Karte: derselbe Filter wie die Erkennungsliste (Vorlagen, Konfidenz, Erkennungen je Art, Status), in beiden Fenstern einstellbar
- Eigene Modelle im Profil-Format von PIROL (`pirol-model/1`, z. B. Nighthawk): Modell, Profil und Labels in den Modellordner kopieren; Pruefsummen, benannter Ausgang, Sigmoid/Softmax, ignorierte Klassen, Mindestschwelle und Mindest-Abtastrate wie in PIROL
- PIROL-Import: hat der Nutzer im Feld eine Alternative gewaehlt, steht die urspruengliche Art des Modells in der Notiz und in der Spalte "Model Species" (aus `verifications.jsonl`)
- Listeneditor bearbeitet die Artenlisten von PIROL: PIROL-Ordner (Ordner `lists/` oder Listen-Repo mit Unterordnern) waehlen, Listen dort bearbeiten und speichern, auch als Artfilter; Export an einen beliebigen Ort
- Listeneditor: alle Felder von Format v4, die PIROL nutzt (Name englisch, Tiergruppe, Autor, Quelle; je Art Name, Bemerkung, Tiergruppe) und "Liste pruefen" wie im Listen-Editor von PIROL

### Geaendert
- Erkennungsliste mit vielen Eintraegen (Ortungstabellen) schneller: Bestaetigen einer Erkennung bei 20'000 Eintraegen 32 ms statt 170 ms je Bild (Ueberlappung in einem Durchlauf, Ausdruecke einmal angelegt, gleiche Beschriftungen einmal zerlegt)
- Artenlisten-IDs wie PIROL: nie umgeschrieben (auch "Brutvoegel-Bern" oder "<datei>-<n>" aus Sammeldateien); eine Datei mit ungueltigem ID-Namen bleibt beim Speichern unter ihrem Namen
- Loeschen entfernt nur die Datei der Liste, nie Kopien gleicher ID und nie eine Sammeldatei
- Modellprofil: Mindestschwelle (`minConfidence`) wirkt hart, auch im Mehrkanal-Scan; fehlerhaftes Profil wird beim Aktivieren mit Grund gemeldet
- Eigene Artenlisten: massgebend ist das Feld `id`, der Dateiname nur ohne `id` (wie PIROL); weicht er ab, gibt es einen Hinweis. Beim Speichern schreibt AMSEL `<id>.json` (bei gueltiger ID) und legt die bisherige Datei der Liste als `.ersetzt` beiseite

### Fehlerbehebungen
- Listeneditor: Artenliste ohne Platz, wenn die ID-Zeile umbrach; Karte: Kacheln verdeckten die Filterleiste; Artenuebersicht: nach dem Umsortieren blieb die Liste an der alten Stelle
- "Verwerfen" im Listeneditor stellt den gespeicherten Stand wieder her

## [0.0.12] — 2026-12-01

### Neu
- Listeneditor (Analyse → Artenlisten bearbeiten): eigene Artenlisten anlegen, aus mitgelieferten kopieren, importieren, bearbeiten, als Artfilter verwenden; die Liste in Arbeit laesst sich gegen die Erkennungen der Aufnahme oder des Projekts pruefen (erkannt und nicht auf der Liste, ausserhalb der Saison, auf der Liste und nicht erkannt), mit Sprung zur besten Erkennung
- Jahreszeitfilter: Saison je Art in eigenen Listen (Monate oder tagesgenau, auch ueber den Jahreswechsel); der Artfilter beim Scan beachtet sie mit dem Aufnahmedatum (abschaltbar)
- Eigene Artenlisten im gemeinsamen Format v4 mit PIROL (eine Datei je Liste unter species/listen/, unbekannte Felder bleiben erhalten)
- Signal-Ansicht in eigenem Fenster und neu: Oszilloskop mit Zeitbasis und Amplitude je Teilung (1-2-5), Raster, Auto, AC-Kopplung; Spektrum in dBFS mit Glaettung, Momentanspektrum an Wiedergabe/Cursor mit Spitzen halten, Kennwerte ab 150 Hz bzw. im Band; Pulse und Huellkurve nur auf Wunsch
- Schnellkontrolle: J bestaetigt, N verwirft die gewaehlte Erkennung und springt zur naechsten im Filter; Strg+Pfeil blaettert nur durch gefilterte
- Listenfilter in der Erkennungsliste: feste Vorlagen (Offene, Sicher, Mittel, Unsicher, Haeufige Arten, Einzelfunde, Bestaetigte, Verworfene), Konfidenz von/bis, Erkennungen je Art von/bis, Status, Sortierung nach Konfidenz, Haeufigkeit oder Name
- Scan: neues Fenster alle 2, 1,5 oder 1 s (ueberlappende Fenster wie Merlin und PIROL); ueberlappende Treffer derselben Art werden eine Erkennung
- Standard-Vorfilter der Erkennung wie PIROL (Hochpass 200 Hz, Fenster auf gleichen Pegel), Vorgabe an, abschaltbar
- Mitgelieferte Filter-Presets: Vogelstimmen, Tiefe Rufe/Eulen, Hohe Stimmen, Rauschen daempfen

### Oberflaeche
- Texte mit Umlauten (Öffnen, Löschen, Übersicht ...) statt ae/oe/ue; Schweizer Schreibung mit ss
- Menueleiste: lange Menueeintraege brechen nicht mehr um; in einem schmalen Fenster werden Reiter, Position und Modus-Anzeige nicht mehr Buchstabe fuer Buchstabe umbrochen

### Fehlerbehebungen
- Bild-Export schrieb als Version "0.0.4" in die PNG-Metadaten; die Nummer kommt jetzt aus dem Build
- PDF-Fusszeile schrieb fest "AMSEL v0.0.7"
- Absturz in der Zoom-Ansicht (Lautstaerke-Modus, niedrige Ansicht), im Signal-Tab (sehr niedriges Fenster), beim Zoomen oder Springen an das Dateiende; danach folgte die Ansicht der Wiedergabe nicht mehr
- Projekt oeffnen, waehrend ein anderes offen ist: das offene wird jetzt erst gespeichert und geschlossen (vorher blieben seine Aufnahmen geladen und landeten im neuen Projekt)
- Fehlt beim Oeffnen eine Aufnahme des Projekts, bleibt ihr Eintrag samt Datum, Zeit und Position im Projekt; die Statuszeile nennt sie
- Waehrend eines Scans laesst sich die Datei nicht mehr wechseln oder entfernen (der Scan las sonst die restlichen Abschnitte aus der anderen Datei)
- Stapel scannt bei einer PIROL-Session mit mehreren Segmenten jedes Segment, nicht nur das zuletzt geladene
- Mehrere Audiodateien per Drag & Drop werden nacheinander geladen statt gleichzeitig
- Dateiwechsel rechnet die Uebersicht blockweise (lange Aufnahmen liefen in einen Speicherfehler)
- Klick auf eine Markierung nach Zoomen oder Verschieben traf die Zeit der vorigen Ansicht
- Einstellungen werden atomar gespeichert; eine nicht lesbare settings.json wird als settings.json.defekt gesichert statt still durch Vorgaben ersetzt
- PIROL-Tabellen: eine Erkennung ohne Konfidenz (erste Episode eines Clusters) lief als manuelle Markierung und fehlte auf der Karte, in der Arten-CSV und im Modellvergleich
- Tastenkuerzel (Ziffern, Leertaste, L, Pfeile, Entf, CapsLock) loesen beim Tippen in einem Textfeld nicht mehr aus; Strg+S speichert weiterhin
- PIROL-Import kurzer Segmente ohne Projekt: Datum, Zeit und Position der Aufnahmen bleiben erhalten und kommen beim Speichern ins Projekt (vorher verloren); ebenso Zeitstempel, GPX und Aufnahme-Metadaten
- Metadaten-Aenderungen und Autosave schreiben die Projektdatei nicht mehr gegeneinander
- Modellwechsel waehrend einer Bestimmung: das alte Modell wird erst nach dem laufenden Abschnitt geschlossen
- PDF-Bericht bricht bei Zeichen ausserhalb von Helvetica (z.B. polnische Namen) nicht mehr ab
- Kein winziger Rest-Abschnitt am Dateiende mehr (auch ohne Ueberlappung)
- Lautstaerke-Kurve: ein gezogener Punkt bleibt zwischen seinen Nachbarn (vorher wurde danach der falsche Punkt bewegt oder geloescht)
- Karte: fehlgeschlagene Kacheln werden erneut geladen statt bis zum Neustart leer zu bleiben
- Fensterposition auf einem Bildschirm links oder oberhalb des Hauptbildschirms wird wiederhergestellt
- Unbekannte Artensprache in settings.json fuehrt nicht mehr zum Absturz

## [0.0.11] — 2026-11-30

### Neue Funktionen
- **Signal-Ansicht:** Oszilloskop (Zoom bis zum Sample, Cursor A/B, Huellkurve, Pulserkennung mit Statistik, Bandpass ohne Zeitversatz, Wiedergabelinie) und Welch-Spektrum (FFT 256-65536, sechs Fenster, Spitze, -3/-10 dB Band, Quartile); Kopieren und CSV
- **Rechnen auf der Grafikkarte** (NVIDIA, CUDA 13 und cuDNN 9 vom Nutzer installiert): 30 Minuten Aufnahme rund 5 s statt 26 s; Rueckfall auf den Prozessor mit Grund
- **Scan im Hintergrund:** halbe Threads und tiefere Prioritaet, der Rechner bleibt bedienbar
- **Mehrkanal-Scan** als Option: jeder Kanal einzeln, Art erkannt ab N Kanaelen
- **Stapelverarbeitung:** PIROL-Sessions, Aufnahmen und Sitta-Aufnahmen in einem Durchgang; naechste Datei wird vorausgelesen
- **Artenuebersicht ueber viele Projekte** mit Bestaetigen/Verwerfen je Art, CSV und Karte
- **Modellvergleich** als Ansicht: Ergebnisse mehrerer Modelle je Stelle
- **Karte** (OpenStreetMap, swisstopo, Luftbild) mit Weg aus `track.gpx` und Erkennungen
- **Scan-Nachfrage mit Modellwahl:** ein Scan ersetzt nur offene Erkennungen desselben Modells in derselben Datei
- **Menueleiste** statt Symbolleiste
- **PIROL-Session vollstaendig:** weitere Kandidaten und GPS-Genauigkeit aus `detections.jsonl`, Wahl der Rescan-Variante, Sprach-Memos abspielen, `track.gpx` setzt die Position
- Alle Datei-Dialoge (auch Einrichtung, Neues Projekt, Modelle, Referenz-Editor) sind die Dialoge von Windows mit Adresszeile
- **Import-Dialog mit Pfadeingabe:** Pfad einer Datei oder eines Ordners eintippen oder einfuegen wie im Explorer; der Dialog zeigt vor dem Laden, was erkannt wurde
- **Import in Modulen:** Audiodatei, Ordner mit Aufnahmen und Tabellen, PIROL-Session (Ordner oder ZIP), AMSEL-Projekt, Raven-Tabelle, GPX, Sonogramm-Bild. Ordner, ZIP, Tabellen und Projekte lassen sich auch ins Fenster ziehen
- **Lautstaerke:** Regler "Abspiel-Lautstaerke" (0 bis +40 dB) in der Leiste des Lautstaerke-Modus: wirkt sofort und nur beim Abspielen, nicht auf Sonogramm, Export und Projekt. Die Kurve im Sonogramm ist die Lautstaerke fuer den Export (0 bis -60 dB, vorher -60 bis +6 dB) und wird beim Abspielen nicht mehr angewendet. dB-Skala im Sonogramm und Wert am gewaehlten Punkt; "Kurve loeschen" und "Kurve aus". Aeltere Projekte: Punkte ueber 0 dB werden auf 0 dB begrenzt
- **Oeffnen und Importieren sind derselbe Dialog:** Import-Knopf und "Projekt oeffnen" zeigen den Dateidialog von Windows; der Pfad laesst sich dort eintippen oder einfuegen, mehrere Dateien lassen sich zusammen waehlen. AMSEL erkennt selbst, was gewaehlt wurde
- Import-Dialog: eine im Explorer kopierte Datei oder ein kopierter Ordner laesst sich mit Strg+V oder "Einfuegen" ins Pfadfeld setzen
- **Raven-Tabellen aus PIROL** (Android-App) kommen ohne Verlust an: Erkennungen gehen in die richtige Datei einer Session mit mehreren Segmenten, der Verifikationsstatus aus dem Feld (bestaetigt, unsicher, abgelehnt, korrigiert) wird uebernommen, Position (`Lat`/`Lon`), Datum und Startzeit je Datei werden gesetzt, Sprach-Memos stehen als Notiz, Stueckzahl, Atlascode und Bemerkung (ab PIROL 0.1.5) werden uebernommen, von Hand eingetragene Beobachtungen kommen ohne Schein-Konfidenz an, die uebrigen Spalten bleiben an der Annotation und im Raven-Export erhalten
- Raven-Import liest die Spalten `Status` und `Notes` auch aus AMSEL-eigenen Tabellen
- Artnamen: alte und aktuelle wissenschaftliche Namen derselben Art werden ueber eine Alias-Liste gefunden

### Schneller
- Audio-Decoder: Import aus dem Cache 3.5 s statt 7-11.5 s
- Umtakten von 384 kHz: 1.9 s statt 8.4 s

### Fehlerbehebungen
- GPX: Aufnahmezeit ist Ortszeit; die Zuordnung lag vorher eine Stunde daneben
- Stapel: Uhrzeit in der doppelten Stunde der Zeitumstellung eindeutig
- Speichern-Dialog: ohne Endung eingegebener Name ueberschrieb eine vorhandene Datei ohne Rueckfrage
- Lautstaerke-Kurve: nach dem Loeschen eines Punkts blieben Bild und Wiedergabe auf dem alten Stand
- Nach einem Scan haben alle Annotationen des Scans Messwerte, nicht nur jene in der sichtbaren Zoom-Ansicht. Die Werte werden nach dem Scan im Hintergrund fuer alle gleich gerechnet (mit Kontext fuer den Rauschpegel); bis dahin stehen vorlaeufige Werte aus der Zoom-Ansicht

## [0.0.10] — 2026-11-18

### Neue Funktionen
- **Zweites Modell: Perch v2.** Der Klassifikator ist waehlbar (Einstellungen → Analyse → Modelle verwalten). Jeder Kandidat zeigt, von welchem Modell er stammt; die Herkunft steht auch in CSV, PDF und Raven-Tabelle
- **Mehrkanal-Aufnahmen:** Kanalwahl beim Import (Einstellungen → Analyse → "Kanal beim Import"). Die Automatik laesst einen Kanal mit deutlich hoeherem Grundrauschen aus. Der geladene Kanal steht in der Dateiliste, im Projekt und in den Exporten (CSV-Spalte `Kanal`, Raven `Channel`)
- **Sitta-Tabellen:** Erkennungstabellen des Sitta-Feldgeraets werden ueber den Raven-Import gelesen; ein Import fuellt alle geladenen Dateien, die Ortung (Kurs, Entfernung, Pegel, Kanal) bleibt je Annotation erhalten
- **Messwerte neu berechnen:** Knopf im Kopf der Annotationsliste; rechnet Peak, Center, -3-dB-Grenzen und SNR aller Annotationen der geladenen Dateien neu
- **Sicherungskopie der Projektdatei:** beim ersten Speichern einer Sitzung bleibt der vorherige Stand als `.bak` neben der Projektdatei; gespeichert wird ueber eine Zwischendatei, ein Abbruch beschaedigt das Projekt nicht
- **Vorhandenes Projekt oeffnen:** wird eine Audiodatei importiert, zu der bereits ein Projekt existiert, wird dieses geoeffnet statt ueberschrieben
- **Laufzeitprotokoll:** Scan-Zeiten stehen in `Dokumente/AMSEL/perf.log`
- **Stille-Filter des BirdNET-Scans abschaltbar** (Einstellungen → Analyse → "Stille Abschnitte ueberspringen"), Vorgabe: aus
- Die Ansicht laeuft bei der Wiedergabe mit
- Benchmark-Messlauf fuer Entwickler (`gradlew benchmark`)

### Schneller
- BirdNET-Scan: 30 Minuten Aufnahme in rund 18 Sekunden (vorher deutlich laenger); Fenster werden parallel gerechnet
- Nach dem ersten Abschnitt eines Scans erscheinen die Annotationen sofort (vorher rund 10 Sekunden Pause): Messwerte je Annotation zehnmal schneller
- Import langer Dateien per Streaming, ohne die ganze Aufnahme im Speicher zu halten; die Uebersicht ist lueckenlos (kurze Rufe gehen nicht mehr zwischen den Frames verloren)
- Spektrogramm-Berechnung, Bitmap-Erzeugung und Zugriff auf die Einstellungen beschleunigt
- "Einstellungen speichern" baut das Spektrogramm nur noch neu auf, wenn sich ein betroffener Wert geaendert hat

### Fehlerbehebungen
- **Messwerte (Peak, Bandbreite, SNR) stammten aus der falschen Stelle der Aufnahme**, wenn die Zoom-Ansicht nicht bei Sekunde 0 begann. Betroffen waren auch die Messwert-Spalten in CSV und Raven-Tabelle. Bestehende Projekte: einmal "Messwerte neu berechnen" ausfuehren
- Messwerte haengen nicht mehr von der Filtereinstellung ab (immer aus dem ungefilterten Spektrogramm); nach dem Verschieben von Annotationsgrenzen werden sie neu gerechnet
- Knopf "Analyse starten" reagierte erst nach Sekunden und startete den Scan mehrfach: die Python-Pruefung lief im Thread der Oberflaeche. Gleiches im Referenz-Editor und bei F5 behoben
- Projektdatei wurde beim Laden unter Umstaenden durch ein leeres Projekt ersetzt
- "Speichern unter" verlor die Projekt-Metadaten
- Audio-Decoder: 24-Bit-WAV, Stereo-MP3 und 24-Bit-FLAC werden korrekt gelesen; M4A ueber ffmpeg
- Resampler mit Tiefpass (vorher Aliasing beim Umtakten auf die Modellrate); Auslegung wie in den Referenz-Implementierungen von BirdNET V3 und Perch
- Fehler bei der Klassifikation erscheinen als Fehler, nicht mehr als leere Trefferliste
- ONNX-Ergebnisse werden nach der Inferenz freigegeben (Speicherleck)
- Raven-Import: Konfidenz wird als Kandidat uebernommen, erneuter Import erzeugt keine Doppel
- Art-Filter der Embedding-Suche wirkt immer; Abbruch der Aehnlichkeitssuche wird nicht mehr als Fehler gemeldet
- Zahlen in Exporten immer mit Dezimalpunkt (unabhaengig von der Sprache des Rechners)

### Technisch
- Kotlin 2.4.21, Compose Multiplatform 1.12.2, Gradle 9.8.2, ONNX Runtime 1.31.0
- Unit-Tests (75) fuer Decoder, Spektrum, PCM-Cache, Projektdatei, Kanal/Herkunft, Modell-Adapter, Messwerte
- `SpectrogramData.startSec`: ein Ausschnitt kennt seinen Anfang in der Aufnahme

### Bekannte Einschraenkungen
- Der Scan gibt nur Annotationen in der sichtbaren Zoom-Ansicht Messwerte; fuer die uebrigen "Messwerte neu berechnen" ausfuehren
- Kalibrierung der Pegel (Sitta) ist noch nicht umgesetzt
- Der Installer ist nicht mit einem anerkannten Zertifikat signiert: Windows SmartScreen warnt beim Start

## [0.0.9] — 2026-04-19

### Neue Features
- Raven Selection Table Export: Annotationen im Raven Pro TSV-Format exportieren
- Raven Selection Table Import: .txt Tabellen aus Raven Pro importieren (inkl. GPS-Spalten)
- GPX-Tracklog Import: GPS-Koordinaten aller Aufnahmen per Zeitstempel-Matching setzen
- Akustische Messwerte pro Annotation: Peak-Frequenz (kHz), Bandbreite 3dB, SNR (dB)
- Metriken-Widget im Annotations-Panel (tertiary Farbe, nur bei berechneten Werten)
- Datei-Fortschrittsbalken im AudiofilesPanel: Anteil verifizierter Annotationen
- Verifikations-Counter pro Datei ("X/Y verif.") im AudiofilesPanel
- Spektrogramm-Parameter live konfigurierbar: FFT-Fenstergroesse, Hop-Groesse, Mel-Bins
- GPS-Felder im AudioMetadataDialog immer sichtbar (nicht mehr hinter Pirol-Checkbox)
- Merlin-App-Unterstuetzung im AudioMetadataDialog: Startzeit aus Dateiname berechnen
- Raven-Import und GPX-Import als IconButtons in der SonogramToolbar

### Fehlerbehebungen
- Kein doppelter Datei-Eintrag mehr beim Neu-Laden der Spektrogramm-Einstellungen
- loadProject() behaelt jetzt die Original-FileIDs aus der Projektdatei bei
- rubberBandSelect setzt jetzt korrekt den Dirty-State

### Technisch
- AnnotationMetrics + AnnotationMetricsAnalyzer (Peak, BW, SNR aus SpectrogramData)
- RavenSelectionExporter / RavenSelectionImporter (core/export)
- GpxImporter mit UTC-Zeitstempel-Matching (core/export)
- RecordingMetadata: GPS + Zeitstempel pro AudioReference
- CompareUiState: annotationStatsPerFile Map<String, Pair<Int, Int>>

## [0.0.8] — 2026-04-14

### Neue Features
- **Loop-Wiedergabe** — Loop-Button in Toolbar (Autorenew-Icon, gruen wenn aktiv), loopt den aktuellen Viewport
- **Seek mit S+Pfeiltasten** — S gehalten + Links/Rechts springt 5 Sekunden im Playback
- **Space = Play/Pause** — Leertaste startet/pausiert Audio (mit Textfeld-Guard fuer Label-Editor)
- **Multi-Audio-Projekte** — Ein Projekt kann mehrere Audio-Dateien enthalten
- **Audiofiles-Panel** — Sidebar-Panel listet alle geladenen Audio-Dateien, wechselbar per Klick
- **Undockbare Panels** — Kandidaten-Panel und Audiofiles-Panel als eigene Fenster abdockbar (+/X Buttons)
- **Projekt-Ordner** — Projekte mit eigenem Ordner (audio/, export/), Dialog "Neues Projekt" und "Projekt oeffnen" in Toolbar
- **Audio-Metadaten** — Datum, Uhrzeit und GPS (Pirol) pro Audio-Datei zuweisbar
- **Drag & Drop Multi-File** — Mehrere Audio-Dateien gleichzeitig per Drag & Drop importieren
- **Report-Sortierung** — CSV/PDF Reports sortierbar nach Zeit, Alphabet oder Systematik (Einstellungen)
- **Multi-File Export** — CSV/PDF Reports aggregieren Annotations ueber alle Audio-Dateien mit Datei-Spalte
- **Sync-Modus Referenz-Sonogramm** — Referenz-Bild an Haupt-Audio-Zeitbreite koppeln, Drag + Mausrad-Scrolling, Scrollbar-Indikator
- **Zeitstempel-Verkettung** — Dialog zum Setzen von Aufnahme-Datum/Zeit fuer mehrere Audio-Dateien mit Auto-Ketten-Berechnung
- **Kandidaten-Navigation** — Pfeiltasten (hoch/runter) im Kandidaten-Panel mit visuellem Highlighting
- **Undocked Panels toFront** — Klick auf Platzhalter bringt abgedocktes Fenster in den Vordergrund

- **Referenz-Priorisierung** — Referenzen mit Audio+Bild zuoberst, blaue Hervorhebung fuer lokal verfuegbare Audio-Referenzen
- **CapsLock-Referenz-Engine** — CapsLock wechselt zwischen Haupt- und Referenz-Audio, Tastatur-Routing (Space, Pfeiltasten, Loop), farbiger Rahmen um Gallery
- **Referenz-Playback-Pointer** — Bewegender Playback-Strich in der aktiv spielenden Referenz-Kachel
- **Space+Klick** — Leertaste gehalten + Mausklick im Sonogramm startet Wiedergabe ab Klickposition
- **Artennamen in Benutzersprache** — Alle Anzeigen (Gallery, ResultCard, AnnotationPanel) respektieren die Spracheinstellung
- **Solo-Modus** — Chunk in voller Breite mit konfigurierbarem Vor-/Nachlauf, Tab/R+Tab Navigation, Artenliste filtert auf sichtbaren Viewport
- **Kandidaten erweitert** — "?" (unklar) Status, mehrere Kandidaten gleichzeitig verifizierbar, "Art hinzufuegen" Button fuer manuelle Arterfassung
- **CandidatePanel bei manuellen Markierungen** — Panel erscheint auch ohne BirdNET-Kandidaten, manuelle Arten hinzufuegbar
- **BirdNET Viewport-First Scan** — Sichtbarer Bereich wird zuerst gescannt, UI sofort freigegeben, Rest im Hintergrund mit Live-Zaehler
- **Ueberlappungs-Indikator** — Warnsymbol bei zeitlich ueberlappenden Chunks in der Artenliste
- **Tastenkombinationen-Uebersicht** — TASTENKOMBINATIONEN.md mit allen Shortcuts

### Verbesserungen
- Modellauswahl vereinfacht: RadioButton-Liste entfernt, nur Preset-Kacheln + "Modelle verwalten" Dialog (Kachel-Layout)
- Markierungen-Zaehler aus Toolbar ins AudiofilesPanel verschoben
- Solo-Modus Vor-/Nachlauf separat konfigurierbar (unabhaengig von Event-Klick)
- Report-Export nutzt Aufnahmedatum/-zeit aus Projektdatei (CHRONOLOGICAL-Sortierung)
- ZeitstempelDialog laedt bestehende Metadaten vor
- Loop-Icon zeigt korrekten Status im Referenz-Modus
- Referenz-Loop respektiert Sync-Viewport-Offset

### Behobene Fehler
- AudioPlayer Race-Condition bei schnellem Play-Wechsel (playGeneration Counter)
- Space aktivierte fokussierte Toolbar-Buttons statt Play/Pause (onPreviewKeyEvent Fix)
- CapsLock-Erkennung robust gemacht (Key-Toggle + getLockingKeyState Fallback)
- CandidatePanel pointerInput-Bug (veraltete Closures bei State-Aenderung)
- Sync-Viewport: referenceAudioDurationSec wurde nie gesetzt (MP3 via javax.sound unlesbar)
- CapsLock-State divergierte von playbackMode — jetzt Single Source of Truth via uiState.playbackMode
- Pausiertes Referenz-Audio konnte per Re-Click nicht gestoppt werden
- Race-Condition beim Wechsel MAIN-Loop → Referenz-Audio (falscher Loop-Restart)
- @Volatile auf geteilten Feldern in PlaybackManager und AudioPlayer (Threading-Sicherheit)
- Loop-Restart setzte viewportChangedDuringPlayback nicht zurueck
- CompareArrows Icon-Deprecation behoben
- URL()-Konstruktor Deprecation in BirdNetBridge + ModelDownloader behoben
- Toter Code entfernt (SliceSelector.kt)

### Refactoring
- Chunks → Slices umbenannt (UI + Code)
- Datenmodell v2: Multi-Audio (`audioFiles` statt `audio`), `audioFileId` in Annotations
- Projekt-Migration v1 → v2 mit automatischem Backup
- PlaybackMode Enum (MAIN/REFERENCE) fuer expliziten Modus-Wechsel
- BirdNET Scan-Logik: Helper-Methoden extrahiert (applyRegionFilter, buildCandidateMap)

## [0.0.6] — 2026-04-08

### Neue Features
- **Setup-Assistent** — Erster-Start-Dialog mit 4 konfigurierbaren Ordnern (Audio-Import, Projekte, Exporte, Modelle)
- **Modell-Download** — ONNX-Modelle direkt aus der App herunterladen (ModelDownloader + ModelManagerDialog)
- **Chunk-Verifizierung** — BirdNET-Ergebnisse bestaetigen/ablehnen mit Gruppen-Zaehler und Status-Icons
- **Export-Warnung** — Warndialog bei unverifizierten Chunks vor PDF/CSV-Export; abgelehnte Chunks werden ausgefiltert
- **Multi-Format Audio-Export** — WAV nativ, FLAC/M4A/MP3 via ffmpeg (neuer AudioExporter)
- **Arten-CSV Export** — BirdNET-Ergebnisse als Semikolon-CSV mit Zeitstempel und Konfidenz
- **Globale Tastenkuerzel** — 15 Shortcuts: Space (Play/Pause), Escape (Stop), Pfeiltasten (Navigation), +/- (Zoom), Del (Annotation loeschen), F2 (Umbenennen), F5 (BirdNET Scan)
- **Kontextmenues** — Annotations-Kontextmenue erweitert, neues Canvas-Kontextmenue (Annotation erstellen, Zoom, Playback), Ergebnispanel-Kontextmenue (Sonogramm zeigen, Art uebernehmen, XC-Suche)
- **Multi-Select Annotationen** — Checkbox-Auswahl, Alle auswaehlen (Ctrl+A), Bulk-Loeschen, Bulk-Report
- **PDF-Report Export** — A4-Layout mit Header, Zusammenfassung, Detektionstabelle mit Seitenumbruch (PDFBox 3.0.4)
- **CSV-Report Export** — Semikolon-getrennt, UTF-8 mit BOM, 10 Spalten (Nr, Art, Wissenschaftlich, Start, Ende, Dauer, Freq, Konfidenz, Quelle)
- **ReferenceEditor Audio-Export** — Markierten Bereich als WAV/FLAC/M4A exportieren, optional mit Filter
- **ReferenceEditor BirdNET** — Artenerkennung direkt im Referenz-Editor mit Ergebnisliste und CSV-Export
- **M4A/M4P Import** — iTunes-geschuetzte und ungeschuetzte M4A-Dateien in allen Dialogen

### Verbesserungen
- **Konfigurierbare Ordner** — Audio-Import, Projekte, Exporte, Modelle einzeln waehlbar (Settings + Setup)
- **Modell-Pfade dynamisch** — 6 Core-Dateien lesen Modell-Ordner aus Settings statt hardcodiert ~/Documents/AMSEL/models/
- **Scrollbare Referenz-Vorschlaege** — Artgruppen mit sichtbarem vertikalem Scrollbalken, Varianten horizontal als LazyRow
- **CandidatePanel** — Bestaetigen/Ablehnen/Reaktivieren Buttons mit Farbcodierung
- **AnnotationPanel** — Verifiziert-Icon (gruenes Haekchen), Abgelehnt (ausgegraut alpha 0.35), Gruppen-Zaehler "3/5"
- **Bemerkungsfeld** — Freitext-Notiz pro Annotation (z.B. bei Fehlbestimmung), gespeichert bei Focus-Verlust
- **Doppelklick-Edit** — Doppelklick auf Kandidat oeffnet Inline-Editor zum manuellen Aendern der Art
- **Unabhaengiges Verify/Reject** — Bestaetigung sperrt nicht Ablehnen/Aendern, beide Aktionen immer verfuegbar
- **SonogramGallery Grid** — Adaptives Grid (LazyVerticalGrid) statt horizontaler Reihe, vertikaler Scrollbalken
- **Artensuche mit Autovervollstaendigung** — Doppelklick auf Kandidat oeffnet Textfeld mit Dropdown-Vorschlaegen (SpeciesRegistry.searchSpecies)
- **Fenster-Settings persistent** — Position, Groesse, Sidebar-Breite, Gallery-Hoehe werden bei Beenden gespeichert und beim Start wiederhergestellt
- **Gallery-Splitter repariert** — Inline-Drag statt defektem HorizontalSplitter, Hoehe 80-500dp einstellbar
- **Settings UI Redesign** — Neue SectionCard/ExpandableSection Komponenten, Tabs Allgemein/Analyse/Export/Datenbank komplett ueberarbeitet mit Preset-Karten (Voegel/Fledermaeuse)
- **Stille-Erkennung** — RMS-basiert (-50 dBFS), stille Chunks werden bei ONNX-Inferenz uebersprungen
- **FFT-Parallelisierung** — MelSpectrogram.compute() als suspend, parallele Batch-Verarbeitung (ein Batch pro CPU-Kern), ~2x Speedup auf Dual-Core
- **Filter-Pipeline Fusion** — In-place Operationen fuer Volume Fader, Normalize, Limiter (7 Array-Kopien → 1)
- **Buffer Pooling** — splitIntoChunkRanges() statt splitIntoChunks(), bedingte clone() nur bei aktiven Filtern, Bulk-ByteBuffer-Read in PcmCacheFile
- **Benchmark-Infrastruktur** — PerformanceLog mit measure()/summary(), ClassifyStats fuer Chunk-Statistik (total/skipped/classified)
- **ExportManager refaktoriert** — Delegiert an AudioExporter, unterstuetzt 4 Formate statt 2

### Behobene Fehler
- Export-Dialog triggerte PNG-Export bei unbekanntem Format (jetzt korrekt geroutet)
- Referenz-Sonogramme erschienen nicht nach BirdNET Full-Scan (fehlender searchSimilar-Aufruf)
- Notes-Feld feuerte State-Update bei jedem Tastendruck (jetzt nur bei Focus-Verlust)
- JOptionPane Export-Warnung blockierte falschen Thread (jetzt auf AWT EDT)
- ModelDownloader folgte keinen Cross-Domain Redirects (manuelles Redirect-Handling)
- Download-URL zeigte auf falsches Modell (TFLite statt ONNX, jetzt Platzhalter)
- CompareScreen wurde waehrend SetupDialog im Hintergrund initialisiert (jetzt im else-Block)
- isEditingLabel/editText State wurde bei Annotations-Wechsel nicht zurueckgesetzt (remember-Key)
- WAV-Writer Integer-Overflow bei >2GB Audio (Long-Guard mit Exception)
- CSV-Export nutzte System-Locale statt Punkt fuer Floats (Locale.US)
- ReportExporter Parameter-Shadowing entfernt (filteredConfig)
- isExporting in ReferenceEditor wurde bei Fehler nicht zurueckgesetzt (finally-Block)
- Export-Ordner Fallback nutzte nicht den konfigurierten Settings-Pfad
- Label-Parsing Bug: Artnamen ohne Underscore wurden nicht erkannt → keine Referenz-Sonogramme
- Post-Scan searchSimilar Timing-Bug: StateFlow noch nicht propagiert wenn Referenz-Suche startet
- Gallery-Splitter Drag funktionierte nicht (Pointer-Capture-Bug in HorizontalSplitter)
- Fensterposition/-groesse ging bei Neustart verloren
- Sidebar/Gallery-Groesse wurde bei Drag nicht persistent gespeichert

### Abhaengigkeiten
- NEU: Apache PDFBox 3.0.4 (PDF-Report)
- ffmpeg im PATH fuer FLAC/M4A/MP3 Export (optional, WAV funktioniert immer)

## [0.0.5] — 2026-03-31

### Neue Features
- **BirdNET V3.0 ONNX** — Native Klassifikation ohne Python, wählbar im Analyse-Tab
- **Referenzbibliothek** — Ordnerbasierte Referenzverwaltung mit Xeno-Canto Downloads
- **Species Master Table** — 11'565 Taxa mit Namen in 23 Sprachen
- **Artensets / Regionfilter** — Artenlisten nach Region einschränken (Schweiz, Mitteleuropa, Alle)
- **Kandidatenliste** — Top 5-10 Alternativvorschläge pro Chunk, manuell übernehmbar
- **Audio On-Demand** — Referenz-Aufnahmen (MP3) direkt abspielen, Download bei Bedarf
- **Audio Batch-Download** — Alle Audio-Referenzen für ein Artenset herunterladen
- **Qualitätsfilter** — Referenzen nach Qualitätsstufe A-E filtern (Download + Anzeige getrennt)
- **Modell-Dialog** — Modelle verwalten, hinzufügen, entfernen, Typ-Erkennung
- **Rescan-Button** — Referenzen neu scannen ohne Neustart
- **Download-Skip** — Bereits heruntergeladene Referenzen werden übersprungen

### Verbesserungen
- Signal Chain in professioneller Reihenfolge
- Einstellungen öffnen sofort (async)
- Limiter erhält Spektrogramm-Dynamik korrekt
- ONNX Runtime 1.19.0 (IR v10 Support)
- Player funktioniert auf allen Windows-Systemen
- Artennamen konsequent auf Deutsch (SpeciesRegistry)
- Korrupte Referenz-PNGs werden erkannt und dezent angezeigt
- Download-Dialog zeigt Arten aus SpeciesRegistry (nicht mehr statisch 179)

### Refactoring
- Package-Rename: com.birdsono → ch.etasystems.amsel
- CompareViewModel: 2889 → 957 LOC (-67%), 8 Manager
- SQLite/Exposed komplett entfernt (rein dateibasiert)
- SLF4J-Logging statt Debug-Code
- ~21k LOC, ~75 Kotlin-Files

### Behobene Fehler
- Player-Abstürze auf bestimmten Windows-Systemen
- FilterConfig ging beim Laden/Speichern verloren
- AuditLog wuchs endlos
- Download-Duplikate (XC-IDs statt sequentieller IDs)
- Scroll in Artenliste fehlte
- Gemischte Sprachen in Artennamen

## [0.0.4] — 2025-xx-xx

Erste interne Version.
