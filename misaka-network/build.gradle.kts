plugins {
    alias(libs.plugins.java.library)
    alias(libs.plugins.moddevgradle)
}

group = "org.academy"
version = libs.versions.misaka.get()

tasks.processResources {
    val properties = mapOf(
        "mod_version" to project.version,
        "neo_version" to libs.versions.neoforge.get(),
        "minecraft_version" to libs.versions.minecraft.get()
    )
    inputs.properties(properties)
    from("src/main/templates") {
        expand(properties)
    }
}

tasks.jar {
    from("LICENSE") { into("META-INF") }
}

neoForge {
    version = libs.versions.neoforge.get()
    mods {
        create("misaka_network") {
            sourceSet(sourceSets.main.get())
        }
    }
}

sourceSets.test {
    compileClasspath += sourceSets.main.get().compileClasspath
    runtimeClasspath += sourceSets.main.get().runtimeClasspath
}

dependencies {
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}
