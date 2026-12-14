# 未元创生：Blockbench 独角仙

`darkmatter_creature.bbmodel` 是正式可编辑源，格式为 **Minecraft Java Modded Entity / Mojang 1.17+**，内嵌 `128 × 128` 纹理。模型以纯白独角仙为母题：上弯角、左右颚、分层鞘翅、六足和薄翼；珍珠灰只用于甲壳起伏、翼脉与关节深处。

四个蓝图槽保留原来的部位编号与互斥选择规则。Blockbench 默认显示 `head_0 + torso_0 + limbs_0 + additional_0`，其他分支只在编辑视图隐藏，全部保持可导出。

| 分支 | 造型与动作轴 |
| --- | --- |
| `head_0` | 长角、左右近战颚 `jaw_left/right` |
| `head_1` | 短角、单直射炮 `cannon`，空心炮口 |
| `head_2` | 短角、双追踪炮 `cannon`，空心炮口 |
| `torso_0` | 步行腹部与闭合鞘翅 |
| `torso_1` | 飞行腹部、鞘翅铰链 `elytra_left/right`、薄翼 `wing_left/right` |
| `torso_2` | 流线腹部、划水鳍 `fin_left/right`、尾扇 `swim_tail` |
| `limbs_0` | 六足、前足护卫刃 |
| `limbs_1` | 六足、前足挖掘铲与齿 |
| `limbs_2` | 六足、后足承托片 |
| `additional_0` | 无附加部件 |
| `additional_1` | 额外分层甲壳 |
| `additional_2` | 双感应触角 `sensor_left/right` |
| `additional_3` | 从甲壳生出的背炮 `dorsal_cannon` |

编辑时先关闭旧部位分支，再打开同槽目标分支，避免把全部蓝图叠在一起。躯干、头部、肢体、附加件分别选择，飞行与游泳躯干可搭配全部既有肢体。

## 导出

1. 在 Blockbench 打开 `.bbmodel`，保留 Modded Entity 格式和 `128 × 128` 纹理尺寸。
2. 保留 `all`、上述部位编号、左右足的 `leg_left/right_front/middle/rear`、`tibia` 与各动作轴名称。旋转放在组上，体块本身不设独立旋转。
3. 使用 **File → Export → Export Java Entity** 检查原生导出，再保存 `.bbmodel`。
4. 将 `darkmatter_creature.bbmodel` 的几何同步到 `DarkmatterCreatureGeometry.java`，将 `darkmatter_creature_low_detail.bbmodel` 同步到 `DarkmatterCreatureLowDetailGeometry.java`。两套模型使用相同的分支名称、层级和动作轴，导出时包含编辑视图中隐藏的蓝图分支。
5. 运行 `DarkmatterCreatureModelTest` 核对蓝图组合、纹理坐标和骨架复位，再在客户端检查远近切换与动作衔接。

`DarkmatterCreatureModel` 按蓝图选择分支。每帧先重置骨架，再通过 `applyLocomotion`、`applyHeadPose` 和 `applyModulePose` 施加动作。
