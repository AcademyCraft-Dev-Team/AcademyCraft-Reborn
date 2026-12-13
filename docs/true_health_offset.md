# 真实伤害偏移

CTA、VEC 与 DM 法则引爆共用真实伤害结算。普通 DM 伤害类型不变。

## 有效血量

`H = min(R, max(0, M - O))`。R 为旁路读取的实际血量，M 为经过验证的最大血量，
O 为实例状态中 XOR 编码的上限缺口。每次真实伤害先从有效血量计算目标值，
再尝试物理扣血并安装读取投影。物理扣血成功不会再次减去偏移。

继承 `LivingEntity.getHealth` 的原版血池在读取时直接应用偏移。子类覆写
`getHealth()` 时，本体先尝试写入已定位的血池，再按防御放行并经过生命保护的
剩余值安装限时投影。即使 getter 固定返回满血、setter 拒写，后续真伤与致死
也按 ACR 有效血量结算，不依赖逆推理附属。第三方直接调用覆写的 getter 仍可能
读到原值；技能结算应读取 `CTAEntityActuallyHurt.readTrueHealth` 或使用
`AbilityDamageService.Result.healthLost`。

矢量反射与满熟练矢量偏移拦截的伤害不会生成投影。跨越深渊等技能已经接管
伤害意图时，覆写 getter 的目标不再叠加通用偏移。只有跨越深渊的持续锁血
随技能开关维持，通用真伤不会获得这项能力。

## 时间及治疗

- 最后一次有效真实伤害后的 200 个游戏 tick 保持偏移。
- 接下来的 200 tick 线性释放，截止时精确清零并移除状态。
- 重复逻辑 tick、重复读取和维护写入不加速衰减、不刷新截止时间。
- NeoForge 治疗事件通过后，按实际接受的治疗量释放对应偏移。
- 普通伤害保留已经提交的损失，不刷新真实伤害计时。
- 未识别的直接向上写入不被当作治疗；停伤后的衰减最终解除约束。
- 如果底层仍然锁在满血，释放偏移会表现为有效血量自然恢复。
  如果底层已实际扣血，衰减不会额外为底层补血。
- 最大血量变化保持原绝对上限，随后仍按原截止时间释放。

## 生命周期和同步

状态绑定实体实例，持久化记录保存原游戏时间，在加载后恢复并重新编码。
死亡玩家的新实例独立建立生命状态。确认的真实伤害致死提交冻结零血投影，
死亡声明在结算完成后发布，deathTime 随死亡动画正常推进。

服务器在实体更新后及服务器 tick 结束时维护。客户端仅接收非持久化的
true_health_ceiling 同步附件，不接收服务端掩码，不推算服务端伤害。

## 字节码

字节码处理由 NeoForge CoreMod 完成，不再由 Mixin 插件发起：`AcademyCoremodProvider` 声明
`runsAfter(MIXIN)`，其 health 处理器先调用 `HealthReadInliner.apply` 把读取、XOR 解码与
钳制指令复制进 `getHealth`，再交给 `VectorHealthReadTransformer` 处理矢量血量读取，随后
移除注入辅助方法。`MixinPlugin` 现在只负责 Sable 的 mixin 开关，不做任何字节码内联。
这是实际字节码内联，不依赖 JIT。数值更新处也直接执行 XOR，不使用共享解码桥。

XOR 和内联仅增加分析成本，不能构成同 JVM 内的安全边界。
持久化包含恢复所需的编码值和掩码；不能宣称存档数据具有密码学保密性。

## 验证

- JUnit：等待/衰减时序、重复 tick、重击、治疗、最大血量变化、死亡冻结，
  以及内联后的字节码加载执行和不存在辅助方法调用。
- GameTest：`./gradlew runGameTestServer -DisDev=true -PacademyGameTests=academy:true_health_offset`。
  覆盖拒绝写入、tick 回滚、CTA/DM 连击、普通伤害、治疗、图腾、死亡取消、
  状态重载、覆写读数、保护后结算、单次致死和完整衰减。
- `academy:vector_filter_feedback` 检查两种矢量防御及 CP 消耗；
  `academy:abyss_*` 检查技能独立锁血、解除和致死。
- 客户端烟测：仅在独立测试世界中添加 JVM 参数
  `-Dacademy.trueHealthSmoke=true` 并快速进入世界。
  TrueHealthOffsetClientSmoke 创建临时锁血实体，核对客户端同步及衰减，
  成功记录 TRUE_HEALTH_CLIENT_SMOKE_PASSED 后退出。正常启动不会启用。
