import com.electronwill.nightconfig.core.Config
import com.electronwill.nightconfig.core.io.IndentStyle
import com.electronwill.nightconfig.toml.TomlFormat
import de.undercouch.gradle.tasks.download.Download
import org.slf4j.event.Level

plugins {
    alias(libs.plugins.idea)
    alias(libs.plugins.java.library)
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.moddevgradle)
    alias(libs.plugins.download)
}

val minecraftVersion = libs.versions.minecraft.get()
val misakaVersion = libs.versions.misaka.get()
val geckolibVersion = libs.versions.geckolib.get()
val neoVersion = libs.versions.neoforge.get()
val modVersion = libs.versions.academy.get()

val isDev = (System.getProperty("isDev") ?: System.getenv("IS_DEV") ?: "false").toBoolean()
val isCompat = (System.getProperty("isCompat") ?: System.getenv("IS_COMPAT") ?: "false").toBoolean()
val enhancedHotSwap = providers.gradleProperty("academyEnhancedHotSwap")
    .map { it.toBooleanStrict() }.getOrElse(false)
val clientZgc = providers.gradleProperty("academyClientZgc").map { it.toBooleanStrict() }
    .getOrElse(System.getProperty("os.name").startsWith("Windows", ignoreCase = true))
val modId = project.property("mod_id").toString()

evaluationDependsOn(":native")
val nativeMainOutput = project(":native").extensions.getByType<SourceSetContainer>().main.get().output
tasks.named<Jar>("jar") {
    from(nativeMainOutput)
}

val renderDocVersion = libs.versions.renderdoc.get()
val renderNurseVersion = libs.versions.rendernurse.get()
val renderNurseJar = layout.buildDirectory.file("renderdoc/render-nurse/render-nurse.jar")

val renderDocDownloadDir = layout.buildDirectory.dir("renderdoc/download")
val renderDocInstallDir = layout.buildDirectory.dir("renderdoc/installation").get().asFile
val renderDocLibraryFile = when {
    System.getProperty("os.name").lowercase().contains("win") ->
        File(renderDocInstallDir, "RenderDoc_${renderDocVersion}_64/renderdoc.dll")

    else -> File(renderDocInstallDir, "renderdoc_${renderDocVersion}/lib/librenderdoc.so")
}

base {
    version = modVersion + (if (isDev) "-dev" else "-release")
    group = "${project.property("mod_group_id")}"
    archivesName.set("${modId}-${minecraftVersion}")
}

java {
    toolchain {
        @Suppress("UnstableApiUsage")
        vendor.set(JvmVendorSpec.JETBRAINS)
        languageVersion.set(JavaLanguageVersion.of(libs.versions.java.get()))
    }
    withSourcesJar()
    withJavadocJar()
}

val jbrLauncher = javaToolchains.launcherFor {
    @Suppress("UnstableApiUsage")
    vendor.set(JvmVendorSpec.JETBRAINS)
    languageVersion.set(JavaLanguageVersion.of(libs.versions.java.get()))
}

val generateModMetadata = tasks.register<Sync>("generateModMetadata") {
    description = "generateModMetadata"
    dependsOn(generateModsToml)
    from(generateModsToml.map { it.outputs.files.singleFile }) { into("META-INF") }
    from("thirdparty") { into("thirdparty") }
    into(layout.buildDirectory.dir("generated/sources/modMetadata"))
}

val generateModsToml = tasks.register("generateModsToml") {
    description = "Generates META-INF/neoforge.mods.toml using night-config"
    group = "academy"

    val tomlFile = layout.buildDirectory.file("generated/toml/META-INF/neoforge.mods.toml")

    inputs.property("loaderVersionRange", libs.versions.loader.get())
    inputs.property("license", project.property("mod_license"))
    inputs.property("modId", modId)
    inputs.property("version", modVersion)
    inputs.property("displayName", project.property("mod_name"))
    inputs.property("authors", project.property("mod_authors"))
    inputs.property("description", project.property("mod_description"))
    inputs.property("neoVersion", neoVersion)
    inputs.property("minecraftVersionRange", minecraftVersion)
    inputs.property("misakaVersion", misakaVersion)
    inputs.property("geckolibVersion", geckolibVersion)

    outputs.file(tomlFile)

    doLast {
        val loaderVersionRange = inputs.properties["loaderVersionRange"] as String
        val license = inputs.properties["license"] as String
        val modId = inputs.properties["modId"] as String
        val version = inputs.properties["version"] as String
        val displayName = inputs.properties["displayName"] as String
        val authors = inputs.properties["authors"] as String
        val description = inputs.properties["description"] as String
        val neoVersion = inputs.properties["neoVersion"] as String
        val minecraftVersionRange = inputs.properties["minecraftVersionRange"] as String
        val misakaVersion = inputs.properties["misakaVersion"] as String
        val geckolibVersion = inputs.properties["geckolibVersion"] as String

        val config = TomlFormat.newConfig()
        config.set<String>("modLoader", "kotlinforforge")
        config.set<String>("loaderVersion", loaderVersionRange)
        config.set<String>("license", license)

        val modConfig = Config.inMemory().apply {
            set<String>("modId", modId)
            set<String>("version", version)
            set<String>("displayName", displayName)
            set<String>("authors", authors)
            set<String>("description", description)
        }
        val modsList = mutableListOf<Config>(modConfig)
        config.set<MutableList<Config>>("mods", modsList)

        val mixinConfig = Config.inMemory().apply {
            set<String>("config", "${modId}.mixins.json")
        }
        config.set<MutableList<Config>>("mixins", mutableListOf(mixinConfig))

        val dependencies = mutableListOf<Config>()
        fun addDep(modId: String, versionRange: String, type: String = "required") {
            val dep = Config.inMemory().apply {
                set<String>("modId", modId)
                set<String>("type", type)
                set<String>("versionRange", versionRange)
                set<String>("ordering", "NONE")
                set<String>("side", "BOTH")
            }
            dependencies.add(dep)
        }
        addDep("neoforge", "[$neoVersion,)")
        addDep("minecraft", minecraftVersionRange)
        addDep("kotlinforforge", loaderVersionRange)
        addDep("geckolib", "[$geckolibVersion,)")
        addDep("misaka_network", misakaVersion)
        addDep("curios", "[16.0.0,)", "optional")
        addDep("beyonddimensions", "*", "optional")

        config.set<MutableList<Config>>(listOf("dependencies", modId), dependencies)

        val file = tomlFile.get().asFile
        file.parentFile.mkdirs()
        val writer = TomlFormat.instance().createWriter()
        writer.setIndent(IndentStyle.NONE)
        file.outputStream().use { writer.write(config, it) }
    }
}

sourceSets.named("main") {
    resources {
        srcDir("src/generated/resources")
        srcDir(generateModMetadata)
        exclude(".cache/**")
    }
}

val coremodSourceSet = sourceSets.create("coremod") {
    compileClasspath += sourceSets.main.get().compileClasspath
    runtimeClasspath += compileClasspath
}

tasks.named<ProcessResources>(coremodSourceSet.processResourcesTaskName) {
    from(file("src/main/resources/academy-sovereignty.methods")) {
        rename { "academy-hack-sovereignty.methods" }
    }
}

val coremodJar = tasks.register<Jar>("coremodJar") {
    archiveClassifier.set("coremod")
    from(coremodSourceSet.output)
    manifest {
        attributes(
            "FMLModType" to "LIBRARY",
            "Automatic-Module-Name" to "academy.coremod"
        )
    }
}

// Gametest suites and runtime smoke validators live outside the shipped jar. moddev still loads
// this source set into the mod folder, so gameTestServer and dev runs keep seeing them.
val gametestSourceSet = sourceSets.create("gametest") {
    java.srcDir("src/gametest/java")
    compileClasspath += sourceSets.named("main").get().output + sourceSets.named("main").get().compileClasspath
    runtimeClasspath += output + compileClasspath
}

sourceSets.named("test") {
    compileClasspath += sourceSets.named("main").get().compileClasspath + coremodSourceSet.output + gametestSourceSet.output
    runtimeClasspath += sourceSets.named("main").get().compileClasspath + coremodSourceSet.output + gametestSourceSet.output
}

tasks.named("check") { dependsOn(gametestSourceSet.compileJavaTaskName) }

val editorSourceSet = sourceSets.create("editor") {
    compileClasspath += sourceSets.named("main").get().output + sourceSets.named("main").get().compileClasspath
    runtimeClasspath += sourceSets.named("main").get().output + sourceSets.named("main").get().runtimeClasspath
}

val editorTestSourceSet = sourceSets.create("editorTest") {
    compileClasspath += editorSourceSet.output + editorSourceSet.compileClasspath
    runtimeClasspath += editorSourceSet.output + editorSourceSet.runtimeClasspath
}

repositories {
    maven {
        name = "AC Dev Team's maven"
        //setUrl("/home/cane/Projects/maven-repo")
        setUrl("https://raw.githubusercontent.com/AcademyCraft-Dev-Team/maven-repo/master/")
        content {
            includeGroup("org.academy")
            includeGroup("net.neoforged")
        }
    }
    maven {
        name = "GeckoLib"
        setUrl("https://dl.cloudsmith.io/public/geckolib3/geckolib/maven/")
        content {
            includeGroup("com.geckolib")
        }
    }
    maven {
        name = "Jared's maven"
        setUrl("https://maven.blamejared.com/")
        content {
            includeGroup("mezz.jei")
        }
    }
    maven {
        name = "Curios"
        setUrl("https://maven.theillusivec4.top/")
        content {
            includeGroup("top.theillusivec4.curios")
        }
    }
    maven {
        name = "Modrinth"
        setUrl("https://api.modrinth.com/maven")
        content {
            includeGroup("maven.modrinth")
        }
    }
    maven {
        name = "Curse"
        setUrl("https://cursemaven.com")
        content {
            includeGroup("curse.maven")
        }
    }
    maven {
        name = "KosmX's maven"
        setUrl("https://maven.kosmx.dev/")
        content {
            includeGroup("dev.kosmx.player-anim")
        }
    }
    maven {
        setUrl("https://jitpack.io")
        content {
            includeGroup("com.github.umjammer")
        }
    }
    maven {
        name = "Kotlin for Forge"
        setUrl("https://thedarkcolour.github.io/KotlinForForge/")
        content {
            includeGroup("thedarkcolour")
        }
    }
    mavenCentral()
}

neoForge {
    version = neoVersion
    ideSyncTask(generateModMetadata)
    interfaceInjectionData {
        val path = "src/main/resources/interface_injections.json"
        from(path)
        publish(file(path))
    }
    runs {
        register("client") {
            client()
        }
        register("clientDev") {
            client()
            environment("IS_DEV", "true")
        }
        register("clientCompat") {
            client()
            environment("IS_COMPAT", "true")
            // due to shit iris
            systemProperty("neoforge.disableGlValidation", "true")
        }
        // Opt-in real TCP/graphics validation; all worlds and output stay in dedicated directories.
        val vfxSession = providers.gradleProperty("academyVfxSession").getOrElse("manual")
        val vfxOutput = file("build/vfx-live-validation/$vfxSession").absolutePath
        val vfxPort = providers.gradleProperty("academyVfxPort").getOrElse("25575")
        register("serverVfxValidation") {
            server()
            environment("IS_DEV", "true")
            gameDirectory.set(file("run/vfx-validation/server"))
            systemProperty("academy.vfxValidation.server", "true")
            systemProperty("academy.vfxValidation.output", vfxOutput)
            programArguments.add("--nogui")
        }
        for ((role, username) in listOf("caster" to "VfxCaster", "observer" to "VfxObserver")) {
            register("clientVfx${role.replaceFirstChar { it.uppercase() }}") {
                client()
                environment("IS_DEV", "true")
                gameDirectory.set(file("run/vfx-validation/$role"))
                systemProperty("academy.vfxValidation.role", role)
                systemProperty("academy.vfxValidation.output", vfxOutput)
                jvmArgument("-Xmx4G")
                programArguments.addAll("--username", username, "--quickPlayMultiplayer", "127.0.0.1:$vfxPort",
                    "--width", "1280", "--height", "720")
            }
        }
        register("clientDevWithRenderDoc") {
            client()
            environment("IS_DEV", "true")
            environment("LD_PRELOAD", renderDocLibraryFile.absolutePath)
            jvmArguments.addAll(
                "-javaagent:${renderNurseJar.get().asFile.absolutePath}",
                "--enable-preview",
                "-Dneoforge.rendernurse.renderdoc.library=${renderDocLibraryFile.absolutePath}"
            )
        }
        register("clientData") {
            clientData()
            programArguments.addAll(
                "--mod",
                modId,
                "--all",
                "--output",
                file("src/generated/resources/").absolutePath,
                "--existing",
                file("src/main/resources/").absolutePath
            )
        }
        register("gameTestServer") {
            type.set("gameTestServer")
            environment("IS_DEV", "true")
            gameDirectory.set(file("run/gametest"))
            // GameTestServer uses only the flat preset, discarding datapack dimension entries.
            // Also supply the fixture for unfiltered or wildcard runs which include the native test.
            programArguments.addAll("--packs", file("src/test/gametest_packs").absolutePath)
            providers.gradleProperty("academyGameTests").orNull?.let {
                programArguments.addAll("--tests", it)
            }
        }
        register("serverCompat") {
            server()
            environment("IS_DEV", "true")
            gameDirectory.set(file("run/server-compat"))
            programArguments.add("--nogui")
        }
        register("graphEditor") {
            client()
            environment("IS_DEV", "true")
            mainClass.set("org.academy.desktop.launch.EditorEntrypoint")
            sourceSet.set(editorSourceSet)
            systemProperty("academy.desktop.main", "org.academy.desktop.grapheditor.GraphEditorMainKt")
            programArguments.add("--project-root=${layout.projectDirectory}")
        }
        configureEach {
            logLevel.set(Level.DEBUG)
            systemProperty("terminal.ansi", "true")

            systemProperty("mixin.debug.export", "true")

            // Structural IDE HotSwap is optional; ordinary game and validation runs use
            // JBR's default mode after intermittent VM crashes with enhanced redefinition.
            jvmArgument("-XX:${if (enhancedHotSwap) "+" else "-"}AllowEnhancedClassRedefinition")
            jvmArgument("-Xverify:none")

            // Avoid the G1 crash path observed on Windows with JBR 25.0.3.
            if (clientZgc) {
                jvmArguments.addAll(type.map { if (it == "client") listOf("-XX:+UseZGC") else emptyList() })
            }
        }
    }

    mods {
        create(modId) {
            sourceSet(sourceSets.main.get())
            sourceSet(editorSourceSet)
            sourceSet(gametestSourceSet)
        }
    }
}

tasks.withType<JavaExec>()
    .matching { it.name.startsWith("run") }
    .configureEach {
        javaLauncher.set(jbrLauncher)
    }

fun DependencyHandler.apiAndJarJar(dep: Any) {
    api(dep)
    jarJar(dep)
}

fun DependencyHandler.implAndJarJar(
    dep: Provider<*>,
    config: Action<ExternalModuleDependency>? = null
) {
    if (config != null) {
        implementation(dep, config)
        jarJar(dep, config)
    } else {
        implementation(dep)
        jarJar(dep)
    }
}

fun DependencyHandler.compat(dep: Any) {
    if (isCompat) {
        implementation(dep)
    } else {
        compileOnly(dep)
    }
}

fun DependencyHandler.dev(dep: Any) {
    if (isDev) {
        implementation(dep)
        jarJar(dep)
    } else {
        compileOnly(dep)
    }
}

fun DependencyHandler.dev(
    dep: Provider<*>,
    config: Action<ExternalModuleDependency>? = null
) {
    if (config != null) {
        if (isDev) {
            implementation(dep, config)
            jarJar(dep, config)
        } else {
            compileOnly(dep, config)
        }
    } else {
        if (isDev) {
            implementation(dep)
            jarJar(dep)
        } else {
            compileOnly(dep)
        }
    }
}

dependencies {
    jarJar(files(coremodJar))
    runtimeOnly(files(coremodJar))
    implementation(project(":native"))
    testImplementation(testFixtures(project(":native")))
    implementation(libs.kotlinforforge)
    implementation(libs.geckolib)
    interfaceInjectionData(libs.geckolib)

    compileOnly(libs.jei.api)
    compileOnly("top.theillusivec4.curios:curios-neoforge:${libs.versions.curios.get()}:api")
    if (isCompat) {
        runtimeOnly(libs.curios)
    }

    compat(libs.sodium)
    compat(libs.iris)
    compat(libs.jade)
    compat(libs.jei)

    apiAndJarJar(project(":misaka-network"))

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
    // BatchProcessor tests allocate native vertex buffers without launching Minecraft.
    val lwjglNativeOs = when {
        System.getProperty("os.name").lowercase().contains("win") -> "windows"
        System.getProperty("os.name").lowercase().contains("mac") -> "macos"
        else -> "linux"
    }
    val lwjglNativeArch = when (System.getProperty("os.arch").lowercase()) {
        "aarch64", "arm64" -> "-arm64"
        "arm", "arm32" -> "-arm32"
        else -> ""
    }
    testRuntimeOnly("org.lwjgl:lwjgl::natives-$lwjglNativeOs$lwjglNativeArch")

    "editorTestImplementation"(platform(libs.junit.bom))
    "editorTestImplementation"(libs.junit.jupiter)
    "editorTestRuntimeOnly"(libs.junit.platform.launcher)

    implAndJarJar(libs.jflac)
    implAndJarJar(libs.jlayer)

    dev(libs.imgui.binding)
    dev(libs.imgui.lwjgl3) {
        exclude(group = "org.lwjgl")
    }
    dev(libs.imgui.linux)
    dev(libs.imgui.macos)
    dev(libs.imgui.windows)
}

idea {
    module {
        val buildDirFile = layout.buildDirectory.get().asFile
        val generatedSourceDir = file("${buildDirFile}/generated/sources/annotationProcessor/java/main")
        generatedSourceDirs.add(generatedSourceDir)
        isDownloadSources = true
        isDownloadJavadoc = true
    }
}

tasks.withType<JavaCompile> {
    options.encoding = "UTF-8"
    options.compilerArgs.addAll(listOf("-Xmaxerrs", "10000"))
}

tasks.withType<Javadoc> {
    (options as StandardJavadocDocletOptions).addStringOption("Xdoclint:all,-missing", "-quiet")
}

val downloadRenderNurse = tasks.register<Download>("downloadRenderNurse") {
    description = "Downloads render-nurse"
    src("https://maven.neoforged.net/releases/net/neoforged/render-nurse/${renderNurseVersion}/render-nurse-${renderNurseVersion}.jar")
    dest(renderNurseJar)
    overwrite(true)
}

val downloadRenderDoc = tasks.register<Download>("downloadRenderDoc") {
    description = "Downloads RenderDoc archive"
    val (url, fileName) = when {
        System.getProperty("os.name").lowercase()
            .contains("win") -> "https://renderdoc.org/stable/${renderDocVersion}/RenderDoc_${renderDocVersion}_64.zip" to "renderdoc.zip"

        else -> "https://renderdoc.org/stable/${renderDocVersion}/renderdoc_${renderDocVersion}.tar.gz" to "renderdoc.tar.gz"
    }
    src(url)
    dest(renderDocDownloadDir.map { it.file(fileName) })
    overwrite(true)
}

val extractRenderDoc = tasks.register<Sync>("extractRenderDoc") {
    description = "Extracts RenderDoc to installation directory"
    dependsOn(downloadRenderDoc)

    from({
        val archive = downloadRenderDoc.get().dest
        if (archive.name.endsWith(".zip")) zipTree(archive)
        else tarTree(archive)
    })
    into(renderDocInstallDir)
}

tasks.register("setupRenderDoc") {
    description = "Downloads and extracts RenderDoc and render-nurse (overwrites existing files)"
    group = "academy"
    dependsOn(downloadRenderNurse, extractRenderDoc)
}

tasks.withType<JavaCompile>().configureEach {
    options.isFork = true
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
    // M16-05 golden 快照更新模式：./gradlew test -Dgolden.update=true
    if (System.getProperty("golden.update") == "true") {
        systemProperty("golden.update", "true")
    }
}

val editorTest = tasks.register<Test>("editorTest") {
    description = "Runs unit tests for the standalone editor tooling"
    group = "verification"
    testClassesDirs = editorTestSourceSet.output.classesDirs
    classpath = editorTestSourceSet.runtimeClasspath
}

tasks.check {
    dependsOn(editorTest)
}

val nativePhysicsTests = sourceSets.create("nativePhysicsTest") {
    compileClasspath += sourceSets.main.get().output
    runtimeClasspath += sourceSets.main.get().output
}

dependencies {
    "nativePhysicsTestImplementation"(project(":native"))
    "nativePhysicsTestImplementation"(platform(libs.junit.bom))
    "nativePhysicsTestImplementation"(libs.junit.jupiter)
    "nativePhysicsTestRuntimeOnly"(libs.junit.platform.launcher)
}

tasks.register<Test>("nativePhysicsTest") {
    group = "verification"
    dependsOn(":native:check")
    testClassesDirs = nativePhysicsTests.output.classesDirs
    classpath = nativePhysicsTests.runtimeClasspath
    jvmArgs("--enable-native-access=ALL-UNNAMED")
    providers.gradleProperty("academyNativePhysicsLibrary").orNull?.let {
        systemProperty("academy.nativePhysics.library", it)
    }
    providers.gradleProperty("academyNativePhysicsManifest").orNull?.let {
        systemProperty("academy.nativePhysics.manifest", it)
    }
}

// Verify core AcademyCraft stays free of Sable reflection, mixins, and external dependencies.
apply(from = "gradle/sable-compat.gradle")

// Check SubLevel implementation wiring and structure resource contracts.
apply(from = "gradle/sublevel-scaffold.gradle")
apply(from = "gradle/structure-upgrade-scaffold.gradle")
apply(from = "gradle/structure-pipeline-draft.gradle")
