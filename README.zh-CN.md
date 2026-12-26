[🇺🇸 English](README.md) | [🇨🇳 简体中文](README.zh-CN.md)

# AcademyCraft-Reborn

一个关于学园都市的 Minecraft 模组，适用于 NeoForge。

项目目前处于早期开发阶段，无法进行游玩，欢迎各位开发者参与开发。

## 下载与社区

* **最新构建**: [GitHub Actions](https://github.com/AcademyCraft-Dev-Team/AcademyCraft-Reborn/actions)
* **社区 (QQ 群)**: `217327418`

## 开发者指南
推荐 IntelliJ IDEA。需要 JetBrains Runtime 25。

### 如果你需要使用 ClientDevWithRenderDoc 运行游戏
```bash
./gradlew :mod:setupRenderDoc
```

### 如何构建？

使用 JDK 25。在御坂网络的 26.4.1 工作区执行 `./gradlew :core:build :core:publishToMavenLocal`，将网络库安装到本地 Maven 仓库。随后回到本项目执行构建。

```bash
./gradlew :mod:build
```

需要测试光影兼容时，在 Vitrail 的 26.4.1 工作区执行 `./gradlew build publishToMavenLocal`，再回到本项目执行 `./gradlew -DisCompat=true :addon:runClient`。

## 许可证
本项目属于 **GPL-3.0** 许可证。
