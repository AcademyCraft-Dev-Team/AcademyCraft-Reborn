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

- 固定 `1000` 并拒绝写回的目标，在真实战斗中出现 `getHealth() = 987`。尝试回满后仍为 `987`，原始读取作用域继续返回 `1000`。
- 固定 `+∞`、上限 `1000` 的目标在第一轮普通攻势后进入深渊，getter 随后返回 `987`，后续命中继续降低读数，直至终态。
- getter 和上限都固定 `+∞` 时，深渊保留原始无穷读数。再经过有实际命中、血量仍无变化的一整轮，Accelerator 才授权处决。测试同时要求实体进入终态、被移除、世界 UUID 索引清除。
- 零血且死亡计时停滞的实体单独测试。正常死亡计时前进会重新计时。

## 复测

在主工程用 PowerShell 运行以下命令。启动参数仅添加 `gametest` 源码和隔离世界，测试类不会打入发布 JAR。

```powershell
.\gradlew.bat runClientDev '-DisDev=true' -I validation/accelerator_boss/client.init.gradle `
  '-PinverseBossJar=D:/mcmodtest/inverse-reasoning/neoforge-mod/build/libs/academy-inverse-reasoning-26.2.0-0.1.0-SNAPSHOT.jar' `
  '-PinverseAgent=D:/mcmodtest/inverse-reasoning/agent/build/libs/inverse-reasoning-agent-0.1.0-SNAPSHOT.jar' --offline
```

完整验收包括血条、技能轮次、玩家反射对照、深渊、处决和四场实战。`-PbossCheck=infinity` 运行两种无穷目标和四场实战，`-PbossCheck=duels` 只运行四场实战。日志位于 `run/accelerator-boss-smoke/logs/latest.log`，成功标记为 `ACCELERATOR_SMOKE_PASS`。
