[🇨🇳 简体中文](README.zh-CN.md) | [🇺🇸 English](README.md)

# AcademyCraft-Reborn

A Minecraft mod about Academy City, for NeoForge.

The project is currently in the early development stage and is not playable. Developers are welcome to participate in
the development.

## Downloads & Community

* **Latest Builds**: [GitHub Actions](https://github.com/AcademyCraft-Dev-Team/AcademyCraft-Reborn/actions)
* **Community (QQ Group)**: `217327418`

## For Developers

We recommend IntelliJ IDEA. JetBrains Runtime 25 is required.

For [local verification](docs/README.md#本地验证), use `./dev` on Linux or `.\dev.cmd` in Windows PowerShell or Command
Prompt. Both use Python 3.10+ and the same Gradle tasks. Run the build once online before using the offline verification
commands.

### If you need to use ClientDevWithRenderDoc to run the game:

Run the setup command for your platform, then launch `ClientDevWithRenderDoc` in the IDE or run the Gradle task
`:mod:runClientDevWithRenderDoc`.

```bash
./gradlew :mod:setupRenderDoc
```

```powershell
.\gradlew.bat :mod:setupRenderDoc
```

### How to build?

Gradle builds the bundled MisakaNetwork 26.4.1.1 from source in `:misaka-network` (MIT, based on [c8f7f0a](https://github.com/AcademyCraft-Dev-Team/MisakaNetwork/commit/c8f7f0a)).

The `:native` project builds and packages the physics and font libraries for the host platform. It requires JetBrains Runtime 25, Rust 1.99.0, CMake 3.15 or newer and a C++ compiler with JNI headers. LWJGL provides FreeType. CI packages Windows x86-64, macOS arm64 and x86-64, Android arm64 and Linux x86-64.

Clone with `git clone --recurse-submodules` or initialize msdfgen in an existing checkout before building.

```bash
git submodule update --init --recursive
./gradlew :mod:build
```

On Windows x64, install Visual Studio Build Tools with Desktop development with C++, the Windows SDK and the MSVC Rust
toolchain. Set `JAVA_HOME` to a JBR 25 SDK with JNI headers. From the project root, run

```powershell
git submodule update --init --recursive
.\gradlew.bat :mod:build
```

For the shader compatibility client, run `./gradlew build publishToMavenLocal` in the Vitrail 26.4.1 checkout, then run `./gradlew -DisCompat=true :addon:runClient` here.

## License

This project is licensed under the **GPL-3.0**.
