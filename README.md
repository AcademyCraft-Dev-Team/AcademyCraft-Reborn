[🇨🇳 简体中文](README.zh-CN.md) | [🇺🇸 English](README.md)

# AcademyCraft-Reborn

A Minecraft mod about Academy City, for NeoForge.

The project is currently in the early development stage and is not playable. Developers are welcome to participate in the development.

## Downloads & Community

* **Latest Builds**: [GitHub Actions](https://github.com/AcademyCraft-Dev-Team/AcademyCraft-Reborn/actions)
* **Community (QQ Group)**: `217327418`

## For Developers
We recommend IntelliJ IDEA. JetBrains Runtime 25 is required.

### If you need to use ClientDevWithRenderDoc to run the game:
```bash
./gradlew :mod:setupRenderDoc
```

### How to build?

Gradle uses MisakaNetwork 26.4.1.0 from `gradle/vendor` (MisakaNetwork commit `4c5b385`) unless you have published that version to Maven Local.

The `:native` project builds and packages the physics and font libraries for the host platform. It requires JetBrains Runtime 25, Rust 1.99.0, CMake 3.15 or newer and a C++ compiler with JNI headers. LWJGL provides FreeType. CI packages Windows x86-64, macOS arm64 and x86-64, Android arm64 and Linux x86-64.

Clone with `git clone --recurse-submodules` or initialize msdfgen in an existing checkout before building.

```bash
git submodule update --init --recursive
./gradlew :mod:build
```

For the shader compatibility client, run `./gradlew build publishToMavenLocal` in the Vitrail 26.4.1 checkout, then run `./gradlew -DisCompat=true :addon:runClient` here.

## License
This project is licensed under the **GPL-3.0**.
