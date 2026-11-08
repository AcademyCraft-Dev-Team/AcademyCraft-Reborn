# 0次元的极点：二分切割与实体迁移技术验证

本阶段验证两个公共能力：击杀后按攻击平面将真实实体模型切成两半，以及普通实体的跨维度送出／摄取。不注册正式 LV5 技能，不修改现有切割技能的战斗规则，也不实现方块迁移。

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

外表继续使用原材质与 UV；截面使用统一深色材质。原版模型提交的层可以捕获，持物、自定义绘制和 GeckoLib 尚需专用适配器；遗漏提交数进入验证报告。本轮验收对象为原版牛，不能据此声称所有实体渲染器兼容。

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
