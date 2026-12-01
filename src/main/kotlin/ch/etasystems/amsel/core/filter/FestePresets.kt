package ch.etasystems.amsel.core.filter

/**
 * Mitgelieferte Filter-Presets (Vogel-Modus). Fest: nicht loeschbar, nicht in settings.json.
 * Achtung: Ist "Bearbeitetes Material analysieren" an, gilt der Filter auch fuer den Scan.
 */
object FestePresets {

    val ALLE: List<Pair<String, FilterConfig>> = listOf(
        "Vogelstimmen (1 bis 10 kHz)" to FilterConfig(bandpass = true, bandpassLowHz = 1000f, bandpassHighHz = 10000f),
        "Tiefe Rufe, Eulen (150 Hz bis 4 kHz)" to FilterConfig(bandpass = true, bandpassLowHz = 150f, bandpassHighHz = 4000f),
        "Hohe Stimmen (4 bis 12 kHz)" to FilterConfig(bandpass = true, bandpassLowHz = 4000f, bandpassHighHz = 12000f),
        "Rauschen dämpfen (1 bis 12 kHz, Gate)" to FilterConfig(
            bandpass = true, bandpassLowHz = 1000f, bandpassHighHz = 12000f,
            spectralGating = true, spectralGatingThresholdDb = -30f, spectralGatingSoftness = 2f
        )
    )
}
