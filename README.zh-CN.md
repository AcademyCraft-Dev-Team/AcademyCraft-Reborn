[🇺🇸 English](README.md) | [🇨🇳 简体中文](README.zh-CN.md)

# AcademyCraft-Reborn

一个关于学园都市的 Minecraft 模组，适用于 Minecraft 1.21.1 和 NeoForge 21.1.269。运行时请同时安装 Kotlin for Forge 5.13.0。

项目目前处于早期开发阶段，无法进行游玩，欢迎各位开发者参与开发。

## 下载与社区

* **最新构建**: [GitHub Actions](https://github.com/AcademyCraft-Dev-Team/AcademyCraft-Reborn/actions)
* **社区 (QQ 群)**: `217327418`

## 开发者指南
推荐 IntelliJ IDEA。需要 JDK 21。

### 如果你需要使用 ClientDevWithRenderDoc 运行游戏
```bash
./gradlew :mod:setupRenderDoc
```

### 如何构建？

原生桥接由 `:native` Gradle 子项目构建并合并进模组 JAR。构建需要 JDK 21、Rust 1.99.0、CMake 3.15 或更高版本，以及带 JNI 头文件的 C++ 编译器。轮廓数据来自 LWJGL FreeType，因此系统不需要安装 FreeType。
本地构建只编译当前操作系统和架构的原生库。GitHub 工作流打包 Windows x86-64、macOS arm64 和 x86-64、Android arm64 以及 Linux x86-64。

克隆时使用 `git clone --recurse-submodules` 拉取 msdfgen。已有的克隆可以在项目根目录执行以下命令。

```bash
git submodule update --init --recursive
./gradlew :mod:build :addon:build
```

## 许可证
本项目属于 **GPL-3.0** 许可证。
