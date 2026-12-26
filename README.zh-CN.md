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

Gradle 优先使用本地 Maven 仓库中的御坂网络 26.4.1.0，缺失时使用 `gradle/vendor` 中随项目提供的版本（MisakaNetwork 提交 `4c5b385`）。

`:native` 子项目为当前系统和架构编译并打包物理与字体原生库。构建需要 JetBrains Runtime 25、Rust 1.99.0、CMake 3.15 或更高版本，以及带 JNI 头文件的 C++ 编译器。FreeType 由 LWJGL 提供。CI 打包 Windows x86-64、macOS arm64 和 x86-64、Android arm64 以及 Linux x86-64。

克隆时使用 `git clone --recurse-submodules` 拉取 msdfgen。已有工作区在构建前执行以下命令。

```bash
git submodule update --init --recursive
./gradlew :mod:build
```

需要测试光影兼容时，在 Vitrail 的 26.4.1 工作区执行 `./gradlew build publishToMavenLocal`，再回到本项目执行 `./gradlew -DisCompat=true :addon:runClient`。

## 许可证
本项目属于 **GPL-3.0** 许可证。
