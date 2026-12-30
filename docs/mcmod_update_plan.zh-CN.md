# 学园都市 重生（ACR）MC 百科更新方案

核对日期为 2026 年 12 月 27 日（北京时间）。编辑对象为[学园都市 重生](https://www.mcmod.cn/class/17664.html)。

## 一、P0 模组首页

“Mod 介绍”只放两段简介和原有画廊。用百科编辑器的一级标题、普通段落、站内链接和两行四列图片表格排版。[简介文案](./mcmod_homepage.zh-CN.md) · [介绍区预览](./mcmod_homepage_preview.html) · [逐字段修改清单](./mcmod_homepage_changes.zh-CN.md)

| 位置 | 编辑内容 |
| --- | --- |
| 模组简介 | 加入电击使、矢量操作等超能力，支持自定义技能。 |
| Mod 介绍 | 介绍超能力能做什么，举战斗、采矿、传送和精密操作的例子。给《学园都市》加上[原模组链接](https://www.mcmod.cn/class/402.html) |
| 画廊 | 沿用八张游戏截图，在图片属性里填写场景说明 |
| 模组信息 | 核对名称、元素、作者、许可和支持版本。“相关链接”保留[项目仓库](https://github.com/AcademyCraft-Dev-Team/AcademyCraft-Reborn) |
| Mod 关系 | 按适用版本填写前置、联动和拓展关系 |
| 下载、更新日志 | 在各自页面核对历史文件和版本记录。[下载页](https://www.mcmod.cn/download/17664.html) · [更新日志](https://www.mcmod.cn/class/version/17664.html) |

站点根据字段显示封面、版本、关系等信息。编辑正文时参照[汇流来世](https://www.mcmod.cn/class/18650.html)的简介与画廊，按[模组简介规范](https://help.mcmod.cn/manual/class/intro/)及[主站编辑规范](https://help.mcmod.cn/manual/common/edit-spec/)复核。

## 二、核对版本和资料归属

首页字段核对 MC 26.2、26.3 和 26.4.1。下面的物品、配方和名称统计以 MC 26.2、26.3 为首批样本。

- **支持版本**　保留站内已列的 26.2。分别核实 26.3 和 26.4.1 的作者支持声明和实际运行情况，再勾选相应版本。[支持版本](https://help.mcmod.cn/manual/class/mcver/)
- **前置**　三个版本都需要 Kotlin for Forge。26.2 另需 GeckoLib，26.3 和 26.4.1 已内置。完整版本表见[首页修改清单](./mcmod_homepage_changes.zh-CN.md)。
- **联动**　核对 Curios API 的饰品槽、JEI 的配方显示和 Iris 的渲染适配。Jade 的未元物质方块提示在 26.2 归主模组，26.3 和 26.4.1 归附属。超越维度按各版本代码和实际效果核对。[模组关系](https://help.mcmod.cn/manual/class/relation/)
- **官方附属**　26.2 的未元物质与心理掌握由主模组提供。26.3 和 26.4.1 中两者同属 `academy_addon`。先查重，符合独立收录条件后再建立一个附属条目。附属沿用 `academy` 命名空间，编写资料时需查明由哪个模块注册。[附属元数据](https://github.com/AcademyCraft-Dev-Team/AcademyCraft-Reborn/blob/114cb10bd74d8186799e790d06ea464e97438580/addon/modMetadata/neoforge.mods.toml) · [收录规则](https://help.mcmod.cn/manual/verify/accept/mod/)

### 名称与数量的易错点

同一能力或技能先按内部标识核对身份，在资料内标明各版本的显示名。下表记载两份公开样本的差异，实际改名发生在哪一版仍按日志考证。[26.2 简体中文](https://github.com/AcademyCraft-Dev-Team/AcademyCraft-Reborn/blob/89a862c4887dd3d080da95a1aa86322e94e23f78/src/main/resources/assets/academy/lang/zh_cn.json) · [26.3 简体中文](https://github.com/AcademyCraft-Dev-Team/AcademyCraft-Reborn/blob/114cb10bd74d8186799e790d06ea464e97438580/mod/src/main/resources/assets/academy/lang/zh_cn.json)

| 对照键末段 | 26.2 | 26.3 |
| --- | --- | --- |
| `teleport` | 空间移动 | 传送使 |
| `railgun` | 超电磁炮 | 电磁炮 |
| `iron_sand_arsenal` | 砂铁武装 | 铁砂操作 |
| `reflection_filter` | 矢量过滤网 | 过滤网 |
| `radiation_intensify` | 残余辐射 | 镭射强化 |

以下按各注册类的注册调用数与 `src/main`、`src/generated` 下 `data/academy/recipe` 的 JSON 文件数估算核对工作量。一个方块和它的物品形态通常共用资料。技能需逐项核对是否能学习、是否通用、是否隐藏。“未开发”是初始状态。

| 公开样本 | 物品注册 | 方块注册 | 实体注册 | 技能注册 | 配方 JSON |
| --- | ---: | ---: | ---: | ---: | ---: |
| [26.2 主模组](https://github.com/AcademyCraft-Dev-Team/AcademyCraft-Reborn/tree/89a862c4887dd3d080da95a1aa86322e94e23f78/src) | 75 | 32 | 26 | 100 | 51 |
| [26.3 主模组](https://github.com/AcademyCraft-Dev-Team/AcademyCraft-Reborn/tree/114cb10bd74d8186799e790d06ea464e97438580/mod/src) | 61 | 31 | 20 | 80 | 37 |
| [26.3 官方附属](https://github.com/AcademyCraft-Dev-Team/AcademyCraft-Reborn/tree/114cb10bd74d8186799e790d06ea464e97438580/addon/src) | 16 | 1 | 5 | 20 | 5 |

特别复核实验室建材。26.2 样本包含 9 份 `laboratory_*` 配方，26.3 样本的主模组资源目录中未找到这组文件。以实际发行包和游戏内配方为准，核准变动版本后再填写起止范围。[26.2 配方](https://github.com/AcademyCraft-Dev-Team/AcademyCraft-Reborn/tree/89a862c4887dd3d080da95a1aa86322e94e23f78/src/generated/resources/data/academy/recipe) · [26.3 生成配方](https://github.com/AcademyCraft-Dev-Team/AcademyCraft-Reborn/tree/114cb10bd74d8186799e790d06ea464e97438580/mod/src/generated/resources/data/academy/recipe) · [26.3 手写配方](https://github.com/AcademyCraft-Dev-Team/AcademyCraft-Reborn/tree/114cb10bd74d8186799e790d06ea464e97438580/mod/src/main/resources/data/academy/recipe) · [附属配方](https://github.com/AcademyCraft-Dev-Team/AcademyCraft-Reborn/tree/114cb10bd74d8186799e790d06ea464e97438580/addon/src/main/resources/data/academy/recipe)

## 三、首批资料与配方

### 从取得材料到开发能力

首批安排 17 项物品或方块，另补一项“虚相位湖”自然生成资料，核对地物 `academy:imag_phase_lake` 的生成环境、探测方法和实际截图。先用御坂云终端、虚相位金属锭和全能合成台试填三种写法，确认审核反馈后再补同组资料。[地物注册](https://github.com/AcademyCraft-Dev-Team/AcademyCraft-Reborn/blob/114cb10bd74d8186799e790d06ea464e97438580/mod/src/main/java/org/academy/internal/common/world/level/levelgen/feature/Features.java) · [物品注册](https://github.com/AcademyCraft-Dev-Team/AcademyCraft-Reborn/blob/114cb10bd74d8186799e790d06ea464e97438580/mod/src/main/java/org/academy/internal/common/world/item/Items.java) · [英文名](https://github.com/AcademyCraft-Dev-Team/AcademyCraft-Reborn/blob/114cb10bd74d8186799e790d06ea464e97438580/mod/src/main/resources/assets/academy/lang/en_us.json)

| 主名称 | 次要名称 | 注册名 | 写作与实测重点 |
| --- | --- | --- | --- |
| 御坂云终端 | Misaka Cloud Terminal | `academy:tutorial` | 持有时如何查阅手册，能否独立打开 |
| 数据终端 | Data Terminal | `academy:data_terminal` | 终端热键、应用入口，以及背包中有无该物品时的差异 |
| 虚相位探针 | Imag Phase Probe | `academy:imag_phase_dowsing_rod` | 如何读定位结果，搜索无结果时的提示 |
| 空白液体单元 | Fluid Unit | `academy:empty_unit` | 采集液体源的条件及容器变化 |
| 虚相位液体单元 | Imag Phase Fluid Unit | `academy:imag_phase_unit` | 向全能合成台注液的用量和空容器返还 |
| 虚相位聚合物 | Imag Phase Polymer | `academy:imag_phase_polymer` | 黏土球转化，链接虚相位板 |
| 虚相位金属锭 | Imag Phase Metal Ingot | `academy:imag_phase_ingot` | 铁粒批量转化，链接显示屏与发电机 |
| 虚相位水晶 | Imag Phase Crystal | `academy:imag_phase_crystal` | 钻石、绿宝石两种来源，链接无线节点 |
| 虚相位板 | Imag Phase Plate | `academy:imag_phase_plate` | 聚合物用量，链接电路与平板 |
| 虚相位电路 | Imag Phase Circuit | `academy:imag_phase_circuit` | 荧石粉的替代来源及后续用途 |
| 学都显示屏 | Academy Display | `academy:wind_gen_base_screen` | 链接能力控制平板、全能合成台与能力开发机 |
| 太阳能发电机 | Solar Generator | `academy:solar_gen` | 光照、遮挡、昼夜和充能槽 |
| 地热发电机 | Geothermal Generator | `academy:geothermal_gen` | 下方热源、输出差别和充能槽 |
| 能力控制平板 | Ability Control Tablet | `academy:ability_control_tablet` | 充能、开发、等级上限和升级去向 |
| 无线节点 | Wireless Node | `academy:wireless_node` | 如何将发电机和用电设备接入同一节点 |
| 全能合成台 | Omni Crafting Table | `academy:omni_crafting_table` | 普通合成与特殊合成的区别，供电和注液方法 |
| 能力开发机 | Ability Developer | `academy:ability_developer` | 特殊合成、放置空间、供电、进入和退出 |

两个版本的物品名都是“全能合成台”。引导中另有“全能工作台”的写法，核对游戏悬浮提示后统一正文用名。以游戏内名称、实际注册名和物品形态交叉查重。例如 `academy:tutorial` 对应御坂云终端，`academy:wind_gen_base_screen` 对应学都显示屏。[资料名称](https://help.mcmod.cn/manual/item/name/) · [注册名](https://help.mcmod.cn/manual/item/regname/)

### 合成表和专用 GUI

| 工作 | 录入内容 | 验收方法 |
| --- | --- | --- |
| 普通工作台 | 首批有 12 张有序配方，两份公开样本逐张比对一致。终端和手册、探针和空单元、板和电路及显示屏、两种发电机、平板、节点、全能合成台各一张 | 使用站内工作台模板，按 JSON 核对格位、数量和输出。逐页检查合成及用途反向链接 |
| 虚相位液体转化 | 为 6 条世界转化规则核实站内模板。按批量、浸没时间、产物记录，钻石与绿宝石分别验证。荧石粉和下界合金碎片关联原版资料 | 以 36 个铁粒浸没 10 游戏刻转为 1 个虚相位金属锭作样例，复测少 1 个、提前离开液体和连续两批的结果。[转化规则](https://github.com/AcademyCraft-Dev-Team/AcademyCraft-Reborn/blob/114cb10bd74d8186799e790d06ea464e97438580/mod/src/main/java/org/academy/internal/common/world/level/material/ImagPhaseItemFusion.java) |
| 全能合成台 | 能力开发机为特殊有序配方。核对右上角的平板、中心的床和其他格位，另记 4,000 E 与 4,000 mB 虚相位液体 | 分别测试缺电、缺液和材料齐全时能否取出成品，记录实际扣除量。区分结果预览与成功取出。[服务端配方判定](https://github.com/AcademyCraft-Dev-Team/AcademyCraft-Reborn/blob/114cb10bd74d8186799e790d06ea464e97438580/mod/src/main/java/org/academy/internal/common/world/inventory/OmniCraftingMenu.java) |
| 液体单元 | 将取液和注液作为物品交互写入获得方式与用途，交叉链接液体源和全能合成台 | 观察源方块、流动液体、容器返还和已满储槽。[取液逻辑](https://github.com/AcademyCraft-Dev-Team/AcademyCraft-Reborn/blob/114cb10bd74d8186799e790d06ea464e97438580/mod/src/main/java/org/academy/internal/common/world/item/EmptyUnitItem.java) |

先查站内已有 GUI 与使用说明。缺专用模板时，先建绑定资料，向编辑讨论板提交无物品、带边框、去除玩家背包的底图和申请信息。底图宽 320–520 px、高 160–600 px，标准槽内部 32 × 32 px。附上名称、绑定链接、输入输出格位置与顺序、概率、数量、单位、燃料、能量与液体信息、编辑提示和摆放限制。世界转化的展示方式先由编辑组确认。合成表用站内功能录入，界面截图只说明操作。保留历史合成表，变更时为旧表填结束版本，另建新表填开始版本，按需补联动模组。[合成表](https://help.mcmod.cn/manual/recipe/table/) · [GUI 指南](https://help.mcmod.cn/manual/recipe/gui/) · [GUI 概述及申请格式](https://bbs.mcmod.cn/thread-23845-1-1.html)

## 四、教程与后续资料

| 顺序 | 交付内容 | 完成标志 |
| --- | --- | --- |
| 入门教程 | 《从虚相位湖到首次释放技能》 | 讲清如何查手册、寻找虚相位湖、转化材料、给能力控制平板充电，以及如何学习、绑定和施放第一个技能 |
| 设备教程 | 《用无线节点和全能合成台制作能力开发机》 | 写明接线、供电、注液、合成、放置和进入开发机的步骤，实测缺电和缺液时的提示 |
| 能力与操作 | 用“游戏设定”建立开发、P.R.O.P.S、CP、技能熟练度、精密操作等入口。以电击使的电弧生成为样例，再扩展到各分类、通用技能和附属。游戏设置中出现的按键归“绑定热键” | 样例能查到前置、触发和取消、资源消耗、冷却、作用对象、熟练度变化及测试配置。大量同类技能需要专门类型时先申请 |
| 设备、实体与网络 | 风力发电机部件及搭建、御坂妹妹、无线节点、卫星、装备与音乐播放器。分别核实多方块结构、实体、物品及机制分类 | 完成发电、节点连接、设备供电的一条实测路线。御坂网络教程写明每台设备用途和断连表现 |
| 扩展与历史 | 存档迁移说明、余下配方、建材变体、版本日志和旧图说明 | 同类建材用综合或通用文本减少重复。日志保留原文，译文逐句或分段对应。按作者发布记录写版本和日期 |

资料分类可用 `设备:发电`、`材料:虚相位`、`能力:电击使`。每项资料先写玩家怎么获得、怎么用、有什么限制，再补数据和关联链接。将跨设备流程写成目标明确的教程，单项说明留在资料页。[资料类型](https://help.mcmod.cn/manual/item/category/) · [资料分类](https://help.mcmod.cn/manual/item/type/) · [合并与综合](https://help.mcmod.cn/manual/common/merge/)

## 五、提审与复核

- [ ] **版本负责人**记录 MC、NeoForge、ACR、附属、前置、构建来源和实测日期。用干净实例验证 26.2、26.3、26.4.1 的主模组，后两个版本另测加装附属的情况。核查单人进世界、专用服务端启动和客户端加入。只发布已有公开依据并经验证的结论。
- [ ] **资料编辑**核对条目归属、主次名、注册名、最大堆叠、耐久、配方版本和相关链接。每项记录“版本与模块｜证据｜实测结果｜资料链接｜提审状态｜复核人”，状态依次用待核、已实测、已提审、已通过或退修。
- [ ] **图像编辑**使用原版资源环境。物品和方块准备同内容的 32 × 32 与 128 × 128 无损图标，方块使用立体渲染，实体大图使用模型渲染。封面按 16:10 裁切，多图用横向画廊，图片描述写清版本和操作场景。[资料图标](https://help.mcmod.cn/manual/item/icon/) · [模组封面](https://help.mcmod.cn/manual/class/cover/) · [画廊](https://help.mcmod.cn/manual/editor/layout/image/)
- [ ] **复核人**人工核实并修改候选文字，检查标点、名称、数值和图片。生命值等用自动图标，如 `[icon:health=5,点]生命值`，正文预览确认数值只出现一次。CP、E、mB 等按游戏单位写明。检查短标题内链、手机端表格及图标显示。[自动图标](https://help.mcmod.cn/manual/editor/layout/icon/) · [自适应图标教程](https://bbs.mcmod.cn/thread-7825-1-1.html) · [链接](https://help.mcmod.cn/manual/editor/layout/link/)
- [ ] **提审人**按主词条、样例资料、关联配方、教程的顺序提交。附言写明改动原因、适用版本、公开依据和需编辑员协助的事项。通过后用站内搜索回查入口和反向链接，退修意见同步应用到同批资料。每次公开版本更新时比对注册表、语言文件、配方、依赖与截图，按差异更新。

原通用帮助和 GUI 短链在核对时连接失败，改用主站帮助中心及其指向的 GUI 原帖。原[元素优先级帖](https://bbs.mcmod.cn/thread-2704-1-1.html)现跳转到元素说明，提交时按编辑器内的定义复核核心元素。整合包规则用于独立发布的整合包，本轮对象为模组条目和关联资料。[MC 百科首页](https://www.mcmod.cn/) · [帮助中心](https://help.mcmod.cn/) · [整合包收录规则](https://bbs.mcmod.cn/thread-4023-1-1.html)
