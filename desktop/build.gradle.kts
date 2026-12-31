import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    // The same Kotlin as the Android app: they share source files.
    kotlin("jvm") version "2.4.21"
    kotlin("plugin.compose") version "2.4.21"
    kotlin("plugin.serialization") version "2.4.21"
    id("org.jetbrains.compose") version "1.13.0"
}

// The map engine is reached through Java's own bridge to native code, which older ones do not have.
val java = 25
kotlin {
    jvmToolchain(java)
    // The clipboard of the shared pages is still marked as new on the desktop.
    compilerOptions { optIn.add("androidx.compose.ui.ExperimentalComposeUiApi") }
}

val shared: String = providers.gradleProperty("hejje.shared").getOrElse("../app/src/main/java")

/** The words, font and pictures of the Android app, and their numbers (`R`), as its build would make them. */
val phoneRes = file("../app/src/main/res")
val words = tasks.register("phoneWords") {
    val res = phoneRes
    val out = layout.buildDirectory.dir("generated/r")
    inputs.files(res.resolve("values/strings.xml"), res.resolve("values/brand.xml"))
    inputs.files(fileTree(res) { include("font/*", "drawable/*", "drawable-nodpi/*") }).withPathSensitivity(PathSensitivity.NAME_ONLY)
    outputs.dir(out)
    doLast {
        val names = LinkedHashMap<String, List<String>>()
        fun inXml(tag: String) = listOf("strings.xml", "brand.xml").flatMap { f -> Regex("<$tag name=\"(\\w+)\"").findAll(res.resolve("values/$f").readText()).map { it.groupValues[1] } }
        fun files(vararg dirs: String) = dirs.flatMap { res.resolve(it).list().orEmpty().toList() }.map { it.substringBefore('.') }.distinct().sorted()
        names["string"] = inXml("string"); names["plurals"] = inXml("plurals"); names["array"] = inXml("string-array"); names["font"] = files("font"); names["drawable"] = files("drawable", "drawable-nodpi")
        var n = 0
        val text = StringBuilder("package com.canis.hejje\n\nobject R {\n")
        for ((kind, all) in names) { text.append("    object $kind {\n"); for (name in all) text.append("        const val `$name` = ${n++}\n"); text.append("    }\n") }
        text.append("    val NAMES: List<String> = R::class.java.getResourceAsStream(\"/names.txt\")!!.reader().readLines()\n}\n")
        val dir = out.get().asFile
        dir.resolve("kotlin/com/canis/hejje").apply { mkdirs() }.resolve("R.kt").writeText(text.toString())
        dir.resolve("resources").apply { mkdirs() }.resolve("names.txt").writeText(names.values.flatten().joinToString("\n"))
    }
}
val phoneFiles = tasks.register<Copy>("phoneFiles") {
    from(phoneRes) { include("values/strings.xml", "values/brand.xml", "font/*", "drawable/ic_footsteps.xml", "drawable/ic_database.xml", "drawable-nodpi/*") }
    // The letters of the names on its maps, the borders of the tiger reserves and landscapes, and what fault codes mean.
    from("../app/src/main/assets") { include("glyphs/**", "reserves.json", "landscapes.json", "codes.txt") }
    into(layout.buildDirectory.dir("generated/phone"))
}

sourceSets.main {
    resources.srcDir(words.map { it.outputs.files.singleFile.resolve("resources") })
    resources.srcDir(phoneFiles)
    kotlin.srcDir(words.map { it.outputs.files.singleFile.resolve("kotlin") })
    kotlin.srcDir(shared)
    // From the Android app only what knows nothing of Android: the sync rules, the drives, the engine's figures.
    kotlin.include(
        "com/canis/hejje/desktop/**",
        "com/canis/hejje/sync/**",
        "com/canis/hejje/domain/**",
        "com/canis/hejje/data/GithubApi.kt",
        "com/canis/hejje/data/db/Entities.kt",
        "com/canis/hejje/engine/EngineMood.kt", "com/canis/hejje/engine/EngineDiary.kt", "com/canis/hejje/engine/EngineVoice.kt",
        "com/canis/hejje/data/AnalyseDb.kt", "com/canis/hejje/data/LandTiles.kt", "com/canis/hejje/data/SimilarDrives.kt", "com/canis/hejje/data/RouteBook.kt", "com/canis/hejje/data/Ways.kt", "com/canis/hejje/data/SegmentBook.kt", "com/canis/hejje/data/NewFaults.kt", "com/canis/hejje/data/RoadTiles.kt", "com/canis/hejje/data/WildlifeRecords.kt", "com/canis/hejje/data/Weather.kt",
        "com/canis/hejje/data/Codec.kt", "com/canis/hejje/data/ExtraForm.kt", "com/canis/hejje/data/SettingsData.kt", "com/canis/hejje/data/PlaceMapping.kt", "com/canis/hejje/data/MomentMapping.kt", "com/canis/hejje/data/RouteMapping.kt",
        "com/canis/hejje/obd/ObdTrack.kt", "com/canis/hejje/obd/ObdRows.kt", "com/canis/hejje/obd/ObdCalibration.kt", "com/canis/hejje/obd/FuelScale.kt",
        "com/canis/hejje/obd/IntakeTrend.kt", "com/canis/hejje/obd/EngineLimits.kt", "com/canis/hejje/obd/ObdPoller.kt", "com/canis/hejje/obd/Elm.kt", "com/canis/hejje/obd/ElmSession.kt",
        "com/canis/hejje/obd/ObdHandshake.kt", "com/canis/hejje/obd/ObdAdapters.kt",
        // Its screens as they are, over the stand-ins for Android in `desktop/standin`.
        *listOf(
            "Formatters", "ObdFormat", "theme/Theme", "theme/Wordmark",
            "components/Icons", "components/PullSheet", "components/InfoTitle", "components/WaveLine", "components/Field", "components/Dialogs", "components/Charts", "components/VehicleUi", "components/VehicleChooser", "components/Common", "components/Controls", "components/Shaped", "components/Graph", "components/MomentIcons", "components/SheetPage", "components/AnimalIcons",
            "trips/TripCard", "map/MapControls", "map/MapRoute", "map/MapStyle", "map/MapGround", "map/TripMap", "map/DriveMap", "map/WildMarks", "map/Flags", "detail/ChartSeries", "detail/TripSections", "detail/TripTimeline", "detail/HardEventsChart", "detail/ObdDetail", "detail/GroundSections", "detail/UsualSection", "detail/WildlifeSection", "detail/SightingScreen",
            "insights/InsightsScreen", "routes/RoutesViewModel", "routes/RoutesScreen", "routes/RouteScreen", "routes/MarkRoute", "insights/RoadsScreen", "settings/SettingsParts", "settings/ZonesScreen", "stretch/SegmentNames", "stretch/StretchMap", "stretch/DriveTimes", "stretch/StretchScreen", "stretch/StretchViewModel", "stretch/SectionScreen", "engine/EngineRest", "analyse/AskScreen", "analyse/Answer", "analyse/AnalyseCharts", "analyse/AnalyseTable", "analyse/AnalyseViewModel", "analyse/EngineTalk", "analyse/PinnedScreen",
            "analyse/ResultMap", "analyse/SchemaSheet", "analyse/Sheets", "analyse/SpotScreen", "analyse/SqlEditor",
        ).map { "com/canis/hejje/ui/$it.kt" }.toTypedArray(),
        "com/canis/hejje/R.kt",
    )
}

// The tests share the app's pretend GitHub and its made-up drives; a few names of Android it needs are in `src/test`.
sourceSets.test {
    kotlin.srcDir("../app/src/test/java")
    kotlin.include("com/canis/hejje/desktop/**", "android/util/Base64.kt", "com/canis/hejje/data/BlobSha.kt", "com/canis/hejje/data/FakeGithub.kt", "com/canis/hejje/domain/DriveSim.kt", "com/canis/hejje/domain/Synthetic.kt")
}

dependencies {
    // Only the words that describe the Android app's tables; no database code comes with it.
    implementation("androidx.room:room-common-jvm:2.8.5")
    implementation("androidx.annotation:annotation-jvm:1.9.1")
    implementation(compose.desktop.linux_x64)
    implementation("org.jetbrains.compose.material3:material3:1.13.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.11.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // The engine that draws the phone's maps, for this computer.
    implementation("org.maplibre.nativeffi:maplibre-native-ffi-jvm:0.202612.5")
    runtimeOnly("org.maplibre.nativeffi:maplibre-native-ffi-runtime-jvm:0.202612.5")
    runtimeOnly("org.maplibre.nativeffi:maplibre-native-ffi-runtime-jvm:0.202612.5:natives-linux-x64")
    implementation("org.xerial:sqlite-jdbc:3.55.0.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation(compose.desktop.uiTestJUnit4)
}

compose.desktop {
    application {
        mainClass = "com.canis.hejje.desktop.MainKt"
        jvmArgs("--enable-native-access=ALL-UNNAMED")
        // The system's Java often comes without jpackage; Temurin has it.
        fun home(from: JvmVendorSpec?) = javaToolchains.launcherFor { languageVersion = JavaLanguageVersion.of(java); if (from != null) vendor = from }.get().metadata.installationPath.asFile.path
        javaHome = runCatching { home(JvmVendorSpec.ADOPTIUM) }.getOrElse { home(null) }
        nativeDistributions {
            targetFormats(TargetFormat.Rpm)
            packageName = "hejje-desktop"
            packageVersion = "1.0.0"
            description = "Your drives from Hejje, on the desktop"
            licenseFile.set(file("../LICENSE"))
            modules("java.sql", "java.naming", "jdk.crypto.ec")
            linux { menuGroup = "Utility"; iconFile.set(file("icon.png")) }
        }
    }
}

tasks.test {
    maxHeapSize = "1g"
    maxParallelForks = 3
    jvmArgs("--enable-native-access=ALL-UNNAMED")
    systemProperty("hejje.still", "true")
    // Not the caches of the app you use.
    environment("XDG_CACHE_HOME", layout.buildDirectory.dir("cache").get().asFile.path)
    System.getProperties().filter { it.key.toString().startsWith("hejje.") }.forEach { (k, v) -> systemProperty(k.toString(), v) }
    testLogging { showStandardStreams = true }
}

/** The app with made-up drives and a pretend GitHub: nothing of yours is read or sent. */
tasks.register<JavaExec>("demo") {
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass = "com.canis.hejje.desktop.DemoKt"
    jvmArgs("--enable-native-access=ALL-UNNAMED")
    environment("XDG_CACHE_HOME", layout.buildDirectory.dir("cache").get().asFile.path)
    javaLauncher = javaToolchains.launcherFor { languageVersion = JavaLanguageVersion.of(java) }
}
