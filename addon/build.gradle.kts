import org.slf4j.event.Level

plugins {
    alias(libs.plugins.idea)
    alias(libs.plugins.java.library)
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.moddevgradle)
}

val minecraftVersion = libs.versions.minecraft.get()
val neoVersion = libs.versions.neoforge.get()
val modVersion = libs.versions.academy.get()
val misakaVersion = libs.versions.misaka.get()
val isDev = (System.getProperty("isDev") ?: System.getenv("IS_DEV") ?: "false").toBoolean()
val modId = "academy_addon"

tasks.withType<Jar>().configureEach {
    exclude("org/academy/addon/AddonSmokeLauncher*")
    exclude("org/academy/addon/client/gui/screen/AddonScreenSmoke*")
    exclude("org/academy/addon/client/hud/AddonHudSmoke*")
}
val academyModId = project.property("mod_id").toString()

base {
    version = modVersion + (if (isDev) "-dev" else "-release")
    group = "${project.property("mod_group_id")}"
    archivesName.set("${modId}-${minecraftVersion}")
}

java {
    withSourcesJar()
    withJavadocJar()
}

evaluationDependsOn(":mod")
val nativeMainSourceSet = project(":native").extensions.getByType<SourceSetContainer>().main
val academyMainSourceSet = project(":mod").extensions.getByType(SourceSetContainer::class.java).main

val generateModMetadata = tasks.register("generateModMetadata") {
    description = "Renders META-INF/neoforge.mods.toml for the official unified addon"
    group = "academy"

    val template = layout.projectDirectory.file("modMetadata/neoforge.mods.toml")
    val outputDir = layout.buildDirectory.dir("generated/modMetadata")

    inputs.file(template)
    inputs.properties(
        mapOf(
            "modId" to modId,
            "version" to modVersion,
            "displayName" to "AcademyCraft Addon: Darkmatter & MentalOut",
            "authors" to project.property("mod_authors").toString(),
            "description" to "Official unified optional addon providing Darkmatter and MentalOut for AcademyCraft-Reborn.",
            "license" to project.property("mod_license").toString(),
            "loaderVersion" to libs.versions.loader.get(),
            "neoVersion" to neoVersion,
            "minecraftVersion" to minecraftVersion,
            "academyModId" to academyModId,
            "academyVersion" to modVersion,
            "misakaVersion" to misakaVersion,
        )
    )
    outputs.dir(outputDir)

    doLast {
        val target = outputDir.get().file("META-INF/neoforge.mods.toml").asFile
        target.parentFile.mkdirs()
        var text = template.asFile.readText()
        inputs.properties.forEach { (key, value) -> text = text.replace($$"${$$key}", value.toString()) }
        target.writeText(text)
    }
}

sourceSets.main {
    resources.srcDir(generateModMetadata)
}

sourceSets.test {
    compileClasspath += sourceSets.main.get().compileClasspath
    runtimeClasspath += sourceSets.main.get().runtimeClasspath
}

neoForge {
    version = neoVersion
    accessTransformers.from(project(":mod").file("src/main/resources/META-INF/accesstransformer.cfg"))
    ideSyncTask(generateModMetadata)

    runs {
        register("gameTestServer") {
            type.set("gameTestServer")
            environment("IS_DEV", "true")
            gameDirectory.set(rootProject.file("run/academy-addon-gametest"))
            programArguments.addAll("--packs", rootProject.file("mod/src/test/gametest_packs").absolutePath)
            providers.gradleProperty("academyGameTests").orNull?.let {
                programArguments.addAll("--tests", it)
            }
        }
        register("client") {
            client()
            gameDirectory.set(rootProject.file("run/academy-addon-client"))
        }
        register("clientUiSmoke") {
            client()
            environment("ALSOFT_DRIVERS", "null")
            environment("SDL_AUDIO_DRIVER", "dummy")
            gameDirectory.set(layout.buildDirectory.dir("ui-smoke/screen"))
            systemProperty("academy.addon.screenSmoke", "true")
            programArguments.addAll("--width", "854", "--height", "480")
        }
        register("clientDev") {
            client()
            environment("IS_DEV", "true")
            gameDirectory.set(rootProject.file("run/academy-addon-client"))
        }
        register("server") {
            server()
            environment("IS_DEV", "true")
            gameDirectory.set(rootProject.file("run/academy-addon-server"))
            programArguments.add("--nogui")
        }
        configureEach {
            logLevel.set(Level.DEBUG)
            systemProperty("terminal.ansi", "true")
        }
    }

    mods {
        create(academyModId) {
            sourceSet(academyMainSourceSet.get())
            sourceSet(nativeMainSourceSet.get())
        }
        create(modId) {
            sourceSet(sourceSets.main.get())
        }
    }
}

tasks.register("gameTestServer") {
    description = "Runs the addon GameTest server."
    dependsOn("runGameTestServer")
}

val verifyPublicApi = tasks.register("verifyPublicApi") {
    description = "Checks addon sources and bytecode for references to internal core classes."
    val sources = fileTree("src") { include("**/*.java", "**/*.kt") }
    val classes = files(sourceSets.main.get().output.classesDirs, sourceSets.test.get().output.classesDirs)
        .asFileTree.matching { include("**/*.class") }
    inputs.files(sources, classes)
    val verified = layout.buildDirectory.file("verification/public-api.ok")
    outputs.file(verified)
    doLast {
        val internal = Regex("""org[./]academy[./]internal\b""")
        val violations = (sources + classes).filter {
            internal.containsMatchIn(it.readText(Charsets.ISO_8859_1))
        }
        check(violations.isEmpty) {
            "Addon references core internals:\n" + violations.joinToString("\n")
        }
        verified.get().asFile.writeText("OK\n")
    }
}

tasks.check {
    dependsOn(verifyPublicApi)
}

dependencies {
    compileOnly(project(":mod"))
    compileOnly(libs.jade)
    testImplementation(academyMainSourceSet.get().output)
    testImplementation(nativeMainSourceSet.get().output)
    implementation(libs.kotlinforforge)
    implementation(project(":misaka-network"))
    implementation(libs.geckolib)

    runtimeOnly(project(":native"))
    runtimeOnly(libs.jflac)
    runtimeOnly(libs.jlayer)
    runtimeOnly(libs.imgui.binding)
    runtimeOnly(libs.imgui.lwjgl3) {
        exclude(group = "org.lwjgl")
    }
    runtimeOnly(libs.imgui.linux)
    runtimeOnly(libs.imgui.macos)
    runtimeOnly(libs.imgui.windows)
    if ((System.getProperty("isCompat") ?: System.getenv("IS_COMPAT")).toBoolean()) {
        runtimeOnly(libs.sodium)
        runtimeOnly(libs.vitrail)
        runtimeOnly(libs.jei)
        runtimeOnly(libs.jade)
    }

    testCompileOnly(libs.jspecify)
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}
