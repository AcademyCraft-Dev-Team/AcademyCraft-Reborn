# 自定义伤害入口兼容修复

## 问题与修复

技能首次攻击时会加载 `SkillDamageUtil`。旧扩展依赖该类中 `applyDirectWithFallback(ServerLevel, ServerPlayer, LivingEntity, Skill, DamageSource, float): boolean` 的注入签名；移除该方法会导致整个类转换失败，连带 CTA、VEC、原子崩坏、心智和空间等共用伤害入口无法使用。

保留当前 `applyDirectDamage`，由它调用恢复的旧签名入口。两种 `apply` 重载与 `hurtServer` 直接伤害分支实际经过此入口，因此已有扩展的取消逻辑仍有效。恢复方法名不会恢复旧的普通近战重试：伤害被阻止时仍返回失败，伤害类别和原有直接扣血／真实生命结算方式保持不变。本次未对第三方类添加 Mixin，也没有修改第三方 Jar。

## 回归

`VerifiedTrueDamageRouteTest` 校验旧入口的完整签名。`academy:damage_policy` 在游戏中验证伤害归属、减免、分类附效与生命结算。
