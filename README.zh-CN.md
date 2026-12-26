[🇺🇸 English](README.md) | [🇨🇳 简体中文](README.zh-CN.md)

# AcademyCraft-Reborn

一个关于学园都市的 Minecraft 模组，适用于 NeoForge。

项目目前处于早期开发阶段，无法进行游玩，欢迎各位开发者参与开发。

## 下载与社区

* **最新构建**: [GitHub Actions](https://github.com/AcademyCraft-Dev-Team/AcademyCraft-Reborn/actions)
* **社区 (QQ 群)**: `217327418`

## 开发者指南

提交改动、跨 MC 版本移植和发布请参阅 [Git 工作流](docs/GIT_WORKFLOW.zh-CN.md)。

推荐 IntelliJ IDEA，并且需要 JetBrains Runtime 25。

Windows 上由 Gradle 启动的游戏客户端默认使用 ZGC。可用 `-PacademyClientZgc=false` 恢复 JVM 默认的垃圾回收器。

Gradle 启动默认关闭增强类重定义。需要 IDE 的结构性热替换时，显式使用：

```bash
./gradlew runClientDev -DisDev=true -PacademyEnhancedHotSwap=true
```

### 如果你需要使用 ClientDevWithRenderDoc 运行游戏
```bash
./gradlew setupRenderDoc
```

### 如何构建？

`:native` 子项目为当前系统和架构编译并打包物理与字体原生库。构建需要 JetBrains Runtime 25、Rust 1.99.0、CMake 3.15 或更高版本，以及带 JNI 头文件的 C++ 编译器。FreeType 由 LWJGL 提供。CI 打包 Windows x86-64、macOS arm64 和 x86-64、Android arm64 以及 Linux x86-64。

克隆时使用 `git clone --recurse-submodules` 拉取 msdfgen。已有工作区在构建前执行以下命令。

```bash
git submodule update --init --recursive
./gradlew build
```

## 许可证
本项目属于 **GPL-3.0** 许可证。
