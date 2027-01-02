# 官方附属的公共 API 边界

未元物质与心理掌握共用一个可选附属。核心提供类型和服务，附属负责自己的注册、技能与资源。核心不需要加载附属才能创建这些服务。

| 用途                               | 入口                                                                                                              |
|------------------------------------|-------------------------------------------------------------------------------------------------------------------|
| 能力分类、技能注册与开发配置       | `org.academy.api.common.ability`，参见 `AddonAbilityCategories`、`AddonAbilityProfiles` 和 `AcademyAddonRegister` |
| 服务端上下文、资源、扩展数据与存档 | `AcademyServices.ABILITIES`，使用 `ServerAbilities`、`AbilityPlayerData` 和 `AbilitySave` 视图                    |
| 战斗判定、世界操作和内置技能交互   | `AcademyServices.COMBAT`、`WORLD_ACTIONS` 和 `SKILL_ACTIONS`                                                      |
| 精密操作节点、定义、编译与文档编辑 | `AcademyServices.PROGRAM_CATALOGS`，参见 `AddonPrograms`                                                          |
| 服务端校验、目标查询、执行和调度   | `AcademyServices.PROGRAM_RUNTIME`，节点通过 `ProgramRuntime.NodeHandler` 接收执行上下文                           |
| 客户端表现、程序编辑器与模板       | `AcademyPresentation.PRESENTATION` 和 `PROGRAM_EDITORS`，仅在客户端加载                                           |
| 服务端 GameTest 夹具               | `AcademyServices.ABILITY_TESTS`                                                                                   |

`org.academy` 下的服务类负责绑定核心实现。接口、共享数据类型与通用算法位于 `org.academy.api`
。目录、定义和编辑文档由同一套目录服务创建；通过构建器和工厂取得这些视图，不自行实现或向下转型。

`:mod:verifyApiBoundary` 在主模组 `check` 时检查公共 API 源码，禁止反向引用实现包。

运行 `.\gradlew.bat :addon:verifyPublicApi` 检查主源码、测试源码和对应的 Java/Kotlin 字节码。该任务已接入 `:addon:check`
，即使源代码没有显式导入内部类，也会检查编译后方法签名等位置的内部包引用。
