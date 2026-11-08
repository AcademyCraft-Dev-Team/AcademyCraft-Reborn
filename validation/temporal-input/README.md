# 时停输入与镜头隔离回归

这里的驱动和附属只由 `run.init.gradle` 添加到测试运行，不进入正常构建。它们只使用游戏内 API，不发送桌面键鼠输入。

先将可用的测试存档复制到 `run/temporal-input-client-smoke/saves/New World`。使用 JBR 25 运行：

```powershell
.\gradlew.bat -I validation/temporal-input/run.init.gradle runClientDev -DisDev=true --offline
```

该运行会构建并安装独立的 `academy-temporal-fixture.jar`，让外来 Mixin 实际取消键鼠回调、直接清空移动字段并覆盖镜头。驱动检查当前重绑定、单次派发、反射开关、用户禁用、GUI 阻断、移动字段与相机保护，完成后自动退出。成功日志为 `TEMPORAL_INPUT_CLIENT_SMOKE_PASSED`。

真实附属回归使用另一个复制存档：`run/temporal-input-client-smoke-actual/saves/New World`。不安装上述测试附属，加载原始 ShadowMaster 与 Alice JAR：

```powershell
.\gradlew.bat -I validation/temporal-input/run.init.gradle -I validation/temporal-input/actual-addons.init.gradle runClientDev -PactualTemporalProfile '-PactualShadowJar=C:/path/shadowmaster.jar' '-PactualAliceJar=C:/path/alice.jar' -DisDev=true --offline
```

真实配置在服务器调用原时停入口，并在客户端激活原登场演出；必须确认两者仍处于激活状态，才检查反射关闭→开启→关闭→开启、镜头与移动恢复、服务端位移和关闭后的限制恢复。清理完成后输出 `TEMPORAL_INPUT_ACTUAL_SMOKE_PASSED` 并退出。第三方名称仅存在于这个验证驱动；生产保护按通用输入字段、调用来源和免疫状态判断。

每次应同时确认成功标记与无 `TEMPORAL_INPUT_CLIENT_SMOKE_FAILED`，不能只依据 Gradle 的退出码判定。驱动捕获失败后会正常请求客户端退出。
