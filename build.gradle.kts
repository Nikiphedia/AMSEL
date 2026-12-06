import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.compose)
    alias(libs.plugins.compose.compiler)
}

group = "ch.etasystems.amsel"
version = "0.0.16"

dependencies {
    // Compose Desktop
    implementation(compose.desktop.currentOs)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.extended)

    // Coroutines
    implementation(libs.coroutines.core)
    implementation(libs.coroutines.swing)

    // HTTP Client (Xeno-Canto API)
    implementation(libs.ktor.client.cio)
    implementation(libs.ktor.client.content.negotiation)
    implementation(libs.ktor.serialization.json)
    implementation(libs.ktor.client.logging)

    // DSP
    implementation(libs.jtransforms)

    // Audio Decode (MP3 + FLAC + AAC/M4A)
    implementation(libs.jflac)
    implementation(libs.mp3spi)
    implementation(libs.jcodec)

    // ONNX Runtime: Vorgabe mit CUDA-Provider (GPU-Option in den Einstellungen, sonst CPU).
    // Schlanker Build ohne GPU (ca. 360 MB kleiner): gradlew packageMsi -PnurCpu=true
    if (findProperty("nurCpu") == "true") implementation(libs.onnxruntime) else implementation(libs.onnxruntime.gpu)

    // PDF-Export (U4)
    implementation(libs.pdfbox)

    // Logging
    implementation(libs.slf4j.simple)

    // Tests (nur Testklassenpfad, nicht im Installer)
    testImplementation(kotlin("test"))
}

tasks.test {
    useJUnitPlatform()
}

// Versionsnummer als Ressource (AppVersion liest sie): nur hier und bei packageVersion pflegen
val versionsRessource = tasks.register("versionsRessource") {
    val ziel = layout.buildDirectory.dir("generated/version")
    val v = project.version.toString()
    inputs.property("version", v)
    outputs.dir(ziel)
    doLast {
        val datei = ziel.get().file("amsel-version.txt").asFile
        datei.parentFile.mkdirs()
        datei.writeText(v)
    }
}
sourceSets["main"].resources.srcDir(versionsRessource)

// Bedienungsanleitung und Changelog ins Programm (Hilfe-Menue, auch ohne Internet): Quelle bleibt im Repository
val hilfeRessourcen = tasks.register<Copy>("hilfeRessourcen") {
    from("Bedienungsanleitung.md", "CHANGELOG.md")
    into(layout.buildDirectory.dir("generated/hilfe/hilfe"))
}
sourceSets["main"].resources.srcDir(layout.buildDirectory.dir("generated/hilfe"))
tasks.named("processResources") { dependsOn(hilfeRessourcen) }

// Messlauf fuer Import, Scan und Suche: gradlew benchmark --args="<langdatei> [<kurz-ordner>]"
tasks.register<JavaExec>("benchmark") {
    group = "verification"
    description = "Misst Dekodierung, Uebersicht, BirdNET-Scan und Aehnlichkeitssuche an einer Audiodatei"
    // Anderer Messlauf im selben Klassenpfad: -PbenchMain=<Klasse>, z.B. ch.etasystems.amsel.benchmark.ResampleMessungKt
    mainClass.set((findProperty("benchMain") as String?) ?: "ch.etasystems.amsel.benchmark.BenchmarkKt")
    classpath = sourceSets["test"].runtimeClasspath
    // Optional: Heap begrenzen, z.B. -PbenchHeap=256m (zeigt, ob der Import mit wenig Speicher auskommt)
    (findProperty("benchHeap") as String?)?.let { maxHeapSize = it }
}

compose.desktop {
    application {
        mainClass = "ch.etasystems.amsel.MainKt"

        nativeDistributions {
            targetFormats(TargetFormat.Msi, TargetFormat.Exe)
            packageName = "AMSEL"
            packageVersion = project.version.toString()
            description = "Sonogramm-Vergleichstool für Vögel und Fledermäuse"
            vendor = "ETA Systems"
            // Vorschlag von "gradlew suggestRuntimeModules": JLargeArrays und Coroutines nutzen
            // jdk.unsupported, Ktor java.management. Ohne Angabe fehlen sie in der mitgelieferten Laufzeit.
            modules("java.instrument", "java.management", "jdk.unsupported")

            windows {
                menuGroup = "AMSEL"
                upgradeUuid = "a1b2c3d4-e5f6-7890-abcd-ef1234567890"
            }
        }
    }
}

// Zwei Fassungen fuers Release: Vorgabe mit GPU-Paket von ONNX Runtime, -PnurCpu=true ohne (ca. 360 MB kleiner).
// packageMsi legt die MSI zusaetzlich unter build/release ab, die CPU-Fassung mit "-cpu" im Namen, damit der
// zweite Lauf die erste nicht ueberschreibt. Ablauf: "clean packageMsi", danach "packageMsi -PnurCpu=true" (ohne clean).
val nurCpuFassung = findProperty("nurCpu") == "true"
tasks.matching { it.name == "packageMsi" }.configureEach {
    val v = project.version.toString()
    val msiOrdner = layout.buildDirectory.dir("compose/binaries/main/msi")
    val releaseOrdner = layout.buildDirectory.dir("release")
    doLast {
        val msi = msiOrdner.get().file("AMSEL-$v.msi").asFile
        val name = if (nurCpuFassung) "AMSEL-$v-cpu.msi" else "AMSEL-$v.msi"
        msi.copyTo(releaseOrdner.get().file(name).asFile, overwrite = true)
    }
}
