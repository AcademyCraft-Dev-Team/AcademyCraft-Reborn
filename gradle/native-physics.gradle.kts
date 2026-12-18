import java.security.MessageDigest
import java.util.Base64
import java.util.HexFormat

run {
    val os = System.getProperty("os.name").lowercase()
    val vm = System.getProperty("java.vm.name", "").lowercase()
    val host = when {
        os.startsWith("windows") -> "windows"
        os.startsWith("android") || vm.contains("dalvik") || vm.contains("android") || vm == "art"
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
    val platform = providers.gradleProperty("academyNativePlatform").getOrElse("$host-$arch")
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
    val nativeRoot = rootProject.file("native/academy_physics")
    val sources = files(
        listOf("Cargo.toml", "Cargo.lock", "rust-toolchain.toml", "ABI.md").map(nativeRoot::resolve),
        fileTree(nativeRoot.resolve("src")).matching { include { it.isDirectory || it.name.endsWith(".rs") } }
    )
    val buildDir = rootProject.layout.buildDirectory.dir("native-physics").get().asFile
    val cargoDir = buildDir.resolve("cargo")
    val cargo = providers.gradleProperty("academyCargo").getOrElse("cargo")
    val bin = File(cargo).parentFile
    val rustc = providers.environmentVariable("RUSTC").getOrElse(
        bin?.resolve(if (host == "windows") "rustc.exe" else "rustc")?.absolutePath ?: "rustc"
    )
    val version = providers.exec {
        workingDir(nativeRoot)
        commandLine(rustc, "--version")
    }.standardOutput.asText.map { it.split(' ')[1] }

    fun Exec.configureCargo(vararg args: String) {
        workingDir(nativeRoot)
        if (bin != null) environment("PATH", bin.absolutePath + File.pathSeparator + System.getenv("PATH"))
        environment("RUSTC", rustc)
        commandLine(cargo, *args, "--locked", "--offline", "--target-dir", cargoDir.absolutePath)
        inputs.property("rustVersion", version)
        doFirst {
            check(version.get() == "1.99.0") { "Expected Rust 1.99.0, got ${version.get()}" }
        }
    }

    val testRust = tasks.register<Exec>("testNativePhysicsRust") {
        group = "verification"
        configureCargo("test")
    }

    val buildRust = tasks.register<Exec>("buildNativePhysics") {
        group = "academy"
        mustRunAfter(testRust)
        require(family in setOf("windows", "linux", "macos", "android") && cpu in setOf("x86_64", "aarch64")) {
            "Unsupported native physics platform: $platform"
        }
        configureCargo("build", "--release", "--target", target)
        inputs.files(sources)
        inputs.property("target", target)
        outputs.file(cargoDir.resolve("$target/release/$library"))
    }

    val resources = layout.projectDirectory.dir("src/main/resources/academy/native_physics")
    val prepare = tasks.register("prepareNativePhysics") {
        group = "academy"
        dependsOn(buildRust)
        val binary = cargoDir.resolve("$target/release/$library")
        val directory = resources.dir(platform).asFile
        val envelope = directory.resolve("$library.b64")
        val manifest = directory.resolve("academy_physics.properties")
        inputs.files(sources)
        inputs.file(binary)
        inputs.property("target", target)
        outputs.files(envelope, manifest)
        doLast {
            val bytes = binary.readBytes()
            require(bytes.size in 1..(64 * 1024 * 1024))
            val hex = HexFormat.of()
            val sha256 = hex.formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))
            val digest = MessageDigest.getInstance("SHA-256")
            sources.files.sortedBy { it.relativeTo(nativeRoot).invariantSeparatorsPath }.forEach {
                digest.update(it.relativeTo(nativeRoot).invariantSeparatorsPath.toByteArray())
                digest.update(0.toByte())
                digest.update(it.readBytes())
            }
            directory.mkdirs()
            envelope.writeText(Base64.getMimeEncoder(76, byteArrayOf(10)).encodeToString(bytes) + "\n")
            manifest.writeText(
                """
                format=academy-native-physics-v1
                abi=2
                engine=rapier3d-f64-0.36.1
                platform=$platform
                library=$library
                sha256=$sha256
                rustVersion=1.99.0
                target=$target
                sourceSha256=${hex.formatHex(digest.digest())}
                """.trimIndent() + "\n"
            )
        }
    }
    tasks.named("processResources") { mustRunAfter(prepare) }
}
