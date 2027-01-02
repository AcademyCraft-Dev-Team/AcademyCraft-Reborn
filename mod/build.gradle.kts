import de.undercouch.gradle.tasks.download.Download
import org.slf4j.event.Level

plugins {
    alias(libs.plugins.idea)
    alias(libs.plugins.java.library)
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.moddevgradle)
    alias(libs.plugins.download)
}

val verifyApiBoundary = tasks.register("verifyApiBoundary") {
    val sources = fileTree("src/main") {
        include("java/org/academy/api/**/*.java", "kotlin/org/academy/api/**/*.kt")
    }
    inputs.files(sources)
    val verified = layout.buildDirectory.file("verification/api-boundary.ok")
    outputs.file(verified)
    doLast {
        val internal = Regex("""org[./]academy[./]internal\b""")
        val violations = sources.filter { internal.containsMatchIn(it.readText()) }
        check(violations.isEmpty) {
            "Public API references core internals:\n" + violations.joinToString("\n")
        }
        verified.get().asFile.writeText("OK\n")
    }
}

tasks.check {
    dependsOn(verifyApiBoundary)
}

val minecraftVersion = libs.versions.minecraft.get()
val misakaVersion = libs.versions.misaka.get()
val neoVersion = libs.versions.neoforge.get()
val modVersion = libs.versions.academy.get()

val isDev = (System.getProperty("isDev") ?: System.getenv("IS_DEV") ?: "false").toBoolean()
val isCompat = (System.getProperty("isCompat") ?: System.getenv("IS_COMPAT") ?: "false").toBoolean()
val enhancedHotSwap = providers.gradleProperty("academyEnhancedHotSwap")
    .map { it.toBooleanStrict() }.getOrElse(false)
val modId = project.property("mod_id").toString()

val renderDocVersion = libs.versions.renderdoc.get()

evaluationDependsOn(":native")
val nativeMainOutput = project(":native").extensions.getByType<SourceSetContainer>().main.get().output
tasks.named<Jar>("jar") {
    from(nativeMainOutput)
}

tasks.withType<Jar>().configureEach {
    exclude("org/academy/internal/client/validation/**")
}

val renderDocDownloadDir = layout.buildDirectory.dir("renderdoc/download")
val renderDocInstallDir = layout.buildDirectory.dir("renderdoc/installation").get().asFile
val renderDocWindows = System.getProperty("os.name").startsWith("Windows", ignoreCase = true)
val renderDocLibraryFile = when {
    renderDocWindows ->
        File(renderDocInstallDir, "RenderDoc_${renderDocVersion}_64/renderdoc.dll")

    else -> File(renderDocInstallDir, "renderdoc_${renderDocVersion}/lib/librenderdoc.so")
}

base {
    version = modVersion + (if (isDev) "-dev" else "-release")
    group = "${project.property("mod_group_id")}"
    archivesName.set("${modId}-${minecraftVersion}")
}

java {
    withSourcesJar()
    withJavadocJar()
}

val generateModMetadata = tasks.register<Sync>("generateModMetadata") {
    description = "generateModMetadata"
    dependsOn(generateModsToml)
    from(generateModsToml.map { it.outputs.files.singleFile }) { into("META-INF") }
    from("thirdparty") { into("thirdparty") }
    into(layout.buildDirectory.dir("generated/sources/modMetadata"))
}

val generateModsToml = tasks.register("generateModsToml") {
    description = "Renders META-INF/neoforge.mods.toml from modMetadata/neoforge.mods.toml"
    group = "academy"

    val template = layout.projectDirectory.file("modMetadata/neoforge.mods.toml")
    val tomlFile = layout.buildDirectory.file("generated/toml/META-INF/neoforge.mods.toml")

    inputs.file(template)
    inputs.properties(
        mapOf(
            "loaderVersion" to libs.versions.loader.get(),
            "license" to project.property("mod_license").toString(),
            "modId" to modId,
            "version" to modVersion,
            "displayName" to project.property("mod_name").toString(),
            "authors" to project.property("mod_authors").toString(),
            "description" to project.property("mod_description").toString(),
            "neoVersion" to neoVersion,
            "minecraftVersion" to minecraftVersion,
            "misakaVersion" to misakaVersion,
        )
    )

    outputs.file(tomlFile)

    doLast {
        val target = tomlFile.get().asFile
        target.parentFile.mkdirs()
        var text = template.asFile.readText()
        inputs.properties.forEach { (key, value) -> text = text.replace($$"${$$key}", value.toString()) }
        target.writeText(text)
    }
}

sourceSets.main {
    resources {
        srcDir("src/generated/resources")
        srcDir(generateModMetadata)
        exclude(".cache/**")
    }
}

sourceSets.named("test") {
    compileClasspath += sourceSets.main.get().compileClasspath
    runtimeClasspath += sourceSets.main.get().runtimeClasspath
}

tasks.withType<Test>().configureEach {
    inputs.files(fileTree("src/main/java") { include("**/*.java") })
        .withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.files(rootProject.fileTree("addon/src/main/resources/assets"))
        .withPathSensitivity(PathSensitivity.RELATIVE)
}

val renderDocClient = sourceSets.create("renderDoc") {
    compileClasspath += sourceSets.main.get().compileClasspath
    runtimeClasspath += sourceSets.main.get().runtimeClasspath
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
            gameDirectory.set(rootProject.file("run"))
        }
        register("clientUiSmoke") {
            client()
            environment("ALSOFT_DRIVERS", "null")
            environment("SDL_AUDIO_DRIVER", "dummy")
            val scenario = providers.gradleProperty("academyUiSmoke").orElse("screen").get()
            require(
                scenario in setOf(
                    "screen",
                    "terminal",
                    "hud",
                    "pixels",
                    "glyphs",
                    "choices",
                    "cover",
                    "wheel",
                    "inventory",
                    "avatar",
                    "reload",
                    "upload",
                    "text",
                    "sample",
                    "strikes",
                    "scroll",
                    "vfx",
                    "vfx-world",
                    "structure-lighting",
                    "network"
                )
            )
            gameDirectory.set(layout.buildDirectory.dir("ui-smoke/$scenario"))
            systemProperty("academy.uiSmoke", scenario)
            if (scenario == "hud") programArguments.addAll("--width", "1920", "--height", "1080")
            else if (scenario == "terminal") programArguments.addAll("--width", "1280", "--height", "720")
            else programArguments.addAll("--width", "854", "--height", "480")
        }
        register("clientDev") {
            client()
            environment("IS_DEV", "true")
            gameDirectory.set(rootProject.file("run"))
        }
        register("clientCompat") {
            client()
            environment("IS_COMPAT", "true")
            gameDirectory.set(rootProject.file("run"))
            systemProperty("neoforge.disableGlValidation", "true")
        }
        register("clientDevWithRenderDoc") {
            client()
            environment("IS_DEV", "true")
            gameDirectory.set(rootProject.file("run"))
            if (renderDocWindows) {
                sourceSet.set(renderDocClient)
                mainClass.set("org.academy.dev.RenderDocClientKt")
                environment("ACADEMY_RENDERDOC_LIBRARY", renderDocLibraryFile.absolutePath)
            } else {
                environment("LD_PRELOAD", renderDocLibraryFile.absolutePath)
            }
        }
        register("clientData") {
            clientData()
            gameDirectory.set(rootProject.file("run"))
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
            gameDirectory.set(
                rootProject.file(
                    providers.gradleProperty("academyGameTestDirectory").orElse("run/gametest").get()
                )
            )
            programArguments.addAll("--packs", file("src/test/gametest_packs").absolutePath)
            providers.gradleProperty("academyGameTests").orNull?.let {
                programArguments.addAll("--tests", it)
                when (it) {
                    "academy:native_structure_query" -> systemProperty("academy.nativeStructureQueryTests", "true")
                    "academy:structure_transactions" -> systemProperty("academy.structureTransactionTests", "true")
                }
            }
        }
        register("serverCompat") {
            server()
            environment("IS_DEV", "true")
            gameDirectory.set(rootProject.file("run/server-compat"))
            programArguments.add("--nogui")
        }
        configureEach {
            logLevel.set(Level.DEBUG)
            systemProperty("terminal.ansi", "true")

            if (name == "gameTestServer") {
                jvmArgument("-Xcheck:jni")
            } else {
                systemProperty("mixin.debug.export", "true")
                jvmArgument("-XX:${if (enhancedHotSwap) "+" else "-"}AllowEnhancedClassRedefinition")
                jvmArgument("-Xverify:none")
            }
        }
    }

    mods {
        create(modId) {
            sourceSet(sourceSets.main.get())
        }
    }
}

tasks.register("gameTestServer") {
    dependsOn("runGameTestServer")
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
    implementation(project(":native"))
    testImplementation(testFixtures(project(":native")))
    implementation(libs.kotlinforforge)

    compileOnly(libs.jei.api)

    compileOnly(libs.curios)
    compileOnly(libs.beyonddimensions)
    compat(libs.sodium)
    compileOnly(libs.iris)
    if (isCompat) runtimeOnly(libs.vitrail)
    compat(libs.jei)

    apiAndJarJar(project(":misaka-network"))
    apiAndJarJar(libs.geckolib)
    interfaceInjectionData(libs.geckolib)

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
    testRuntimeOnly("io.github.llamalad7:mixinextras-neoforge:0.5.5")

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

val downloadRenderDoc = tasks.register<Download>("downloadRenderDoc") {
    description = "Downloads RenderDoc archive"
    val (url, fileName) = when {
        renderDocWindows -> "https://renderdoc.org/stable/${renderDocVersion}/RenderDoc_${renderDocVersion}_64.zip" to "renderdoc.zip"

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
    description = "Downloads and extracts RenderDoc"
    group = "academy"
    dependsOn(extractRenderDoc)
}
