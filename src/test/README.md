# 基础系统测试

测试源集只收录基础系统回归、跨模块契约及运行它们所需的夹具。判断一项用例能否进入仓库时，先写出它保护的系统行为。更换触发技能后仍然成立的约束，例如物理化结构恢复、时间控制释放、生物控制权限和跨技能资源结算，适合作为系统回归。

| 源集 | 验证范围 |
| --- | --- |
| `src/test` | JVM 单元测试、公共 API、协议、持久化格式和资源契约 |
| `src/gametest` | 游戏世界中的系统交互、服务端授权、生命周期和客户端同步 |
| `src/editorTest` | 编辑器的图模型、序列化及平台接口 |
| `src/nativePhysicsTest` | 真实物理引擎中的地形、碰撞与结构状态 |
| `native/src/test` | 原生物理与字体库加载、JNI 调用、外置库兼容性和求解器集成 |
| `native/src/testFixtures` | 主模组与原生模块共用的物理测试夹具 |

按生产包组织测试，用 `*Test.java` 或 `*Test.kt` 命名 JUnit 5 用例。复用已有夹具和测试类，覆盖正常行为、失败边界、释放与恢复。稳定测试数据随源码维护在对应测试资源目录。修改契约时在 PR 中说明兼容性和预期变化。

## 26.2 验证

```powershell
.\gradlew.bat test -DisDev=true
.\gradlew.bat build -DisDev=true
.\gradlew.bat build -DisDev=false
.\gradlew.bat editorTest testSableCoreIsolationChecks verifyNoSableCompatInCore nativePhysicsTest -DisDev=true
```

`check` 编译 GameTest 源集。需要验证游戏行为时运行相应套件，例如时间控制使用 `.\gradlew.bat runGameTestServer -DisDev=true '-PacademyGameTests=academy:time*'`。涉及客户端表现时使用 `runClientDev` 实测。

跨版本移植时，在目标 MC 线上同步更新系统测试和必要夹具，按 [Git 代码管理规范](../../docs/GIT_WORKFLOW.zh-CN.md) 记录结果。
