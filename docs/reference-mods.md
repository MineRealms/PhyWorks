# TaCZ-Ballistic 与 PhysicsMod 源码对照

本轮参考对象是相邻的 `TaCZ-Ballistic` 和 `PhysicsMod-3.0.20-MDK`。
PhyWorks 的通用物理与破坏属于独立工程；TaCZ 是弹丸适配器，Showcase 是示例。

| 参考位置 | 实际做法 | PhyWorks 采用方式 |
|---|---|---|
| TaCZ-Ballistic / Impacts.java | 单次命中决定穿过/停止；对剩余局部体积计费；发出碎屑 | 材料、弹丸质量/直径/实测速度独立建模；每层只扣一次能量 |
| Grid.java / BlockScar.java | 方块局部 16³ 体素掩码，保存缺失体积与表面伤痕，重建剩余 VoxelShape | CUBE 简化模式可采用有界掩码；原始 Mesh 模式另用 C++ 闭合实体布尔，不能用方块掩码冒充任意 Mesh |
| NativeBulletMixin.java | 在已接受的方块命中之后续行，保留 TaCZ 的实体命中顺序 | 按剩余飞行时间重进 TaCZ 命中段；保留事件取消与实体处理，限制每 tick 交互次数 |
| ScarUpdates.java / ScarPacket.java | 按区块追踪者合并发送变更，卸载时清理 | 拓扑 revision、晚加入快照与每 tick 合并是待接入的破坏同步目标；当前只有命中结果/弹道修正 |
| PhysicsMod / PhysicsWorld.java | 0.025s 固定步；区块碰撞管理；预制碎片 Mesh，按需创建 Box/Convex 刚体 | PhyWorks 使用独立 60Hz 固定步、4 步补算上限；动态碎片使用受限凸包/复合形状 |
| ConvexRigidBody.java / BoxRigidBody.java | 通过 PhysX cooking 建形状、设置质量惯性，碎片用原生刚体运动 | 统一引擎中立 API，凸包缓存按使用者释放，冲量作用于世界坐标命中点以产生转矩 |
| DynamicsWorld.java / ChunkRigidBody.java | 原生命令/场景生命周期、有限地形批次与资源管理 | 保持场景线程所有权与预算；正式地形增量更新仍未完成 |

## 已落实

- 物理材料不从枪械名称猜测：JSON/Java/KubeJS 提供密度、强度、阻力与弹丸输入。
- 一次材料交互返回速度、动量差和剩余能量；木层/钢层同 tick 顺序穿透通过真实 TaCZ 测试。
- 自有 C++ BVH/盒体并集厚度，以及 Manifold 锥形孔和断面分割 API。
- 凸包碎片可接受偏心冲量、旋转、落地并休眠；仍需接入结构断裂与网格实例。
- 命中效果按材料分类、按耗散能量定量，并独立限制粒子预算。

## 后续闭环

### 2026-12-03 补充实现

已加入独立的 `MeshDamageInstance`：后台候选切孔、安装回调、成功后推进 revision，失败保留旧版。
这借鉴的是 TaCZ-Ballistic 将剩余几何与更新状态绑定的设计，没有复制其方块掩码实现。
切孔使用原始闭合 Mesh 和 C++ CSG；ABI 3 的 BVH 最近表面查询给新内壁转移 UV/颜色。
PhysX 三角网格缓存补上使用计数，最后一个实例卸载时释放 cooked mesh 与查询 BVH。
这参考了 PhysicsMod 的资源生命周期和延迟更新设计，没有复制其恢复版实现。
两版本各 25 项测试通过；游戏实例、存档和网络显示仍须接入。线程、回滚和精度约束见 `damage-transactions.md`。

损伤 Mesh 与渲染、挡弹、玩家碰撞须来自同一 revision；新内部表面需要近邻 UV/颜色
转移。支撑连接、累计材料损伤、预制裂片与任意局部切孔应共同决定脱离区域。
服务器保存结果并向跟踪玩家发送快照/增量；客户端插值刚体结果，不能自行重算断裂。
shader 增强与普通粒子只能选择一个表现后端，且不得在 shadow pass 推进物理。

PhysicsMod 展示的预制碎片和客户端物理效果，并不等同于上述服务器权威破坏系统。
TaCZ-Ballistic 的体素穿孔也没有直接提供通用 Mesh 的内部纹理和结构动力学。
因此当前组件测试通过，仍不能视为完整木柱贯穿、打断坠落和多人验收通过。

## 来源边界

参考其行为、数据生命周期和性能控制。PhyWorks 独立编写适配器与几何封装，
依赖可追溯的 PhysX/physx-jni 和固定提交的 Manifold，未复制恢复版 PhysicsMod 实现。
详细来源和授权通知见 `THIRD_PARTY_NOTICES.md` 与调研报告。
