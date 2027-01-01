[🇺🇸 English](README.md) | [🇨🇳 简体中文](README.zh-CN.md)

# AcademyCraft-Reborn

一个关于学园都市的 Minecraft 模组，适用于 NeoForge。

项目目前处于早期开发阶段，无法进行游玩，欢迎各位开发者参与开发。

## 下载与社区

* **最新构建**: [GitHub Actions](https://github.com/AcademyCraft-Dev-Team/AcademyCraft-Reborn/actions)
* **社区 (QQ 群)**: `217327418`

## 开发者指南

推荐 IntelliJ IDEA。需要 JetBrains Runtime 25。

本地验证在 Linux 使用 `./dev`，在 Windows PowerShell 或 cmd 使用 `.\dev.cmd`
。参见[本地验证命令和环境准备](docs/README.md#本地验证)。

### 如果你需要使用 ClientDevWithRenderDoc 运行游戏

先运行对应平台的准备命令，之后在 IDE 启动 `ClientDevWithRenderDoc` 或通过 Gradle 运行 `:mod:runClientDevWithRenderDoc`。

```bash
./gradlew :mod:setupRenderDoc
```

```powershell
.\gradlew.bat :mod:setupRenderDoc
```

### 如何构建？

原生桥接由 `:native` Gradle 子项目构建并合并进模组 JAR。构建需要 JetBrains Runtime 25、Rust 1.99.0、CMake 3.15 或更高版本，以及带
JNI 头文件的 C++ 编译器。轮廓数据来自 LWJGL FreeType，因此系统不需要安装 FreeType。
本地构建只编译当前操作系统和架构的原生库。GitHub 工作流打包 Windows x86-64、macOS arm64 和 x86-64、Android arm64 以及 Linux
x86-64。

克隆时使用 `git clone --recurse-submodules` 拉取 msdfgen。已有的克隆可以在项目根目录执行以下命令。

```bash
git submodule update --init --recursive
./gradlew :mod:build
```

Windows x64 请安装带 C++ 桌面开发组件的 Visual Studio Build Tools、Windows SDK 和 MSVC 版 Rust 工具链。将 `JAVA_HOME` 指向带
JNI 头文件的 JBR 25，再从仓库根目录运行

```powershell
git submodule update --init --recursive
.\gradlew.bat :mod:build
```

## 许可证

本项目属于 **GPL-3.0** 许可证。
