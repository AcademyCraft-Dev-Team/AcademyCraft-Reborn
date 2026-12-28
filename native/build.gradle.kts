import java.security.MessageDigest
import java.util.Base64
import java.util.HexFormat
import org.gradle.api.file.DuplicatesStrategy

plugins {
    alias(libs.plugins.idea)
    alias(libs.plugins.java.library)
    `java-test-fixtures`
}

base {
    group = project.property("mod_group_id").toString()
    version = libs.versions.academy.get()
    archivesName.set("academy-native")
}

java {
    toolchain {
        vendor.set(JvmVendorSpec.JETBRAINS)
        languageVersion.set(JavaLanguageVersion.of(libs.versions.java.get()))
    }
    withSourcesJar()
    withJavadocJar()
}

repositories {
    mavenCentral()
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
}
tasks.withType<Javadoc>().configureEach {
    (options as StandardJavadocDocletOptions).addStringOption("Xdoclint:all,-missing", "-quiet")
}
tasks.withType<Test>().configureEach {
    useJUnitPlatform()
}

val legacyBridge = sourceSets.create("nativePhysicsBridge") {
    compileClasspath += sourceSets.main.get().output.classesDirs
}

val detectedPlatform = providers.provider {
    val os = System.getProperty("os.name").lowercase()
    val vm = System.getProperty("java.vm.name", "").lowercase()
    val host = when {
        os.startsWith("windows") -> "windows"
        os.startsWith("android")
                || vm.contains("dalvik")
                || vm.contains("android")
                || vm == "art"
                || System.getProperty("java.vendor", "").contains("android", true)
                || System.getProperty("java.runtime.name", "").contains("android", true) -> "android"
        os.startsWith("linux") -> "linux"
        os.startsWith("mac") || os.startsWith("darwin") -> "macos"
        else -> "unsupported"
    }
    val arch = when (System.getProperty("os.arch").lowercase()) {
        "amd64", "x64", "x86_64" -> "x86_64"
        "arm64", "arm64-v8a", "aarch64" -> "aarch64"
        else -> "unsupported"
    }
    "$host-$arch"
}
val platform = providers.gradleProperty("academyNativePlatform").orElse(detectedPlatform).get()
val family = platform.substringBefore('-')
val cpu = platform.substringAfter('-')
val target = cpu + when (family) {
    "windows" -> "-pc-windows-msvc"
    "linux" -> "-unknown-linux-gnu"
    "macos" -> "-apple-darwin"
    "android" -> "-linux-android"
    else -> "-unsupported"
}
val library = when (family) {
    "windows" -> "academy_physics.dll"
    "macos" -> "libacademy_physics.dylib"
    else -> "libacademy_physics.so"
}
val supportedPlatform = family in setOf("windows", "linux", "macos", "android")
        && cpu in setOf("x86_64", "aarch64")

dependencies {
    api(libs.lwjgl.freetype)
    compileOnly(libs.jspecify)
    add(legacyBridge.compileOnlyConfigurationName, libs.jspecify)
    testCompileOnly(libs.jspecify)
    testFixturesCompileOnly(libs.jspecify)

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
    val lwjglNatives = when (family) {
        "windows" -> if (cpu == "aarch64") "natives-windows-arm64" else "natives-windows"
        "macos" -> if (cpu == "aarch64") "natives-macos-arm64" else "natives-macos"
        "linux" -> if (cpu == "aarch64") "natives-linux-arm64" else "natives-linux"
        else -> null
    }
    if (lwjglNatives != null) {
        testRuntimeOnly("org.lwjgl:lwjgl:${libs.versions.lwjgl.get()}:$lwjglNatives")
        testRuntimeOnly("org.lwjgl:lwjgl-freetype:${libs.versions.lwjgl.get()}:$lwjglNatives")
    }
}

val androidNdk = if (family == "android") {
    val configured = listOf(
        System.getenv("ANDROID_NDK_HOME"),
        System.getenv("ANDROID_NDK_ROOT"),
        System.getenv("ANDROID_NDK"),
    ).filterNotNull().map(::File).firstOrNull(File::isDirectory)
    configured ?: System.getenv("ANDROID_HOME")?.let(::File)?.resolve("ndk")?.listFiles()
        ?.filter(File::isDirectory)
        ?.maxByOrNull { it.name }
} else {
    null
}

val nativePhysicsRoot = layout.projectDirectory.dir("academy_physics").asFile
val nativePhysicsBuild = layout.buildDirectory.dir("native-physics").get().asFile
val cargoDir = nativePhysicsBuild.resolve("cargo")
val rustupCargo = File(System.getProperty("user.home"),
    ".cargo/bin/" + if (family == "windows") "cargo.exe" else "cargo")
val localTools = rootProject.layout.buildDirectory.dir("native-physics-tools").get().asFile
val localCargo = localTools.resolve("standalone/bin/cargo.exe")
val cargo = providers.gradleProperty("academyCargo").getOrElse(
    when {
        family == "windows" && localCargo.isFile -> localCargo.absolutePath
        rustupCargo.isFile -> rustupCargo.absolutePath
        else -> "cargo"
    }
)
val cargoBin = File(cargo).parentFile
val rustc = providers.environmentVariable("RUSTC").getOrElse(
    cargoBin?.resolve(if (family == "windows") "rustc.exe" else "rustc")?.absolutePath ?: "rustc"
)
val rustVersion = providers.exec {
    workingDir(nativePhysicsRoot)
    commandLine(rustc, "--version")
}.standardOutput.asText.map { it.split(' ')[1] }
val cargoOffline = providers.gradleProperty("academyCargoOffline").orElse("false").get().toBoolean()
val physicsSources = files(
    listOf("Cargo.toml", "Cargo.lock", "rust-toolchain.toml", "ABI.md").map(nativePhysicsRoot::resolve),
    fileTree(nativePhysicsRoot.resolve("src")) { include("**/*.rs") },
)

fun Exec.configureCargo(vararg args: String) {
    workingDir(nativePhysicsRoot)
    val path = buildList {
        if (cargoBin != null) add(cargoBin.absolutePath)
        if (androidNdk != null) {
            val hostTag = when {
                System.getProperty("os.name").lowercase().startsWith("windows") -> "windows-x86_64"
                System.getProperty("os.name").lowercase().startsWith("mac") -> "darwin-x86_64"
                else -> "linux-x86_64"
            }
            add(androidNdk.resolve("toolchains/llvm/prebuilt/$hostTag/bin").absolutePath)
        }
        System.getenv("PATH")?.takeIf(String::isNotBlank)?.let(::add)
    }
    environment("PATH", path.joinToString(File.pathSeparator))
    environment("RUSTC", rustc)
    if (File(cargo) == localCargo) environment("CARGO_HOME", localTools.resolve("cargo"))
    if (androidNdk != null) {
        val hostTag = when {
            System.getProperty("os.name").lowercase().startsWith("windows") -> "windows-x86_64"
            System.getProperty("os.name").lowercase().startsWith("mac") -> "darwin-x86_64"
            else -> "linux-x86_64"
        }
        val toolchain = androidNdk.resolve("toolchains/llvm/prebuilt/$hostTag/bin")
        val api = 24
        val clang = when (cpu) {
            "aarch64" -> toolchain.resolve("aarch64-linux-android$api-clang")
            "x86_64" -> toolchain.resolve("x86_64-linux-android$api-clang")
            else -> error("Unsupported Android architecture: $cpu")
        }
        val targetEnv = target.uppercase().replace('-', '_')
        environment("CARGO_TARGET_${targetEnv}_LINKER", clang.absolutePath)
        environment("CC_${target.replace('-', '_')}", clang.absolutePath)
        environment("AR_${target.replace('-', '_')}", toolchain.resolve("llvm-ar").absolutePath)
    }
    val command = mutableListOf(cargo, *args, "--locked", "--target-dir", cargoDir.absolutePath)
    if (cargoOffline) command += "--offline"
    commandLine(command)
    val versionProvider = rustVersion
    inputs.property("rustVersion", versionProvider)
    doFirst {
        check(versionProvider.get() == "1.99.0") {
            "Expected Rust 1.99.0, got ${versionProvider.get()}"
        }
    }
}

val testNativePhysicsRust = tasks.register<Exec>("testNativePhysicsRust") {
    group = "verification"
    configureCargo("test")
    inputs.files(physicsSources)
}

val buildNativePhysics = tasks.register<Exec>("buildNativePhysics") {
    group = "native"
    mustRunAfter(testNativePhysicsRust)
    configureCargo("build", "--release", "--target", target)
    inputs.files(physicsSources)
    inputs.property("target", target)
    inputs.property("platform", platform)
    outputs.file(cargoDir.resolve("$target/release/$library"))
    val platformSupported = supportedPlatform
    val targetPlatform = platform
    doFirst {
        require(platformSupported) { "Unsupported native physics platform: $targetPlatform" }
    }
}

val generatedResources = layout.buildDirectory.dir("generated/native-resources")
val physicsOutput = generatedResources.map { it.dir("academy/native_physics/$platform").asFile }

val prepareNativePhysics = tasks.register("prepareNativePhysics") {
    group = "native"
    dependsOn(buildNativePhysics)
    val binary = cargoDir.resolve("$target/release/$library")
    val directory = physicsOutput.get()
    val libraryName = library
    val targetPlatform = platform
    val targetTriple = target
    val sourceRoot = nativePhysicsRoot
    val sourceEntries = physicsSources.files
        .sortedBy { it.relativeTo(sourceRoot).invariantSeparatorsPath }
        .map { it.relativeTo(sourceRoot).invariantSeparatorsPath to it }
    inputs.files(physicsSources)
    inputs.file(binary)
    inputs.property("target", targetTriple)
    inputs.property("platform", targetPlatform)
    outputs.files(directory.resolve("$libraryName.b64"), directory.resolve("academy_physics.properties"))
    doLast {
        val bytes = binary.readBytes()
        require(bytes.size in 1..(64 * 1024 * 1024))
        val hex = HexFormat.of()
        val sha256 = hex.formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))
        val sourceDigest = MessageDigest.getInstance("SHA-256")
        sourceEntries.forEach { (path, file) ->
            sourceDigest.update(path.toByteArray())
            sourceDigest.update(0.toByte())
            sourceDigest.update(file.readBytes())
        }
        directory.mkdirs()
        directory.resolve("$libraryName.b64").writeText(
            Base64.getMimeEncoder(76, byteArrayOf(10)).encodeToString(bytes) + "\n"
        )
        directory.resolve("academy_physics.properties").writeText(
            """
            format=academy-native-physics-v1
            abi=2
            engine=rapier3d-f64-0.36.1
            platform=$targetPlatform
            library=$libraryName
            sha256=$sha256
            rustVersion=1.99.0
            target=$targetTriple
            sourceSha256=${hex.formatHex(sourceDigest.digest())}
            """.trimIndent() + "\n"
        )
    }
}

val msdfSource = layout.projectDirectory.dir("msdfgen").asFile
val msdfBuild = layout.buildDirectory.dir("native-msdfgen/$platform").get().asFile
val msdfLibraryName = when (family) {
    "windows" -> "academy_msdfgen.dll"
    "macos" -> "libacademy_msdfgen.dylib"
    else -> "libacademy_msdfgen.so"
}
val msdfLibrary = msdfBuild.resolve(msdfLibraryName)
val cmake = providers.gradleProperty("academyCMake").getOrElse("cmake")
val msdfOutput = generatedResources.map { it.dir("academy/msdfgen/$platform").asFile }
val cmakeConfigureArgs = buildList {
    add("-S")
    add(msdfSource.absolutePath)
    add("-B")
    add(msdfBuild.absolutePath)
    add("-DCMAKE_BUILD_TYPE=Release")
    if (family == "android") {
        val ndk = androidNdk ?: error("Android NDK is required to build native/msdfgen for $platform")
        val abi = when (cpu) {
            "aarch64" -> "arm64-v8a"
            "x86_64" -> "x86_64"
            else -> error("Unsupported Android architecture: $cpu")
        }
        add("-DCMAKE_TOOLCHAIN_FILE=${ndk.resolve("build/cmake/android.toolchain.cmake")}")
        add("-DANDROID_ABI=$abi")
        add("-DANDROID_PLATFORM=android-24")
        add("-DANDROID_STL=c++_static")
    } else {
        if (family == "macos") {
            add("-DCMAKE_OSX_ARCHITECTURES=${if (cpu == "aarch64") "arm64" else "x86_64"}")
        }
        val javaHome = (
            System.getenv("JAVA_HOME")?.takeIf(String::isNotBlank)
                ?: System.getProperty("java.home")
        ).replace('\\', '/')
        add("-DJAVA_HOME=$javaHome")
    }
}

val configureAcademyMsdfgen = tasks.register<Exec>("configureAcademyMsdfgen") {
    group = "native"
    workingDir(msdfSource)
    commandLine(listOf(cmake) + cmakeConfigureArgs)
    inputs.file(msdfSource.resolve("CMakeLists.txt"))
    inputs.property("platform", platform)
    inputs.property("cmake", cmake)
    inputs.property("cmakeArgs", cmakeConfigureArgs)
    outputs.file(msdfBuild.resolve("CMakeCache.txt"))
}

val buildAcademyMsdfgen = tasks.register<Exec>("buildAcademyMsdfgen") {
    group = "native"
    dependsOn(configureAcademyMsdfgen)
    workingDir(msdfSource)
    commandLine(
        cmake, "--build", msdfBuild.absolutePath, "--config", "Release", "--parallel"
    )
    inputs.dir(msdfSource)
    inputs.dir(rootProject.file("thirdparty/msdfgen"))
    inputs.property("platform", platform)
    inputs.property("cmakeArgs", cmakeConfigureArgs)
    outputs.file(msdfLibrary)
    val platformSupported = supportedPlatform
    val targetPlatform = platform
    doFirst {
        require(platformSupported) { "Unsupported native msdfgen platform: $targetPlatform" }
    }
}

val prepareAcademyMsdfgen = tasks.register("prepareAcademyMsdfgen") {
    group = "native"
    dependsOn(buildAcademyMsdfgen)
    val sourceLibrary = msdfLibrary
    val sourceLibraryName = sourceLibrary.name
    val directory = msdfOutput.get()
    val outputLibrary = directory.resolve(sourceLibraryName)
    val targetPlatform = platform
    inputs.file(sourceLibrary)
    inputs.property("platform", targetPlatform)
    outputs.files(outputLibrary, directory.resolve("academy_msdfgen.properties"))
    doLast {
        directory.mkdirs()
        sourceLibrary.copyTo(outputLibrary, overwrite = true)
        val digest = HexFormat.of().formatHex(
            MessageDigest.getInstance("SHA-256").digest(outputLibrary.readBytes())
        )
        directory.resolve("academy_msdfgen.properties").writeText(
            """
            format=academy-native-msdfgen-v1
            platform=$targetPlatform
            library=$sourceLibraryName
            sha256=$digest
            """.trimIndent() + "\n"
        )
    }
}

val externalNativeResources = providers.gradleProperty("academyNativeResources").orNull?.let(rootProject::file)

tasks.named<ProcessResources>("processResources") {
    from(legacyBridge.output.classesDirs) {
        include("**/FfmPhysicsAccess.class")
        eachFile { path = "academy/native_physics/FfmPhysicsAccess.bin" }
    }
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    includeEmptyDirs = false
    doFirst {
        destinationDir.resolve("academy/native_physics").deleteRecursively()
        destinationDir.resolve("academy/msdfgen").deleteRecursively()
    }
    if (externalNativeResources == null) {
        dependsOn(prepareNativePhysics, prepareAcademyMsdfgen)
        from(physicsOutput) { into("academy/native_physics/$platform") }
        from(msdfOutput) { into("academy/msdfgen/$platform") }
    } else {
        from(externalNativeResources)
    }
    from(rootProject.file("thirdparty/msdfgen/LICENSE.txt")) {
        into("thirdparty/licenses")
        rename { "LICENSE-msdfgen" }
    }
}

tasks.check {
    dependsOn(testNativePhysicsRust)
}
