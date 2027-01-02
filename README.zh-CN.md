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

Gradle 从 `:misaka-network` 子项目构建随附的御坂网络 26.4.1.1（MIT，基于 [c8f7f0a](https://github.com/AcademyCraft-Dev-Team/MisakaNetwork/commit/c8f7f0a)）。

`:native` 子项目为当前系统和架构编译并打包物理与字体原生库。构建需要 JetBrains Runtime 25、Rust 1.99.0、CMake 3.15 或更高版本，以及带 JNI 头文件的 C++ 编译器。FreeType 由 LWJGL 提供。CI 打包 Windows x86-64、macOS arm64 和 x86-64、Android arm64 以及 Linux x86-64。

克隆时使用 `git clone --recurse-submodules` 拉取 msdfgen。已有工作区在构建前执行以下命令。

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

需要测试光影兼容时，在 Vitrail 的 26.4.1 工作区执行 `./gradlew build publishToMavenLocal`，再回到本项目执行 `./gradlew -DisCompat=true :addon:runClient`。

## 许可证

本项目属于 **GPL-3.0** 许可证。
