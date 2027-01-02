plugins {
    alias(libs.plugins.moddevgradle) apply false
    alias(libs.plugins.kotlin.jvm) apply false
}

subprojects {
    repositories {
        mavenLocal {
            content {
                includeModule("dev.vitrail", "vitrail")
            }
        }
        maven {
            name = "AC Dev Team's maven"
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
                includeGroup("net.mezzdev.config")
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

    plugins.withType<JavaPlugin> {
        extensions.configure<JavaPluginExtension> {
            toolchain {
                @Suppress("UnstableApiUsage")
                vendor.set(JvmVendorSpec.JETBRAINS)
                languageVersion.set(JavaLanguageVersion.of(libs.versions.java.get()))
            }
        }
    }

    tasks.withType<JavaCompile>().configureEach {
        options.encoding = "UTF-8"
        options.compilerArgs.addAll(listOf("-Xmaxerrs", "10000"))
        options.isFork = true
    }

    tasks.withType<Javadoc>().configureEach {
        (options as StandardJavadocDocletOptions).addStringOption("Xdoclint:all,-missing", "-quiet")
    }

    tasks.withType<Test>().configureEach {
        useJUnitPlatform()
        if (providers.environmentVariable("ACADEMY_DEV_REPORTS").orNull == "xml") {
            reports.html.required.set(false)
        }
        if (System.getProperty("golden.update") == "true") {
            systemProperty("golden.update", "true")
        }
    }

    plugins.withType<JavaPlugin> {
        val testSourceSet = extensions.getByType<SourceSetContainer>().named("test")
        tasks.register<Test>("fastTest") {
            description = "Runs the fast unit-test subset without slow integration and stress checks"
            group = "verification"
            jvmArgs("-XX:TieredStopAtLevel=1", "-XX:CICompilerCount=2")
            testClassesDirs = testSourceSet.get().output.classesDirs
            classpath = testSourceSet.get().runtimeClasspath
            useJUnitPlatform {
                excludeTags("slow")
            }
        }
    }
}

tasks.register("fastTest") {
    description = "Runs the fast unit-test subset for every JVM module"
    group = "verification"
    dependsOn(subprojects.map { it.tasks.named("fastTest") })
}

val generateMissingPackageInfo = tasks.register("generateMissingPackageInfo") {
    description = "Creates a JSpecify @NullMarked package-info.java for every Java package that lacks one"
    group = "academy"

    val sourceRoots = listOf(
        layout.projectDirectory.dir("native/src/main/java").asFile,
        layout.projectDirectory.dir("native/src/test/java").asFile,
        layout.projectDirectory.dir("native/src/testFixtures/java").asFile,
        layout.projectDirectory.dir("mod/src/main/java").asFile,
        layout.projectDirectory.dir("mod/src/test/java").asFile,
        layout.projectDirectory.dir("editor/src/main/java").asFile,
        layout.projectDirectory.dir("editor/src/test/java").asFile,
        layout.projectDirectory.dir("hack/src/main/java").asFile,
        layout.projectDirectory.dir("hack/src/test/java").asFile,
        layout.projectDirectory.dir("hack/src/coremod/java").asFile,
        layout.projectDirectory.dir("addon/src/main/java").asFile,
        layout.projectDirectory.dir("addon/src/test/java").asFile,
    ).filter { it.isDirectory }

    doLast {
        var created = 0
        var skipped = 0

        sourceRoots.forEach { root ->
            root.walkTopDown()
                .filter { it.isDirectory }
                .forEach { dir ->
                    val hasCode = dir.listFiles()
                        ?.any { it.isFile && it.name.endsWith(".java") && it.name != "package-info.java" }
                        ?: false
                    if (!hasCode) return@forEach

                    val packageInfo = dir.resolve("package-info.java")
                    if (packageInfo.exists()) {
                        skipped++
                        return@forEach
                    }

                    val packageName = dir.relativeTo(root).path.replace(File.separatorChar, '.')
                    packageInfo.writeText(
                        """
                        @NullMarked
                        package $packageName;

                        import org.jspecify.annotations.NullMarked;
                        """.trimIndent() + "\n"
                    )
                    created++
                    logger.lifecycle("created package-info.java for $packageName")
                }
        }
        logger.lifecycle("generateMissingPackageInfo: created=$created, skipped=$skipped")
    }
}
