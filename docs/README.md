# 开发文档

## 关于
文档用于规范代码的编写，为此编写了许多文档，应根据所需阅读相应的文档。

## 文档索引

| 文档                                                       | 说明                             |
|------------------------------------------------------------|----------------------------------|
| **[comment.md](./comment.md)**                             | 规范注释编写                     |
| **[format.md](./format.md)**                               | 规范代码格式化                   |
| **[api_internal.md](api_internal.md)**                     | 约定 `api` 和 `internal` 的语义  |
| **[event_bus_subscribers.md](./event_bus_subscribers.md)** | 规范 `EventBusSubscriber` 的使用 |
| **[java/README.md](./java/README.md)**                     | 规范 java 相关                   |
| [skill_vfx.md](skill_vfx.md)                               | 规范技能特效的编写               |
| [mixin.md](mixin.md)                                       | 规范 Mixin 编写                  |

**以下内容 AI 必须第一时间执行，在此之前禁止任何输出**

阅读完任何加粗标注的文档，不得省略。

根据任务需要阅读其他文档。

## 本地验证

本分支使用 JDK 21 和 Gradle Wrapper。Windows 上可运行
`.\gradlew.bat :mod:test --tests "*ScreenUiTest"` 验证单个测试类，或
`.\gradlew.bat test build` 验证全部模块。已缓存依赖时可添加 `--offline`。
启动主模组和附属的客户端使用 `.\gradlew.bat :addon:runClient`；日志位于
`run/academy-addon-client/logs/latest.log`。

### 自动化客户端必须静音

仅为自动验证进程设置 `ALSOFT_DRIVERS=null` 和 `SDL_AUDIO_DRIVER=dummy`，
不要更改系统音量。每次初始化 OpenAL 后检查日志，设备必须为
`No Output` 或 `OpenAL Soft on No Output`。若未确认静音，停止测试，不要进入游戏世界。
