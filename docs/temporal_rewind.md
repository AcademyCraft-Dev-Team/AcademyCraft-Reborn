# 时间逆流

逆流回放已经发生的运动和表现，不向游戏传递负倍率。需要先开始记录，不能回到记录开始之前。服务器每个物理刻采样一次，因此原有加速、缓速或时停留下的运动差异也会保留。

## 游戏内使用

需要游戏管理员权限。每个维度同时允许一条时间线。以下两种录制方式任选一种：

```mcfunction
/academy debug tick timeline record entity @e[type=minecraft:cow,sort=nearest,limit=1]
/academy debug tick timeline record sphere ~ ~ ~ 24
```

单体跟随选中实体，球心固定在执行命令时的位置。让目标移动或施放技能，正常 20 TPS 下等约 5 秒，然后：

```mcfunction
/academy debug tick timeline status
/academy debug tick timeline rewind 100 0.5
```

这会用约 10 秒倒放最近 5 秒，历史不足时只回放可用部分。`pause` 可在录制或回放时定格，`rewind` 可继续往回。到达终点**自动暂停**，之后执行其中一条：

```mcfunction
/academy debug tick timeline resume
/academy debug tick timeline close
```

`resume` 丢弃刚才倒过的未来，从当前落点继续录制；`close` 释放时间线并清空记录。两者只撤销自身的暂停，已有时间场继续生效。`/academy debug tick clear` 会清理所有维度的调试控制，不会接管技能或附属模组持有的时间线。

## 范围与免疫

- 记录窗口最多 200 刻，速度 0.25 到 4 倍，球半径最大 64 格。每帧最多记录 256 个符合条件的实体，超出时拒绝创建或终止该时间线。不会强制加载区块或写入存档。
- 逆放和暂停复用 `ACADEMY_PAUSE` 来源的实体、学院调度和客户端表现通道。创造、旁观、此来源的时停免疫或全倍率免疫均生效。仅有其他来源的免疫不会自动豁免。用 `@s` 测试自身时请先切换为无免疫的生存玩家。
- 只恢复连续在场、存活且未骑乘或载客的实体。跨出球体、丢失记录、获得免疫或落点受阻后，本次回放不会越过断点继续写入。球内没有连续记录的非免疫实体仍受区域暂停约束。单体卸载、死亡或跨维度会结束时间线。
- 服务端恢复位置、速度、朝向、着地状态及下落距离。不倒扣游戏刻数，不回滚方块、背包、血量、技能结算或实体生死。恢复模拟时仍按当前世界判定碰撞。

## 客户端表现

客户端按服务端游标采样动作和相机，包括原版步态、挥手、受击、学院施法和飞翼，以及已接入的 GeckoLib 渲染器。粒子和技能特效使用录制的表现数据，已结束的效果可在对应时段重现，不重新施放技能。HUD、声音和未接入的第三方自定义动画不在回放范围内。

单体只关联能确定来源的粒子或绑定主体的特效；没有主体的坐标效果按区域位置判定。物品拾取反馈不倒放。每个客户端只保存自己实际采集的画面数据；中途加入、未渲染、低帧率或超出缓存预算时，可能缺少部分视觉历史。原版粒子最多 65,536 个样本，VFXGraph 历史预算 64 MiB，独立手绘与后处理通道另有上限。

## 开发接入

在服务端线程调用 `TemporalApi.get(entity).record(scope, historyTicks)` 并跨刻持有 `TemporalTimeline`。例如：

```java
var scope = TemporalScope.entities(Set.of(entity.getUUID()));
var timeline = TemporalApi.get(entity).record(scope, 200);
// 在后续服务端刻触发，返回实际安排的回放刻数。
int scheduled = timeline.rewind(100, 1.0);
```

区域使用 `TemporalScope.sphere(level.dimension(), center, radius)`。由同一调用方管理 `mode()`、`availableTicks()`、`pause()`、`resume()` 和 `close()`，在能力结束、取消或异常退出时释放。不要在开始录制的同一刻就关闭句柄。客户端新建跟随图可直接使用 `spawnFollow`；自定义定位的图可调用 `ActiveEffect.bindReplaySubject(actor)` 指定归属，不会更改图的实际锚点。

## 验证

```powershell
.\gradlew.bat runGameTestServer '-DisDev=true' '-PacademyGameTests=academy:time*' --offline --console=plain
.\gradlew.bat runClientDev '-DisDev=true' -I validation/temporal/rewind.init.gradle --offline --no-configuration-cache --console=plain
```

客户端探针在 `run/temporal-rewind-smoke` 下创建独立世界并自动退出。检查日志中的 `TEMPORAL_REWIND_SMOKE_PASSED`，不能只看 Gradle 退出码。
