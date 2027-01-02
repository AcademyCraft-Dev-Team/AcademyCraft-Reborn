# 本地验证

在仓库根目录，Linux 使用 [`./dev`](../dev)，Windows PowerShell 或 cmd 使用 [`.\dev.cmd`](../dev.cmd)。两个入口共用同一份
Python 脚本，参数和报告格式相同。日常先跑受影响的测试，需要客户端读回时再加场景。入口会等待完成、汇总测试与缓存状态、检查当次日志并在失败时打印首个错误。

| 目的                                            | Linux                                                   | Windows                                                     |
|-------------------------------------------------|---------------------------------------------------------|-------------------------------------------------------------|
| 查看局部变更并检查空白                          | `./dev status mod/src/main`                             | `.\dev.cmd status mod/src/main`                             |
| 编译指定模块                                    | `./dev compile mod addon`                               | `.\dev.cmd compile mod addon`                               |
| 快速测试，排除 `slow`                           | `./dev` 或 `./dev fast mod`                             | `.\dev.cmd` 或 `.\dev.cmd fast mod`                         |
| 定向测试，通过后验证滚轮                        | `./dev test mod "*WheelPickerWidgetTest" --smoke wheel` | `.\dev.cmd test mod "*WheelPickerWidgetTest" --smoke wheel` |
| 五模块完整测试及两项 API 检查                   | `./dev full`                                            | `.\dev.cmd full`                                            |
| 仅两项 API 检查                                 | `./dev api`                                             | `.\dev.cmd api`                                             |
| 汇总近 30 份验证记录                            | `./dev stats`                                           | `.\dev.cmd stats`                                           |
| [玩家状态同步](network_sync.zh-CN.md)与重新登录 | `./dev smoke network`                                   | `.\dev.cmd smoke network`                                   |
| 指定静音场景                                    | `./dev smoke inventory addon empty`                     | `.\dev.cmd smoke inventory addon empty`                     |
| 预览 GUI 场景组                                 | `./dev smoke ui --dry-run`                              | `.\dev.cmd smoke ui --dry-run`                              |
| 查看所有场景                                    | `./dev --help`                                          | `.\dev.cmd --help`                                          |
| 入口自身的回归，无需启动游戏                    | `./scripts/test-dev`                                    | `py -3 -X utf8 scripts\test-dev`                            |

需要 Python 3.10+、JetBrains Runtime 25 和[原生构建工具](../README.zh-CN.md#如何构建)。首次使用时请先拉取子模块，用对应平台的
Gradle Wrapper 联网准备依赖。Windows 使用 MSVC 工具链，建议将 `JAVA_HOME` 指向带 JNI 头文件的 JBR 25。`dev.cmd` 优先使用
`py -3`，没有 Python 启动器时使用 `python.exe`。也可直接运行 `python -X utf8 dev full`。

`dev` 使用 Gradle 离线模式和一个工作线程。每个场景独立取锁，同一条命令内自动去重。每项默认超时 900 秒，排队另计。

Linux 用户可将 `~/.config/academycraft/devrun` 链接到支持 `heavy --group academycraft --lease` 的本机调度器。启用后直接运行
`./dev`，每个验证步骤由实际执行者先申请全局额度，再取共享 Gradle 锁。合并请求的跟随者不单独申请。全局排队期间仍能合并请求，等待计入
`queue_s`，其中 `devrun_wait_s` 单列申请耗时，不占执行超时。每步结束或因内存紧张释放项目锁时，同时归还额度。用
`devrun status` 查看跨项目队列。

只读命令和 `--dry-run` 直接运行。Windows 和没有安装该链接的机器仅使用项目原有队列。已启用的调度器若启动失败，该步骤报错并停止。直接调用
`./gradlew` 不经过 `./dev`。

项目默认使用一个 Gradle worker。Kotlin 编译器在 Gradle JVM 内运行，共用 2 GiB 堆。该 JVM 按 4 个逻辑处理器配置内部线程池，G1
周期回收间隔为 60 秒，新的 Gradle 守护进程空闲 3 分钟后退出。测试进程、独立 Java 编译器和客户端另计。已经运行的旧进程可能暂时并存。

Cargo 和 CMake 的构建并发默认跟随 Gradle 的 worker 上限，需要单独调整时分别设置 `CARGO_BUILD_JOBS` 和
`CMAKE_BUILD_PARALLEL_LEVEL`。Linux 下 `dev` 默认让 llvmpipe 最多使用 2 个渲染线程，可用 `LP_NUM_THREADS`
覆盖。比对不同批次的场景性能时请保持线程设置一致。

每个验证步骤拿到锁时检查可用物理内存。低于 1,536 MiB 暂缓普通构建，低于 3,072 MiB 暂缓客户端和编辑器。Linux 在可用内存低于
4,096 MiB 且内存压力指标 `full avg10` 至少为 2% 时也暂缓。Windows 使用 `GlobalMemoryStatusEx`。系统不提供这些指标时仍按单
worker 串行执行。

出现“内存紧张”时已释放共享锁，等待 2、4、8 秒后最多每 10 秒检查一次，恢复后重新取锁并复核。等待期间仍可合并请求，不要再提交一份。内存等待计入排队，记录在
`memory_wait_s`，不消耗执行超时。持续高压会持续等待，可以中断。该机制只约束由新版入口启动的新步骤，不能回收已经运行的 JVM
或控制外部项目。

- Linux 沿用 `/tmp/academycraft-render-gradle.lock`。图形场景使用 `xvfb-run` 和 X11。
- Windows 在系统临时目录使用同名锁。图形场景需要已登录、可创建图形窗口的桌面会话，会显示游戏或编辑器窗口。编译、测试和 API
  检查不需要桌面。每项使用 `--no-daemon` 和独立的 Windows 作业对象，超时、中断或发现真实音频输出时只停止本次进程树。Gradle
  仍可复用增量结果及构建缓存。测试模式可以带空格和通配符，传给批处理的模式内容不能含字面双引号、百分号或换行。

`fast` 的测试 JVM 仅使用第一级即时编译，编译线程设为两个。涉及性能、预热或长时间运行的测试请使用 `test` 或 `full`，这两项保留
JVM 默认编译策略。

Gradle Wrapper 启动进程默认以 16 MiB 初始堆、两个逻辑处理器、串行 GC 和第一级即时编译运行。已设置 JVM 或 Gradle
启动选项时保留用户配置。该调整只作用于启动器。测试默认生成 XML 和二进制结果，省去按类生成 HTML 的开销；需要网页报告时设置环境变量
`ACADEMY_DEV_REPORTS=html`。直接使用 Gradle 的报告配置不变。请以本次的汇总和日志为准，构建目录可能保留先前的 HTML。

两项 API 检查由 Gradle 跟踪输入和成功标记，源码或受检 class 文件变动会重新核对。mod 测试还跟踪直接读取的 Java 源码和 addon
资产。不要自行拿一次通过的报告代替后续验证。

`fast`、`test`、`full` 可加 `--rerun` 强制重跑所选测试。默认保留增量结果，`UP-TO-DATE` 和 `FROM-CACHE` 表示复用。每次运行的
`build/reports/dev/<批次>/` 保存 `summary.json`、Gradle 日志和当次场景日志、采样文件。失败即停，按输出路径排查。需要长期保留的验收资料在清理构建目录前单独归档。

## 减少命令和输出

- `./dev guide` 一次完整输出 [开发索引](README.md)和其中加粗的必读文档，不限制长度。
- `./dev view dev:62-78 dev:110-125 scripts/test-dev:29-37` 一次读取多处源码，显示原行号。同一文件的片段按行号递增连续列出，可共用一次顺序读取。支持回读和重叠。行号从
  1 开始，包含末行。`文件:行` 从该行继续，省略行号从文件开头读取。
- `./dev view -l -m WheelPicker -m TextBox -g "*.kt" mod/src` 在一次遍历中查多个关键词，任一命中就列出文件并停止扫描该文件。去掉
  `-l` 看匹配行，可配合 `-C 2`。文件范围用一个或多个 `-g` 限定。
- `./dev view -m "class WheelPicker|fun onScroll" -C 2 mod/src` 使用单线程 ripgrep 检索，文件名分组显示。无匹配返回 1。需要安装
  `rg`，直接读取片段无需安装。相对路径从仓库根目录解析。
- `view` 共同使用 4,800 字节的 UTF-8 正文预算。看到截断标记后缩小范围，或用 `--bytes 9600`
  改变上限。需要完整核查时不要把截断结果当作全部。两种读取入口不取构建锁，不生成报告或持久索引。

## 多会话验证

尽量合并同一模块的用例模式。各会话先做定向验证，全量验证和长场景由一处集中执行。共享接口未编译通过时，先处理该处错误，避免每个会话重复提交相同的失败工作。等待时可以继续审查源码，保留原命令的输出通道，不要重新提交或频繁轮询。

### 何时合并

每步在工作区的 `build/reports/dev/.queue` 登记，首个请求留出 120 毫秒接收同时提交的请求，在拿到共享 Gradle
锁后、启动命令前关闭登记。跟随者等待这一批完成，不再排一次 Gradle 锁。Linux 使用阻塞文件锁，Windows 逐步延长重试间隔，上限 0.5
秒。未引入常驻服务。旧版入口和手动持有共享锁的任务仍然互斥。

- 同一步骤、命令、超时和构建环境相同才共用，终端及会话标识除外。不同场景、不同模块、不同工作区分开执行。开始后提交的请求一律进入新批次，交由
  Gradle 判断增量状态。没有按时间复用历史成功记录。
- 同一模块的简单筛选如 `*ChaseTest`、`*Slider*`、`org.academy.api.client.gui.*` 可取并集。复杂筛选和方法名只与完全相同的命令合并。混合批次会从本次
  JUnit XML 逐一确认每个筛选命中测试类。缺失、失败或超时会使整批失败，按需以 `--solo` 单独定位。测试数是整批的去重总数。
- `--solo` 让整条命令单独排队，适用于独立的客户端轮次和性能采样。它仍保留 Gradle 增量判断。`--rerun`
  自动独立排队并强制执行选中的测试。不同终端各自要跑一轮时明确使用相应选项。
- 执行者中断且没有完成记录时，跟随者重新竞争执行权。中断跟随者不会终止执行者，已登记的筛选可能仍会执行。执行者在锁内完成测试报告、当次日志、静音和采样核验，跟随者通过
  `shared_from` 指向同一份证据。归档时请同时保留该目录。

`./dev stats 50` 汇总最近 50 份已有报告的批次，含长命令已完成的步骤。每步分别记录 `queue_s` 和 `elapsed_s`。跟随者的执行耗时记
0，共享耗时另记 `shared_s`，实际命令见 `command`，合并前的命令见 `requested_command`。多个步骤的累计等待会重叠。该统计不覆盖手动
Gradle 构建。

Linux 可运行 `./dev io 10` 只读采样 10 秒，查看整机磁盘和交换分区的写入量。与开发活动对照时也观察其它项目和后台程序。分区属于对应磁盘，不能相加。zram
是内存压缩设备，不能计入 SSD 写入。遇到持续换页先减少同时驻留的构建副本、客户端和重型会话，保留增量缓存。

## IDEA 离线检查副本

直接使用 IDEA 中的 Gradle 工程时，修改依赖后重新同步即可。若要把 IDEA 的 Gradle 缓存转换成临时 JPS 工程供
`inspect.sh` 使用，先从已同步的 `external_build_system` 导出模型。以下命令的第二个参数是尚不存在的输出目录。

```sh
python3 scripts/idea-inspection-model "$IDEA_EXTERNAL_BUILD_SYSTEM" "$WORK/inspection-model"
```

转换器从输出目录的 `project/` 和 `modules/` 读取 XML。导出时仅将名称和全部有序 `CLASSES` 根都相同的模块库引用改为已有的项目库引用，
保留依赖顺序、作用域和导出标记。不同路径或版本仍分别保留。原缓存和工程的 `.iml` 不变。

JPS 副本丢失 Gradle 模块标识后，同一 JAR 的模块库和项目库可能引发成批 `ClassOverriddenAtRuntime`。先核对 Gradle
实际编译和运行路径，包括测试源集额外追加的主源集路径，以及 NeoForge 内嵌的 JAR。仅凭类名或版本号不能判定字节码一致。
每次用新路径创建源码副本，先预热，再核对检查日志中的文件清单、新增和删除文件以及诊断行对应的源码。复用原路径时即使预热成功，
IDEA 仍可能沿用旧索引。出现大批无法解析的类时，先复核模型、依赖文件和索引，不能把该轮警告数当作修复结果。
