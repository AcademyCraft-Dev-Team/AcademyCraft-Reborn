# 参与 AcademyCraft 开发

当前主开发线为 `26.2`。向 `26.3` 移植或开发官方附属时，从 `26.3` 开主题分支。每个 PR 只合入一条 Minecraft 版本线。

1. 按 [Git 代码管理规范](docs/GIT_WORKFLOW.zh-CN.md) 选择目标分支、提交类型和对应版本的验证命令。
2. 使用 JBR 25 和仓库的 Gradle Wrapper。修改共享行为时，同步更新[基础系统测试](src/test/README.md)和[接口或构建说明](docs/README.md)。
3. 提交前检查 `git diff --cached` 和 `git diff --cached --check`。在 PR 中说明影响范围、关联问题、验证结果、存档和联机兼容性，以及需要移植的版本。涉及界面、模型或渲染时附上实机截图或录屏。
