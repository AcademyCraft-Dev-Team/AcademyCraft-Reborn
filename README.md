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

Use JDK 25. Gradle uses MisakaNetwork 26.4.1.0 from `gradle/vendor` (MisakaNetwork commit `4c5b385`) unless you have published that version to Maven Local.

```bash
./gradlew :mod:build
```

For the shader compatibility client, run `./gradlew build publishToMavenLocal` in the Vitrail 26.4.1 checkout, then run `./gradlew -DisCompat=true :addon:runClient` here.

## License
This project is licensed under the **GPL-3.0**.
