# 玩家状态同步与 MisakaNetwork

## 依赖与协议

`mod` 和 `addon` 共用仓库中的 [Misaka Network 子项目](../misaka-network/README.md)，版本由[版本目录](../gradle/libs.versions.toml)统一管理。
主模组通过 Jar-in-Jar 嵌入框架。使用 JDK 21 运行 `./gradlew :mod:jar :addon:jar`；已缓存依赖时可添加 `--offline`。

普通消息实现 `Serverbound` 或 `Clientbound`。请求类型声明响应类型，请求和响应各有独立的注册项。数字 ID
由当前同步表解析。注册入口分布在 [mod API](../mod/src/main/java/org/academy/api/common/network/PacketTypes.java)、[mod 内部](../mod/src/main/java/org/academy/internal/common/network/PacketTypes.java)
和 [addon](../addon/src/main/java/org/academy/addon/registry/AddonPacketTypes.java)。

[公共初始化](../mod/src/main/java/org/academy/AcademyCraftRegister.java)
一次绑定当前节点、可用节点、学习技能和两种开发请求。退出世界时取消等待项，保留处理器。调用方处理未连接和超时返回的空结果。普通订阅方法按需接收
`ServerReceiveContext` 或 `ClientReceiveContext`。

[客户端生命周期保护](../mod/src/main/java/org/academy/internal/client/misaka/MisakaClientLifecycleGuard.java) 通过
`S2CPacket.onDecoded` 核对外层包、连接、会话和相邻的原版实体包。实体跟踪声明与对应原版包保留在同一 bundle 中。同步字段用
`SyncField` 绑定键与数据类型，按键、类型、值编码，客户端拒绝类型错配。

## 可选通道与合批

`PlayChannel` 声明版本、方向、编解码器和通道可选性。按连接判断对端是否支持可选通道。技能增量和批量传输各自处理回退，不能据此推断其他包的版本兼容性。结构的激活实例与几何版本、区块跃迁地图的操作代次需要两端采用配套协议。

- 特效只合并同一玩家队列中已取出的更新。过渡、结束和主动输入即时发送。附属名册的开始和分块共用合批入口。每批最多 64 条、256
  KiB，单条、超大帧或未协商时按原包发送。
- 广播仅在所有接收者共享同一份数据时复用编码。玩家专属模型、可见范围不同的视图和依赖原版相邻包的声明独立处理。
- 控制输入保留每刻授权、攻击和使用边沿、热栏与旋转顺序。程序按键在同刻应用最后一个快照，连续 5 刻没有输入时回退到中立状态。
- 附属控制视图比较热栏物品、数量和组件、副手、生命、食物、经验、攻击与使用状态。相同视图跳过编码和发送，每 100
  刻校准，开始接管和主动选槽时强制回复。授权条件见[直接控制](control_authorization.zh-CN.md)。

## 技能表

服务端按玩家维护同步队列，并过滤不可见的技能。连接支持可选通道 `academy:skill_data`
时，[SkillSyncState](../mod/src/main/java/org/academy/internal/server/ability/SkillSyncState.java)
在首次同步、技能键集合变化、时钟回退和上次全量发送满 600
刻后的下一次同步发送完整表。空表也能清除客户端旧技能。其他同步只发变化的完整条目。技能切换在同一刻抵消时也允许发空增量确认。离线清除记录。未协商到通道的连接沿用
Misaka 的 `SyncSkillDataPacket`。

[SkillDataUpdate](../mod/src/main/java/org/academy/api/common/ability/packet/SkillDataUpdate.java)
对普通技能传开关和单精度熟练度。自定义类和扩展状态沿用原有序列化器，按序列化结果比较，避免漏掉原对象上的修改。客户端收到增量只替换对应项，完整表才重建已学习集合。两种更新使用同一条有序连接，服务端在提交给发送接口后记录快照。客户端忽略旧连接的更新。自定义大对象仍需在每次技能同步时序列化。

## 能力、装备和设备

服务端按玩家比较客户端可见的能力值、占用摘要、装备和配额。重复快照在 600 刻内跳过，变化沿用原发送时机。锁定目标时仍每 5
刻刷新，以满足客户端 1 秒超时。主动请求和装备操作继续回包。手动修改配额后在重开结算窗口时确定有效分配，再回传一次。没有额外的定时任务。

## 本地验证

在仓库根目录按改动范围选用以下命令。

```sh
./gradlew :mod:verifyApiBoundary :mod:test --tests '*SkillSync*' --tests '*SkillDataManagerTest' --tests '*SyncManagerTest' --tests '*SyncAbilityDataPacketTest' --tests '*PlayerCPManagerTest' --tests '*Misaka*' --tests '*AddonSkillStateTest'
./gradlew :misaka-network:test :addon:test
```

启动客户端后在两个集成世界中验证五对 RPC 的回复、回调线程、批次顺序、技能增删、熟练度、自定义状态与重登清理，并检查附属界面和
HUD。真实 TCP 传输、不同版本的通道协商与多客户端延迟需要在独立服务器上验证。静音设置和报告位置见[本地验证指南](README.md#本地验证)。
