import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Based on the official Cobblemon MDK (fabric-kotlin), bumped to the pack's versions.
plugins {
    id("java")
    id("dev.architectury.loom") version ("1.17-SNAPSHOT")
    id("architectury-plugin") version ("3.5-SNAPSHOT")
    kotlin("jvm") version ("2.5.0")
    // Lint: `gradlew ktlintCheck` (part of `check`/`build`); `gradlew ktlintFormat` fixes what it can. Rules: .editorconfig.
    id("org.jlleitschuh.gradle.ktlint") version ("15.0.1")
}

group = property("mod_group") as String
version = property("mod_version") as String
base.archivesName.set(property("mod_id") as String)

architectury {
    platformSetupLoomIde()
    fabric()
}

loom {
    silentMojangMappingsLicense()
    // Client-only code lives in src/client so it can never leak into server code.
    splitEnvironmentSourceSets()
}

// Test-only code. These source sets are never part of the mod jar (the jar is built from main + client only).
// - gametest: Fabric GameTest suite, run headless with `gradlew runGametest`.
// - clienttest: scripted client that builds a world, opens screens and takes screenshots (`gradlew runClientTest`).
// - packtest: a separate test-only mod for the pack test server (../pack-test), with /cbtest commands that kit out
//   players for load runs. Built as its own jar by `gradlew packtestJar`; never shipped.
// - packbot: a separate test-only client mod for scripted clients on the pack test server. `gradlew packbotJar`.
val gametest: SourceSet = sourceSets.create("gametest") {
    compileClasspath += sourceSets.main.get().compileClasspath + sourceSets.main.get().output
    runtimeClasspath += sourceSets.main.get().runtimeClasspath + sourceSets.main.get().output
}
val packtest: SourceSet = sourceSets.create("packtest") {
    compileClasspath += sourceSets.main.get().compileClasspath + sourceSets.main.get().output
    runtimeClasspath += sourceSets.main.get().runtimeClasspath + sourceSets.main.get().output
}
val packbot: SourceSet = sourceSets.create("packbot") {
    val client = sourceSets.getByName("client")
    compileClasspath += client.compileClasspath + client.output + sourceSets.main.get().output
    runtimeClasspath += client.runtimeClasspath + client.output + sourceSets.main.get().output
}
val clienttest: SourceSet = sourceSets.create("clienttest") {
    val client = sourceSets.getByName("client")
    compileClasspath += client.compileClasspath + client.output + sourceSets.main.get().output
    runtimeClasspath += client.runtimeClasspath + client.output + sourceSets.main.get().output
}

loom {
    mods {
        register("cobbleboosters") {
            sourceSet(sourceSets.main.get())
            sourceSet(sourceSets.getByName("client"))
        }
        register("cobbleboosters_gametest") {
            sourceSet(gametest)
        }
        register("cobbleboosters_clienttest") {
            sourceSet(clienttest)
        }
        register("cobbleboosters_packtest") {
            sourceSet(packtest)
        }
        register("cobbleboosters_packbot") {
            sourceSet(packbot)
        }
    }
    runs {
        create("gametest") {
            server()
            displayName.set("Game Test")
            systemProperties.put("fabric-api.gametest", "")
            systemProperties.put("fabric-api.gametest.report-file", "${layout.buildDirectory.get().asFile}/gametest/report.xml")
            runDirectory.set(file("build/gametest"))
            sourceSet.set(gametest.name)
        }
        create("clientTest") {
            client()
            displayName.set("Client Test")
            systemProperties.put("cobbleboosters.clienttest", "true")
            programArguments.addAll("--width", System.getProperty("cbtest.width", "1920"), "--height", System.getProperty("cbtest.height", "1080"))
            runDirectory.set(file("build/clienttest"))
            sourceSet.set(clienttest.name)
        }
    }
}

repositories {
    mavenCentral()
    maven("https://artefacts.cobblemon.com/releases/") {
        content { includeGroup("com.cobblemon") }
    }
    maven("https://maven.wispforest.io/releases/") {
        content { includeGroupByRegex("io\\.wispforest.*") }
    }
    maven("https://maven.ftb.dev/releases/") {
        content { includeGroup("dev.ftb.mods") }
    }
    maven("https://maven.blamejared.com/") {
        content { includeGroup("mezz.jei") }
    }
    maven("https://maven.architectury.dev/") {
        content { includeGroup("dev.architectury") }
    }
    maven("https://maven.terraformersmc.com/releases/") {
        content { includeGroup("com.terraformersmc") }
    }
}

val serverRunIcu: Configuration = configurations.create("serverRunIcu") {
    isTransitive = false
}

dependencies {
    minecraft("net.minecraft:minecraft:${property("minecraft_version")}")
    mappings(loom.officialMojangMappings())
    modImplementation("net.fabricmc:fabric-loader:${property("loader_version")}")

    modImplementation("net.fabricmc.fabric-api:fabric-api:${property("fabric_api_version")}")
    modImplementation("net.fabricmc:fabric-language-kotlin:${property("fabric_kotlin_version")}")

    modCompileOnly("com.cobblemon:mod:${property("cobblemon_version")}") { isTransitive = false }
    modImplementation("com.cobblemon:fabric:${property("cobblemon_version")}")

    // Item card battle effects talk to Cobblemon's GraalJS Showdown (bundled in Cobblemon at runtime).
    compileOnly("org.graalvm.sdk:graal-sdk:22.3.0")

    // FTB Teams (shared team collection) is optional. The mod talks to it through reflection
    // (collection/TeamLookup.kt) so the jar has no dependency on it. It is on the compile classpath only so game
    // tests can create real party teams, and in dev runs so those tests run against the real mod. Versions match
    // the pack. Nothing here ends up in the mod jar.
    // Optional: the settings screen's entry in Mod Menu.
    modCompileOnly("com.terraformersmc:modmenu:${property("modmenu_version")}") { isTransitive = false }
    modCompileOnly("dev.ftb.mods:ftb-teams-fabric:${property("ftb_teams_version")}") { isTransitive = false }
    modCompileOnly("dev.ftb.mods:ftb-library-fabric:${property("ftb_library_version")}") { isTransitive = false }
    modLocalRuntime("dev.ftb.mods:ftb-teams-fabric:${property("ftb_teams_version")}") { isTransitive = false }
    modLocalRuntime("dev.ftb.mods:ftb-library-fabric:${property("ftb_library_version")}") { isTransitive = false }
    modLocalRuntime("dev.architectury:architectury-fabric:${property("architectury_version")}") { isTransitive = false }

    // JEI is optional: the plugin (src/client/.../jei) only loads when JEI is installed. Its API jars use Mojang names
    // already, so they are a plain compile-only dependency (not remapped). Same version as the pack. JEI itself isn't
    // in the dev runs; the plugin is checked in the pack test client (../pack-test).
    compileOnly("mezz.jei:jei-1.21.1-common-api:${property("jei_version")}")
    compileOnly("mezz.jei:jei-1.21.1-fabric-api:${property("jei_version")}")

    // The binder is worn in an Accessories slot.
    modImplementation("io.wispforest:accessories-fabric:${property("accessories_version")}")

    // Cobblemon's Showdown battle engine needs these at runtime in the dev environment.
    modRuntimeOnly("org.graalvm.js:js:22.3.0")
    modRuntimeOnly("org.graalvm.sdk:graal-sdk:22.3.0")
    modRuntimeOnly("org.graalvm.regex:regex:22.3.0")
    modRuntimeOnly("org.graalvm.truffle:truffle-api:22.3.0")
    modRuntimeOnly("com.ibm.icu:icu4j:71.1")
    // icu4j gets merged with Minecraft's client-only icu4j 73.2, which Loom leaves off the server run,
    // so Showdown fails there with NoClassDefFoundError com/ibm/icu/text/DateFormat. Add it back explicitly.
    serverRunIcu("com.ibm.icu:icu4j:71.1")

    testImplementation("org.junit.jupiter:junit-jupiter-api:5.10.0")
    testRuntimeOnly("org.junit.jupiter:junit-jupiter-engine:5.10.0")
    // Gradle 9 no longer supplies the JUnit Platform launcher itself.
    testRuntimeOnly("org.junit.platform:junit-platform-launcher:1.10.0")
}

// The pack test companion mod as a production (intermediary) jar: build/libs/cobbleboosters-packtest-<version>.jar.
val packtestDevJar = tasks.register<Jar>("packtestDevJar") {
    from(packtest.output)
    archiveClassifier.set("packtest-dev")
    destinationDirectory.set(layout.buildDirectory.dir("devlibs"))
}
tasks.register<net.fabricmc.loom.task.RemapJarTask>("packtestJar") {
    inputFile.set(packtestDevJar.flatMap { it.archiveFile })
    // The mod's own classes, so inherited Minecraft methods called on them (BinderScreen.getMenu and the like) are
    // remapped too. Without this they keep their dev names and fail with NoSuchMethodError in the real game.
    classpath.from(sourceSets.main.get().output, sourceSets.getByName("client").output)
    archiveBaseName.set("cobbleboosters-packtest")
    archiveClassifier.set("")
}

val packbotDevJar = tasks.register<Jar>("packbotDevJar") {
    from(packbot.output)
    archiveClassifier.set("packbot-dev")
    destinationDirectory.set(layout.buildDirectory.dir("devlibs"))
}
tasks.register<net.fabricmc.loom.task.RemapJarTask>("packbotJar") {
    inputFile.set(packbotDevJar.flatMap { it.archiveFile })
    // The mod's own classes, so inherited Minecraft methods called on them (BinderScreen.getMenu and the like) are
    // remapped too. Without this they keep their dev names and fail with NoSuchMethodError in the real game.
    classpath.from(sourceSets.main.get().output, sourceSets.getByName("client").output)
    archiveBaseName.set("cobbleboosters-packbot")
    archiveClassifier.set("")
}

tasks {
    // The licence travels inside the jar (MPL-2.0 asks for it to go with the code).
    named<Jar>("jar") {
        from("LICENSE") { rename { "LICENSE_cobbleboosters" } }
    }

    // Forward console input so server commands can be piped in for scripted checks.
    named<JavaExec>("runServer") {
        standardInput = System.`in`
        classpath(serverRunIcu)
    }
    named<JavaExec>("runGametest") {
        classpath(serverRunIcu)
        // owo-lib asks for the EULA on the console when eula.txt is missing, which hangs an unattended run.
        doFirst {
            val dir = file("build/gametest")
            dir.mkdirs()
            dir.resolve("eula.txt").writeText("eula=true\n")
        }
    }

    test {
        useJUnitPlatform()
    }

    processResources {
        val props = mapOf(
            "version" to project.version,
            "loader_version" to project.property("loader_version"),
            "fabric_kotlin_version" to project.property("fabric_kotlin_version"),
        )
        inputs.properties(props)
        filesMatching("fabric.mod.json") {
            expand(props)
        }
    }

    java {
        withSourcesJar()
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    compileJava {
        options.release = 21
        options.encoding = "UTF-8"
    }

    // Every source set (main, client and the test sets). Keep the build warning-free: fix a warning, or suppress it
    // with a comment saying why.
    withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_21)
            allWarningsAsErrors.set(true)
        }
    }
}

ktlint {
    version.set("1.5.0")
    filter {
        exclude { it.file.path.contains("generated") }
    }
}
