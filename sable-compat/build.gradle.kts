plugins {
    alias(libs.plugins.java.library)
    alias(libs.plugins.moddevgradle)
}

base {
    version = "1.0.0"
    group = "org.academy.sablecompat"
    archivesName.set("academy_sable_compat-${libs.versions.minecraft.get()}")
}

neoForge {
    version = libs.versions.neoforge.get()
    accessTransformers.from(project(":mod").file("src/main/resources/META-INF/accesstransformer.cfg"))
    mods {
        create("academy_sable_compat") {
            sourceSet(sourceSets.main.get())
        }
    }
}

dependencies {
    compileOnly(project(":mod"))
    compileOnly(project(":misaka-network"))
    compileOnly(libs.kotlinforforge)
    compileOnly(libs.geckolib)
    testImplementation(project(":mod"))
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

sourceSets.test {
    compileClasspath += sourceSets.main.get().compileClasspath
    runtimeClasspath += sourceSets.main.get().compileClasspath
}

val gametest = sourceSets.create("gametest") {
    compileClasspath += sourceSets.main.get().output + sourceSets.main.get().compileClasspath
    runtimeClasspath += output + compileClasspath
}

tasks.check {
    dependsOn(gametest.compileJavaTaskName)
}

val academyJar = project(":mod").tasks.named<Jar>("jar").flatMap { it.archiveFile }

tasks.register<Jar>("smokeAcademyJar") {
    archiveFileName.set("academy-sable-test-host.jar")
    destinationDirectory.set(layout.buildDirectory.dir("gametest"))
    from(academyJar.map { zipTree(it) })
    from(gametest.output)
}
