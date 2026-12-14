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

```bash
./gradlew build
```

## License
This project is licensed under the **GPL-3.0**.
