# 时间逆流

逆流回放已经发生的运动和表现，不向游戏传递负倍率。需要先开始记录，不能回到记录开始之前。服务器每个物理刻采样一次，因此原有加速、缓速或时停留下的运动差异也会保留。默认只回放运动和表现；显式选择 `world` 才会写回下述世界状态。**世界回退会实际改变存档中的对象，并非撤销整个世界的事务。**

## 游戏内使用

需要游戏管理员权限。可使用学都总控终端或调试命令，两者共用当前维度的调试时间线，不会接管技能或附属模组的记录。

### 学都总控终端

主手或副手持有终端，按住 Shift 右键打开面板，选择「时间逆流」。

1. 选择「准星实体」「球形区域」或「当前维度」。球心固定在开始录制时的玩家位置，半径为 1 至 64 格。默认只记录运动和表现；需要回退世界状态时，在录制前开启「回退世界」。
2. 点击「开始录制」，或关掉面板后左键录制。关闭面板不会结束录制。面板下方可用左右箭头切换调试时间线，查看可回退刻数与跳过的变更数。
3. 设置刻数（1 至 200）和倍率（0.25 至 4），点击「逆流」。也可以点击「应用」或按回车保存参数，关掉面板后右键逆流所选时间线。
4. 逆流到终点会自动暂停。可再次逆流，或点击「续录」从当前落点继续录制。「结束」会释放所选时间线并清空记录。

### 调试命令

以下三种录制方式任选一种：

```mcfunction
/academy debug tick timeline record entity @e[type=minecraft:cow,sort=nearest,limit=1]
/academy debug tick timeline record sphere ~ ~ ~ 24
/academy debug tick timeline record dimension
```

需要回退游戏状态时，在**录制**命令末尾加 `world`，例如：

```mcfunction
/academy debug tick timeline record entity @s world
/academy debug tick timeline record sphere ~ ~ ~ 24 world
/academy debug tick timeline record dimension world
```

单体跟随选中实体，球心固定在执行命令时的位置。`dimension` 选择命令所在维度，覆盖已加载的实体和区域，不会为了回放加载区块。让目标移动或施放技能，正常 20 TPS 下等约 5 秒，然后：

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

## 多条时间线

例如在同一维度录制两个互不相交的球，等待几秒后，分别以两倍速和半速倒放。`list` 和 `id` 的补全只列出当前维度的调试时间线，下面的 `<A>`、`<B>` 替换为对应的 UUID：

```mcfunction
/academy debug tick timeline record sphere ~ ~ ~ 8 world
/academy debug tick timeline record sphere ~24 ~ ~ 8 world
/academy debug tick timeline list
/academy debug tick timeline id <A> rewind 80 2
/academy debug tick timeline id <B> rewind 80 0.5
/academy debug tick timeline id <A> close
/academy debug tick timeline id <B> resume
```

- 只有一条调试时间线时可省略 `id <uuid>`。多条时不指定 ID 会报错；不会自动操作最新的一条。关闭或续录只清理该条的未来历史、动画、粒子和特效。
- 每维度最多 8 条。维度录制与同维度的其他录制互斥；球不能相切或相交，不能重复选择同一实体，单体目标与球在建立时也不能重叠。这些限制不排斥普通加速、缓速和时停场。
- 单体后来进入球内时，单体时间线保留该实体的状态与绑定表现，球不重复采样或回写。球的普通暂停仍然生效。单体结束后，球只能从下一次有效采样开始接管，不补录缺失历史。物品和经验由另一条时间线控制时，不核销跨线掉落。

## 范围与免疫

- 记录窗口最多 200 刻，速度 0.25 到 4 倍，球半径最大 64 格。单球每帧最多 256 个符合条件的实体，维度最多 2,048 个。服务端最多 32 条时间线，按单体 1、球 256、维度 2,048 预留容量，总和不超过 8,192。达到限制时拒绝新建；录制或续录超出单条预算时终止该条并释放暂停，不截断成部分实体的历史。
- 维度范围与球形区域沿用相同的 `world` 支持列表和方块增量预算。只处理当前维度的加载内容，并非全存档回滚。实体通过游戏索引限量查询，未变动的样本共享上一帧数据；历史只保存在内存中。
- 逆放和暂停复用 `ACADEMY_PAUSE` 来源的实体、学院调度和客户端表现通道。创造、旁观、此来源的时停免疫或全倍率免疫均生效。仅有其他来源的免疫不会自动豁免。用 `@s` 测试自身时请先切换为无免疫的生存玩家。
- 只恢复连续在场、未骑乘或载客的实体。跨出球体、丢失记录、获得免疫或落点受阻后，本次回放不会越过断点继续写入。球内没有连续记录的非免疫实体仍受区域暂停约束。单体卸载、跨维度或没有可回退记录的死亡会结束时间线。
- 两种模式都恢复位置、速度、朝向、着地状态及下落距离。不会倒扣游戏刻数、重复施法或撤销技能结算、成就、统计和外部系统的副作用。恢复模拟时仍按当前世界判定碰撞。

## 世界状态回退

`world` 对离散状态逐刻回退，即使 4 倍速也检查中间记录。慢放时运动可插值，方块和物品不会出现半个状态。`status` 中的 `skipped` 是本次录制累计拒绝的写入次数，同一对象跨多帧冲突可能计数多次；不是所有未支持的事件都会产生计数。

| 对象 | 能回退的内容 | 不会做的操作 |
| --- | --- | --- |
| 存活实体 | 血量、吸收、氧气、着火、冻结、受击，以及支持的持续原版效果和隐藏叠层 | 不绕过现有生命保护；不重放瞬时、袭击、死亡触发及模组效果 |
| 装备与背包 | 双手、四件护甲；玩家主背包、快捷栏和选中槽。只重新排列当前实际存在的整栈物品 | 数量、组件、耐久或分堆不一致，打开外部菜单、光标持物、制作格有物时拒绝重排。不会补发消耗品、退还放置材料或复制拾取物 |
| 区域方块 | 按格心判定，记录实际状态变化。支持部分原版建材、农作物、红石元件，以及随方块变化保存的普通告示牌和旗帜 | 不恢复容器、任意机器、仅变更的方块实体数据、活塞搬运、爆炸、经验掉落或受保护单元。状态不符、缺失掉落、碰撞或暂停期间被外部修改时中断该格的旧记录 |
| 生物死亡 | 记录了致死前状态、正常完成死亡且原掉落可核销时，以原 UUID、新运行时 ID 恢复。单体也可在死亡动画结束后倒放 | 不复活玩家、首领、自定义生物、强制处决、跨维度、卸载或普通 `discard` 的实体。物品或经验缺失、合并、越界或免疫时拒绝复活 |
| 区域生物生成 | 倒过已确认的自然生成、繁殖、刷怪笼或命令生成时，移除仍连续在场、无装备、未命名的受支持生物 | 不把进入球体、加载区块、传送或未知来源当作出生；不删除无归属的物品或经验 |

生死记录限于牛、猪、羊、鸡、兔、尸壳、僵尸、溺尸、骷髅、流浪者、蜘蛛、洞穴蜘蛛和苦力怕。单体关联的死亡掉落必须仍在死亡目标附近 16 格内；区域关联的掉落必须仍在球内。只有成功回退对应的方块或死亡时才回收原掉落。

区域 `world` 在回放与暂停期间还暂停范围内的方块实体、计划方块与流体刻、随机刻、方块事件和自然生成。释放后按当前世界继续运行，不重建历史红石事件队列、流体传播或全局时钟。世界变化按增量记录，不扫描整球。每帧最多 1,024 个变化位置，窗口最多 16,384 条，展示数据总计 4 MiB，方块掉落最多 512 份。超过预算关闭时间线。生物出生和死亡各最多记录 128 条，单个死亡快照最多 64 KiB，超出则跳过。

## 客户端表现

客户端按每条时间线的独立游标采样动作和相机，包括原版步态、挥手、受击、学院施法和飞翼，以及已接入的 GeckoLib 渲染器。粒子和技能特效使用录制的表现数据，已结束的效果可在对应时段重现，不重新施放技能。HUD、声音和未接入的第三方自定义动画不在回放范围内。多时间线和维度使用逆流协议 v2，联机时客户端与服务端均需更新。

单体只关联能确定来源的粒子或绑定主体的特效；没有主体的坐标效果按区域位置判定。物品拾取反馈不倒放。每个客户端只保存自己实际采集的画面数据；中途加入、未渲染、低帧率或超出缓存预算时，可能缺少部分视觉历史。多条时间线共享客户端预算：最多 2,048 个动画主体、65,536 个原版粒子样本、64 MiB VFXGraph 历史，独立手绘与后处理通道另有上限。

## 开发接入

在服务端线程调用 `TemporalApi.get(entity).record(scope, historyTicks)` 并跨刻持有 `TemporalTimeline`。例如：

```java
var scope = TemporalScope.entities(Set.of(entity.getUUID()));
var timeline = TemporalApi.get(entity).record(scope, 200);
// 在后续服务端刻触发，返回实际安排的回放刻数。
int scheduled = timeline.rewind(100, 1.0);
```

需要状态回退时改用三参数入口，原有两参数入口始终为 `MOTION`：

```java
var scope = TemporalScope.sphere(level.dimension(), center, radius);
var timeline = TemporalApi.get(level.getServer()).record(scope, 200, TemporalTimeline.Profile.WORLD);
```

维度模式使用 `TemporalScope.dimension(level.dimension())`，不接受全存档范围 `TemporalScope.save()`。

由同一调用方管理 `mode()`、`profile()`、`availableTicks()`、`skippedChanges()`、`pause()`、`resume()` 和 `close()`，在能力结束、取消或异常退出时释放。不要在开始录制的同一刻就关闭句柄。复活后按 UUID 重新从服务端查找实体，不继续使用死亡前的对象。客户端新建跟随图可直接使用 `spawnFollow`；自定义定位的图可调用 `ActiveEffect.bindReplaySubject(actor)` 指定归属，不会更改图的实际锚点。

### 附属实体状态

在服务端线程、建立 `WORLD` 时间线之前，按实体类型注册独立的状态通道。例如下方的 `phase()` 和 `setPhaseAndSync()` 由附属实体自行实现：

```java
var registration = TemporalApi.get(server).registerReplayAdapter(
        Identifier.fromNamespaceAndPath("example", "phase"), MY_ENTITY_TYPE, new TemporalReplayAdapter() {
            @Override public byte[] capture(Entity entity) {
                return new byte[]{((MyEntity) entity).phase()};
            }
            @Override public boolean restore(Entity entity, byte[] state) {
                ((MyEntity) entity).setPhaseAndSync(state[0]);
                return true;
            }
        });
```

`capture` 必须无副作用且同值同编码，可返回 `null` 留下断点。回放只在当前数据仍匹配后帧时传入前帧的副本。遇到断点、外部改写或 `restore` 返回 `false`，本轮不再对该实体的该通道继续向前追溯。拒绝时不要先写一部分。不要在回调中操作时间线、推进模拟、生成物品或结算技能。普通 `MOTION` 模式不会调用适配器。

每服最多 64 个唯一 ID，每种实体最多 4 个通道，单样本最多 4 KiB，每条时间线每帧合计最多 32 KiB。超限或回调异常会在该条时间线内停用出错通道并计入 `skipped`。注册方在服务端线程直接调用 `registration.close()` 注销；现有录制立即停止调用，重新注册同名通道也不继承旧数据。未注册的模组私有数据不会自动录制。

## 验证

```powershell
.\gradlew.bat runGameTestServer '-DisDev=true' '-PacademyGameTests=academy:time*'
```

在开发客户端复核录制、倒放、暂停、续录和释放后的模拟状态。
