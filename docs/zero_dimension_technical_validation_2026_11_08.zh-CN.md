# 0次元的极点：二分切割与实体迁移技术验证

初始阶段验证击杀后的实体模型二分，以及普通实体跨维度送出／摄取。后续实体切割技能接入记录见末节。

## 能力分类与公共职责

原子崩坏已有电子束扫描、反射、采掘和分类辐射；本阶段不将这些行为耦合进空间迁移或死亡表现。切割表现只接受服务器已经授权并完成的伤害结果，后续原子崩坏、空间切割、气流切割等技能可以共用。

- `api.common.effect.CutPlane`：世界空间切面上的一点与单位法线。
- `api.server.effect.EntityCutEffects`：准备、取消和确认死亡表现；不伤害、不收费、不改掉落。
- `api.client.render.cut.MeshBisector`：冻结三角形网格的平面二分、属性插值、独立凸组件封口。
- `api.client.render.entitycut.EntityCutVisuals`：自定义实体快照适配器入口。
- `api.client.render.entitycut.physics.FragmentBody`：客户端几何碎块的运动及地形接触。
- `api.server.ability.spatial.EntitySpatialTransfers`：带维度的地址、UUID 选取、权限策略及唯一实体迁移。

这些服务不绑定玩家按键或客户端选点界面。迁移接受 `LivingEntity` 施法者；玩家技能、精密操作和非玩家执行器负责技能授权、费用和冷却，再调用相同服务。

## 切割调用与生命周期

```java
try (var prepared = EntityCutEffects.prepare(target, new CutPlane(hitPoint, attackPlaneNormal))) {
    // 使用原技能已经授权的伤害入口；applied 必须来自实际结算，不能根据预估伤害判断。
    var result = AbilityDamageService.apply(caster, target, skill, damageRequest);
    prepared.complete(result.applied());
}
```

`prepare` 必须在命中前调用；公共 API 不检查攻击权限，也不授予权限。图腾、伤害拒绝、未死亡和死亡事件取消都取消表现。实际死亡在伤害调用返回后及服务器 tick 尾部确认两次，不以 `LivingDeathEvent` 的初次触发作为提交依据。

网络发送 PREPARE／COMMIT／CANCEL，包含会话、维度、UUID、实体 ID、攻击面和过期时间。客户端按会话及目标去重；无法捕获或超过预算时保留原版死亡表现。客户端成功构建两半后才抑制对应死亡实体的原版绘制，不生成新的服务器实体。

准备阶段有界缓存并刷新尚存活目标的姿态。快照是拥有顶点、UV、法线、颜色及材质分组的不可变数据，不保留会被下一帧复用的实体渲染状态或 ModelPart 引用。换世界、登出、资源重载和过期都会释放临时效果。

## 几何、材质与物理范围

原版适配器捕获当前姿态下实际提交的 ModelPart 几何，每个 cube 使用独立组件编号。一个攻击面输出两个合并网格；相交的原版部件分别封口，不将不同部件的交点错误连成一张截面。开放或非凸组件明确报告不能封口。

外表继续使用原材质与 UV，截面使用统一深色材质。初始原型只验证原版牛与 ModelPart 层，持物、自定义绘制和 GeckoLib 当时尚未适配。模组模型扩展的当前范围与验证结果见末节。

物理改进以两块独立客户端刚体替换固定分离轨迹和持续旋转。继承目标移动速度；将整体质量中心投影到切面，在该共同点施加大小相等、方向相反的小幅冲量，随后由重力、地形接触、摩擦和阻尼决定运动。冲量不受同一平面所选表示点的影响。接触使用实际方块碰撞形状，不再锁到目标原始脚底高度。平移、旋转使用 tick 状态插值绘制，单机暂停时停止积分。

这是有预算的视觉物理：每块最多 64 个表面采样点，以每秒 80 个子步扫掠地形；单次查询上限 4096 个整格、256 个碰撞盒，客户端最多同时显示四组切割。碰撞几何与转动惯量采用近似，暂不处理两半之间、其他实体、流体或运动物理结构的接触，休眠后地形变化暂不唤醒。它不参与伤害、掉落或服务器世界物理。原材质不支持透明混合时，结束阶段可能呈现消隐而非连续透明淡出。

## 跨维度迁移范围

`EntitySpatialTransfers.transfer(caster, target, destination, admittedTarget)` 使用服务器维度地址与绝对坐标；送出和摄取只交换地址。`Target` 同时约束 UUID、源维度与预期源坐标，不全服扫描实体。调用方的 `Predicate` 必须来自可信服务端授权。

本轮只支持已经加载的普通原版 Mob，无乘客、坐骑或牵引。玩家、Boss、自定义实体与活跃物理结构明确返回不支持。目的地最多临时加载四个区块，检查世界边界、空间碰撞、两端交互许可、阵营及运动保护。

跨维度会产生新的实体实例。`TeleportSync` 保留原有 boolean 接口与原版 `teleportTo` 调用，新增返回实际目的实例的方法，同步和完成事件使用该实例。新加载区块中的实体可能暂时不可见，`TeleportEntityLookup` 还在预期坐标附近的既有实体 section 中查询，并使用管理器已加载 UUID 集合判断归属，避免误判失败并复制恢复。

目的端取消或异常后，仅在确认没有目的副本、没有源替换实例时恢复原实体。无法证明唯一归属时返回 `RECOVERY_REQUIRED`，不盲目复制。此原型没有跨世界持久事务日志，不能用于任意机器或方块搬运。

## 复现与证据

使用 JetBrains Runtime 25 与仓库 wrapper。客户端目录固定为 `run/entity-cut-smoke-20261108`，将独立测试存档放在其 `saves/test`；26.2 存档除 `level.dat` 外还需要 `data/minecraft` 和 `dimensions/minecraft` 的世界配置。不要指向用户实际游戏存档。

```powershell
.\gradlew.bat test -DisDev=true
.\gradlew.bat runGameTestServer -DisDev=true -PacademyGameTests=academy:zero_dimension_entity_transfer
.\gradlew.bat runClientDev -DisDev=true -I validation/entity_cut/client.init.gradle
.\gradlew.bat build -DisDev=true
.\gradlew.bat build -DisDev=false
```

客户端烟测通过真实网络通知验证非致死、图腾和死亡取消不触发切割，然后击杀空中目标，拍摄 50 帧连续运动和静态正／后视角，检查两个刚体接触、停稳及过期清理。结果写入测试目录的 `entity-cut-client-smoke.json`；原始 PNG 位于 `screenshots`。

可用 JBR 直接生成 10 fps 动图预览，保留原始 PNG：

```powershell
java validation/entity_cut/EncodeCutMotion.java run/entity-cut-smoke-20261108/screenshots build/entity-cut-motion.gif
```

## 本轮验证结果（2026-11-08）

| 检查 | 结果 |
| --- | --- |
| `test -DisDev=true` | 3692 项，0 失败、0 错误、0 跳过 |
| 物理专项测试 | 9 项通过：自由落体、落地停稳、偏心冲量、斜切复合模型、薄墙扫掠、台阶、摩擦、快照隔离、预算 |
| `runGameTestServer` 指定迁移测试 | 1 项必需 GameTest 通过，包含送出／摄取、状态保留、权限拒绝、取消和异常恢复 |
| `runClientDev` 隔离存档 | 通过真实网络验证四种伤害结果、两块碎片、地形接触、双体休眠和到期释放 |
| `build -DisDev=true` | 通过，含编辑器测试及仓库构建检查 |
| `build -DisDev=false` | 通过，含编辑器测试及仓库构建检查 |
| 空白格式检查 | 已修改受控文件 `git diff --check` 通过；本轮 33 个新文件无行尾空白且有末尾换行 |

最终客户端记录：4 次准备、1 次切割提交，原始 120 个三角形输出为两块共 328 个三角形（其中 104 个封口三角形），遗漏模型提交数为 0；两体均休眠，到期后活动效果与物理体均归零。连续 50 帧以每两 tick 一帧记录，原始 PNG 与 JSON 保留在隔离运行目录，预览为 `build/entity-cut-motion.gif`。已逐帧抽查下落、触地及停稳画面，并检查后方斜视角。

日志：`build/entity-cut-tests-final.log`、`build/entity-cut-gametest-final.log`、`build/entity-cut-physics-client.log`、`build/entity-cut-build-dev.log`、`build/entity-cut-build-release.log`。运行数据及构建产物不纳入 Git。

上述结果仅覆盖本原型及当前普通原版实体范围；正式技能注册、所有切割技能适配、自定义模型、碎块相互碰撞和方块跨维度迁移均未在本阶段实现。

## 实体切割技能接入

本轮根据用户选择接入零次元极点的实体切割攻击，以及层流切割、未元物质切割和空间切除。零次元极点注册为 `academy:zero_dimension_point`，推荐 LV5，开发能量 150000，前置解离射线，默认按键 Alt+Shift+V。暂定基础消耗 100 CP、32 格射程、40 点空间伤害、40 tick 冷却，各熟练度档位使用固定数值，图标沿用原子崩坏分类图标。数值由本轮实施暂定，后续可调整。

`ZeroDimensionPoint.Server.tryCast` 供按键和服务端执行器调用，使用既有技能授权、计算力、出力和伤害管线。目的实体取被地形及物理结构遮挡截断后的视线首个合法目标。冷却拒绝在扣费前发生，技能授权失败会释放本次冷却预留。

`EntityCutEffects.apply` 包装已经授权的伤害调用，复用 PREPARE／COMMIT／CANCEL 死亡确认。该公共入口接受任意 LivingEntity 目标和调用方伤害函数，供其他技能及非玩家施法者复用。

| 技能 | 实际切面 |
| --- | --- |
| 0次元的极点 | 施术者眼部、视线和横向刃方向组成的平面 |
| 层流切割 | 既有始发点与 `direction × bladeRight`，保留精密操作的自定义、竖直及随机刀面 |
| 未元物质切割 | 特效从局部 +Z 朝实际方向旋转后的局部 XZ 扇面，包含斜向旋转的倾角。延迟反向斩使用其实际释放位置和反向旋转 |
| 空间切除 | `SpacialExcisionMath.planeBasis` 的平面，与传送路径裂隙特效一致，初次斩击及持续脉冲共用 |

切面保持原世界坐标，客户端将其转换到冻结模型坐标后裁切。模型未与该切面相交时保留原版死亡表现。冻结模型会移除瞬时受伤红闪，避免把红色闪烁保留整个碎片寿命。

客户端烟测参数 `-Dacademy.entityCutSmoke.skill=zero/laminar/darkmatter/spatial` 从真实技能服务端入口施放，保存每项 50 帧运动、两个观察角度及结果 JSON。`zero` 额外核对计算力扣除和冷却拒绝不重复扣费。证据目录为 `build/entity-cut-skill-<名称>`。

本轮最终检查通过 3697 项测试，失败、错误、跳过均为零。开发与发布构建均通过，日志为 `build/entity-cut-skills-tests.log`、`build/entity-cut-skills-build-dev.log` 和 `build/entity-cut-skills-build-release.log`。

四项真实技能烟测均通过，分别验证一个致死命中输出两块有封口模型、50 帧连续运动、双体休眠和过期清理。空间切除通过激活技能后实际施放自身传送生成裂隙。层流切割使用与手动施放共用的精密操作入口，未元物质切割使用主斩入口。追加斩、持续脉冲及可旋转层流刀面的接线经代码核对，斜向与竖直扇面的旋转数学增加了专项回归测试。模型适配范围沿用前述原版 ModelPart 快照范围。

逐帧抽查零次元极点、层流切割、未元物质切割和空间切除的运动与截面，零次元极点的最终动图为 `build/entity-cut-zero.gif`。本阶段的客户端夹具复用隔离测试存档，启动时清理测试平台内遗留生物，避免上次失败留下的目标干扰范围技能验收。

## 零次元极点的绿色光刃

视觉沿用粒机波形高速炮的 `BeamCoreData`、`BeamGlowData` 和 `BeamRenderer`。白色亮芯、绿色 Bloom、深度测试及视锥剔除共用原管线，零次元极点的光刃使用独立的时序与几何。

| 时间 | 画面 |
| --- | --- |
| 0–2 tick | 由眼前射向命中点的细线闪现，横向刃痕迅速展开 |
| 2–4 tick | 贯入细线退去，横向刃痕保留，两端短光丝沿切面纵向退散 |
| 4–18 tick | 约 3.1 格长的刃痕逐渐收窄，端部光丝一同消散 |

刃痕始终位于服务器实际的命中点与切面上，采用分段渐细的端部，第一人称取消近眼起始光球。`SkillVfxState.DimensionCut` 携带始点、命中点、刃方向和寿命，由既有单次特效通道广播与去重。换世界或寿命到期释放，单机暂停跟随世界时间冻结。

参数使用固定结构网络状态，增加包往返、退化刃方向及寿命范围回归检查。客户端烟测额外确认绿色光刃进入渲染采样。

最终验证通过 3698 项测试，失败、错误、跳过均为零。开发与发布构建通过。真实技能客户端烟测通过，已抽查光线初现、横向刃痕及收束画面。第一人称贯入细线由切面内侧前方发出，避免正对镜头的光线截面遮挡目标。演示动图为 `build/zero-dimension-green-cut.gif`，原始 50 帧及结果 JSON 保存在隔离烟测目录。

日志为 `build/zero-dimension-vfx-tests.log`、`build/zero-dimension-vfx-client.log`、`build/zero-dimension-vfx-build-dev.log` 和 `build/zero-dimension-vfx-build-release.log`。特效沿用高速炮现有渲染管线，未新增纹理或数据生成资源。

## 长迭代代价与生命削减调整

2026-11-09再次调整迭代点，灵肉分离为80点，零次元极点为50点。下述120／80点数值及实测结果为前一阶段记录。

本节替代前述零次元临时平衡数值。按用户确认，灵肉分离基础消耗改为240 CP、120迭代点，零次元改为200 CP、80迭代点。两者移除技能独立施放冷却，通过多次施放累积的计算力占用支付长期代价。计算效率、出力和服务器配置继续作用于实际计算力占用。

`Skill.Builder.longIterationTicks` 显式声明长迭代点数，绕过普通技能20点截断。玩家与非玩家沿用相同的技能声明，迭代点通过原有账本归还。实测连续两次施放分别保留两笔120／80点的占用。

跨越深渊的生命与护盾削减使用 `UNTIL_RELEASED` 来源租约，由伤害造成者关闭跨越深渊时释放。原2000熟练度档位的持续时间加成文案同步改为持续至关闭的说明。零次元使用独立来源租约，持续1200 tick。两类租约可并存并独立释放。

零次元基准伤害为 `20 + 当前真实生命值 / 2`，在每次命中时读取生命值，再经过既有能力强度、伤害、出力与技能配置修正。独立注册 `academy:zero_dimension_point` 伤害类型和死亡消息，技能显式声明该类型，真实生命管线发布的伤害声明也保留其独立身份。削减复用 `VitalSuppressionService.suppressDamageIntent`，与跨越深渊共用预期生命上限投影和致死完成机制。

真实服务端用例验证100生命目标受到70点伤害后锁定在30生命，治疗写入不能突破上限，独立伤害声明恰好一次。跨越深渊关闭后，其拥有的生命与护盾削减解除。纯时钟回归验证永久来源与1200 tick来源到期、释放互不干扰。

最终3701项测试通过，失败、错误、跳过均为零。`academy:abyss_damage` 与 `academy:abyss_execution` 分别运行并通过，客户端零次元烟测通过，开发及发布构建通过。真实账本确认同 tick 对不同目标使用灵肉分离，以及连续使用零次元，分别留下两笔120点与80点的迭代占用。实际占用量遵守计算效率和出力修正，基础消耗分别为240 CP与200 CP。

日志为 `build/zero-dimension-cost-tests.log`、`build/zero-dimension-cost-gametest.log`、`build/zero-dimension-cost-execution.log`、`build/zero-dimension-cost-client.log`、`build/zero-dimension-cost-build-dev.log` 和 `build/zero-dimension-cost-build-release.log`。本轮所有资源均为手写伤害类型、标签及本地化内容。

## 模组模型与 GeckoLib 切割适配

排查用户提供的 `D:\MC\cs\.minecraft\versions\ACclient1.1\mods` 后，确认旧快照器通过渲染器的 `net.minecraft.` 包名前缀判断是否支持，导致使用标准 ModelPart 的模组生物也被拒绝。当前移除包名限制，按模型提交内容捕获。零次元极点、层流切割、未元物质切割和空间切除继续共用这一客户端切割管线及各自实际攻击面。

`submitCustomGeometry` 在隔离姿态栈中执行实际提交回调，捕获已经变换的顶点、法线、UV、颜色、光照及材质。GeckoLib 5.5.5 的 `renderPosed` 在该回调内应用骨骼快照，因此沿用其动画、骨骼显隐和缩放结果。GeckoLib `GeoCube.render` 与标准 `ModelPart.Cube.compile` 的轻量入口标记独立 cube 边界，供现有几何裁切器逐组件封口。快照不持有可变模型或骨骼引用。

两半的所有材质分组至少完成一次顶点提交后，切割系统才允许隐藏死亡原模型。未知顶点属性或拓扑在启用替代模型前拒绝，回调异常会撤销隐藏资格。扩展快照提供者的失败彼此隔离，刷新失败时保留上一次成功快照。

从用户目录复制 Goblin Traders、Framework 与 Terra Entity 到独立烟测目录，使用项目现有的 GeckoLib 依赖运行，结果如下。

| 实体 | 实际模型路径 | 输入三角形 | 封口三角形 | 结果 |
| --- | --- | --- | --- | --- |
| `goblintraders:goblin_trader` | 模组 MobRenderer／ModelPart | 132 | 102 | 通过 |
| `terra_entity:blue_slime` | 模组 SlimeRenderer／ModelPart | 60 | 64 | 通过 |
| `terra_entity:herpling` | GeoNormalRenderer／GeoEntityRenderer | 136 | 78 | 通过 |

三种模组实体均经零次元真实服务端技能入口及网络确认，验证两半材质提交成功、实际切面封口、50 帧连续运动、两个刚体落地休眠及160 tick后清理。原版牛额外验证非致死、图腾和死亡取消均不产生切割。已抽查切开初期与落地后的正反视角截图。烟测夹具支持 `-Dacademy.entityCutSmoke.entityType=<实体ID>`，报告记录实体 ID 与实际渲染器类。

顶点属性延迟提交、cube 组件隔离、不完整网格拒绝及材质显示就绪门槛新增回归测试。3704项单测通过，失败、错误、跳过均为零。开发及发布构建通过。

本次验证覆盖上述代表实体，整合包全部生物仍需逐项验证。持物、移动方块、粒子等独立提交仍计入遗漏数，特殊 GPU 顶点格式及超出既有几何预算的模型仍可能拒绝切割。伤害终结流程可以移除原实体，切割系统撤销隐藏资格并不能恢复已被终结流程移除的实体。

证据保存在 `build/entity-cut-modded-goblin/`、`build/entity-cut-modded-gecko/`（蓝史莱姆）、`build/entity-cut-modded-herpling/` 和 `build/entity-cut-modded-vanilla/`。GeckoLib 动图为 `build/entity-cut-modded-herpling.gif`。日志为 `build/entity-cut-modded-tests.log`、`build/entity-cut-modded-goblin.log`、`build/entity-cut-modded-gecko.log`、`build/entity-cut-modded-herpling.log`、`build/entity-cut-modded-vanilla.log`、`build/entity-cut-modded-build-dev.log` 和 `build/entity-cut-modded-build-release.log`。

## 玩家模型切割与死亡重生

原生宽臂与细臂玩家的 AvatarRenderer／PlayerModel 使用相同的模型快照路径，包含身体及外层皮肤。两种模型均以144个输入三角形通过切割验证，实际纹理与各自手臂宽度保留。四个切割技能继续共用这一适配。

ServerPlayer 的普通死亡流程不会设置 `LivingEntity.dead`，原有死亡确认会漏掉这一情况。当前在 `ServerPlayer.die` 最后一个返回点记录待处理切割的死亡完成标记，只有实际执行完玩家死亡流程才确认。死亡事件被取消后从前部返回，不记录该标记。切割仍要求生命值为零，并在后续服务端 tick 再次确认。该标记仅属于待处理切割，随其释放。

死亡触发的 `PlayerEvent.Clone` 显式清理旧、新实例的生命与护盾削减租约。既有 TrueHealthOffsetRuntime 的死亡克隆清理继续负责真实生命偏移。服务端回归同时施加永久生命租约、1200 tick生命租约、永久护盾租约及真实生命偏移，再完成死亡与真实 PlayerList 重生，确认旧租约失活，新实例无投影限制，可以恢复满血并重新获得护盾。额外验证零生命时死亡被取消不会确认切割，正常玩家死亡能够确认切割。

玩家重生保留 UUID 和数字实体 ID，因此客户端按玩家加入及本地玩家克隆事件清理该身份的待捕获快照与活动碎片，并保留旧会话的短期去重记录。重生后的新会话可以再次准备切割，旧死亡实例的材质替代与物理碎片不会继续影响新模型。

宽臂、细臂客户端烟测均通过。远端玩家由零次元真实技能入口击杀，记录50帧运动、封口与落地休眠，再通过正常重生命令验证新实例完整模型、生命恢复和重新准备切割。本地玩家使用普通致死伤害完成切割，等待两半实际提交后通过正常重生协议恢复，验证客户端满血、第三人称完整模型，以及快照和碎片缓存均已释放。烟测在死亡界面显示时继续执行必要的确认，避免将死亡界面误当作需要用户关闭的界面。

3704项单元测试、`academy:abyss_execution` 服务端回归及开发、发布构建通过。原生模型已验证，自定义玩家模型替换模组尚未专项验证。证据为 `build/entity-cut-player-wide/`、`build/entity-cut-player-slim/` 和 `build/entity-cut-player-wide.gif`，其中每份客户端报告含四张截图，包括远端重生和本地第三人称重生画面。日志为 `build/entity-cut-player-server.log`、`build/entity-cut-player-wide.log`、`build/entity-cut-player-slim.log`、`build/entity-cut-player-tests.log`、`build/entity-cut-player-build-dev.log` 和 `build/entity-cut-player-build-release.log`。

## 实体与方块迁移闭环

2026-11-10接入迁移玩法。本节替代早期迁移原型的普通原版生物限定。零次元增加送出、摄取模式。切割模式继续使用200 CP、50迭代点，以及原有真实伤害和1200 tick生命削减。

默认 `Alt+Shift+M` 打开技能面板。直接选择切割、送出或摄取。切割点「保存并返回」后，在世界中瞄准实体按技能键。送出填写目的地，摄取填写来源。远端地址可手输、从维度列表选择、使用脚下位置，或从最多8个命名书签中载入。点击瞄准采点或设置选区角点会返回世界，转动视角后按当前绑定的技能键确认，Esc 放弃采点并回到原页。

点击「预览迁移」会支付计入总消耗的定位费。面板随定位进度显示来源、目的地和基础费用。多个远端生物进入候选列表，按名称、位置和短 UUID 选择，准备完成后点击迁移。也可以保存模式并返回世界，按住技能键（默认 `Alt+Shift+V`）定位，准备完成后松开提交。提前松开或关闭活动预览会取消定位。

2026-11-19 的客户端回归在 640×360 和 427×240 两种逻辑分辨率下检查了新面板，包括键盘确认、坐标输入出错后继续编辑、采点取消返回草稿、快速转头确定第二角点，以及滚动载入第八个书签。英文日间与中文夜间的实机日志分别为 `build/zero-ui-en_us.log` 和 `build/zero-ui-zh_cn.log`。

送出生物持续检查32格范围和视线。摄取搜索坐标半径2格内的生物，锁定后移动超过1格中断。摄取落点默认自身前方3格，可调整前方、垂直和侧向偏移，总距离上限8格。落点随施术者位移更新，跨越区块边界时重新异步加载。方块重新定位继续校验最初来源的方块状态、方块实体实例及选区空气。

### 基础费用

熟练度、计算效率和技能配置通过既有资源账户作用于实际占用。摄取追加40 CP、10迭代点。

| 目标 | 同维度 CP／迭代点 | 跨维度 CP／迭代点 |
| --- | --- | --- |
| 普通生物、自身、授权玩家 | 100／30 | 160／50 |
| 强制迁移玩家 | 240／80 | 320／100 |
| N个实际搬运方块 | 80+6N／20+ceil(N/8) | 140+8N／40+ceil(N/4) |

普通定位准备8／16 tick，强制玩家准备20／30 tick。起手占用20 CP、5迭代点。成功时按报价补齐 CP，余款采用报价的迭代点数。主动取消、目标离开保留起手占用，端点加载及服务端提交失败退回可撤销占用。每笔占用使用独立回执，重复提交保持单次结算。

### 玩家与削减状态

玩家可在授权页或使用 `/academy zero_transfer consent <玩家>` 授予、撤回迁移授权。授权迁移可在双方关闭 PvP 时执行，禁锢、时间冻结和运动防护继续生效。强制迁移经过双向 PvP、友伤与运动保护检查。定位期间授权关系变化会中断操作。

`EntityVitalTransfers` 在同步迁移范围内续接生命与护盾削减状态。来源租约共享可重绑定的主体，跨维度替换实例后仍可分别释放。迁移后的生物在无人区块卸载时暂存来源状态，重新加载后续接新实例，限时削减继续计时。暂存上限8192个主体，来源全部释放、计时结束、实体死亡或服务器停止时清理。续接范围为当前服务器会话。

死亡重生清理旧、新玩家的削减投影，活动定位取消，坐标收藏与迁移授权保留。

### 方块与事务归属

初始选区每轴2格，1000熟练度扩展至3格，3000熟练度扩展至4格，最多64格。支持90度步进旋转，自动补齐门、床、双箱等关联部分。箱子、桶、熔炉、高炉、烟熏炉、漏斗、发射器、投掷器和潜影盒的内容随行。打开中的容器、独立流体、不可破坏方块及待处理特殊方块 tick 会给出拒绝原因。复杂机器通过 `BlockSpatialTransfers.Adapter` 声明允许条件及位置相关数据变换。

两端分别最多请求4个区块，使用专用非持久票据，等待方块和实体数据加载完成。源与目的端检查世界边界、高度、交互权限、私有结构存储地址和载荷锁。两端使用同一份持久事务决定，保存前后像并隔离容器载荷。提交决定前的可确认失败恢复来源，决定后的恢复保留目的端唯一归属。未知所有权保留日志和锁，记录人工恢复证据。提交后的邻居更新异常单独记录。

实体范围为普通原版及模组 Mob、玩家自身和其他玩家。骑乘、载客和牵引关系需要先解除，原版末影龙与凋灵沿用拒绝策略。实体迁移通过原生传送和 UUID 归属检查完成。

### 公共接口与精密操作

`SpatialTransferOperations` 提供服务器授权、异步加载、候选选择、定位等待、费用回执和提交句柄。手动技能与精密程序共用玩家策略，其他生物施术者可注入自己的资源账户及权限策略。

双端光刃复用粒机波形高速炮同款白芯、绿色泛光材质，本地预览显示实际实体包围盒或逐块轮廓。

### 精密操作节点与接线

学习零次元极点后，以下节点可用于原子崩坏精密操作程序。坐标端口传递带维度的世界坐标。程序读取施术者已保存的设置，服务端在实际迁移时校验权限、距离、容量和费用。

| 节点 | 输入与配置 | 输出与执行时机 |
| --- | --- | --- |
| 零次元切割 `dimension_cut` | 接执行流和发射方向。可选切面法线控制切面的转角，平行于发射方向的法线无法确定切面。 | 从施术者眼位施放一次，随后继续执行流。未接法线时沿用手动切面，命中与致死切割共用技能结算。 |
| 零次元坐标 `spatial_address` | 选择远端坐标、摄取落点、书签或任一已选方块角点。书签可接整数序号，默认读取第 1 项。 | 输出世界坐标和布尔值「可用」。书签为空、序号越界或角点未设时，仅输出「可用 = 否」。摄取落点按当前站位、朝向和面板偏移计算。 |
| 零次元实体迁移 `entity_transfer` | 接执行流、来源和目的坐标，选择送出或摄取。可接实体引用以指定目标。 | 程序等待加载和定位，成功迁移后继续执行。多个候选且未指定引用时终止本次操作。 |
| 零次元方块迁移 `block_transfer` | 接执行流、来源和目的坐标。可接同维度第二角点，选区包含两端，也可用宽、高、深定义选区。旋转为 0°、90°、180° 或 270°。 | 与实体迁移共用等待和取消机制。选区上限取决于零次元熟练度。 |

**将选区送往书签。** 放置三个「零次元坐标」，分别选择第一角点、第二角点和书签。将位置输出接到方块迁移的来源、第二角点和目的坐标，迁移方式选「送出」。可以先用「可用」输出接条件分支，确保三个位置均已记录，再触发执行流。

**将书签处的生物摄取到身前。** 把书签接到实体迁移的来源，把摄取落点接到目的坐标，迁移方式选「摄取」。需要区分同处的多个实体时，额外接入目标实体引用。送出来源须在本维度 32 格内，摄取落点须在自身 8 格内。停止程序会取消尚在定位的操作。

实机验收使用同一张程序图，依次将牛送到已保存的远端坐标、把两个角点之间的金块和铁块移到摄取落点，再对已迁移的牛施放指定切面的切割。验收核对了生物的最终位置、两端的方块状态，以及由施术者造成的唯一一次零次元伤害。日志见 `build/zero-nodes-client.log`，验收标记为 `editor_graph_migrates_entity_to_saved_address_moves_two_blocks_and_cuts`。

### 验证证据

服务端回归覆盖跨维度送出／摄取、目的端取消与抛异常回滚、生命与护盾来源续接、容器实时内容、旋转、双箱、来源变化、重复提交、移动落点重定位和持久日志在决定前后的恢复。玩家回归使用真实 PlayerList 与内存连接，覆盖授权、关闭 PvP、禁锢阻止迁移、撤回授权及合作作用域释放。

隔离客户端使用原版牛、哥布林商人、GeckoLib Herpling 验证真实技能网络入口和往返迁移，覆盖远端卸载、永久与限时削减独立解除、容器7颗钻石保留、玩家跨维度、迁移后死亡重生、8个收藏位和多目标手动选择。中英界面分别检查明暗背景，1280×720下实际 GUI 缩放2与3，含非法数字、分页和滚动后的隐藏输入焦点。英文报告记录2068次绿色光刃渲染采样。

3711项单元测试全部通过，失败、错误、跳过均为零。4项零次元服务端回归及 `academy:abyss_execution` 兼容回归通过。`test build -DisDev=true` 和 `build -DisDev=false` 均成功。

日志为 `build/zero-transfer-gametest.log`、`build/zero-transfer-abyss-regression.log`、`build/zero-transfer-build-dev.log`、`build/zero-transfer-build-release.log`、`build/zero-transfer-client-en.log` 和 `build/zero-transfer-client-zh.log`。隔离目录保存 `zero-transfer-smoke-en_us.json`、`zero-transfer-smoke-zh_cn.json` 和 `screenshots/zero-transfer-*.png`。

## 连续切割与灵肉打击冻结模型修复

2026-11-10修复连续击杀的视觉容量与模型交接问题。原客户端同时容纳4个切割效果，达到上限后直接放弃新提交，服务端死亡清理则继续执行。当前采用16个活动效果和128个待处理槽位，等待完整冻结模型和两半所有材质实际绘制后再回收较早效果，新的死亡提交可排队展示。

原版移除实体及执行服务清理客户端索引之前，按 UUID 与数字 ID 保留精确来源对象。准备、提交和移除消息先后顺序变化时，快照可从短期保留对象继续捕获。待提交状态在成功生成两半后进入去重缓存。切割通过共享实体快照服务捕获 ModelPart 与 GeckoLib 模型，片段继续沿服务端攻击面分割。

切割的完整模型在实际绘制完成后冻结至少6 tick，再开始两半的刚体运动。只有已有完整材质替代时才接管尸体显示。地形查询预算不足时，碎片暂停在当前位置，保留已有可见几何直至生命周期结束。

灵肉打击准备阶段保留本体的正常模型渲染，使用同一快照服务额外生成固定姿态的真实模型，叠加贴合模型三角面的炫彩层与半透明冰蓝表面遮罩。颜色根据模型高度分布，使深色贴图也可表现炫彩。冻结副本以前8 tick的平滑曲线向捕获时目标朝向的右侧移出，并略微上浮。侧移距离按模型宽度计算，限制在0.9至2.4格，上浮高度限制在0.2至0.5格。副本脱离本体后保持捕获姿态和位置，直至既有20 tick准备结束并结算后续打击。取消、完成、换世界、退出及玩家重生会释放对应显示状态。

隔离客户端通过零次元真实技能入口在同一服务端回调中击杀24个目标，原版牛、哥布林商人、GeckoLib Herpling各8个。额外强制6个混合模型的客户端原实体先于准备消息移除。24个身份全部观察到冻结模型与两半实际渲染，提交计数24。灵肉打击验收等待副本至少移出0.8格，并检查本体仍存活、可见。三类灵魂副本截图分别检查排除准星区域的炫彩像素，取消后副本释放、本体仍可正常显示。

玩家回归通过远端及本地玩家的切割、物理散落、落地休眠、死亡重生和新会话重新准备。普通生物回归通过非致死、图腾及取消死亡的保护分支。`academy:abyss_execution` 服务端回归通过。

冻结模型验收与服务端外部控制器清理分别记录。原版牛、哥布林商人回执为 `VERIFIED`。Herpling回执为 `PENDING_EXTERNAL_CLEANUP`，已确认死亡完成、世界实体索引清空及冻结遮罩释放，其外部控制器引用仍需后续适配。

证据为 `build/frozen-cut-soul-client.log`、`build/frozen-cut-player-client.log`、`build/frozen-cut-protection-client.log`、`build/frozen-cut-abyss-server.log`、`build/frozen-cut-tests.log` 及开发、发布构建日志。隔离目录的 `frozen-cut-burst-smoke.json` 保存24目标结果、三类模型像素检查和清理回执状态。灵魂分离截图使用 `screenshots/frozen-cut-abyss-soul-separation-0.png` 至 `screenshots/frozen-cut-abyss-soul-separation-2.png`，均在请求后至少10 tick拍摄，确认副本充分移出、本体仍存活可见，随后检查打击结算与副本释放。

灵魂分离调整后重新运行3713项单元测试，失败、错误、跳过均为零。开发与发布构建均成功，日志为 `build/frozen-cut-soul-build-dev.log` 和 `build/frozen-cut-soul-build-release.log`。此次重跑隔离客户端也再次通过24目标冻结及切割、三类灵魂分离和取消清理验收。
