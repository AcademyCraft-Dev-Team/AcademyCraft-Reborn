# 第三方镜头与攻击输入回归

使用 JBR 25。先将测试存档复制到 `run/attack-compat-fixture/saves/New World`，再运行独立附属配置。

```powershell
.\gradlew.bat -I validation/attack_compat/client.init.gradle runClientDev -DisDev=true --offline
```

原始 DragonMineZ 配置使用 `run/attack-compat-dragonminez/saves/New World`。将其声明的 GeckoLib 5.5.6、TerraBlender 26.2.0.0.2、Curios 16.0.0+26.2 JAR 放入 `build/validation/dragonminez/dependencies`。

```powershell
.\gradlew.bat -I validation/attack_compat/client.init.gradle runClientDev '-PdragonMineZJar=C:/path/dragonminez-3.0.0.jar' -DisDev=true --offline
```

驱动检查反射开关前后的第三人称偏移、纯动画挥手、单击、背包内点击与待派发输入清理、攻击键重绑定、长按和松开。黑翼在反射开启时检查，白翼在反射关闭时检查。独立附属还会提前取消原始输入回调及整个按键处理流程。伤害检查只计入对应能力的服务端生命值提交事件。真实配置另外确认 DragonMineZ 自实现近战动画实际启动，并在隔离存档初始化角色创建标记。

必须同时出现 `ABILITY_ATTACK_COMPAT_SMOKE_PASSED` 且没有 `ABILITY_ATTACK_COMPAT_SMOKE_FAILED`。驱动捕获失败后也会请求客户端正常退出，Gradle 退出码不能单独作为通过依据。原有强制镜头与时停输入保护另运行 `validation/temporal-input/run.init.gradle`。
