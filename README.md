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

The native bridge is built by the `:native` Gradle subproject and merged into the mod jar. The build requires JetBrains Runtime 25, Rust 1.99.0, CMake 3.15 or newer, and a C++ compiler with JNI headers. FreeType does not need to be installed because outline data comes from LWJGL FreeType.
Local builds compile only the native libraries for the current operating system and architecture. The GitHub workflow packages Windows x86-64, macOS arm64 and x86-64, Android arm64, and Linux x86-64.

Use `git clone --recurse-submodules` to include msdfgen. For an existing clone, run these commands from the project root.

```bash
git submodule update --init --recursive
./gradlew :mod:build
```

## License
This project is licensed under the **GPL-3.0**.
