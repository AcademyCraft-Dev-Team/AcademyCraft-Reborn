# AcademyCraft-Reborn 26.2 → 26.3 迁移计划

本计划作为 `26.2` 向 `26.3` 迁移的执行蓝图，基线分支为 `upstream/26.2`（`17696af2d`）与 `upstream/26.3`（`d0abe464d`）。

## 一、必须遵守的基线规范与六项核心原则

所有迁移代码必须同时遵守：
- `26.2` 分支 [GIT_WORKFLOW.zh-CN.md](../../AcademyCraft-Reborn-26.2/docs/GIT_WORKFLOW.zh-CN.md) 的多版本协作流程；
- `26.3` 分支 [AGENTS.md](../AGENTS.md) 与 [docs/README.md](./README.md) 强制规范（AI 禁止写注释、`@EventBusSubscriber` 不写 `modid`、所有 Java 包必须提供 `@NullMarked` 的 `package-info.java` 且仅使用 `org.jspecify.annotations.Nullable`、单向 `api` ← `internal` 边界、原则上不使用 SPI）；
- 以下六项迁移核心原则（冲突处以此为准）：

1. **官方整合附属（`addon/`）**：未元物质（Darkmatter）与心理掌握（MentalOut）作为**一个整体的可选官方附属**发布，在同仓库新建 `addon/` 子模块开发与构建。
2. **功能完整性、通用提取与注入分级**：
   - 优先确保功能完整性；重复构造逻辑凡可抽象为通用方法者一律标准化提取。
   - 功能实现优先使用 Mixin；原则上禁止 Mixin `Accessor`，改用 `accesstransformer.cfg` 替代。
   - 必要时允许使用少量可控的 NeoForge Coremod（`ClassProcessorProvider`）进行加载时类转换，**所有 Coremod 统一归属 `hack/` 子项目（`mod/` 不包含任何 Coremod）**，严格遵守 `docs/hack_boundary.md` 原始边界；
   - **每个位于 `hack/` 的 Coremod 都必须在 `mod/` 中提供基于 Mixin 或 AccessTransformer 的降级方案**，确保未安装 `hack/` 时基础能力完整可用、不崩溃，安装 `hack/` 后平滑升级且不重复触发。
3. **第三方模组 Mixin / 反射红线**：
   - 未经授权，禁止针对特定第三方模组编写 Mixin 或定向反射（如 `WorldWeaverConfigTransformer` 须从 `26.3/hack` 移除；Sable 等独立兼容在仓库外维护）。
   - 对 MC 主体及本项目显式前置依赖的 Mixin / 反射不受此限制。
   - 允许通用特征匹配反射（如外部 Attachment 数值字段扫描与屏蔽），但**必须具备失效降级处理**，保证功能完整且不崩溃。
4. **物理化结构原生动态库加载**：
   - 物理化结构所需的开源动态库（`academy_physics`）须采用稳定、安全且兼容 Windows / Linux / macOS / Android 的多平台加载方式（优先改造为标准 JNI + `System.load`，规避 FFM 在 Android 启动器上的限制）；
   - 仅针对该原生动态库加载部分，必要时经明确授权后允许突破第 2 条常规限制。
5. **高难度底层技术禁令**：
   - `Unsafe`、`javaagent`、`JNA`、`FFM` 等动态分析/动态调整技术，原则上禁止在官方主项目（`mod/`、`editor/`、`hack/`）及官方附属（`addon/`）中采用；
   - 个人开发的非官方附属（如 `inverse-reasoning` 逆推理附属）可按需使用。
6. **整洁提交推送策略**：
   - 向远端 `26.3` 分支推送前，清理开发期的中间调试与碎提交，仅推送通过验收的最新整洁版本，避免携带过多历史负担。

---

## 二、26.2 与 26.3 现状差异盘点

| 维度 | `26.2`（`17696af2d`） | `26.3`（`d0abe464d`） | 迁移处置 |
| :--- | :--- | :--- | :--- |
| 构建与依赖 | 单模块根工程，MC `26.2.0` / NeoForge `26.2.0.70` | 多模块 `:mod`/`:editor`/`:hack`，MC `26.3` / NeoForge `26.3.0.103` / JUnit `6.1.3` | 沿用 `26.3` 多模块架构并新增 `:addon` |
| 主源码规模 | `src/main` 4030 文件（含 267 Kotlin） | `mod/src/main` 2723 文件（含 252 Kotlin） | 按功能域逐波次移植 |
| 仅 `26.2` 存在的包 | `arc`、`authority`、`erosion`、`gui`、`misaka`、`physics`、`sublevel`、`time`、`ability/external`、`ability/spatial` | 尚未移植 | 按 Wave 3–4 移植 |
| `structure/` | 156 文件（含原生 SubLevel/物理化/恢复/损害管道） | 9 文件 | Wave 4 完整移植并改造跨平台原生库加载 |
| `ability/program/` | 116 文件（含跨越深渊无限距离、跨维投影、三页互跳、结构节点、动态数值） | 55 文件 | Wave 3 补齐差异 |
| `darkmatter` & `mentalout` | 内置主模组（44 + 73 文件） | 仍在 `mod/` 内（57 + 76 文件） | Wave 1 合并提取至 `addon/` |
| Mixin `@Accessor`/`@Invoker` | 52 个文件 | 1 个（`LivingEntityDamageInvoker`），AT 已有 75 行 | 移植时全部转为 `accesstransformer.cfg` |
| Coremod 变换器 | 7 个核心 Transformer | 4 个（含待移除的 `WorldWeaverConfigTransformer`） | 全部统一归属 `hack/`，并在 `mod/` 为每个 Coremod 提供 Mixin/AT 降级方案 |
| 原生动态库加载 | `native/academy_physics` + `FfmPhysicsAccess.bin`（FFM） | 无 `native/` | Wave 4 升级为多平台标准 JNI 加载（或经授权评估） |

---

## 三、Coremod 归属清单（全量归 `hack/` + `mod/` Mixin/AT 降级）

| 变换器 | 所属功能 | 目标归属 | `mod/` 降级方案与说明 |
| :--- | :--- | :--- | :--- |
| `TemporalBoundaryTransformer` + `TemporalInputTransformer` | 时间逆流 / 时间场输入与维度边界 | `hack/` | `mod/` 通过 `MixinTemporal*Boundary` / `MixinKeyboardHandler` / `MixinMouseHandler` / `MixinCamera` / `MixinMinecraft` 与 AT 提供时间边界与时间独立输入降级路径；启用 `hack/` 时自动防重 |
| `ExternalAttachmentFieldTransformer` + `ExternalAttachmentFieldIndex` | 矢量过滤网通用外部数值字段读写屏蔽 | `hack/` | `mod/` 通过 `MixinExternalAttachmentHolder`（AT `AttachmentType.defaultValueSupplier`）与 `ExternalAttachmentFields` 提供字段发现、黑白名单、还原数值与服务端 tick 级降级守护；启用 `hack/` 时切换为字节码级即时拦截 |
| `VectorHealthReadTransformer` + `HealthReadInliner` + `VectorHealthFieldTransformer` + `VectorMixinIntegrity` | 矢量反射血量对抗与防第三方绕过强化 | `hack/` | `mod/` 通过 `MixinLivingEntity` / `MixinHealthDataItem` / `MixinSynchedHealthOwner` / `MixinTrueHealthOffset` 提供基础血量保护降级方案 |
| `DeathCallbackDispatcherTransformer` | 致死回调拦截强化 | `hack/` | `mod/` 通过 `MixinLivingEntity` 死亡事件包装与单次投递守卫提供致死拦截降级方案 |
| `MisakaProtectionTransformer` | 御坂保护对抗强化 | `hack/` | `mod/` 通过 `MixinMisaka*` 与 `MisakaVitalState` / `MisakaLifecycleGuard` 提供御坂保护降级方案 |
| `WorldWeaverConfigTransformer`（`26.3/hack` 现存） | 第三方 WorldWeaver 配置变换 | **移除** | 违反原则 3（无授权禁止特定第三方变换） |

---

## 四、分波次迁移路线图

### Wave 0：基线治理与工程骨架
1. 修订 `26.3` 的 `docs/hack_boundary.md`，落盘“功能必需型 Coremod 归 `mod/`、强度增强型 Coremod 归 `hack/`”边界规范；
2. 移除 `hack/` 中残留的 `WorldWeaverConfigTransformer`；
3. 在 `26.3` 根目录搭建 `:addon` 子模块骨架（接入 `settings.gradle`、`addon/build.gradle.kts`、`addon/modMetadata/neoforge.mods.toml`、`generateMissingPackageInfo` 纳入 `addon/` 源码根）；
4. 跑通 `26.3` 基线编译与测试（`:mod:test`、`:mod:build`、`:hack:build`、`:editor:build`），确认基线全绿。

### Wave 1：未元物质 + 心理掌握合并迁移至 `addon/`
1. 清点 `26.3/mod` 与 `26.2` 中 `darkmatter` 与 `mentalout` 的全部功能差异（如真实塑造、方块光效/Jade 伪装、心理控制工作任务优化、精密操作节点等）；
2. 在 `mod/` 的 `org.academy.api` 补齐附属必需的公开接口（能力分类注册、技能树、资源/数据持久化、精密操作节点注册、服务端校验），确保 `addon/` 零依赖 `org.academy.internal`；
3. 将未元物质与心理掌握整体迁入 `addon/` 并移除 `mod/` 内硬编码注册；
4. 验收「仅 `mod/`」与「`mod/` + `addon/`」双组合及缺附属存档保护。

### Wave 2：Coremod 分层落位与通用能力/过滤网补齐
1. 在 `mod/` 中按原则 2 建立功能必需型 Coremod 源集（`Temporal*`、`ExternalAttachmentField*`），全部 Accessor 改为 `accesstransformer.cfg`；
2. 在 `hack/` 中补齐强度增强型 Coremod（矢量血量防绕过、致死回调、御坂保护）；
3. 补齐 `26.2` 近期通用能力更新：矢量过滤网字段读写屏蔽 + 「还原数值」按钮、实体切割通用几何分块、技能方块采掘等级统一、自定义伤害入口与反射音效/传送朝向修正。

### Wave 3：时间控制、御坂网络、融蚀电弧与精密操作升级
1. 移植 `time/`（单体/区域/维度级时间逆流、多时间线协调、方块/生物/装备回溯、终端调试）；
2. 移植 `misaka/`（御坂妹妹行为与同步、御坂餐桌、御坂卫星、地热发电、网络命名与权限校验）；
3. 移植 `erosion/`、`arc/`、`gui/` 与 `spatial/`（空间存储单元）；
4. 补齐 `ability/program/`（跨越深渊无限距离、跨维投影与临时区块加载、三页互跳、结构节点、动态数值解析、聊天坐标读取）与 `:editor` 同步更新。

### Wave 4：物理化结构（`structure/` + `sublevel/`）与跨平台原生动态库加载
1. 移植 `structure/`、`sublevel/`、`physics/` 完整原生结构系统（保持零 Sable 耦合）；
2. 评估并改造 `native/academy_physics` 加载层：将 `26.2` 的 `FfmPhysicsAccess.bin`（FFM）替换为**标准 JNI 跨平台加载方案**（Rust `jni` crate 导出 + `System.load`，兼容 Windows / Linux / macOS / Android 且满足原则 4 与原则 5；若确需保留过渡期方案则先请示授权）；
3. 补齐物理化结构核心单元测试与多端同步校验。

### Wave 5：全量审计、验收与整洁历史推送
1. 按双端协同工作流执行 `chatgpt/gpt-6.3-astra`（`xhigh`）只读全量审计并闭环修复；
2. 全量通过 `:mod:build`（dev & release）、`:addon:build`、`:hack:build`、`:editor:build`、全量单测与实机组合验收；
3. 按原则 6 清理/压缩开发期中间提交，仅将验收通过的最新整洁版本推送至远端 `26.3` 分支。
