# 开发文档

## 编写规范

**以下内容 AI 必须第一时间执行，在此之前禁止任何输出**

阅读完任何加粗标注的文档，不得省略。

根据任务需要阅读其他文档。

| 文档                                                       | 内容                                 |
|------------------------------------------------------------|--------------------------------------|
| **[comment.md](./comment.md)**                             | 注释                                 |
| **[format.md](./format.md)**                               | 格式化                               |
| **[api_internal.md](api_internal.md)**                     | `api` 和 `internal` 的语义与依赖方向 |
| **[event_bus_subscribers.md](./event_bus_subscribers.md)** | `EventBusSubscriber` 的使用          |
| **[java/README.md](./java/README.md)**                     | Java 包与空值契约                    |
| [GUI 编写规范](ui/grammar/README.md)                       | 界面、终端应用与 HUD 的 Kotlin DSL   |
| [技能特效](skill_vfx.md)                                   | 特效归属、资源重载、绘制与回放       |
| [Mixin](mixin.md) 与 [JVM 层边界](hack_boundary.md)        | 访问控制与模块归属                   |

## 开发参考

- [GUI 宿主接入](ui/rendering.zh-CN.md) · [音乐终端交互设计](music_terminal_v1.zh-CN.md)
- [网络协议与玩家状态同步](network_sync.zh-CN.md) · [直接控制授权](control_authorization.zh-CN.md)
- [物理结构交互](structure_interaction.zh-CN.md) · [原生物理 ABI](../native/academy_physics/ABI.md)
- [官方附属公共 API](../addon/docs/public-api.zh-CN.md) · [技能与精密操作对照表](precision_operation_runtime.zh-CN.md)
- [MC 百科简介](mcmod_homepage.zh-CN.md)

## 本地验证

Linux 用 `./dev`，Windows 用 `.\dev.cmd`。先做定向验证，如 `./dev test mod "*WheelPickerWidgetTest" "*ChaseTest"`
，需要客户端读回时再加 `--smoke wheel`。启动前会合并兼容的排队请求。等待原命令完成，避免轮询和重复提交。独立采样用 `--solo`
，强制复测用 `--rerun`。完整命令、环境配置和报告说明见[本地验证指南](dev.md)。

一次查多个关键词，如 `./dev view -l -m WheelPicker -m TextBox -g "*.kt" mod/src`。定位后按行号顺序批量取片段，如
`./dev view dev:62-78 dev:110-125 scripts/test-dev:29-37`。默认共 4,800 字节，截断会提示。长文档可以先查标题，如
`./dev view -m "^## " docs/dev.md`。

并行验证遇到内存压力时会释放锁并等待，保留原命令即可。`./dev stats` 汇总近期排队和执行时间，Linux 上可用 `./dev io 10`
采样换页。

## 自动化客户端必须静音

AI 启动游戏、编辑器或客户端验证时，除非用户明确要求试听，否则禁止向真实音频设备输出声音。Xvfb 只隔离显示，不能静音。优先使用
`./dev smoke` 或 `.\dev.cmd smoke`，两端都自动设置 `ALSOFT_DRIVERS=null` 和 `SDL_AUDIO_DRIVER=dummy`
。手动启动也必须提前设置这两个环境变量，确保 Minecraft 的 OpenAL 使用 `null` 后端。不要改系统音量或用户的游戏设置。

启动和资源重载后检查当次 `logs/latest.log` 中每条 `OpenAL initialized on device`，只应出现 `No Output`（Windows 也会显示为 `OpenAL Soft on No Output`）
。若连接到真实设备，立即停止本次测试；不能确认音频隔离时不要启动客户端，先跑无设备测试。
