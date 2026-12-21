import org.gradle.api.attributes.java.TargetJvmVersion
import proguard.gradle.ProGuardTask

// Companion updater plugin: a standalone Paper/Spigot plugin that runs
// PluginPulse checks/staging on behalf of other installed plugins listed in its
// config.yml. Shades and relocates pluginpulse-core so it ships as one drop-in jar,
// the same jar for every supported Minecraft version (1.20.5 to 26.4.1).
buildscript {
    repositories {
        mavenCentral()
    }
    dependencies {
        // 7.9.1+ reads Java 25 class files.
        classpath("com.guardsquare:proguard-gradle:7.10.0")
    }
}

plugins {
    id("com.gradleup.shadow") version "9.6.1"
}

repositories {
    // Only for the Spigot API ProGuard reads; it may serve nothing else.
    maven("https://hub.spigotmc.org/nexus/content/repositories/snapshots/") {
        content { includeGroup("org.spigotmc") }
    }
}

dependencies {
    implementation(project(":pluginpulse-core"))
    // Bundled so the companion can offer no-restart installs (hot-reload: true)
    // for the plugins it manages. Relocated with core under ppcompanion.pulse.
    implementation(project(":pluginpulse-hotreload"))
}

// The setup tour's Dialog screens need Paper 1.21.7 or newer, so they compile on
// their own against that API (or the -PcheckApi one) and are only created, by
// name, on a server that has the Dialog API. Everything else stays on 1.21.1.
val checkApi = findProperty("checkApi") as String?
val dialogApi = if (checkApi != null && !checkApi.startsWith("1.")) checkApi else "1.21.7-R0.1-SNAPSHOT"
val dialog: SourceSet = sourceSets.create("dialog") {
    compileClasspath += sourceSets.main.get().output
}
dependencies {
    "dialogCompileOnly"("io.papermc.paper:paper-api:$dialogApi")
    "dialogCompileOnly"(project(":pluginpulse-core"))
}
if (dialogApi != "1.21.7-R0.1-SNAPSHOT") {
    configurations.named("dialogCompileClasspath") {
        attributes { attribute(TargetJvmVersion.TARGET_JVM_VERSION_ATTRIBUTE, 25) }
    }
}

// Its own root package is io.github.darkstarworks.ppcompanion, so relocating the
// core's io.github.darkstarworks.pluginpulse.* under it can't clobber our own
// classes (no shared prefix).
val relocated = "io.github.darkstarworks.ppcompanion.pulse"

// The unshaded jar stays out of build/libs, where the shipped jar goes.
tasks.jar {
    destinationDirectory.set(layout.buildDirectory.dir("plain"))
}

// The full jar before ProGuard; only an input for proguardJar.
tasks.shadowJar {
    archiveClassifier.set("full")
    destinationDirectory.set(layout.buildDirectory.dir("shadow"))
    from(rootProject.file("SOURCE-AVAILABLE.txt"))
    from(dialog.output)
    relocate("io.github.darkstarworks.pluginpulse", relocated)
    exclude("META-INF/maven/**", "META-INF/versions/**", "module-info.class")
}

// Spigot's API is read before Paper's, so the stack frames ProGuard works out name
// Bukkit types as Spigot has them. Otherwise one can name a Paper-only type and
// Spigot refuses to load that class.
val proguardSpigot: Configuration = configurations.create("proguardSpigot")
val proguardPaper: Configuration = configurations.create("proguardPaper")
// Only for the Dialog classes the setup screens use; read after 1.21.1.
val proguardDialog: Configuration = configurations.create("proguardDialog")

dependencies {
    proguardSpigot("org.spigotmc:spigot-api:1.21.11-R0.1-SNAPSHOT") { isTransitive = false }
    proguardPaper("io.papermc.paper:paper-api:1.21.1-R0.1-SNAPSHOT")
    proguardDialog("io.papermc.paper:paper-api:1.21.7-R0.1-SNAPSHOT") { isTransitive = false }
}

val shippedJar = layout.buildDirectory.file("libs/${project.name}-$version.jar")

val proguardJar = tasks.register<ProGuardTask>("proguardJar") {
    dependsOn(tasks.shadowJar)
    injars(tasks.shadowJar.flatMap { it.archiveFile })
    outjars(shippedJar)
    configuration(file("proguard-rules.pro"))

    // JDK 21's modules: the oldest Java the jar runs on.
    val jmods = javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(21)) }
        .map { it.metadata.installationPath.dir("jmods") }
    listOf("java.base", "java.logging", "java.net.http")
        .forEach { m -> libraryjars(jmods.map { it.file("$m.jmod") }) }
    libraryjars(proguardSpigot)
    libraryjars(proguardPaper)
    libraryjars(proguardDialog)
}

tasks.assemble {
    dependsOn(proguardJar)
}

// api-version is the oldest line the jar runs on; newer servers load it as is.
tasks.processResources {
    val props = mapOf("version" to version)
    inputs.properties(props)
    filesMatching("plugin.yml") {
        expand(props)
    }
}
