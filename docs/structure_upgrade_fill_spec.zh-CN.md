# 可替换物理骨架 FILL-SPEC

日期：2026-10-23。来源：[主方案](structure_skill_physics_upgrade_plan_2026_10_23.zh-CN.md)、[MPS 评估](mps_physics_evaluation_2026_10_23.zh-CN.md)。

2026-10-26 发射授权补充：LIVE 公共破坏服务已接入持久发射账本、明确策略和受理防重放；球形/路径/刀面支持经签发的 Launched，非玩家必须注册权限策略，不伪造 Player。当前范围及测试见[发射账本接续](structure_launch_authority_2026_10_26.zh-CN.md)。下方“发射账本未接入”属于前批历史状态；具体复杂来源技能、S4 接触事实与首撞仍未完成。

2026-10-26 故障恢复补充：Sable 永久退休增加只读管理员诊断、具体失败阶段和逐记录有界退避；文件头写入失败时回滚槽位缓存，防止假空槽导致错误退休。真实存储/索引/日志删除故障与恢复验证见 [退休诊断接续](structure_sable_retirement_diagnostics_2026_10_26.zh-CN.md)；不提供凭缺席强删或自动猜修记录的入口，持久发射账本及 S4 状态不变。

2026-10-26 生命周期补充：Sable 实际拆分完成点继承已标记父来源，永久删除采用持久意图与精确退休，卸载保留来源；未保存的可信子体通过后端分配器取得归块检查点。适用范围、验证与保守等待条件见 [Sable 生命周期接续](structure_sable_provenance_2026_10_26.zh-CN.md)。未将 Sable 原生拆分改造为跨父子内容的原子事务，未启用 S4。

2026-10-26 C 线更新：新增同步 `StructureDamage.cut`，层流切割普通/精密入口共用有向刀面与材料规则，复用路径的保护、掉落和总预算。实际结果和剩余清点见[层流切割接续](structure_cut_damage_2026_10_26.zh-CN.md)，DRAFT 继续禁用。

2026-10-25 C 线更新：`LIVE.damage()` 接入 `LiveStructureDamage`，普通/精密冲击波使用同一球形范围破坏服务；后续新增 `StructureDamage.path`，将有活动玩家的公共射线/路径入口接入本地与 Sable 内容破坏。UPG-DAMAGE-01/02/03/04 的活动玩家路径已进入 EXPERIMENTAL。发射账本、非玩家授权及 S4 仍未接入。球形契约和前批结果见[破坏接续](structure_damage_2026_10_25.zh-CN.md)，最新路径接线、预算和验证边界见[路径破坏接续](structure_path_damage_2026_10_25.zh-CN.md)。下表 Scaffold 名称保留原填充入口，不代表当前 LIVE 仍返回占位结果。

2026-10-24 管理维护补充：新增 `/academy debug sublevel restore_all`（含 status/cancel），扫描本地各维度存档条目；树冠/台阶倾斜支撑与归块对齐让位修复见[批量归块说明](structure_restore_all_2026_10_24.zh-CN.md)。管理员归块不补技能来源，且不处理 Sable 结构。

2026-10-24 生命周期更新：技能创建标记与静止归块已接入 LIVE；本地与 Sable 共用策略、保护事件和持久事务，离线所有者也可归块。只处理 ACR 明确标记的创建，不处理航空学等外部模组结构。当前范围与验收以[技能结构标记与静止归块](structure_marked_restoration_2026_10_24.zh-CN.md)为准；下文“未注册自动归块”及 UPG-LIFE 全占位是此前阶段记录，不再描述 LIVE 服务，DRAFT 占位仍保留。

最新预演/绑定实现与实机证据见[捕获预演活路径修复与验证](https://github.com/AcademyCraft-Dev-Team/AcademyCraft-Reborn/blob/fbac8bef481b89d327a5a3889b696f21e39019ee/docs/structure_upgrade_line_b_capture_validation_2026_10_23.zh-CN.md)。角控制状态不变；H 连续场景卡位仍未关闭。

**状态：B 线本地/Sable 真实角控制及三系 rotate/reset_orientation/spin 已接线，ORIENTATION_ENABLED=true（EXPERIMENTAL）；捕获前预演与来源绑定（UPG-CTRL-10/11）已实现，但未接入玩法且能力关闭；其余 DRAFT_GAMEPLAY_ENABLED=false。** `StructureOrientations.service()` 与 `StructureUpgradeBootstrap.LIVE.orientation()` 使用实际子步服务；`LIVE.extraction()` 使用 `LiveStructureExtraction` 的预演/绑定，DRAFT 中的禁用占位实现继续返回 UNSUPPORTED。当前证据、限制和剩余验收见 [B 线接线记录](structure_upgrade_line_b_live_2026_10_23.zh-CN.md) 与 [捕获前规划与来源绑定](structure_upgrade_line_b_capture_preview_2026_10_23.zh-CN.md)，此前独立算法阶段见 [B 线第一阶段](structure_upgrade_line_b_2026_10_23.zh-CN.md)。

## 1. 接手与替换方式

公共玩法契约位于 `src/main/java/org/academy/api/common/structure/upgrade/`，公共引擎契约位于 `src/main/java/org/academy/api/common/physics/`。实现分别位于 `internal/common/structure/upgrade/` 与 `internal/common/physics/`。

`StructureUpgradeServices` 通过构造器注入各服务；实现者可以单独替换某个接口并声明真实能力。`StructureUpgradeBootstrap.DRAFT` 保留禁用服务包；`LIVE` 替换 ORIENTATION 与 EXTRACTION。`LiveStructureOrientation` 管理有界回执与生命周期，两个 adapter 在各自真实物理子步调用；`LiveStructureExtraction` 只做捕获前预演与来源绑定，提取动作仍为 UNSUPPORTED。三系 runtime/executor 共用角服务；未注册自动归块或新 DLL 加载。

`PhysicsProvider` 与玩法后端分层：MPS provider 是 native world 的候选；Sable 保持自己的内容和求解权威，走独立结构适配器，不能拿 MPS 句柄替换 Sable 句柄。默认 provider 目录必须显式区分已有引擎描述与尚未接线的新 adapter，不能误称 openWorld 已可用。

当前 native ABI、DLL、SubLevel 清单、网络协议和 live router 不由骨架切换。业务实现按阶段加入自己的集成测试，然后用窄入口接线；不要只把 GAMEPLAY_ENABLED 改 true。

## 2. 标记位置 × 方法契约 × 完成判据

业务方法使用 `// [TODO: Agent B][UPG-...]`。实现后删除对应 TODO，并在本表写入验证证据；勿修改其他模块的标记。

| 标记 | 接手文件 / 接口 | 必须保持的契约 | 完成判据 |
| --- | --- | --- | --- |
| UPG-CTRL-10/11 | LiveStructureExtraction / StructureExtraction；CapturePlanRegistry、CaptureSourceSnapshot、ExtractionPlanBuilder、LevelCaptureSource、LevelExtractionObstacles、StructureCaptureEvidence | 服务端持有预演主体/摘要/原请求/到期；只用已加载区块；有界完成证据核对真实来源；每次绑定复核身份、版本、租约与净空；同一局部格网比较内容摘要 | 预演/绑定已实现；本地/Sable 实际捕获各 34 项、Sable 拆分失效 7 项通过；H 接入、超期及复杂回调边界仍 UNVERIFIED |
| UPG-CTRL-01..04 | ScaffoldStructureControls / StructureExtraction；ExtractionPlanner 结构侧规划已实现 | 源姿态/内容/覆盖绑定；新捕获初始化与已有体控制分开；独占租约；真实子步提取；到位才开始 H 200 tick | 仍待 planner 结构侧接线与双后端复杂地形/3/5/7/200 tick 验证 |
| UPG-CTRL-05..09 | LiveStructureOrientation / StructureOrientation；SubLevelOrientationAccess、SableOrientationAccess | 实际子步限速限力矩、连续角扫掠、COM 不传送；精确租约/版本/操作身份、替换与制动；三系异步节点 | 已接线，双后端实机与剩余矩阵见 B 线接线记录；DRAFT 角方法是刻意禁用的占位，不再是待填业务入口 |
| UPG-LIFE-* | ScaffoldStructureLifecycle / StructureProvenance、StructureGridRestoration | 来源在捕获提交内持久化；离线身份不是无限授权；未知策略保留；sleep 不等于 terrain-paused；完整目标镜像与保存屏障，唯一所有权 | 未标记不处理；重启/碎片继承；有效控制不归块；冲突延期；各提交断点无丢块/复制/幽灵碰撞；Sable 保存契约完整 |
| UPG-DAMAGE-01 | ScaffoldStructureCombat.query / StructureDamage | 宿主和局部格的真实内容选择体，含无碰撞植物；有界查询；server-owned 计划 | 静止/旋转/高速铁块可查询；空洞不命中；权限与缺区块失败可解释 |
| UPG-DAMAGE-02 | ScaffoldStructureCombat.apply | effect+稳定格去重；版本只作复核；全局 BlockDropsEvent 与已有作用域；内容立即失效、昂贵重建合并 | 普通/精密冲击波、取消/替换掉落/经验、最后一格、事件重入与移动命中通过 |
| UPG-DAMAGE-03/04 | ScaffoldStructureCombat.status/cancel | Authority 区分活动主体与持久发射授权，均不要求已有结构；异步查询返回已认证计划；取消只停止剩余格 | 查询、应用、取消和旧操作重试可追踪；不会回滚已产生的掉落 |
| UPG-IMPACT-01 | ScaffoldStructureCombat.drain / StructureImpactFeed | 真实接触按 step/substep 聚合；有限队列；溢出令首撞 UNKNOWN；不从求解回调写世界 | 首撞一次；多部件/多子步不重复；溢出/断线/重启不重发奖励；Sable 内置伤害归属明确 |
| UPG-FRACTURE-01 | ScaffoldStructureCombat.plan | 局部能量/材质/连通性；完整源内容覆盖；未知 BE 保留；子格无重复 | 稀疏/空心/大结构规划有界；子碎片不继承奖励；完整内容账本可核对 |
| UPG-FRACTURE-02 | ScaffoldStructureCombat.reserve | 创建前整组预留 body/shape/terrain/plot/network；失败零副作用 | 容量不足保留原物；预留取消/过期无泄漏 |
| UPG-FRACTURE-03 | ScaffoldStructureCombat.commit | journal → 目标保存 → 所有权提交 → 发布 → 清源；搬运不掉落，真实破坏才进入掉落管线 | 各断点可恢复；碎片有限、质量与初速合理；落地走相同安全归块服务 |
| UPG-FRACTURE-04/05 | ScaffoldStructureCombat.status/abort | 持久 LaunchAuthority 支持玩家离线和源结构退休后的查询；提交后中止只能继续清理 | 完成阶段必须有拥有者回执；中止不复活父结构或删除已提交子结构 |
| UPG-ENGINE-* | PhysicsProvider 与禁用 provider adapters | 独立 world/epoch/object 身份；能力组合；有限预算；批处理原子失败；稳定 ABI；MPS 不热替换当前 DLL | 先通过现有原生刚体矩阵，再做隔离游戏对照；流体/软体耦合与守恒逐项验证 |

资源模板：`src/main/resources/academy/structure_upgrade.template.json`。它不是运行配置，75/90、静止周期及碎片数量都是待标定值。角节点的运行能力由 LIVE 服务决定，模板仍禁用且 UNVERIFIED，不能据此启用其他玩法。

标记明细：`UPG-CTRL-01..09` 为已有结构提取与角控制，`UPG-CTRL-10/11` 为捕获前规划与捕获日志绑定；`UPG-ENGINE-01/02` 为候选 MPS 与现有 Rapier 的 adapter，`03..07` 为配置、步进、批命令、快照、接触，`08..11` 为创建、移除、真实形状查询及地形覆盖发布。`UPG-LIFE-*` 共 9 个入口：QUERY/PREPARE/PREVIEW/REQUEST/STATUS/CANCEL/HOLD/HOLD-RENEW/HOLD-RELEASE。可用 `rg -n '\[TODO: Agent B\]\[UPG-' src/main/java` 定位每一个方法。

捕获前只需宿主和执行主体，尚无结构句柄；绑定阶段必须解析服务端捕获日志并复核相同源摘要、版本、主体和租约。碰撞流使用事件游标支持同一步分页，并显式记录时序精度；离线发射授权必须由服务端持久账本验证，不能仅凭 UUID 取得权限。Provider 的新对象默认等待覆盖发布；缺失 section 与已验证的空 section 不等价。

## 3. 可并行分工与依赖

| 开发线 | 可独立推进 | 接线依赖 |
| --- | --- | --- |
| A：S0 原生基线 | 原生楔紧诊断、真实接触报告、Sable 同夹具、受控 N 扫描 | 先定位已知红测，不静默 ignore 或放宽断言 |
| B：S1 控制 | 提取 planner、角控制、节点 schema/codec 兼容 | 来源基准字段、真实碰撞扫掠、两个后端 adapter |
| C：S2 破坏 | 区域查询、作用域抽取、稳定格去重 | 保持现有挖掘/掉落行为；不能自行创建碎片 |
| D：S3 生命周期 | 来源记录、只读恢复规划、候选索引 | 自动写世界前必须完成事务与持久化门槛 |
| E：S4 战斗 | 只读首撞汇聚、碎裂 planner | 接触流、内容 mutation、资源预留、来源/归块事务 |
| F：S5/S6 MPS | provider adapter、批量 ABI、流体/软体探针和耦合修复 | 固定源码/许可/构建来源；原生回归后才能游戏接线 |

各线不要共同改 router、主注册、包协议、manifest 或 native ABI；由集成人统一处理这些文件。一次提交围绕一个验证闭环，不把所有骨架填充混成不可审阅的大改动。

## 4. 构建命令

使用 JBR25；本机环境辅助文件位于忽略的 build 下，不假定他人 checkout 已有。

```powershell
. ./build/native-physics-p16-env.ps1
./gradlew.bat verifyStructureUpgradeScaffold test -DisDev=true @physicsNativeArgs
./gradlew.bat testNativePhysicsRust -DisDev=true @physicsNativeArgs
./gradlew.bat nativePhysicsTest -DisDev=true @physicsNativeArgs
./gradlew.bat build -DisDev=true @physicsNativeArgs
./gradlew.bat build -DisDev=false @physicsNativeArgs
```

共享检查仅复用同修订/同配置的成功结果。构建含现有 Rust 红测时须明确报告失败；不能为了让骨架绿而把该测试从 check 拿掉。客户端验证使用隔离存档和 runClientDev；Sable 使用固定依赖和 runClientSable。新增业务后必须补对应玩法烟测，禁止修改原 test/test2。

## 5. 验证记录与 UNVERIFIED

- 捕获前预演与来源绑定（UPG-CTRL-10/11）的最新修复和验证见[活路径记录](https://github.com/AcademyCraft-Dev-Team/AcademyCraft-Reborn/blob/fbac8bef481b89d327a5a3889b696f21e39019ee/docs/structure_upgrade_line_b_capture_validation_2026_10_23.zh-CN.md)：本地/Sable 连通组合各 34 项、Sable 拆分反例 7 项通过；H 接入、超期与复杂地形矩阵仍 UNVERIFIED，EXTRACTION 能力为 EXPERIMENTAL 且关闭。[原规划记录](structure_upgrade_line_b_capture_preview_2026_10_23.zh-CN.md)保留此前 14 项新增 JVM 测试与阶段历史状态。

- 最新角控制接线验证与未覆盖矩阵统一见 [B 线接线记录](structure_upgrade_line_b_live_2026_10_23.zh-CN.md)。以下骨架/独立算法数据保留为阶段历史证据；其中“未接线/未启用”不再适用于当前 ORIENTATION。

- B 线新增 62 项测试包含在当前全量 JVM 2,957 项中，全部通过；Sable 专项 16 项、开发/发布 build 均通过。隔离客户端现有台阶双扰动 H 3/5/7 与各 200 tick 通过并正常保存退出；该烟测不调用新算法。新 planner、角控制/连续角扫掠/状态机和三系 schema/异步 VM 已实现，真实双后端接线、来源绑定和新玩法验收仍 UNVERIFIED。详见 [B 线记录](structure_upgrade_line_b_2026_10_23.zh-CN.md)。以下骨架/S0 数据保留为各自阶段证据。
- 本骨架：编译与 `verifyStructureUpgradeScaffold` 通过；新契约测试 38 项包含在全量 JVM 2,895 项中，全部通过。Sable 专项 16 项通过。开发与发布 `build` 两种配置均通过。
- 隔离 `runClientDev` 通过：注册日志明确 gameplay disabled、7 项服务能力、2 个 provider 描述；现有台阶双扰动 H 的 3/5/7 实测 3.064/5.064/7.064 格，各稳定悬浮 200 tick。原 test/test2 未改动。此为原路径自动夹具，不是新业务、Sable 或人工验收。
- S0 原生全量：23 通过、5 失败、0 ignored。失败为拆分后的静置/扰动抬升；全局降暖启动虽能通过抬升，却损坏堆叠，已撤回候选。记录见 [S0 报告](structure_upgrade_s0_warmstart_2026_10_23.zh-CN.md)。
- `nativePhysicsTest` 受其 Rust 前置失败阻止；另显式用 `-x testNativePhysicsRust` 隔离运行 Java/FFM，33 项通过。该结果只验证 FFM，不消除上条失败。普通 `build` 未包含 Rust 专项，不能把 build 成功理解为原生全通过；本轮没有移除任何测试依赖。
- 未启用任何新玩法；业务 TODO 不代表测试通过后的实现。
- 已知基线：原生 disturbed socket 红测；产品层本地 3/5/7 双扰动通过不等于底层接触修复。Sable 同夹具、受控 N 扫描及人工验收仍缺。
- MPS、流体/软体：无 DLL 加载或游戏接入；刚体替换、SPH/代理耦合、XPBD/碰撞组合和守恒均待验证。
- 完成判据：每个模块既有边界测试又有对应 live 路径证据，能力声明与实际一致，自动恢复/碎裂故障注入通过，最后补全本表；不能以骨架注册日志或编译成功关闭玩法 UNVERIFIED。
