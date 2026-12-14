# AcademyCraft Git 代码管理规范

每个受支持的 Minecraft（MC）版本有一条长期集成分支。每次变更指定一条目标线，每个发布包对应一个通过验收的提交。一次模组发布可以同时交付多个 MC 版本。

## 版本线与分支

| MC 线 | 当前开发范围 | 主开发迁移后 |
| --- | --- | --- |
| `26.2` | 主开发线。根项目 `src/`，游戏版本 `26.2.0`，内置未元物质和心理掌握 | 维护存档、联机兼容性和严重缺陷，两个能力继续内置 |
| `26.3` | 在 `mod/`、`editor/`、`hack/` 上逐项移植，准备官方附属 | 承接新功能和常规修复，未元物质和心理掌握分别作为可选附属发布 |

团队仓库使用 `upstream`，个人 fork 使用 `origin`。开工前运行 `git remote -v` 核对实际指向。分支名中的 MC 版本始终表示**目标版本**，开分支、发 PR、打标签时都显式指定版本线。

| 职责 | 命名示例 | 起点与合入方向 |
| --- | --- | --- |
| 日常集成 `develop` | `26.2`、`26.3` | 各线独立接收评审通过的 PR |
| 功能与普通修复 | `feature/26.2/ability-sync`、`fix/26.2/node-load` | 从目标集成线创建，回到同一条线 |
| 移植与回移 | `port/26.3/node-load`、`backport/26.2/node-load` | 从目标线创建，独立 PR 关联来源提交 |
| 附属开发 | `feature/26.3/addon-darkmatter`、`feature/26.3/addon-mentalout` | 从已具备公开接口的 `26.3` 创建，各自回到 `26.3` |
| 功能提测 `test` | PR 最新提交、集成分支的确定 SHA | CI 和测试人员复核同一个 SHA，缺陷回原主题分支修复 |
| 发布候选 `release` | `release/26.2/0.0.5-alpha` | 从通过集成测试的 SHA 创建，冻结功能范围，只合入候选修复 |
| 正式版本 `master` | `mc26.2/v0.0.5-alpha` | 用带注释的标签固定通过验收的候选或热修复 SHA |
| 紧急修复 `hotfix` | `hotfix/26.2/save-load` | 从故障标签创建，验收后发补丁，修复回流集成线和在测候选 |

团队仓库应保护 `26.*`、`release/**` 和 `mc*/v*`。集成线与候选分支通过 PR 合并，要求检查通过和维护者评审，禁止强推。发布负责人创建候选和标签。已发布标签禁止移动或复用。

## 从开发到上线

| 阶段 | 负责人和操作 | 通过条件 |
| --- | --- | --- |
| DEV 开发自测 | 作者从目标线开短期分支，完成实现、必要的系统回归及接口说明 | 自测通过，PR 写明行为变化、影响范围和复现步骤 |
| FAT 功能测试 | 评审者核对 PR 的提交、构建和受影响系统。合并后复核集成 SHA | 测试结果对应当前 SHA，缺陷已复测，依赖项已合并 |
| UAT 候选验收 | 发布负责人切出 `release/<MC>/<模组版本>`，按安装清单测试实际发布包 | 客户端、独立服务端、旧存档和适用的附属组合通过，登记 SHA 与文件摘要 |
| PRO 正式发布 | 发布负责人按版本线打标签，核对 CI 产物，汇总到同一份 Release | 标签、版本、包名、SHA-256 和安装说明一致，修复已安排回流 |

小修复用一个短分支完成。跨模块功能按可独立验收的步骤拆分，先合公共接口，再合使用方。提测时记录目标 MC、提交 SHA、依赖版本、测试范围和已知限制。提测后有新提交，更新 SHA 并重新验证。候选阶段的修复从对应候选分支开出，通过 PR 回到该候选，再将修复同步至集成线。

## 日常提交与评审

先检查工作区和分支差异。已有改动时先保存当前工作，或用独立工作树并行处理。以下以 26.2 的无线节点修复为例。

```powershell
git status -sb
git fetch upstream
git switch --no-track -c fix/26.2/node-load upstream/26.2
```

按文件或代码块暂存。新文件用 `git add -- <路径>`。提交前检查实际差异、空白错误和跟踪规则。最后一条命令的预期输出为空。

```powershell
git add -p
git diff --cached --stat
git diff --cached --check
git diff --cached
git -c core.ignoreCase=true ls-files -ci --exclude-per-directory=.gitignore
```

一个提交对应一个可独立回退的主题。标题采用 `类型(范围): 中文动宾短语`，范围使用模块或系统名称。正文与标题间空一行，说明原因、行为变化和兼容影响。尾部记录关联问题、移植来源或破坏性变更及迁移办法。

| 类型 | 用途 |
| --- | --- |
| `feat`、`fix`、`perf` | 新功能、缺陷修复、性能优化 |
| `refactor`、`style` | 内部重构、纯格式调整 |
| `test`、`docs` | 系统测试、文档 |
| `build`、`ci`、`chore` | 构建与依赖、持续集成、仓库维护 |
| `revert` | 撤销已共享的提交，正文指明原 SHA |

```text
fix(wireless): 修复节点重载后断连

区块重载会丢失节点绑定。恢复时按持久化 ID 重新关联节点，
并增加重复加载时的幂等性回归。

Refs: #123
```

```powershell
git commit -m "fix(wireless): 修复节点重载后断连"
git push -u origin HEAD
```

尚未共享的最后一次提交可用 `git commit --amend` 修订。已共享提交通过追加修复或 `git revert <SHA>` 处理。PR 的 base 选团队仓库的目标 MC 线，列出验证命令、通过和待验证项、生成资源差异、存档与联机影响、关联问题及其他版本的移植需求。界面、模型或渲染改动附实机截图或录屏。

合并后切回干净的本地版本分支，执行 `git fetch upstream` 和 `git merge --ff-only upstream/26.2`。遇到分叉用 `git log --left-right --oneline HEAD...upstream/26.2` 核对独有提交，保留仍需交付的工作，按主题发 PR。确认变更已合入后清理短分支。候选分支在标签核验和修复回流完成后清理。

## 随实现维护的内容

| 范围 | 纳入条件 |
| --- | --- |
| 代码与构建 | 主模组和附属的源码、运行资源、Gradle Wrapper、版本目录、原生工程、依赖锁与第三方声明 |
| 生成数据 | `src/generated/resources` 中构建使用的数据，通过 `runClientData` 更新并复核差异 |
| 基础系统测试 | 四个测试源集仅收录物理化、时间控制、生物控制、精密操作等基础系统回归、公共 API 与跨模块契约及其必要夹具 |
| 文档与模型 | 已实现 API、兼容性约定、构建和协作规范、可编辑模型源文件与导出说明 |

评审以干净检出能否独立构建和执行系统测试为准。测试应明确保护的系统约束，并能跨具体技能复用。新增系统测试包时同步核对目录的 `.gitignore` 与 CI 检查。详见[测试维护](../src/test/README.md)和[开发文档](README.md)。

## 版本验证与移植

使用 JBR 25 和对应版本的 Gradle Wrapper。26.2 原生构建使用 `native/academy_physics/rust-toolchain.toml` 指定的工具链与宿主链接器。

```powershell
# 26.2
.\gradlew.bat test -DisDev=true
.\gradlew.bat build -DisDev=true
.\gradlew.bat build -DisDev=false
.\gradlew.bat sableCompatTest nativePhysicsTest -DisDev=true

# 26.3
.\gradlew.bat :mod:test -DisDev=true
.\gradlew.bat :mod:build -DisDev=true
.\gradlew.bat :mod:build -DisDev=false
.\gradlew.bat :editor:build :hack:build -DisDev=true
```

玩法、界面与资源改动用 `runClientDev` 或 `:mod:runClientDev` 实测。涉及存档、网络或跨端行为时，使用存档副本和独立服务端验证。纯文档改动核对链接、命令与对应实现。

26.2 和 26.3 具有独立历史。以问题或 PR 为单位记录移植，逐项合入目标分支。

1. 列出来源 SHA、涉及模块、依赖和各目标版本。先迁移公共 API、数据格式与网络契约，再接入玩法、编辑器和表现层。
2. 从 `upstream/26.3` 创建 `port/26.3/<主题>`。检查目标线是否已有等价实现。路径与语义匹配时用 `git cherry-pick -x <来源提交>`。目录或接口变化时按目标模块重写，在提交尾部记录 `Ported-from: <完整 SHA>`。
3. 在目标线完成对应构建与验证，关联来源 PR。需要回移时从 `upstream/26.2` 开 `backport/26.2/<主题>`，按 26.2 的内置能力结构适配。每条受影响的线都记录合入 SHA 或跳过原因。
4. 约定的功能、存档升级、联机和附属组合通过验收，且首个 26.3 候选可发布后，将主开发迁到 26.3，26.2 进入维护期。

## 26.3 官方附属

未元物质和心理掌握计划在同仓库、同一 MC 分支中分别构建为可选附属。两者既提供能力扩展，也为第三方作者提供可独立编译运行的示例。

| 交付单元 | 合入要求 |
| --- | --- |
| `mod/` | 主模组可独立运行。公共能力注册、状态持久化、网络同步和精密操作扩展点通过 `org.academy.api` 开放 |
| 拟新增 `addon/darkmatter/` | 未元物质独立交付，示范能力分类、技能树、MP 资源和相态接入 |
| 拟新增 `addon/mentalout/` | 心理掌握独立交付，示范目标选择、控制效果、服务端校验和精密操作节点接入 |

1. **先合入接口。** 对照 [26.2 附属 API](addon_api_guide.md) 和 26.3 实现清点注册、引用和存档 ID。公共接口、系统测试与使用说明作为独立 PR 先行合入。
2. **逐个拆分。** 每个附属独立 PR，一并迁移实现、资源、数据生成及共享契约测试，移除主模组中对应的固定注册与直接引用。以主模组发布 JAR 独立编译每个附属，检查是否依赖 `org.academy.internal` 或另一个附属。缺少公开接口时先补齐该接口。
3. **交付示例。** 每个附属提供源码、构建配置和 README，以一个技能串起注册、执行、同步与验证。注明支持的主模组版本、MC 版本和加载器依赖。
4. **验收四种组合。** 客户端和独立服务端均验证仅主模组、主模组加未元物质、主模组加心理掌握、三者共装。用 26.2 存档副本核对分类、已学技能、熟练度和精密操作程序。沿用旧 ID，变更时提供映射与迁移测试。验证缺少附属时数据受保护、恢复安装后可继续使用。

## 多版本联合发布

以 `0.0.5-alpha` 为例。每条线读取自己的 `gradle/libs.versions.toml`。标签为 `mc<游戏版本>/v<模组版本>`，游戏版本末尾的 `.0` 在标签中省略，包名保留完整版本。

| MC 线 | 带注释标签 | 主模组发布包 |
| --- | --- | --- |
| `26.2` | `mc26.2/v0.0.5-alpha` | `build/libs/academy-26.2.0-0.0.5-alpha-release.jar` |
| `26.3` | `mc26.3/v0.0.5-alpha` | `mod/build/libs/academy-26.3-0.0.5-alpha-release.jar` |

1. 建立一份发布清单。每个包记录 MC、NeoForge、模组版本、候选 SHA、验收结果、标签、文件名、SHA-256 和安装依赖。各线通过 PR 更新版本目录与更新日志。
2. 从各线通过 FAT 的提交切出 `release/<MC>/<模组版本>`，完成双构建与 UAT。26.3 拆分后，由同一候选 SHA 生成主模组和两个官方附属的三个独立 JAR。候选发生变化时重新构建、验收并更新清单。
3. 计划同步发布的所有版本均通过验收后，逐线核对 SHA 并推送对应标签。以下演示 26.2，`$approved` 填入清单中的完整提交 SHA。

```powershell
git fetch upstream
if ($LASTEXITCODE -ne 0) { throw '更新远端引用失败' }
$approved = Read-Host '输入已验收的 26.2 提交 SHA'
$candidate = git rev-parse --verify 'upstream/release/26.2/0.0.5-alpha^{commit}'
if ($LASTEXITCODE -ne 0 -or $candidate -ne $approved) { throw '请核对候选提交' }
git tag -a mc26.2/v0.0.5-alpha $candidate -m "发布 AcademyCraft 0.0.5-alpha，适配 MC 26.2"
if ($LASTEXITCODE -ne 0) { throw '请核对已有标签' }
git push upstream refs/tags/mc26.2/v0.0.5-alpha
```

4. 对待发布文件运行 `Get-FileHash -Algorithm SHA256 <文件>` 并核对清单。选主开发线标签创建一份 GitHub Release 草稿，按 MC 版本列出各线标签、安装包和依赖。注明 26.2 内置能力、26.3 可选附属、旧存档升级所需附属及对应示例源码。核对后统一公开。

26.2 的 [Build 工作流](../.github/workflows/build.yml) 检查跟踪规则、开发构建和发布构建。`mc` 开头的标签还需匹配版本目录。26.3 接入时保留多模块任务，分别从主模组和各附属的构建目录收集发布包。

## 热修复与撤回

从故障标签创建 `hotfix/<MC>/<主题>`，例如 `git switch -c hotfix/26.2/save-load mc26.2/v0.0.5-alpha`。只合入必要修复，按相同流程完成测试和候选验收，使用新补丁版本号和新标签。只影响一条线时可单独发补丁，在发布清单注明其他版本继续使用的包。

通过 PR 将修复同步至对应集成线、仍在测试的候选及其他受影响版本。若需撤回，先在发布说明标明受影响版本和上一可用包，核对存档兼容性。已合入的变更用 `git revert` 创建撤销 PR，保留原标签和构建记录以便追溯。
