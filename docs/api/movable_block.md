# 物理化方块的移动外观

带方块实体的方块可以实现 `org.academy.api.common.structure.StructureBlockData.MovableBlock`。实现者须能在新坐标下完整读写方块实体数据。捕获时会验证方块实体类型、载荷往返、流体、硬度和待执行的方块刻。库存开启状态与箱体配对按原有规则检查。

当方块使用 `RenderShape.INVISIBLE` 和自定义方块实体渲染器时，原生结构会调用 `structureModel(state, data, observer)` 解析移动外观。

- `state` 是原始方块状态，`data` 是包含方块实体保存数据的副本。解析过程应只读取数据。
- `observer` 包含当前观察者的 UUID。共享视图传入 `Optional.empty()`，此时只应返回公开外观。
- 返回可直接渲染的方块状态，或用 `Optional.empty()` 对当前观察者隐藏此格。方块可使用自身的普通模型作为模板失效时的回退。

原生结构同步解析出的模型状态。碰撞、还原和再次载入使用原方块与方块实体数据。使用真实区块的结构后端仍由方块实体提供面向接收者的更新数据。

可参照 `DarkmatterConfigurableBlock` 的模板与可见名单处理。回归用例为 `academy:block_structure_safety`。
