# 直接控制授权与回归

## 服务端规则

直接控制玩家和生物时，服务端负责判定当前会话能否提交操作。授权来自服务端策略和控制权仲裁。客户端握手用于确认就绪状态。

| 时机                     | 必须成立的条件                                               | 条件不成立时的行为                                                                                             |
|--------------------------|--------------------------------------------------------------|----------------------------------------------------------------------------------------------------------------|
| 创建控制请求             | 控制者、目标、来源、作用域齐全，指令集合非空                 | 拒绝构造请求                                                                                                   |
| 建立直接控制             | 接管开关允许，控制句柄已生效                                 | 关闭新句柄，释放本次维护占用，不开始握手                                                                       |
| 确认就绪、接收操作或回执 | 玩家实例与会话角色匹配，会话编号与修订号一致，直接控制仍生效 | 忽略该消息                                                                                                     |
| 每刻检查及读取直接输入   | 接管开关仍允许，控制句柄仍生效                               | 一旦观察到抢占、撤销、过期或授权检查异常，停止接受旧会话的输入。由会话更新负责清理，恢复权限后需要重新发起接管 |
| 退出直接控制             | 只关闭本会话持有的句柄                                       | 旧会话已失去授权时跳过会释放其他输入控制的抵抗处理                                                             |
| 创建控制快照             | 每条记录的能力与映射键一致，且到期刻晚于快照刻               | 拒绝构造不一致的快照                                                                                           |

独立寻路使用原有的路径会话。控制策略的判定发生在服务端检查点，无法据此证明两次检查之间短暂发生又恢复的变化也会被记录。第三方扩展构造控制请求和快照时也要遵守上述约束。

## 本地复验

在仓库根目录运行。以下命令不启动游戏客户端。

```sh
./gradlew :mod:test --tests '*ControlSnapshotTest' --tests '*MentalControlApiStandaloneTest'
./gradlew :addon:test --tests '*DirectControlLeaseTest' --tests '*MentalControlRuntimeTest' --tests '*PlayerControlProtocolTest' --tests '*MobDirectControlBindingTest'
```

[DirectControlLeaseTest](../addon/src/test/java/org/academy/addon/common/mentalout/control/DirectControlLeaseTest.java)
使用正式的控制权仲裁表和测试句柄，覆盖获取、抢占、开关撤销、异常、到期、独立控制域及重复关闭。[ControlSnapshotTest](../mod/src/test/java/org/academy/api/common/entitycontrol/ControlSnapshotTest.java)
覆盖能力键、过期边界和不可变快照。

身份切换、热栏操作、维护占用结算和新旧会话切换需要在多人服务器上验证。
