# PhyWorks 调研与首轮 TACZ 实施报告

调研日期：2026-12-02。本文描述完整目标设计。2026-12-03 已实现首阶段 PhysX 基础接入；当前能力与验证边界见 [README](../README.md)，本文中的后续模块不能视为已完成。

同日已继续实现按 profile 的 CUBE/MESH、Assimp 子网格材料、动态凸包、命中点冲量、TaCZ 停弹/贯穿/跳弹和同 tick 多层续行。自有 C++ 模块含 BVH、厚度查询、Manifold 锥形孔与断面分割 API。配置和当前限制见 [接入说明](assimp-modes.md)，完整目标及未完成项见 [Mesh 破坏清单](mesh-destruction.md)。网格损伤尚未自动替换游戏实例，本文描述的结构破坏、贴图、持久化和 shader 管线仍属后续设计。

## 1. 建议结论

建立独立的 PhyWorks，定位为 Minecraft 的通用物理基础设施，首轮以 TACZ 验证闭环。结合现有 PhysX 接入条件，首轮优先验证 C++ PhysX + 上游 physx-jni，承担刚体、碰撞、约束与休眠；Java 负责 Minecraft 生命周期、世界存档、网络、配置、权限与兼容。破坏采用「预烘焙结构 + 实时命中判定 + 有限数量的动态碎块」。

这样能够支持易拉罐穿孔、板材贯穿、混凝土出口剥落、金属跳弹，以及碎片落地碰撞。具体效果需要材料和弹丸参数、破碎资产与渲染共同完成，物理 SDK 本身不会自动提供这些表现。

首轮支持 Forge 1.20.1 与 NeoForge 1.21.1，沿用 Stonecutter。这里的 1.20/1.21 指这两个明确的小版本；其他小版本需要另列兼容目标。

## 2. 工程职责

| 工程 | 负责内容 |
|---|---|
| PhyWorks | 刚体世界、碰撞响应、关节、材料、命中响应、破坏状态、破片预算、服务器权威、保存同步、Java/KubeJS 接口 |
| AssimpLoader | Mesh/节点身份、不可变几何、采样与拟合、碰撞查询、模型渲染、通用扩展接口 |
| AssimpShowcase | 用 Java 展示如何注册模型、拟合碰撞、绑定材料、启用 PhyWorks；现有工程中属于 Showcase source set |
| RigWorks | 安全解析 unitypackage、Prefab 及覆盖关系，导出受支持的 Unity 物理数据 |
| PhyWorks compat/tacz | 获取 TACZ 弹丸状态、转换为通用命中请求、应用贯穿/跳弹/爆炸处理结果 |

AssimpLoader 不应直接依赖 TACZ。PhyWorks 的基础刚体和命中 API 也不应暴露 TACZ 类。没有安装 TACZ 时，物理系统及其他调用方仍能工作。

```mermaid
flowchart TD
    Unity[Unity Prefab / UnityPackage] --> Rig[RigWorks 转换与校验]
    Rig --> Manifest[版本化物理清单]
    Mesh[AssimpLoader Mesh 与碰撞资产] --> Core[PhyWorks Java 核心]
    Manifest --> Core
    Rules[数据包 / Java / KubeJS] --> Core
    TaCZ[TACZ] --> Compat[可选 TACZ 适配器]
    Compat --> Core
    Core <--> Native[C++ PhysX / JNI 批量接口]
    Core --> Save[服务端世界存档]
    Core --> Sync[追踪客户端状态同步]
    Sync --> Render[模型渲染 / 细碎屑表现]
```

## 3. 已检查的工程现状

| 工程 | 已有能力 | 与本目标的差距 |
|---|---|---|
| AssimpLoader | Mesh 拟合 cube 碰撞、节点规则、世界级不可变缓存、射线查询、缓存 Mesh 渲染及光影适配路径 | 尚无通用服务器刚体世界、体素材料/损伤、破片连接图与破坏同步 |
| RigWorks | 有限额的包/YAML 解析、Prefab 引用与覆盖解析、Avatar 转换 | 尚未导出完整 Rigidbody/Collider/Joint 通用物理清单；头发裙子次级物理不等于世界动力学 |
| 本地 TACZ | Forge 1.20.1 1.1.8 系列，HEAD 9fda291e | 与上游 1.2.0 及 NeoForge 1.21.1 需分别检查命中流程 |
| PhysicsMod MDK | PhysX 原生场景、固定步进、区块碰撞合批、预制破片、客户端表现 | 是恢复/反编译工程，不能视为可直接复用的通用服务器引擎 |
| TaCZ-Ballistic | 体素弹孔、碰撞形状扣除、持久化与区块追踪同步、弹丸续行 | 是方块弹孔方案，缺少通用刚体、材料体系、物理弹丸参数与 KubeJS API |

本轮检查时，AssimpLoader 为 546430bf，RigWorks 为 382dd24c。这里只判断源码能力，不把已有编译结果等同于本方案已完成。

## 4. C++ 后端选型与性能设计

优先验证 PhysX + 上游 physx-jni。现有 MDK 已有 Java JNI 绑定、Windows DLL、Linux SO 和 macOS dylib，可作为接入路径参考。JNI 的 Java API 调用的是原生 C++ 求解器，无须先自行重写整套绑定。正式工程采用可追溯的上游依赖和配套 native，按同一套场景实测并冻结版本。[physx-jni 上游](https://github.com/fabmax/physx-jni)

本地 Loader 声明绑定版本 2.2.2，Windows PhysX/PhysXCommon/PhysXCooking/PhysXFoundation DLL 的 FileVersion/ProductVersion 为 5.2.1.0，但 NOTICE.md 仍写 PhysX 5.1。这是版本信息不一致；5.2.1.0 是本轮读取的 Windows 文件元数据，其他平台还需独立核验，不能只根据 NOTICE 推定所有二进制版本。

上游 v2.2.2 README 也明确对应 PhysX 5.2.1，与本地 Windows DLL 元数据相符。[对应上游版本](https://github.com/fabmax/physx-jni/tree/v2.2.2)。若同时安装 PhysicsMod，必须检查相同 physx/de.fabmax.physxjni 类与 native 加载的版本冲突；普通 Java shading 不能自动解决 JNI 符号和类路径匹配。可在匹配版本下共享明确管理的 SDK 初始化，再创建独立场景，或构建真正隔离的配套绑定；需要实际共存测试。

Jolt 保留为对照选项，其 C++ 刚体、多线程和 MIT 许可满足基础需求。之前的 Jolt 建议并非 PhysX 无法接入；现成维护中的 JNI 绑定让 PhysX 更适合先做接入验证。尚无本项目性能对照数据，不能宣称其中一个必然更快。[Jolt 源码与文档](https://github.com/jrouwe/JoltPhysics)

Java 与原生侧使用窄接口：批量提交创建/销毁/施力命令，推进固定时间步，再批量读取变换和接触事件。优先使用现有绑定的批量能力；若实测显示边界调用或对象分配成为热点，再添加 PhyWorks 自有 C++ 批量桥。避免逐顶点、逐方块、逐碎片 JNI 调用。形状和碰撞烘焙结果可按内容哈希复用。

- 每个维度拥有独立场景，固定步长并限制补算次数。具体频率由实测决定。
- 原生工作线程只使用准备好的碰撞数据；不得从任务线程任意读取或修改 Minecraft 世界。
- 按邻近区块加载静态碰撞，合并兼容形状，缓存并增量失效；处理区块卸载、边界与方块变化。
- 按材质/接触层过滤不需要的碰撞；限制活动刚体、接触对、破片寿命、每次命中的重建量。
- 大世界采用明确的坐标精度/局部原点方案，避免远坐标下接触抖动。
- 原生句柄包含代次检查；世界卸载停止任务后释放；避免 use-after-free、并发销毁和重复释放。
- 原生库缺失或 ABI 不匹配应明确记录并禁用相关能力。原生访问违规可能直接终止进程，不能承诺用 Java 异常捕获恢复。
- 首轮明确 Windows/Linux x64 等发布目标，并验证不同系统的 native 打包、加载与专服启动。

服务器 20 TPS 与物理子步解耦；客户端插值表现。不能依靠所有客户端算出完全相同的结果来保证多人一致性。后端由 PhysicsBackend 接口隔离，应用层不依赖 PhysX 指针类型。首轮采用 CPU 路径，CUDA/GPU 为单独能力，不作为专服或玩家的必需条件。

### Minecraft 玩家碰撞必须接通

向 PhysX 添加刚体，不会自动改变原版实体的移动。需要在 Minecraft 移动碰撞查询中加入附近 PhyWorks 形状；旋转物体可采用受预算限制的投影/分解，避免把每个采样 cube 建成独立 Minecraft 实体。射线选择、TACZ 命中、玩家移动及原生碰撞应引用同一版本的几何状态。

## 5. cube 拟合、弹孔与破片如何共存

保留用户要求：可以逐 Mesh/节点指定采样或忽略，并指定 cubeSize，以多个小 cube 的并集拟合形状。球形 Mesh 应得到近似球体的体素集合。

建议分别保留三种表示：

| 表示 | 用途 | 性能策略 |
|---|---|---|
| 不可变基础几何/占用网格 | 采样结果、材料区域、局部坐标、质量计算 | 按模型哈希与规则版本烘焙和缓存 |
| 运行时碰撞表示 | 玩家/刚体接触、射线与厚度查询 | 可合并相邻同材质 cube 或使用局部凸形，保留原始网格索引 |
| 渲染与损伤表示 | 弹孔、洞壁、出口剥落、破碎后的实际外观 | 受击区域增量更新，复用未受损 Mesh/VBO |

移动碰撞需要的精度与弹孔需要的精度不同。粗碰撞 cube 的尺寸可能已经超过弹孔直径，不能强迫两者使用同一分辨率。可采用粗网格接触和局部细网格损伤，或预制开孔变体。首轮应明确视觉孔与实际通行孔之间允许的误差。

闭合实体支持体积填充；薄壁和非闭合 Mesh 需要 surface 模式、显式壁厚或作者提供的碰撞体。不能把易拉罐内部全部填实，否则质量、贯穿厚度和破裂都会出错。动态凹物体优先使用复合凸形或受限 cube 并集。

打洞时记录稀疏损伤覆盖层；基础缓存保持不变，运行时从有效几何中扣除受损部分。后续子弹和玩家查询必须看见更新后的几何。视觉上只贴一个黑色 decal 无法满足实际打洞需求。

### 预烘焙与实时混合

预先生成层级破片、碰撞凸包、质量比例、质心与连接图。命中时计算能量传递、损伤连接，再把断开的连通部分变成少量真实刚体。细小粉尘和碎屑由客户端粒子或烘焙动画表现。

预制动画适合粉尘、局部碎裂、远处表现；会影响通行、挡弹或再次受击的大碎块需要实际物理状态。按距离和预算降级，不让动画碎块承担服务器交互。NVIDIA Blast 的预破碎资产与连接图理念可参考，但不必引入为首轮依赖。[Blast 文档](https://nvidia-omniverse.github.io/PhysX/blast/index.html)

## 6. 材料与弹丸模型

内部统一米、千克、秒、焦耳，并明确一格对应的米数及游戏速度换算。接触材质、弹道响应与断裂参数分别建模：

| 类别 | 可配置字段 |
|---|---|
| 接触/刚体 | 密度、质量、静/动摩擦、恢复系数、阻尼、重力、运动类型 |
| 贯穿/变形 | 阻力模型、强度/硬度尺度、韧性、厚度来源、变形阈值 |
| 跳弹/剥离 | 入射角条件、能量保留、弹丸类型修正、出口剥落半径/能量比例 |
| 断裂 | 连接强度、累计损伤、破碎层级、最大破片数、冲量传递 |
| 弹丸 | ammo ID、质量、直径、构造类型、速度校准、残余能量、炸药/引信策略 |

初始动能可以由 E = 0.5 * m * v² 得到，再根据实际路径厚度与材料规则消耗能量。这是可校准的游戏物理近似，不能把伤害值当成焦耳，也不能只按口径名称推导所有参数。

9mm 和 12.7mm 对易拉罐的差异，应由配置的质量、速度、构造与薄壁断裂阈值产生。金属跳弹需要考虑法线、入射角、速度和弹丸完整性。木材/混凝土出口剥落需要基于穿透到背面的能量和厚度，不能保证所有材料总是小入口大出口。

## 7. TACZ 的具体接入点与风险

本地 EntityKineticBullet 在服务器推进弹丸，执行实体和方块命中，调用可取消的 AmmoHitBlockEvent。事件适合作为入口，但完整贯穿还需要控制剩余路程、能量、速度及再次命中的排除范围。

特别注意：BulletData.speed 已在源码中标为不用于当前实际速度。实际发射速度来自枪械属性、配件与配置计算。适配器应读取当前弹丸运动状态，结合标定参数换算；TACZ 没有直接提供完整的物理质量/口径体系，需要 JSON/KubeJS 补充。

处理流程建议：

1. 在弹丸经过的线段上查询有效模型碰撞、局部厚度与材质；高速弹丸使用线段/扫掠查询，不能仅检查离散位置。
2. 把结果交给通用 Impact API，返回停止、贯穿、偏转/跳弹及破坏操作。
3. 更新残余状态并继续本 tick 剩余线段；限制最大穿层数与最小推进量，防止重复命中和死循环。
4. 由适配器统一决定是否继续 TACZ 默认粒子、伤害与爆炸，避免双方重复处理。

爆破弹优先保留 TACZ 原有的一次爆炸，再由 PhyWorks 对注册物体施加破坏和冲量。穿甲/高爆等标签必须能通过 profile 明确覆盖。首轮按普通动能弹、贯穿/跳弹、爆炸联动的顺序验证。

上游有 Forge 1.20.1 与 NeoForge 1.21.1 分支；两个目标应分别验证，而不是只做一次编译。没有 TACZ、存在其他弹道模组、服务端没有客户端渲染类时，也应正常启动。[TACZ 上游](https://github.com/MCModderAnchor/TACZ)

## 8. TaCZ-Ballistic 可以吸收什么

已下载到 H:/MinecraftMods/TaCZ-Ballistic，检视版本为 0c12116d8e16c86e913a6cd4f90a5a6f896253d4，当前分支 feature/optional-gun-support。

值得借鉴的设计是固定体素网格、稀疏弹孔记录、碰撞形状扣除、区块追踪同步、洞壁 Mesh 重建和穿过方块后的弹丸续行。主要检查了 Impacts、Grid、BlockScar、NativeBulletMixin、ArmySight 及客户端 Mesh/HoleModel。

当前采用 16³ 方块网格，以方块硬度、TACZ 伤害和弹药名称系数估算穿透。所检查代码未提供 SI 质量/口径弹丸模型、通用材料/KubeJS 注册表或跳弹系统。适合作为弹孔实现参考。

同时安装时，双方都可能截获 TACZ 命中，需要约定每个命中的处理方，避免重复扣能、开孔和爆炸。其 LICENSE 为 GPL-3.0，模组元数据却写 All Rights Reserved；直接复用代码前需核清具体授权与分发要求。[项目及源码](https://github.com/b121918/TaCZ-Ballistic)

## 9. PhysicsMod 可以吸收什么

本地 MDK 使用 PhysX，采用固定步进、命令队列、区块静态碰撞合批和预制破片后生成原生刚体。其物理世界示例使用 40 Hz；这可作为比较点，不能据此直接确定 PhyWorks 频率。StarterClient 中 CUDA 路径明确被禁用，不能把 GPU 加速作为默认性能假设。

值得吸收的是生命周期、批处理、碰撞缓存和有限破片思路。其客户端 PhysX 场景与服务器方块坍塌逻辑分开，不能直接拿来充当服务器权威多人方案。

该 MDK 是恢复/反编译工程，自身 LICENSE_physicsmod 为 All Rights Reserved。随包 physxjni 通知为 MIT，SDK 通知列出 BSD-3-Clause 条款；这与模组自身的授权分别判断。使用可追溯的上游 PhysX/physx-jni，不依赖恢复出来的模组实现。捆绑通知与 DLL 版本并不一致，正式接入需固定来源、版本、ABI 和对应许可证。[当前 PhysX 上游](https://github.com/NVIDIA-Omniverse/PhysX)

## 10. Unity 作者流程

Unity 中可以设置 Rigidbody 的质量、阻尼、约束，Collider 的形状和 PhysicMaterial 的摩擦/弹性。但原生 PhysicMaterial 不包含防弹强度、硬度、后剥离或断裂图；这些需要额外的 PhyWorks 元数据。[Unity PhysicMaterial](https://docs.unity3d.com/2022.3/Documentation/Manual/class-PhysicMaterial.html)

RigWorks 在解析 Prefab 覆盖后导出版本化 phyworks.json，保留 GUID/fileID、节点路径、模型哈希与字段来源。优先支持 Rigidbody、Box/Sphere/Capsule/MeshCollider、PhysicMaterial，再逐步支持 Fixed/Spring/ConfigurableJoint。

自定义 Unity 组件只作为已知 schema 的数据读取，不执行 MonoBehaviour。映射单位、左右手坐标、非均匀/负缩放、质心与惯性张量；无法可靠转换的组件应给出诊断，不能静默当成默认值。

PhyWorks 绑定物理清单并运行世界；AssimpLoader 提供相同节点身份和几何。导入器只负责转换，不直接创建服务器 native world。

## 11. Java、数据包与 KubeJS 能配置什么

三种入口共用同一套有版本的 profile/registry，配置优先级需固定并输出最终来源。数据包放服务端 data 命名空间；纹理与视觉资源放客户端 assets。不能依赖客户端资源包决定服务器碰撞。

- Mesh/节点：包含、忽略、采样模式、cubeSize、壁厚、材料、质量来源、静态/运动学/动态、碰撞层。
- 材料：接触参数、贯穿/跳弹/出口剥落、断裂与视觉预设。
- 弹丸：TACZ ammo ID、物理质量与直径、构造标签、速度换算、爆炸策略。
- 破坏：预烘焙资产、连接图、区域阈值、最大真实破片、视觉碎屑与降级策略。
- 运行预算：活动刚体、子步、接触/穿层上限、生命周期、同步频率。
- 事件：命中前有限覆盖/取消，命中后只读结果，断裂前限制或替换预设。

下例仅为拟议配置结构，当前 API 尚未实现。数值用于展示单位和粒度，不代表已校准材料：

```json
{
  "schemaVersion": 1,
  "model": "example:training_target",
  "meshRules": [
    { "mesh": "Shell*", "sample": true, "cubeSize": 0.0625,
      "sampling": "surface", "wallThicknessM": 0.001,
      "material": "phyworks:aluminum_thin" },
    { "mesh": "Decoration*", "sample": false }
  ],
  "fracture": "example:can_baked",
  "maxDynamicFragments": 12
}
```

KubeJS 应注册上述数据或覆写已有 profile，并在加载时编译选择器。不要在每个顶点、接触点或原生子步运行 JS。Java 也使用相同 builder/registry，方便 Showcase 演示和其他模组集成。

## 12. 缓存、重载与持久化

沿用之前确定的生命周期：生成后的基础碰撞在本次服务器运行/单人世界会话内冻结。资源热重载只改变客户端表现，不改变当前服务端或客户端碰撞。下一次服务器启动或单人重进世界，才激活新碰撞，并由服务器发送版本/哈希给客户端缓存。

建议分开保存：

| 数据 | 保存与生效方式 |
|---|---|
| 烘焙几何/profile | 世界级 SavedData 记录当前版本和哈希，体积较大的只读烘焙数据使用受控世界目录缓存 |
| 实例状态 | 按维度、区块或实体保存姿态、稀疏孔洞、断裂连接、必要刚体状态 |
| 客户端缓存 | 服务器握手/追踪时同步有效版本与状态，客户端重载不得自行替换碰撞 |

损伤属于运行时状态，受击后可以改变有效碰撞；这与热重载禁止替换基础几何不冲突。模型升级导致基础哈希变化时，旧损伤必须显式迁移、重置或隔离，并记录诊断，不能错误套到新 Mesh 上。

首轮建议结构/物理规则均在世界启动时冻结，保持用户要求的统一行为。后续若增加服务端命令热更材料，应作为单独明确的功能，限定只影响新实例/新命中，并同步规则版本。

## 13. 审计与验证重点

- 输入：限制 archive/YAML/JSON、网格范围、cube 总数、破片数、选择器复杂度与数值范围；拒绝 NaN/无穷、零尺寸及危险缩放。
- 权威：客户端只提交必要交互请求，不能自报弹孔、刚体姿态或破坏结果；发包按追踪范围，限速且限制解码/缓存大小。
- 原生：版本/ABI 校验、句柄代次、任务与销毁顺序、重复卸载、专服无图形上下文运行。
- 兼容：TACZ 原始效果只处理一次，其他命中模组冲突有明确策略，Iris/Oculus 各渲染 pass 不重复推进物理。
- 性能：记录物理步耗时、服务器 tick/客户端帧时间、活动/休眠体、接触对、原生内存、单次破坏重建耗时和同步字节。
- 诊断：游戏内提供汇总 logger/debug 开关；详细事件限速，禁止逐顶点日志；报告命中材质、能量输入/输出、处理方及触发降级原因。

## 14. 首轮实施与验收顺序

1. 独立 PhyWorks Stonecutter 工程，双版本编译与 native 生命周期，确认没有 TACZ 也可启动。
2. 通用刚体、静态区块碰撞、玩家移动桥接；Showcase 注册可交互物体。
3. AssimpLoader 通用几何/节点/材料区域接口，以及 JSON、Java、KubeJS profile。
4. TACZ 动能弹进入统一命中流程，服务器计算停止/贯穿/跳弹，完成残余线段续行。
5. 稀疏弹孔真实改变碰撞与渲染，加入薄壁易拉罐、木板、混凝土板与钢板测试资产。
6. 预烘焙连接图断裂、少量真实碎块、客户端细碎屑，随后接爆炸冲量与破坏。
7. 专服双客户端、后加入追踪、重启恢复、热重载保持原碰撞，以及 Iris/Oculus 验证。
8. 在静止、持续射击、多玩家、碎块堆积场景测量后设定默认预算；没有实测前不承诺 FPS 或刚体数量。

首轮完成标准：同一通用物理对象可以通过 Java、JSON 或 KubeJS 配置，不同弹丸对不同材质产生一致且可解释的结果，破坏后的碰撞、渲染、保存和多人同步闭环，并有两目标版本的实际运行证据。

## 15. 主要源码证据

- AssimpLoader：MeshCollisionFitter.java、MeshCollisionWorldData.java、ModelCollision.java、BulletCharacterPhysics.java、CachedMeshRenderer.java 及 Showcase source set。
- RigWorks：UnityPackageReader.java、UnityYamlReader.java、UnityAssetGraph.java、UnityPrefabResolver.java、UnityAvatarConverter.java。
- TACZ：EntityKineticBullet.java、ModernKineticGunScriptAPI.java、AmmoHitBlockEvent.java、BulletData.java。
- PhysicsMod MDK：README.md、DynamicsWorld.java、PhysicsWorld.java、PhysicsMod.java、StarterClient.java、LICENSE_physicsmod。
- TaCZ-Ballistic：Impacts.java、Grid.java、BlockScar.java、NativeBulletMixin.java、ArmySight.java、client/Mesh.java、client/HoleModel.java、LICENSE 与模组元数据。

英文调研附录：[Architecture and TaCZ First Milestone](architecture-and-tacz-first-milestone.md)。后续实施以本中文报告中的缓存约束、Minecraft 碰撞桥接及阶段验收为准。
