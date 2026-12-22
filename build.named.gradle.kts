import org.cyclonedx.gradle.CyclonedxDirectTask
import org.gradle.api.file.RegularFile

// From 26.x Mojang ships the jar already named, so Loom skips remapping entirely.
plugins {
    id("net.fabricmc.fabric-loom") version "1.19.7"
    id("org.cyclonedx.bom") version "3.6.1"
}

fun prop(key: String) = property(key) as String

version = "${prop("mod.version")}+${prop("deps.minecraft")}"
group = prop("mod.group")
base.archivesName = "bedbug"

repositories {
    mavenCentral()
    maven("https://maven.fabricmc.net/") { name = "Fabric" }
    maven("https://maven.terraformersmc.com/releases/") { name = "TerraformersMC" }
    maven("https://api.modrinth.com/maven") { name = "Modrinth" }
}

/**
 * Mods this one is meant to work beside, installed only for a dev run.
 *
 * Each one reaches a part of the game this mod also touches: the renderers Sodium and Iris
 * replace, the entity, explosion, piston and chest paths Lithium rewrites, the block state storage
 * Ferrite Core repacks, the living entity renderer Entity Texture Features and Entity Model
 * Features both extend, the off-thread chunk loading C2ME introduces, and the dynamic registry
 * entries Lithostitched and Terralith write from packs of their own.
 *
 * A version that has no build of one simply leaves the property empty. `-PwithoutMods=iris,sodium`
 * leaves the named ones out, which is how a run checks the mod without them. None of them is compiled
 * against, so nothing here changes what the mod jar needs.
 */
fun companionMods() = listOf("sodium", "iris", "indium", "lithium", "ferrite-core",
    "entitytexturefeatures", "entity-model-features", "c2me-fabric", "lithostitched", "terralith")
    .filter { it !in (findProperty("withoutMods") as String? ?: "").split(",") }
    .filter { it != "iris" || findProperty("irisJar") == null }
    .mapNotNull { name ->
        val version = findProperty("deps.$name") as String?
        if (version.isNullOrBlank()) null else "maven.modrinth:$name:$version"
    }

dependencies {
    // No remapping means no "mod" configurations: dependencies go on the plain classpath.
    minecraft("com.mojang:minecraft:${prop("deps.minecraft")}")
    implementation("net.fabricmc:fabric-loader:${prop("deps.fabric_loader")}")
    implementation("net.fabricmc.fabric-api:fabric-api:${prop("deps.fabric_api")}")
    // Optional at runtime: the Mod Menu entrypoint is only invoked when Mod Menu is installed.
    compileOnly("com.terraformersmc:modmenu:${prop("deps.modmenu")}")
    localRuntime("com.terraformersmc:modmenu:${prop("deps.modmenu")}")
    // Optional at runtime: Sodium reads the config entrypoint only when it is installed.
    compileOnly("maven.modrinth:sodium:${findProperty("deps.sodium_compile") ?: prop("deps.sodium")}")
    // Optional at runtime: the Bedbug Vibrant shader pack is only installed and fed when Iris is.
    (findProperty("deps.iris_compile") as String? ?: prop("deps.iris")).takeIf { it.isNotBlank() }
        ?.let { compileOnly("maven.modrinth:iris:$it") }
    companionMods().forEach { localRuntime(it) }
    // `-PirisJar=<path>` runs a local build of Iris in place of the pinned one.
    (findProperty("irisJar") as String?)?.let { localRuntime(files(it)) }
}

// The server game tests live in the main source set, because every supported version runs them.
// The client game tests drive a real client and need an API only these versions ship, so they get a
// source set of their own under `src/gametest/` that the older targets never compile.
fabricApi.configureTests {
    createSourceSet = true
    modId = "mcaddon-gametest"
    eula = true
    enableClientGameTests = true
}

apply(from = rootProject.file("gradle/mod.gradle.kts"))

// The release's software bill of materials: what the jar carries inside it, which is the libraries
// Loom nests through `include`. Minecraft, Fabric Loader and Fabric API are the player's to install.
tasks.named<CyclonedxDirectTask>("cyclonedxDirectBom") {
    includeConfigs = listOf("includeInternal")
    componentName = base.archivesName.get()
    failOnUnresolvedDependencies = true
    jsonOutput = layout.buildDirectory.file("sbom/${base.archivesName.get()}-$version.cdx.json")
    xmlOutput.convention(null as RegularFile?)
}
