# 开发文档

接口、构建规范与模型源文件随对应实现更新。新增公共接口文档放入 `docs/api/`，构建规范放入 `docs/build/`，模型源文件和导出说明放入 `docs/models/`。在同一 PR 中更新本页索引。

## 开发与发布

- [Git 代码管理规范](GIT_WORKFLOW.zh-CN.md) 涵盖分支、评审、跨版本移植、官方附属和联合发布。
- [基础系统测试](../src/test/README.md) 说明测试源集、契约和验证命令。
- [Sable 兼容性构建清单](sable_compat_artifacts.json) 固定兼容测试使用的依赖。

## 接口与资源

- [附属 API 指南](addon_api_guide.md)
- [命令与权限](COMMANDS.zh-CN.md)
- [自定义伤害入口兼容性](custom_damage_entry_compatibility.md)
- [时间控制接入](temporal_external_control.md)与[时间逆流](temporal_rewind.md)
- [服务端维度效果](server_dimension_effects.md)
- [空间存储单元与联动接口](spatial_storage_unit.md)
- [物理化方块的移动外观](api/movable_block.md)
- [未元创生模型源文件与导出](models/darkmatter_creature/README.md)
