# 测试维护

测试按生产代码包组织：`src/test/java` 和 `src/test/kotlin` 覆盖模组逻辑，`src/editorTest` 覆盖独立编辑器。完整构建还会执行类指针兼容性专用 JVM 测试和 API 示例检查。

新增测试优先覆盖可观察行为、异常边界、状态清理和兼容性回归。同一行为尽量放在已有测试类中，避免复制同一组断言。只确认枚举成员存在、复制调参常量或搜索源码字符串的临时检查，通常无需长期保留；协议、持久化格式和跨模块资源约定仍应保持明确的兼容性检查。

删除前确认无独有行为覆盖和共享依赖；有独有边界检查时先合并。历史命名或文件较短不代表测试无用。包级空值注解、测试夹具及 golden 资源不是可随意删除的空文件。

测试与对应实现在同一个 PR 中维护。`validation/` 保留可重复执行的驱动、输入模板和契约基线。单次运行报告写入 `build/reports/`，本地排查脚本放在 `.tmp/`。跟踪范围和跨版本移植流程见 [Git 工作流](../../CONTRIBUTING.md)。

2026-09-22 清理前的备份和恢复步骤保存在本地 `archives/tests/2026-09-22/README.md`，归档源码置于测试源集之外。

测试改动仍按仓库要求验证：

```powershell
.\gradlew.bat test -DisDev=true
.\gradlew.bat build -DisDev=true
.\gradlew.bat build -DisDev=false
```
