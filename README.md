[🇨🇳 简体中文](README.zh-CN.md) | [🇺🇸 English](README.md)

# AcademyCraft-Reborn

A Minecraft mod about Academy City, for NeoForge.

The project is currently in the early development stage and is not playable. Developers are welcome to participate in the development.

## Downloads & Community

* **Latest Builds**: [GitHub Actions](https://github.com/AcademyCraft-Dev-Team/AcademyCraft-Reborn/actions)
* **Community (QQ Group)**: `217327418`

## For Developers

See the [Git workflow (Chinese)](docs/GIT_WORKFLOW.zh-CN.md) for contributions, Minecraft version ports and releases.

We recommend IntelliJ IDEA, and it requires JetBrains Runtime 25.

On Windows, Gradle launches game clients with ZGC. Pass `-PacademyClientZgc=false` to use the JVM's default collector.

Enhanced class redefinition is disabled by default for Gradle runs. Enable structural IDE HotSwap explicitly when needed:

```bash
./gradlew runClientDev -DisDev=true -PacademyEnhancedHotSwap=true
```

### If you need to use ClientDevWithRenderDoc to run the game:
```bash
./gradlew setupRenderDoc
```

### How to build?

The `:native` project builds and packages the physics and font libraries for the host platform. It requires JetBrains Runtime 25, Rust 1.99.0, CMake 3.15 or newer and a C++ compiler with JNI headers. LWJGL provides FreeType. CI packages Windows x86-64, macOS arm64 and x86-64, Android arm64 and Linux x86-64.

Clone with `git clone --recurse-submodules` or initialize msdfgen in an existing checkout before building.

```bash
git submodule update --init --recursive
./gradlew build
```

## License
This project is licensed under the **GPL-3.0**.
