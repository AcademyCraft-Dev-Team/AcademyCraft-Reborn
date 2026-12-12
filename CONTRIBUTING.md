# AcademyCraft 多版本 Git 工作流

每个 Minecraft（MC）版本维护一条长期集成分支。一次模组发布可以包含多条 MC 线，每条线独立构建、验收、打标签。发布说明把各线通过验收的 JAR 汇总到同一版本下。

## 选定目标分支

| MC 线 | 当前职责 | 在哪里开发 | 主开发迁至 26.3 后 |
| --- | --- | --- | --- |
| `26.2` | 当前主开发线，游戏版本为 `26.2.0` | 根项目 `src/` | 继续内置未元物质与心理掌握，接收兼容性、存档、安全和严重缺陷修复 |
| `26.3` | 已有上游分支，逐项接入 26.2 功能 | `mod/`、`editor/`、`hack/`，计划新增 `addon/` | 承接新功能和常规修复，未元物质与心理掌握转为官方附属 |

本仓库约定 `upstream` 指向团队仓库，`origin` 指向个人 fork。每次开工先用 `git remote -v` 确认。上游默认分支可能早于本地开发计划切换，创建分支、发 PR 和发布时都要显式指定目标 MC 线。

分支职责参考小 u 的[《大厂都在用的 Git 代码管理规范》](https://zhuanlan.zhihu.com/p/654766804)。把其中的 `develop`、`test`、`release`、`master` 分别落实为版本集成分支、固定提交的测试、短期候选分支、正式标签。这样可以同时定位多个 MC 版本的已发布代码。

| 用途 | 示例 | 从哪里创建 | 去向 |
| --- | --- | --- | --- |
| 新功能、普通修复 | `feature/26.2/wireless-sync`、`fix/26.2/node-load` | 目标 MC 集成分支 | PR 回同一 MC 线 |
| 向新版移植、回移维护修复 | `port/26.3/node-load`、`backport/26.2/node-load` | **目标** MC 集成分支 | 独立 PR，关联来源提交 |
| 官方附属拆分 | `feature/26.3/addon-darkmatter`、`feature/26.3/addon-mentalout` | 包含所需公开 API 的 `26.3` | 每个附属独立 PR 回 `26.3`，关联 API 变更与迁移测试 |
| 发布候选 | `release/26.2/0.0.5-alpha` | 通过集成测试的确切提交 | 只接收候选修复，经实机验收后打标签 |
| 紧急修复 | `hotfix/26.2/save-load` | 受影响的已发布标签 | 出补丁版本，修复回流集成分支和仍在测试的候选 |

团队仓库建议保护 `26.*`、`release/**` 和 `mc*/v*`，禁止强推和改写已发布标签。集成变更走 PR，要求检查通过并完成评审。发布负责人维护候选分支与标签。合并后清理已完成的主题分支，候选分支在发布、修复回流和标签核验完成后清理。

## 日常开发

从干净工作区开始。已有未完成的改动或领先上游的提交时，先检查 `git status -sb` 和 `git log --oneline upstream/26.2..HEAD`。需要并行处理其他任务时，使用独立工作树。

```powershell
git fetch upstream
git switch --no-track -c fix/26.2/node-load upstream/26.2
# 修改并验证后按文件或区块暂存。新文件用 git add -- <路径>。
git add -p
git diff --cached --stat
git diff --cached --check
git diff --cached
git -c core.ignoreCase=true ls-files -ci --exclude-per-directory=.gitignore
```

最后一条命令应当没有输出。检查完成后，一个提交只解决一个可以独立回退的问题。主题使用 `类型(范围): 中文动宾短语`，例如 `fix(wireless): 修复节点重载后断连`。常用类型为 `feat`、`fix`、`perf`、`refactor`、`test`、`docs`、`build`、`ci`、`chore`、`revert`。正文记录原因、兼容影响和关联问题。实现、必要回归测试与对应契约一起提交，独立清理单独提交。

```powershell
git commit -m "fix(wireless): 修复节点重载后断连"
git push -u origin HEAD
```

PR 的 base 选团队仓库的目标 MC 分支。说明行为变化、复现步骤、存档与联机兼容性、验证命令与结果、生成资源差异以及其他 MC 线是否受影响。界面或渲染改动把截图附在 PR。合并后重新执行 `git fetch upstream`，切回干净的本地 `26.2` 分支，用 `git merge --ff-only upstream/26.2` 同步。遇到分叉先用 `git log --left-right --oneline HEAD...upstream/26.2` 核对双方独有改动。

## 跟踪边界

| 随实现维护 | 本地留存或附到 PR / CI |
| --- | --- |
| 主代码、运行资源、Gradle Wrapper、版本目录、原生项目与第三方声明 | `build/`、`run/`、游戏配置、存档、日志、堆转储、个人 IDE 配置 |
| `src/test`、`src/gametest`、`src/editorTest`、`src/nativePhysicsTest` 的有效回归与夹具 | 单次探针、调参快照、性能采样、验证报告、仅能复核某批旧报告的脚本 |
| `validation/`、`tools/` 中可复用的驱动、输入模板、冻结的契约数据 | 本地脚本放 `.tmp/`，运行输出放 `build/reports/`，旧工程备份放 `archives/` |
| API、构建规范、设计决策、模型源文件与构建锁文件 | 交接流水、阶段验收记录、截图、视频、模型另存副本和生成提示词 |
| `src/generated/resources` 中构建实际使用的数据，由 `runClientData` 生成并审查差异 | 数据生成缓存 `.cache/` 和开发用 JAR |

判断依据是干净检出后是否需要它来构建、检验兼容性、复现缺陷或维护接口。例如 `validation/precision_nodes/node_inventory_2026_10_30.json` 是测试输入，`validation/native_structure/sublevel_enhancement_cases.template.json` 是 Gradle 输入。按用途审查，避免按日期或扩展名批量清理。详见[测试维护](src/test/README.md)和[文档留存](docs/README.md)。

清理跟踪时先查引用和工作区差异，给本地输出补充范围明确的 `.gitignore` 规则。用 `git rm --cached -- <已核对的文件>` 只移出索引，同时暂存规则并复查。当前工作树会保留原件，其他开发者在同步删除提交前应先复制需要留存的本地资料。已被 Git 收录的历史文件用 `git show <提交>:<路径>` 查看。仅个人使用的排除项放入 `.git/info/exclude`。

## 验证与跨版本移植

使用 JBR 25 和仓库的 Gradle Wrapper。在对应版本的根目录运行。26.2 的原生构建还需要 `native/academy_physics/rust-toolchain.toml` 指定的 Rust 工具链和宿主链接器。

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

玩法、界面和资源改动用 `runClientDev` 或 `:mod:runClientDev` 实测。存档、网络或跨端变更还要在存档副本和独立服务端验证。纯文档变更检查链接与命令。将通过、失败和待验证项分别写入 PR。

26.2 和现有 26.3 是独立历史。迁移按以下步骤推进。

1. 在同一个跟踪问题里列出模块、来源 SHA、依赖、目标 PR 和各线验证结果。先移植公共 API、数据与网络契约，再移植玩法、编辑器和表现层。
2. `git fetch upstream` 后从 `upstream/26.3` 开 `port/26.3/<主题>`。先比较目标实现，跳过已有的等价修改。路径和语义匹配时用 `git cherry-pick -x <来源提交>`。目录变化时按目标模块移植，在提交正文标注 `Ported-from: <完整 SHA>`，同步更新测试与资源。
3. 在目标版本验证。只在该 MC 线合并，逐项关闭跟踪问题中的对应记录。共用修复先在最早受影响且仍受支持的版本复现，逐线验证，明确标注无需移植的原因。
4. 约定功能范围全部通过、存档升级与联机验证通过且首个 26.3 候选可发布后，将主开发转到 26.3。26.2 转为维护线。两条线保留各自的构建脚本和历史。

## 26.3 官方附属拆分计划

26.3 计划将**未元物质**和**心理掌握**从主模组拆为两个可选的官方附属（Addon）。两者在同一仓库、同一 MC 分支维护，各自依赖主模组，分别构建 JAR。它们既向玩家提供额外能力，也为第三方作者提供可编译、可运行的能力扩展示例。

| 计划目录 | 职责与示例重点 |
| --- | --- |
| `mod/` | 主模组提供公共能力框架、注册入口、状态持久化、同步与精密操作扩展接口，支持独立运行 |
| `addon/darkmatter/` | 未元物质示范如何增加能力分类、技能树、自定义资源 MP、相态及配套表现 |
| `addon/mentalout/` | 心理掌握示范如何接入目标选择、控制效果、服务端校验和精密操作节点 |

1. **先补公开接口。** 在迁移问题中列出 `AbilityCategories` 和 `AbilityProgramDefinitions` 的内置注册、旧存档 ID 及跨模块引用。对照 [26.2 附属 API 指南](docs/addon_api_guide.md) 核对 26.3 实际接口，先用独立 PR 补齐通用扩展点、契约测试和接入说明。
2. **逐系移交注册。** 每个附属 PR 同时迁移该系实现、资源、数据生成和回归测试，并移除主模组中对应的固定注册与直接引用。附属通过 `org.academy.api` 接入，主模组与另一附属均可在缺少该附属时运行。回移到 26.2 的修复落在原内置实现。
3. **交付可复现的范例。** Git 跟踪各附属的源码、构建配置、测试和 README。每份 README 从一个技能出发，串起注册、执行、状态同步和验证步骤。验收时从干净检出使用主模组 JAR 独立编译各附属。发现对 `org.academy.internal` 的依赖时，先补公开接口再合并。
4. **验收安装与升级。** 在客户端和独立服务端分别验证仅主模组、主模组加未元物质、主模组加心理掌握、三者共装。用 26.2 存档副本检查能力分类、已学技能、熟练度及精密操作程序。优先沿用旧 ID，变更时提交映射与迁移测试。验证缺少附属时的数据保护和重新安装后的恢复，把结果写入候选清单。

## 一次发布多个 MC 版本

以下用 `0.0.5-alpha` 演示。版本值以每条线的 `gradle/libs.versions.toml` 中 `academy` 和 `minecraft` 为准。标签使用 `mc<游戏版本>/v<模组版本>`，游戏版本末尾的补丁号 `.0` 在标签中省略，JAR 文件名保留完整值。

| MC 线 | 带注释标签 | 玩家的安装包 |
| --- | --- | --- |
| `26.2` | `mc26.2/v0.0.5-alpha` | `build/libs/academy-26.2.0-0.0.5-alpha-release.jar` |
| `26.3` | `mc26.3/v0.0.5-alpha` | `mod/build/libs/academy-26.3-0.0.5-alpha-release.jar` |

表中列出主模组安装包。26.3 拆分后，两个官方附属随同一候选 SHA 和标签分别构建、验收并上传独立 JAR。发布清单为每个附属单列文件名、SHA-256、兼容的主模组版本和安装要求。发布说明标明 26.2 内置与 26.3 可选安装的差异，列出旧存档升级前需要安装的附属，并链接到该标签下的示例源码和 README。

1. 以模组版本建立一个发布清单，逐线记录 MC 版本、NeoForge 版本、候选 SHA、验证状态、标签、文件名和 SHA-256。各线通过 PR 更新版本目录与更新日志，从通过测试的 SHA 切出 `release/<MC>/<模组版本>`。
2. 对各候选运行双构建并验收安装包。候选修复通过 PR 进入对应候选分支并回流集成分支。候选 SHA 改变后重新验收。计划同步发布的各行全部通过后才打标签。
3. 发布负责人在团队仓库对各自验收的 SHA 打带注释标签，逐个显式推送。下例只展示 26.2，一次执行一条线，先核对输出的提交与清单一致。

```powershell
git fetch upstream
$candidate = git rev-parse --verify 'upstream/release/26.2/0.0.5-alpha^{commit}'
if ($LASTEXITCODE -ne 0) { throw '未找到候选提交' }
git show -s --oneline $candidate
```

确认上述 SHA 与清单一致后执行。

```powershell
git tag -a mc26.2/v0.0.5-alpha $candidate -m "发布 AcademyCraft 0.0.5-alpha，适配 MC 26.2"
if ($LASTEXITCODE -ne 0) { throw '标签创建失败，请核对已有标签' }
git push upstream refs/tags/mc26.2/v0.0.5-alpha
```

4. 对每条线的安装包执行 `Get-FileHash -Algorithm SHA256 <文件>`，与发布清单核对。选主开发线标签创建一份 GitHub Release 草稿，附上所有目标 MC 的安装包与清单。按 MC 版本写清依赖、升级注意事项和差异，核对完成后统一公开。开发、源码、Javadoc 与独立 coremod 包留在 CI。

本分支的 [Build 工作流](.github/workflows/build.yml) 在推送、PR 和手动运行时检查跟踪规则并构建两种配置。`mc` 开头的标签还需匹配版本目录，只上传对应安装包。发布负责人负责汇总和公开。26.3 接入这套检查时须保留多模块任务，从 `mod/build/libs/` 收集主模组安装包，拆分后再从各附属构建目录收集对应安装包。

## 热修复与撤回

从故障版本的确切标签创建 `hotfix/<MC>/<主题>`，带上最小修复和回归测试，以新补丁版本经过同一套候选验收。仅影响一条线时单独发补丁，清单注明其他 MC 线继续使用的版本。将修复回移到相关集成线及在测候选，分别记录 PR。

出现问题时在发布说明标注受影响的 MC 版本和上一可用包，核对存档兼容性再切回。对已经合入的改动通过 `git revert` 提交修复 PR。已发布的标签和对应安装包保持可追溯，修正后的构建使用新版本号。
