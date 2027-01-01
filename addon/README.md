# AcademyCraft 官方附属

未元物质和心理掌握在 26.3 合并为一个可选附属。当前构建基线是 Minecraft 26.3、NeoForge 26.3.0.103、AcademyCraft
0.0.5。MisakaNetwork 与主模组共用[版本目录](../gradle/libs.versions.toml)中的 Maven 依赖。客户端和服务器使用同一组主模组与附属版本。Jade
26.3.5 为可选显示集成。

从 26.2 升级前，停服并备份整个世界。首次迁移推荐安装附属，使用副本核对分类、等级、技能、熟练度、程序和装备。缺少附属时，未注册分类以无能力占位，原分类不参与重新开发。玩家背包、末影箱和装备中无法解析的
Academy 物品暂存到玩家数据；重装后登录时恢复到原空槽。原槽已占用时，腾空后重新登录。该保护不覆盖世界中的附属方块、掉落实体或其他模组容器。

开发入口见[公共 API 边界](docs/public-api.zh-CN.md)。使用 JBR 25 从仓库根目录运行：

```powershell
.\gradlew.bat :mod:build :addon:build -DisDev=true
.\gradlew.bat :mod:runGameTestServer
.\gradlew.bat :addon:runGameTestServer
```

`SkillAccessEvent` 可以在服务端拒绝技能学习、发放与执行。`ServerAddonHooks.registerSpatialDestination`
允许外部存储提供一个接收端；回调返回实际接收数量，拒收时返回 0。主模组不再反射调用特定第三方存储。旧版使用内部类型的程序投影、设备种类、线性攻击及掉落回调需要按
26.3 的公共签名重新编译。
