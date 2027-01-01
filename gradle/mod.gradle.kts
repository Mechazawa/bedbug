import java.lang.management.ManagementFactory
import java.util.Properties
import java.security.MessageDigest

// Shared by both Loom variants. Written against the untyped API because an applied script has no
// type-safe accessors for extensions the applying script declared.
fun prop(key: String) = project.property(key) as String

val java = project.extensions.getByType(JavaPluginExtension::class.java)
java.toolchain.languageVersion.set(JavaLanguageVersion.of(prop("deps.java").toInt()))

/**
 * GraalJS runs the behaviour packs' scripts, and it ships nested in the jar because a player cannot
 * be asked to install a JavaScript engine.
 *
 * The artifacts are listed rather than resolved through the `js-community` aggregator POM, because
 * Loom nests declared dependencies and not transitive ones. Same version for all of them.
 *
 * `profiler-tool` is the CPU sampler `/script profiler` records with, and it needs the shadowed
 * JSON library. The debugger `/script debugger` drives is part of `truffle-api`.
 */
val graalArtifacts = listOf(
    "org.graalvm.polyglot:polyglot",
    "org.graalvm.js:js-language",
    "org.graalvm.regex:regex",
    "org.graalvm.sdk:collections",
    "org.graalvm.sdk:jniutils",
    "org.graalvm.sdk:nativeimage",
    "org.graalvm.sdk:word",
    "org.graalvm.shadowed:icu4j",
    "org.graalvm.shadowed:json",
    "org.graalvm.shadowed:xz",
    "org.graalvm.tools:profiler-tool",
    "org.graalvm.truffle:truffle-api",
    "org.graalvm.truffle:truffle-compiler",
    "org.graalvm.truffle:truffle-runtime",
)

graalArtifacts.forEach { artifact ->
    project.dependencies.add("implementation", "$artifact:${prop("deps.graaljs")}")
    project.dependencies.add("include", "$artifact:${prop("deps.graaljs")}")
}

// The Mod Menu and Sodium entrypoints are written for 26 and later; Sodium has no config API before that.
val settingsIntegrations = prop("deps.minecraft").startsWith("26")

/**
 * The add-ons the jar carries, `pack.BundledAddons` installs on a player's first start: the Bedbug
 * Showcase and the Vibrant Visuals Tour, with an index naming them. Both builders write the same bytes
 * for the same sources, so a jar changes an installed copy only when its content changed.
 */
val bundleAddons = project.tasks.register("bundleAddons") {
    val tools = rootProject.layout.projectDirectory.dir("tools")
    val builders = mapOf(
        "bedbug-showcase.mcaddon" to tools.file("showcase/build.py").asFile,
        "bedbug-vibrant-visuals-tour.mcaddon" to tools.file("vvtour/build.py").asFile,
    )
    listOf("showcase", "vvtour", "testpack").forEach { directory ->
        inputs.files(project.fileTree(tools.dir(directory)) { exclude("**/__pycache__/**") })
    }
    val output = project.layout.buildDirectory.dir("generated/bundled")
    outputs.dir(output)
    doLast {
        val target = output.get().asFile.resolve("mcaddon/bundled")
        project.delete(target)
        target.mkdirs()
        builders.forEach { (file, builder) ->
            val process = ProcessBuilder("python3", builder.absolutePath, "--out", File(target, file).absolutePath)
                .redirectErrorStream(true)
                .start()
            val log = process.inputStream.bufferedReader().readText()
            if (process.waitFor() != 0) throw GradleException("$file would not build: $log")
        }
        File(target, "index.txt").writeText(builders.keys.joinToString("\n", postfix = "\n"))
    }
}

project.tasks.named<ProcessResources>("processResources") {
    from(bundleAddons)
    val tokens = mapOf(
        "version" to project.version.toString(),
        "mod_id" to prop("mod.id"),
        "mod_name" to prop("mod.name"),
        "mod_description" to prop("mod.description"),
        "mc_range" to prop("deps.mc_range"),
        "fabric_loader" to prop("deps.fabric_loader"),
        "java" to prop("deps.java"),
        "settings_entrypoints" to if (settingsIntegrations) {
            "\n    \"modmenu\": [\"at.ioexception.mcaddon.client.integration.ModMenuIntegration\"]," +
                "\n    \"sodium:config_api_user\": [\"at.ioexception.mcaddon.client.integration.SodiumIntegration\"],"
        } else "",
    )
    inputs.properties(tokens)
    filesMatching("fabric.mod.json") { expand(tokens) }
}

project.tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release.set(prop("deps.java").toInt())
    // A new Minecraft version breaks far more than javac's default of 100 lines at once.
    options.compilerArgs.addAll(listOf("-Xmaxerrs", "5000"))
    // Every warning fails the build on the 26.x targets; 1.20.1 and 1.21.1 compile with javac's defaults.
    // Excluded: `deprecation` and `removal`, because Mojang marks internal and game test methods
    // (builtInRegistryHolder, hasChunkAt, makeMockServerPlayerInLevel) deprecated with no replacement
    // on every supported version, and `classfile`, which reports annotations Gson's jar names from a
    // library missing on the classpath.
    if (!project.name.startsWith("1.")) {
        options.compilerArgs.addAll(listOf("-Xlint:all,-deprecation,-removal,-classfile", "-Werror"))
    }
}

// Lint only, and no auto-formatter anywhere: Stonecutter rewrites src/main/java in place for the
// active version, so anything that rewrote source would depend on which version that happened to be.
project.plugins.apply("checkstyle")
project.extensions.getByType(CheckstyleExtension::class.java).apply {
    toolVersion = "10.21.4"
    configDirectory.set(rootProject.layout.projectDirectory.dir("config/checkstyle"))
    isIgnoreFailures = false
    maxWarnings = 0
}

/**
 * Only the checked-out form is linted.
 *
 * Every version shares one source tree and Stonecutter rewrites it per version, so the same file
 * reads differently in each. Linting all of them reports an import the 26.x branch needs as unused
 * in the 1.20.1 form, and back again. The form on disk is the one a person reads and the one git
 * stores; the rest are generated, and generated text does not need a style opinion.
 */
val stonecutter = project.extensions.getByName("stonecutter")
val active = stonecutter.javaClass.getMethod("getActive").invoke(stonecutter)
val activeName = active.javaClass.getMethod("getProject").invoke(active) as String

project.tasks.named("checkstyleMain") {
    onlyIf { project.name == activeName }
}

/**
 * Unit tests, run for the checked-out version only, for the same reason linting is.
 *
 * What they cover is everything that is a function of its input rather than of a running game: the
 * Molang evaluator, the readers for Targa and Ogg, pack discovery and ordering, the command
 * translation, and the channel arithmetic of a texture set. Anything needing a world belongs in the
 * game tests instead.
 */
project.dependencies.add("testImplementation", "org.junit.jupiter:junit-jupiter:5.11.4")
project.dependencies.add("testRuntimeOnly", "org.junit.platform:junit-platform-launcher")

project.tasks.named<Test>("test") {
    useJUnitPlatform()
    onlyIf { project.name == activeName }
    testLogging { events("failed") }
    // ArchivesTest unpacks past Archives.MAX_UNPACKED into a @TempDir; on a tmpfs /tmp shared with
    // other jobs that hits the user's quota, so the tests' temp files live on the build disk.
    val testTemp = project.layout.buildDirectory.dir("tmp/test-temp").get().asFile
    systemProperty("java.io.tmpdir", testTemp.absolutePath)
    doFirst { testTemp.mkdirs() }
}

project.tasks.named<Checkstyle>("checkstyleTest") {
    onlyIf { project.name == activeName }
}

// Compiling them for the other versions too would report the same source as broken under whichever
// form Stonecutter did not write, which is what gating every other step on the active version avoids.
project.tasks.named<JavaCompile>("compileTestJava") {
    onlyIf { project.name == activeName }
}

/**
 * Runs Bedrock item and block ids through the mod's own mapping, for `tools/census/ids.py`.
 *
 * The mapping asks the registry which spellings a version has, so it runs on the unit tests'
 * classpath, which can bootstrap one without a game. `-PidsIn` and `-PidsOut` name the two files.
 */
project.tasks.register<JavaExec>("idCensus") {
    group = "verification"
    description = "Answer the id census's Bedrock ids with this mod's Java ones."
    onlyIf { project.name == activeName }
    dependsOn("testClasses")

    val sourceSets = project.extensions.getByType(SourceSetContainer::class.java)
    classpath = sourceSets.getByName("test").runtimeClasspath
    mainClass.set("at.ioexception.mcaddon.convert.IdCensus")
    args(project.findProperty("idsIn")?.toString() ?: "", project.findProperty("idsOut")?.toString() ?: "")
}

/**
 * The game tests, run for every version.
 *
 * `fabricApi.configureTests` hangs these off `check`, so a failing one fails the build. They start a
 * headless server and run against a real world, which is the half a unit test cannot reach: the
 * commands, the entity events and the tick that has to survive a script throwing.
 *
 * Unlike the linting and the unit tests, these are not gated on the checked-out version. They live in
 * `src/main/java`, which Stonecutter rewrites per version, so each one runs against the game it was
 * written for. A call that exists on only some versions is exactly what they are here to catch.
 */

/**
 * Puts the synthetic add-on where the game tests will find it.
 *
 * Without a pack the tests can only assert what holds with no add-on loaded, which leaves the whole
 * of the conversion untested in a running world. The pack is this repository's own, built from
 * `tools/testpack`, so nothing anybody else authored is copied anywhere.
 */
fun installTestPackInto(name: String, runDirectory: String, withSecond: Boolean, dropped: String? = null) =
    project.tasks.register(name) {
    group = "verification"
    description = "Build the synthetic add-on into $runDirectory."

    val generator = rootProject.layout.projectDirectory.file("tools/testpack/build.py").asFile
    val secondGenerator = rootProject.layout.projectDirectory.file("tools/testpack/build_second.py").asFile
    val addons = project.layout.buildDirectory.dir("$runDirectory/addons")
    inputs.dir(rootProject.layout.projectDirectory.dir("tools/testpack"))
    outputs.dir(addons)
    val droppedDirectory = dropped?.let { project.layout.buildDirectory.dir("$runDirectory/$it") }
    droppedDirectory?.let { outputs.dir(it) }

    // `-Paddons=<directory>` adds every `.mcaddon` in it beside the synthetic one, so the same tests
    // can be run against a real pack that may not be committed here.
    val extra = (project.findProperty("addons") as String?)?.let { File(it) }
    if (extra != null) inputs.dir(extra)

    doLast {
        val target = addons.get().asFile
        target.mkdirs()
        target.listFiles { file -> file.name != "test-addon.mcaddon" && file.name != "second-addon.mcaddon" }
            ?.forEach { it.delete() }
        extra?.listFiles { file -> file.name.endsWith(".mcaddon") }?.forEach { it.copyTo(File(target, it.name)) }

        // The server game tests load a second add-on beside the test pack, which is how a gap is
        // checked against the add-on that asked for it.
        val builders = mapOf("test-addon.mcaddon" to generator) +
            (if (withSecond) mapOf("second-addon.mcaddon" to secondGenerator) else mapOf())
        builders.forEach { (file, builder) ->
            val archive = File(target, file)
            val process = ProcessBuilder("python3", builder.absolutePath, "--out", archive.absolutePath)
                .redirectErrorStream(true)
                .start()
            val output = process.inputStream.bufferedReader().readText()
            if (process.waitFor() != 0) throw GradleException("The test pack would not build: $output")
        }

        // The second add-on also goes beside `addons/` uninstalled, for a test to drop onto the window,
        // and `addons/` holds a web page saved as an add-on and a Bedrock world, which it names as files
        // that could not be loaded.
        droppedDirectory?.let { directory ->
            File(target, "Broken Download.mcaddon").writeText("<html><body>Not found</body></html>")
            File(target, "World.mcworld").writeText("A Bedrock world.")
            val archive = File(directory.get().asFile.apply { mkdirs() }, "second-addon.mcaddon")
            val process = ProcessBuilder("python3", secondGenerator.absolutePath, "--out", archive.absolutePath)
                .redirectErrorStream(true)
                .start()
            val output = process.inputStream.bufferedReader().readText()
            if (process.waitFor() != 0) throw GradleException("The second test pack would not build: $output")
        }
    }
}

val installTestPack = installTestPackInto("installTestPack", "run/gameTest", true)
val installClientTestPack = installTestPackInto("installClientTestPack", "run/clientGameTest", false, "addons-dropped")

// Each run places its tests somewhere new, so a world kept between runs only ever grows.
project.tasks.named("runGameTest") {
    dependsOn(installTestPack)
    // How long `ServerHangWatchdog` lets the game test server go without a tick, or without a test
    // finishing, before it writes a thread dump and ends the run.
    (this as JavaExec).systemProperty("mcaddon.serverHangMinutes",
        project.findProperty("serverHangMinutes")?.toString() ?: "3")
    val world = project.layout.buildDirectory.dir("run/gameTest/world")
    doFirst { project.delete(world) }
}

/**
 * The client game tests, run for every version that ships the API they are written against.
 *
 * Each one opens a window and drives a real client through a world, which is what reaches a screen,
 * a model and a key press. Only the 26.x targets have the API, and both of them run the tests, because
 * a spelling that differs between the two is exactly what a test on one version alone would miss.
 */
/**
 * The add-on the client game tests' server hands out without having loaded it, built from
 * `tools/testpack/served`. The server and the client share one process and one `addons/`, so this is
 * how a client joining it can lack an add-on the server has. Beside `addons-served` go the two
 * variants a test points the property at to serve another set: `addons-reshaped` and `addons-other`.
 */
val installServedPack = project.tasks.register("installServedPack") {
    group = "verification"
    description = "Build the add-ons the client game tests' server hands out into run/clientGameTest/addons-*."

    val generator = rootProject.layout.projectDirectory.file("tools/testpack/build_served.py").asFile
    val run = project.layout.buildDirectory.dir("run/clientGameTest")
    val variants = mapOf("addons-served" to null, "addons-reshaped" to "reshaped", "addons-other" to "other")
    inputs.dir(rootProject.layout.projectDirectory.dir("tools/testpack"))
    variants.keys.forEach { directory -> outputs.dir(run.map { it.dir(directory) }) }

    doLast {
        variants.forEach { (directory, variant) ->
            val target = File(run.get().asFile, directory)
            target.mkdirs()
            val archive = File(target, "served-addon.mcaddon")
            val command = listOf("python3", generator.absolutePath, "--out", archive.absolutePath) +
                (variant?.let { listOf("--variant", it) } ?: listOf())
            val process = ProcessBuilder(command).redirectErrorStream(true).start()
            val output = process.inputStream.bufferedReader().readText()
            if (process.waitFor() != 0) throw GradleException("The served pack would not build: $output")
        }
    }
}

// Fabric empties the client test run directory before a run, so the packs go in after it has.
listOf(installClientTestPack, installServedPack).forEach { install ->
    install.configure { mustRunAfter(project.tasks.matching { it.name == "deleteGameTestRunDir" }) }
}

/** `-PclientTests=<A>,<B>` runs only the client game test classes it names. */
val chosenClientTests = project.findProperty("clientTests")?.toString()?.split(',')?.map { it.trim() }?.toSet()

/**
 * The client game test classes shared out between `count` clients: longest first, each to the client
 * with the fewest seconds so far, by the seconds `gradle/client-game-test-seconds.properties` gives
 * a class. A class it does not list counts as the average of those it does. Each share keeps the
 * order of the entry point list, because the runner filters that list.
 */
fun clientTestShares(count: Int): List<List<String>> {
    val manifest = groovy.json.JsonSlurper()
        .parse(rootProject.file("src/gametest/resources/fabric.mod.json")) as Map<*, *>
    val classes = ((manifest["entrypoints"] as Map<*, *>)["fabric-client-gametest"] as List<*>)
        .map { it.toString().substringAfterLast('.') }
        .filter { name -> chosenClientTests?.contains(name) ?: true }
    val seconds = Properties()
    rootProject.file("gradle/client-game-test-seconds.properties").reader().use { seconds.load(it) }
    val known = classes.mapNotNull { seconds.getProperty(it)?.toDouble() }
    val fallback = if (known.isEmpty()) 1.0 else known.average()
    val weight = { name: String -> seconds.getProperty(name)?.toDouble() ?: fallback }
    val totals = DoubleArray(count)
    val shareOf = classes.sortedWith(compareByDescending(weight).thenBy { it }).associateWith { name ->
        totals.indices.minBy { totals[it] }.also { totals[it] += weight(name) }
    }
    return List(count) { shard -> classes.filter { shareOf[it] == shard } }
}

/**
 * The client game tests run as several clients at once, each in a run directory of its own,
 * `run/clientGameTest-<k>`, copied from `run/clientGameTest` once the packs and the settings below
 * are in it, and each writing its output to `output.log` there. Loom's own launch is replaced by
 * this: the command line is read off the task, so each client starts the way Loom would start it.
 * `-PclientShards=<n>` sets how many clients (two by default, one for a single client) and
 * `-PclientShard=<k>/<n>` runs the k-th of n alone.
 *
 * Every checkout on a machine draws its clients in windows of their own, and past about four at once
 * the desktop starves them until the server's watchdog ends a run. With `cpu-lock` installed, each
 * client first waits for one of the slots of its `minecraft-client` pool and holds it until it ends.
 * `-PclientSlots=<n>` changes the count from four, and without `cpu-lock` nothing waits.
 */
/** Writes the settings every client game test client starts with into the run directory it is copied from. */
fun prepareClientRun(baseDirectory: File) {
    // The multiplayer tests start a dedicated server inside the client's own process. C2ME ends
    // the whole process once a dedicated server has shut down, unless its configuration says
    // otherwise, which would end the run after the first of them.
    File(baseDirectory, "config").mkdirs()
    File(baseDirectory, "config/c2me.toml")
        .writeText("version = 3\n\n[fixes]\n\tdisableLoggingShutdownHook = false\n")
    // The integrated server reads its simulation distance from the client's options. Fabric
    // forces the render distance to 5 and puts both options back to what it saw at startup
    // whenever a test world opens, so this file is the one place the simulation distance sticks.
    // 5 is the lowest value the game accepts; a lower one is dropped for the default of 12.
    // Vsync is off because a compositor that stops sending frame callbacks to a window it thinks
    // hidden (GNOME on Wayland) holds a vsynced buffer swap forever, which ends the run through
    // the server watchdog; the frame rate is capped instead so the windows do not take the CPU
    // from the game threads.
    // Vibrant Visuals starts chosen with every part of it off, so a test turns on only the part it
    // reads. Choosing the mode in game would have Iris switch to the Bedbug Vibrant shader pack.
    File(baseDirectory, "options.txt").writeText("simulationDistance:5\nenableVsync:false\nmaxFps:60\n"
        + "mcaddon.graphicsMode:\"vibrant_visuals\"\nmcaddon.preferences:\"custom\"\n"
        + "mcaddon.shadowQuality:\"off\"\nmcaddon.volumetricFogQuality:\"off\"\nmcaddon.reflections:\"off\"\n"
        + "mcaddon.colourGrading:false\nmcaddon.skyScattering:false\nmcaddon.water:false\nmcaddon.pbr:false\n"
        + "mcaddon.bedrockDefaults:false\nmcaddon.blockMaterials:false\n")
    // The question about downloading Mojang's files counts as asked, so no consent screen stands in
    // front of a test; DownloadConsentClientGameTest asks it itself.
    File(baseDirectory, "config/mcaddon-downloads.json").writeText("{\"asked\": true}\n")
    stageDefaultVisuals(baseDirectory)
}

/**
 * Copies Mojang's default visuals and block materials out of `scratchpad/bedrock/bedrock-samples` into
 * the client's cache, where the client would download them, so `BedrockDefaultsClientGameTest` and
 * `BlockMaterialsClientGameTest` read them with no request. Only a file whose bytes match its list is
 * copied; with no checkout, or another release in it, those tests find files missing and pass without
 * asserting. Both options start off, so every other test draws only what the test pack gives.
 */
fun stageDefaultVisuals(baseDirectory: File) {
    stageMojangFiles(baseDirectory, "default_visuals.tsv", "default-visuals") { fields ->
        fields.takeIf { it[0] != "commit" }?.let { it[0] to it[1] }
    }
    stageMojangFiles(baseDirectory, "block_materials.tsv", "block-materials") { fields ->
        fields.takeIf { it[0] == "file" }?.let { it[1] to it[2] }
    }
}

fun stageMojangFiles(baseDirectory: File, list: String, folder: String, file: (List<String>) -> Pair<String, String>?) {
    val samples = rootProject.file("scratchpad/bedrock/bedrock-samples")
    val lines = rootProject.file("src/main/resources/mcaddon/$list").readLines()
        .filter { it.isNotBlank() }.map { it.split("\t") }
    val commit = lines.first { it[0] == "commit" }[1]
    val target = File(baseDirectory, ".mcaddon/$folder/$commit")
    project.delete(target)
    val digest = { bytes: ByteArray -> MessageDigest.getInstance("SHA-256").digest(bytes)
        .joinToString("") { "%02x".format(it) } }
    lines.mapNotNull(file)
        .map { (path, sha) -> Triple(path, sha, File(samples, path)) }
        .filter { (_, sha, source) -> source.isFile && digest(source.readBytes()) == sha }
        .forEach { (path, _, source) -> source.copyTo(File(target, path), overwrite = true) }
}

/**
 * The command starting a client the way Loom's launch of `run` would, with `properties` added to its
 * JVM arguments, behind a wait for a `minecraft-client` slot where `cpu-lock` is installed.
 */
fun clientCommand(run: JavaExec, properties: List<String>, directory: File): List<String> {
    val jvm = run.allJvmArgs
    // Loom names an argument file among the JVM arguments and writes it only as its own launch
    // runs, which this replaces.
    if (jvm.any { it.startsWith("@") }) {
        generateSequence<Class<*>>(run.javaClass) { it.superclass }
            .flatMap { it.declaredMethods.asSequence() }
            .first { it.name == "writeArgFile" && it.parameterCount == 0 }
            .apply { isAccessible = true }.invoke(run)
    }
    val classpath = if (jvm.any { it.startsWith("@") }) listOf() else listOf("-cp", run.classpath.asPath)
    // A JVM given no heap size takes a quarter of the memory it sees, which inside a container is the
    // container's limit: three clients on a 20 GiB runner pod then outgrew the pod and were killed. A
    // client out of heap ends at once rather than wedging until the job's timeout.
    val heap = listOf("-Xmx${clientHeapGib()}G", "-XX:+ExitOnOutOfMemoryError")
    val launch = listOf(run.javaLauncher.get().executablePath.asFile.absolutePath) + jvm + heap + classpath
    // `-PgraphicsApi=vulkan` or `opengl` picks the game's graphics backend. Fabric's client game tests
    // put the in-game option back to Default, which tries OpenGL first up to 26.3 and Vulkan first from
    // 26.4, so the launch argument is the one way to choose.
    val backend = project.findProperty("graphicsApi")?.let { listOf("--graphicsBackend", it.toString()) } ?: listOf()
    val arguments = listOf(run.mainClass.get()) + run.args + run.argumentProviders.flatMap { it.asArguments() } + backend
    val slots = project.findProperty("clientSlots")?.toString() ?: "4"
    val lock = File(System.getProperty("user.home"), ".claude/bin/cpu-lock")
    val waitForSlot = if (lock.canExecute()) {
        listOf(lock.path, "--pool", "minecraft-client", "--slots", slots, "--")
    } else {
        listOf()
    }
    return waitForSlot + headless(directory) + launch + properties + arguments
}

/**
 * The wrapper that gives a client a display of its own, so no window opens on the desktop and none
 * takes the focus: gamescope's headless backend, which draws on the machine's GPU. Used where
 * gamescope is installed, unless `-PclientHeadless=false` asks for a window. gamescope exits with 0
 * whatever its client exits with, so the client's exit code is written to `client.exit` in
 * `directory`, which `clientExit` reads.
 */
fun headless(directory: File): List<String> {
    val gamescope = listOf("/usr/bin/gamescope", "/usr/local/bin/gamescope").map(::File).firstOrNull { it.canExecute() }
    if (gamescope == null || project.findProperty("clientHeadless")?.toString() == "false") return listOf()
    val exit = File(directory, "client.exit")
    exit.delete()
    return listOf(gamescope.path, "--backend", "headless", "-W", "1920", "-H", "1080", "--",
        "sh", "-c", "\"$@\"; echo $? > '${exit.absolutePath}'", "sh")
}

/** The exit code of a client `clientCommand` started in `directory`, once `process` has ended. */
fun clientExit(process: Process, directory: File): Int =
    File(directory, "client.exit").takeIf { it.exists() }?.readText()?.trim()?.toIntOrNull()
        ?: process.exitValue()

/**
 * The line of a failed client's output that says why: a hang, the signal that ended the JVM, the
 * exception of the game's crash report or of the test framework, else the first exception after `test`
 * started. The game logs exceptions it carries on from, so the first one is often not the cause.
 */
fun clientFailure(output: File, test: String): String? {
    val lines = output.readLines()
    val exception = Regex("^[\\w.$]+(Exception|Error)\\b")
    val afterStart = lines.dropWhile { "Client game test started: $test" !in it }
    return lines.firstOrNull { "CLIENT GAME TEST HANG" in it }
        ?: lines.firstOrNull { "Terminating due to java.lang.OutOfMemoryError" in it }
        ?: lines.firstOrNull { Regex("^#\\s+SIG[A-Z]+ \\(").containsMatchIn(it) }?.removePrefix("#")?.trim()
        ?: lines.dropWhile { "---- Minecraft Crash Report ----" !in it }.firstOrNull { exception.containsMatchIn(it) }
        ?: afterStart.dropWhile { "Client gametests failed" !in it }.firstOrNull { exception.containsMatchIn(it) }
        ?: afterStart.firstOrNull { exception.containsMatchIn(it) }
}

/**
 * A test client's heap in GiB, `-PclientHeap=<GiB>`. A shard of the whole suite measured up to 3.2 GB
 * of heap in use, and 3 GB ran out on the cluster's runners.
 */
fun clientHeapGib(): Int = project.findProperty("clientHeap")?.toString()?.toInt() ?: 5

/**
 * The memory a test client takes beside its heap: Mesa's software renderer, its buffers and the JVM's
 * native memory, which measured about 3.5 GB per client on the cluster's runners.
 */
val CLIENT_NATIVE_MIB = 3584L

fun clientMemoryMib(): Long = clientHeapGib() * 1024L + CLIENT_NATIVE_MIB

/**
 * How many test clients the memory this build sees holds: the cgroup's limit where it sets one, as a
 * runner pod does, else the machine's memory. A client past it got the whole pod killed mid-run.
 */
fun clientsMemoryHolds(): Int {
    val limit = File("/sys/fs/cgroup/memory.max").takeIf { it.isFile }?.readText()?.trim()?.toLongOrNull()
    val total = limit ?: (ManagementFactory.getOperatingSystemMXBean()
        as com.sun.management.OperatingSystemMXBean).totalMemorySize
    return (total / (clientMemoryMib() shl 20)).toInt().coerceAtLeast(1)
}

project.tasks.matching { it.name == "runClientGameTest" }.configureEach {
    dependsOn(installClientTestPack, installServedPack)
    val run = this as JavaExec
    // How long `HangWatchdog` lets the client and its servers go without a tick before it writes a
    // thread dump and ends the run.
    run.systemProperty("mcaddon.clientHangMinutes", project.findProperty("clientHangMinutes")?.toString() ?: "3")
    val base = project.layout.buildDirectory.dir("run/clientGameTest")
    val single = project.findProperty("clientShard")?.toString()
    val asked = project.findProperty("clientShards")?.toString()?.toInt() ?: 2
    val count = single?.substringAfter('/')?.toInt() ?: minOf(asked, clientsMemoryHolds())
    val only = single?.substringBefore('/')?.toInt()
    actions.clear()
    doLast {
        if (single == null && count < asked) {
            logger.lifecycle("Running $count clients, not $asked: the memory this build sees holds $count at " +
                "${clientMemoryMib()} MiB each.")
        }
        val baseDirectory = base.get().asFile
        prepareClientRun(baseDirectory)

        class Client(val label: String, val directory: File, val output: File, val process: Process) {
            val started = System.nanoTime()
            val seconds = process.onExit().thenApply { (System.nanoTime() - started) / 1_000_000_000 }
        }
        val shares = clientTestShares(count).withIndex()
            .filter { (index, share) -> share.isNotEmpty() && (only == null || index + 1 == only) }
        // Mesa's software renderer starts a thread per CPU the machine has, whatever share of them a
        // container may use, so clients in a container with a CPU quota spend much of each frame
        // throttled. Each client draws with its share of the CPUs the JVM sees.
        val renderThreads = (Runtime.getRuntime().availableProcessors() / shares.size.coerceAtLeast(1))
            .coerceAtLeast(1).toString()
        val clients = shares
            .map { (index, share) ->
                val label = "${index + 1}/$count"
                val directory = File(baseDirectory.parentFile, "clientGameTest-${index + 1}")
                project.delete(directory)
                baseDirectory.copyRecursively(directory)
                val output = File(directory, "output.log")
                // LWJGL unpacks its libraries into one directory per user unless told otherwise, and a
                // client loading a library another is still writing there dies of SIGBUS.
                val command = clientCommand(run, listOf("-Dmcaddon.served=${File(directory, "addons-served")}",
                    "-Dmcaddon.clientTests=${share.joinToString(",")}", "-Dmcaddon.easeFog=false",
                    "-Dmcaddon.atlasFollowsPack=false",
                    "-Dorg.lwjgl.system.SharedLibraryExtractPath=${File(directory, "lwjgl")}"), directory)
                val launch = ProcessBuilder(command).directory(directory).redirectErrorStream(true)
                    .redirectOutput(output)
                launch.environment().putIfAbsent("LP_NUM_THREADS", renderThreads)
                logger.lifecycle("Client game test shard $label: ${share.size} classes, " +
                    "${launch.environment()["LP_NUM_THREADS"]} software render threads, output in $output")
                Client(label, directory, output, launch.start())
            }
        try {
            val failures = clients.mapNotNull { client ->
                val seconds = client.seconds.get()
                val exit = clientExit(client.process, client.directory)
                if (exit == 0) {
                    logger.lifecycle("Client game test shard ${client.label} passed in ${seconds}s")
                    return@mapNotNull null
                }
                val test = client.output.readLines().lastOrNull { "Client game test started: " in it }
                    ?.substringAfter("Client game test started: ") ?: "no test had started"
                logger.error("Client game test shard ${client.label} failed with exit code $exit after " +
                    "${seconds}s during $test: ${clientFailure(client.output, test) ?: "see ${client.output}"}")
                "${client.label} ($test)"
            }
            if (failures.isNotEmpty()) {
                throw GradleException("Client game test shards failed: ${failures.joinToString(", ")}")
            }
        } finally {
            // A build that is stopped ends its clients too, rather than leaving them holding windows and slots.
            clients.map { it.process }.filter { it.isAlive }.forEach { process ->
                process.descendants().forEach { it.destroy() }
                process.destroy()
            }
        }
    }
}

/**
 * The Vibrant Visuals capture, which `tools/capture/capture.py` prepares and starts: one client in
 * `run/capture` running `CaptureClientGameTest` alone, or the class `-PcaptureTest` names, which is how
 * `tools/screenshots/shoot.py` runs `ScreenshotsClientGameTest`. `-PcaptureWork=<dir>` names what the
 * script prepared there: `addons/` takes the place of the test pack and `mod/` is loaded as a mod of
 * its own, which names the class as its client game test, so the client game test suite never runs it.
 * `-PcaptureOut`, `-PcaptureScenes`, `-PcaptureOnly`, `-PcaptureSeed`, `-PcaptureWorld`,
 * `-PcaptureDrop`, `-PcaptureDefaults` and `-PcaptureUngraded` reach the class as `mcaddon.capture.*`
 * properties.
 */
project.afterEvaluate {
    val run = project.tasks.findByName("runClientGameTest") as JavaExec? ?: return@afterEvaluate
    project.tasks.register("runCapture") {
        group = "verification"
        description = "Photograph the Vibrant Visuals scenes tools/capture/capture.py prepared."
        dependsOn(run.taskDependencies)
        val base = project.layout.buildDirectory.dir("run/clientGameTest")
        val directory = project.layout.buildDirectory.dir("run/capture")
        val work = project.findProperty("captureWork")?.toString()?.let { File(it) }
        val test = project.findProperty("captureTest")?.toString() ?: "CaptureClientGameTest"
        doLast {
            if (work == null) {
                throw GradleException("runCapture is started by tools/capture/capture.py, which passes -PcaptureWork.")
            }
            val baseDirectory = base.get().asFile
            prepareClientRun(baseDirectory)
            val target = directory.get().asFile
            project.delete(target)
            baseDirectory.copyRecursively(target)
            val addons = File(target, "addons")
            project.delete(addons)
            File(work, "addons").copyRecursively(addons)
            val properties = mapOf("out" to "captureOut", "scenes" to "captureScenes", "only" to "captureOnly",
                "seed" to "captureSeed", "world" to "captureWorld", "drop" to "captureDrop",
                "defaults" to "captureDefaults", "ungraded" to "captureUngraded")
                .mapNotNull { (name, property) ->
                    project.findProperty(property)?.let { "-Dmcaddon.capture.$name=$it" }
                }
            val output = File(target, "output.log")
            val command = clientCommand(run, properties + listOf(
                "-Dfabric.addMods=${File(work, "mod").absolutePath}",
                "-Dmcaddon.clientTests=$test", "-Dmcaddon.easeFog=false"), target)
            logger.lifecycle("Capture client: output in $output")
            val process = ProcessBuilder(command).directory(target)
                .redirectErrorStream(true).redirectOutput(output).start()
            try {
                process.waitFor()
                val exit = clientExit(process, target)
                if (exit != 0) {
                    throw GradleException("The capture client failed with exit code $exit: " +
                        (clientFailure(output, test) ?: "see $output"))
                }
            } finally {
                process.descendants().forEach { it.destroy() }
                process.destroy()
            }
        }
    }
}
project.tasks.named("check") {
    dependsOn(project.tasks.matching { it.name == "runClientGameTest" })
}
project.tasks.matching { it.name == "checkstyleGametest" }.configureEach {
    onlyIf { project.name == activeName }
}

/**
 * A syntax gate for the tools, which no compiler otherwise covers.
 *
 * These scripts are only run by hand and could otherwise sit broken for weeks. This is a parse
 * check and not a style opinion: neither ruff nor ESLint is a dependency of this repository.
 */
val checkTools = project.tasks.register("checkTools") {
    group = "verification"
    description = "Parse the Node and Python tools under tools/."

    val tools = rootProject.layout.projectDirectory.dir("tools").asFile
    inputs.dir(tools).withPropertyName("tools")
    outputs.upToDateWhen { true }
    onlyIf { project.name == activeName }

    doLast {
        val parsers = mapOf(
            "mjs" to listOf("node", "--check"),
            "py" to listOf("python3", "-m", "py_compile"),
        )
        val broken = mutableListOf<String>()
        var checked = 0

        tools.walkTopDown().filter { it.isFile }.forEach { script ->
            val parser = parsers[script.extension] ?: return@forEach
            checked++

            val process = ProcessBuilder(parser + script.absolutePath)
                .redirectErrorStream(true)
                .start()
            val output = process.inputStream.bufferedReader().readText()
            if (process.waitFor() != 0) broken += "${script.name}: ${output.trim()}"
        }

        if (broken.isNotEmpty()) throw GradleException(broken.joinToString("\n"))
        logger.lifecycle("Parsed $checked tool scripts.")
    }
}

/**
 * Checks the script modules link, which parsing them one at a time does not.
 *
 * A module is linked before any of it runs, so one name declared twice, or an import of a name
 * nothing exports, is a failure at load time that switches off every pack's script at once. Both
 * have happened here, and `node --check` sees neither.
 */
val checkScriptModules = project.tasks.register("checkScriptModules") {
    group = "verification"
    description = "Link every module a pack can import."

    val checker = rootProject.layout.projectDirectory.file("tools/modules/check.py").asFile
    val modules = rootProject.layout.projectDirectory
        .dir("src/main/resources/assets/mcaddon/script").asFile
    inputs.dir(modules).withPropertyName("modules")
    outputs.upToDateWhen { true }
    onlyIf { project.name == activeName }

    doLast {
        val process = ProcessBuilder("python3", checker.absolutePath)
            .redirectErrorStream(true)
            .start()
        val output = process.inputStream.bufferedReader().readText()
        if (process.waitFor() != 0) throw GradleException(output.trim())
        logger.lifecycle(output.trim())
    }
}

project.tasks.named("check") {
    dependsOn(checkTools, checkScriptModules)
}

/**
 * A release jar is rebuilt byte for byte from its tag: no archive carries a file's date, its order on
 * disk or the builder's umask. Gradle 9 and Loom already default to most of this; stating it keeps a
 * change of either from undoing it, and the Check workflow's `reproducible` job compares two builds.
 */
project.tasks.withType<AbstractArchiveTask>().configureEach {
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
    filePermissions { unix("rw-r--r--") }
    dirPermissions { unix("rwxr-xr-x") }
}

project.tasks.named<Jar>("jar") {
    from(rootProject.file("LICENSE")) { rename { "${it}_${prop("mod.id")}" } }
    from(rootProject.file("NOTICE")) { rename { "${it}_${prop("mod.id")}" } }
}

/**
 * Lets a run open a world by itself, which is how the client half reaches a player at all.
 *
 * A client stopped at the title screen has nobody playing, so everything a pack does with a player
 * goes untouched: the whole `Player` surface, the forms a pack opens, and every event carrying
 * somebody who used something. `-PquickPlay=<world>` hands the game a save to load on startup, and
 * `-PjoinServer=<host>:<port>` sends it to a server instead, which is the half a saved world cannot
 * reach: the registries the server sends and what a pack's content costs to send them.
 */
val quickPlayWorld = project.findProperty("quickPlay") as String?
val joinServer = project.findProperty("joinServer") as String?
val windowSize = project.findProperty("windowSize") as String?

/** What the game is told on startup, beyond what Loom already passes it. */
val clientArgs = buildList {
    if (!quickPlayWorld.isNullOrBlank()) addAll(listOf("--quickPlaySingleplayer", quickPlayWorld))
    if (!joinServer.isNullOrBlank()) addAll(listOf("--quickPlayMultiplayer", joinServer))
    // A window the size of a postage stamp makes a captured scene unreadable.
    if (!windowSize.isNullOrBlank()) {
        val across = windowSize.split("x")
        if (across.size == 2) addAll(listOf("--width", across[0], "--height", across[1]))
    }
}

/**
 * `runJoinClient` is a second client with a run directory and an add-on set of its own, which is
 * what a player joining somebody else's game is. `verify.py join` and `verify.py lan` start it
 * beside the dedicated server or the first client, and the property tells the two clients apart in
 * the process table.
 */
run {
    val loom = project.extensions.getByName("loom")
    val runs = loom.javaClass.getMethod("getRuns").invoke(loom)
    val create = runs.javaClass.getMethod("create", String::class.java)
    val getByName = runs.javaClass.getMethod("getByName", String::class.java)
    val guest = create.invoke(runs, "joinClient")
    guest.javaClass.getMethod("client").invoke(guest)
    guest.javaClass.getMethod("runDir", String::class.java).invoke(guest, "run/join-client")
    guest.javaClass.getMethod("vmArg", String::class.java).invoke(guest, "-Dmcaddon.role=guest")
    // The second client waits this many seconds before activating a server's add-ons.
    val slowJoin = project.findProperty("slowJoin") as String?
    if (!slowJoin.isNullOrBlank()) {
        guest.javaClass.getMethod("vmArg", String::class.java).invoke(guest, "-Dmcaddon.slowJoin=$slowJoin")
    }
    // A development run installs the add-ons the jar carries only when asked, so the harness's
    // counts stay those of the add-ons it put in place itself.
    if (project.hasProperty("bundled")) {
        for (name in listOf("client", "server", "joinClient")) {
            val config = getByName.invoke(runs, name)
            config.javaClass.getMethod("vmArg", String::class.java).invoke(config, "-Dmcaddon.bundled=true")
        }
    }
    // A dedicated server hands out every archive in this directory as well as its own add-ons.
    val servedDirectory = project.findProperty("served") as String?
    if (!servedDirectory.isNullOrBlank()) {
        val server = getByName.invoke(runs, "server")
        server.javaClass.getMethod("vmArg", String::class.java)
            .invoke(server, "-Dmcaddon.served=$servedDirectory")
    }
    if (clientArgs.isNotEmpty()) {
        for (name in listOf("client", "joinClient")) {
            val config = getByName.invoke(runs, name)
            config.javaClass.getMethod("programArgs", Array<String>::class.java)
                .invoke(config, clientArgs.toTypedArray())
        }
    }
}
