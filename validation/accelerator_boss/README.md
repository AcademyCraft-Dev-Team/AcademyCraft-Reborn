# Accelerator 隔离战斗验收

目标环境为 Minecraft 26.2、NeoForge 26.2.0.70、ACR、逆推理附属和随附的逆推理 Agent。四个参照包面向 Minecraft 1.20.1。原包核对采用文件元数据和类实现，下面的交战记录来自 26.2 单人世界的真实服务器 tick。

| 参照包 | 从原包确认的接口或行为 | 26.2 测试实体覆盖范围 |
| --- | --- | --- |
| Omni-Mobs 0.3.5.3 的 Metapotent Flashfur | 世界集合持有 `MetapotentFlashfur`，控制器持有目标和 `MetapotentFlashfurEntity` 代理。代理的生命 getter 返回最大生命，最大生命属性返回正无穷。控制器有传送、挥击及光束状态。 | `FlashBody` 由控制器选敌，实体代理承受命中，移到敌人身边挥击。独立战斗覆盖正无穷 getter 和正无穷上限。 |
| 扭曲术士 `twist-1.4.jar` | `TwistMobEntity` 是 `Monster` 和 `RangedAttackMob`。它持有 `lockedTarget`、普通攻击计数和特殊蓄力，使用符文数据读写生命流量和上限。 | `RuneBody` 维护独立目标锁和编码血量，通过带攻击者的魔法伤害参加对照。 |
| `super-steve-6.11.29t.jar` | `SuperSteveEntity` 继承 `PathfinderMob`，持有 `target`。`SuperSteveEntityBase` 管理模式、状态、带持续时间的攻击列表和字符串同步字段 `SS_HEALTH`。实体实现 `ssHealth`、生命 getter/setter 以及 NBT 读写。 | `StringBody` 经由 `Mob` 目标入战，使用字符串生命读数，进行近战。 |
| `faith-1.1.5.jar`，元数据版本 `1.0.0` | `FaithTruthEntity` 由 `TruthEntityManager` 按世界管理，通过 UUID 解析目标，有冲刺、冲击波、剑波和星球体攻击。`AbstractTruthEntity` 持有独立生命和 `TruthBody`，存在持久化、签名生命和显示同步通道。 | `TruthBody` 由世界级来源提供控制器身份，控制器维护目标 UUID 和独立生命。可受击的代理实体负责与游戏技能结算，通过范围判定进行反击。 |

`@e` 验收枚举已加载的实体和代理。世界级来源的测试还断言其控制器身份无法在原版 UUID 索引中取得。每个对手先中立 30 刻，随后只在自己的控制器或实体上指向 Accelerator，测试等待 Accelerator 自行锁定并实际打出技能。

原包中，与生命读取有关的代码和 Boss 自己的血量存储是两项独立证据。Omni-Mobs 含读取投影与最近有效生命的管理器。扭曲术士含独立于自身符文池的目标生命读写模块。Faith 有签名目标状态、显示同步和生命覆盖模块。SuperSteve 有独立于 `SS_HEALTH` 的运行时转换模块。后两者每一招实际选用的通道和调用顺序仍属原版本实战待验项。

| 本次核对文件 | SHA-256 |
| --- | --- |
| Omni-Mobs 0.3.5.3 | `3C1C4FF1CA7EB2CFDC782198DA9C51C5FA382E09CD334DC243E1CCEE1EEC2F20` |
| twist-1.4.jar | `6A8D5D04203E63647AE9233D531A45545AD2ACD60AB25FA91EDFEAB51AA90E62` |
| super-steve-6.11.29t.jar | `79AB7F7CCD68B7C8D3061723761CEC4602E38055DE0EC7A176C4698107299897` |
| faith-1.1.5.jar | `0307C6C090AC9F4AEBB8B979328C5B61D53B11040EEB02366C27C52EB2C1D799` |

## 生命读取与反射

四场遭遇都使用 1200 点重击便于比较数值。测试接收者继承实际 Accelerator 类，运行相同的 AI、反射、CP 和 Agent。测试专用 getter 提供四个不同的异常值。攻击时的直接虚方法调用、原始读取作用域、受保护的账本和同步血量分别取样。异常值用于鉴别读数来源，不代表原模组固定使用这些数值。

| 对照实体 | 原始 getter | 反射开启时对手读数 | 反射开启时同步血量 | 实付 CP | 耗尽后对手读数 | 耗尽后写入的同步血量 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Flashfur | +∞ | 500 | 500 | 5.94059 | +∞ | 481 |
| 扭曲术士 | 0 | 500 | 500 | 5.94059 | 0 | 481 |
| SuperSteve | 1 | 500 | 500 | 5.94059 | 1 | 481 |
| Faith | −7 | 500 | 500 | 5.94059 | −7 | 481 |

原包的各类私有攻击通道、持久化格式、独立世界控制器的重生以及原包联机行为仍需对应版本的原包验证。生产索敌使用按世界枚举和显式目标关系。独立控制器须从联动接口公开当前实例、目标和可受击实体。

## 深渊与处决

- 固定 `1000` 并拒绝写回的目标，在真实战斗中出现 `getHealth() = 971`。尝试回满后仍为 `971`，原始读取作用域继续返回 `1000`。
- 固定 `+∞`、上限 `1000` 的目标在第一轮普通攻势后进入深渊，getter 随后返回 `971`，后续命中继续降低读数，直至终态。
- getter 和上限都固定 `+∞` 时，深渊保留原始无穷读数。再经过有实际命中、血量仍无变化的一整轮，Accelerator 才授权处决。测试同时要求实体进入终态、被移除、世界 UUID 索引清除。
- 零血且死亡计时停滞的实体单独测试。正常死亡计时前进会重新计时。

## 复测

### Faith 与 SuperSteve 的 getter 对决

在下方命令中加入 `-PbossCheck=getters` 可单独运行两场。`GetterDuels` 每场创建附属注册的 Accelerator，在反射运行时令对手瞄准它。双方交手前，同一招须能伤害未受保护的铁傀儡。脚本逐刻检查 BOSS 的公开 getter 和同步血量，观察普通技能命中、BOSS 的 `ABYSS` 动作及后续带压制的技能命中。

| 26.2 测试实体 | 无反射对照损血 | 对 BOSS 出招次数 | BOSS getter / 同步值 | 深渊前普通技能命中 | 深渊首击后公开 getter | 原始 getter / 独立存储 |
| --- | ---: | ---: | --- | ---: | --- | --- |
| SuperSteve | 0.41666412 | 5 | 500 / 500 | 29 | 1000 → 971 | 971 / 971 |
| Faith | 52 | 5 | 500 / 500 | 29 | 1000 → 971 | 971 / 971 |

每场普通轮次结束时，原始 getter 和独立存储均为 1000。深渊首击是伤害 29 的五档冲击波，公开 getter、原始 getter 和独立存储同时降至 971，尝试 `setHealth(1000)` 后三项保持 971。日志标记 `ACCELERATOR_GETTER_DUEL` 保存每场读数，`ACCELERATOR_SMOKE_PASS` 表示两场均满足三项读数及 BOSS 血量断言。

附属根据 getter 实际返回的游戏数据选择写入路径。解码字符串按其运算还原，UUID 表只更新目标自己的已有条目。该次命中须有对应深渊来源的压制记录，扣量受该次获准伤害限制。附属的 `GameplayHealthStoreTest` 覆盖不同类名、掩码和进制，也验证合并多个来源的 getter 和读取其他 UUID 的 getter 会被跳过。

SuperSteve 原包的 `getHealth()` 从 `ssHealth()` 解码 `SS_HEALTH`，普通 setter 直接返回。替身用原版代理可同步的名称字段承载 UUID 编码字符串，复现非玩家目标的一条攻击分支：零点伤害调用后，按当前值和最大值计算扣量，再通过游戏生命接口尝试写入。Faith 原包的 `AbstractTruthEntity.health()` 优先按 UUID 读原生库，并更新显示镜像；替身以对局持有的 UUID 表代替原生库。它取 `FaithTruthEntity.strike` 的 4.8 格、52 点分支，用目标账本、范围判定、伤害调用和生命写回模拟结算。两种替身均拒绝普通 setter，出生时单独初始化显示血量。

覆盖范围限于上述游戏内读写。原包的原生生命通道、运行时转换、完整攻击招式及原版编码格式均未做等价实战验证。

在主工程用 PowerShell 运行以下命令。启动参数仅添加 `gametest` 源码和隔离世界，测试类不会打入发布 JAR。

```powershell
.\gradlew.bat runClientDev '-DisDev=true' -I validation/accelerator_boss/client.init.gradle `
  '-PinverseBossJar=D:/mcmodtest/inverse-reasoning/neoforge-mod/build/libs/academy-inverse-reasoning-26.2.0-0.1.0-SNAPSHOT.jar' `
  -PbossVerifySelfAttach --offline
```

`-PbossVerifySelfAttach` 显式允许 JVM 自附加，并核对进程内加载日志。`-PbossVerifyJna` 改在 `run/中文/accelerator-boss-smoke` 启动，要求日志记录因路径编码转入 JNA。该项使用原生路径编码无法表示“中文”的运行环境。首次运行前，从原隔离目录复制 `saves/test`、`config` 和 `options.txt`。

完整验收包括血条、技能轮次、玩家反射对照、深渊、处决和四场实战。`-PbossCheck=infinity` 运行两种无穷目标和四场实战，`-PbossCheck=duels` 只运行四场实战。日志位于 `run/accelerator-boss-smoke/logs/latest.log`，成功标记为 `ACCELERATOR_SMOKE_PASS`。
