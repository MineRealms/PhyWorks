# PhyWorks

独立的 Minecraft 原生物理基础设施，目标为 Forge 1.20.1 / NeoForge 1.21.1，使用 Stonecutter 共享源码。当前 0.1.0 为开发版本，完整网格破坏验收目标见 [Mesh 破坏清单](docs/mesh-destruction.md)。

## 当前可用

- PhysX 5.2.1 / physx-jni 2.2.2，CPU 解算；发布包自带配套 native。
- 与 Minecraft 无关的 Java API：静态、运动学、动态刚体，复合 Box、静态三角网格、动态凸包，质量与惯性、接触材质、命中点冲量、姿态与最近射线命中。
- 服务端按维度按需创建场景；NORMAL 为 30 Hz，ULTRA 为 120 Hz，管理员控制模式，步数和工作队列均有预算。
- 世界与句柄隔离、线程限制、关闭时资源释放、刚体/形状/材质数量预算。
- 临时金块刚体演示：对周围加载地形做有限碰撞快照，用原版 BlockDisplay 显示姿态；30 秒后清理，不写入世界存档。
- 原生初始化/错误、场景关闭、演示创建日志和可切换的运行汇总。
- 可选 AssimpLoader 桥接：每个 profile 独立选择 `CUBE` 或 `MESH`，原始静态子网格按材质键接入 PhysX；同 profile 实例复用烹制缓存，卸载实例时移除刚体。
- 数据包/Java/KubeJS 配置物理材料和弹丸参数；射线命中返回子网格及完整物理材料，盒体和三角网格可查询材料出口。
- 可选 TaCZ 动能弹适配：停止、贯穿、跳弹、每 tick 有限次剩余线段续行；保留原有可取消事件和实体命中顺序。爆炸弹仍交给 TaCZ 自己处理。
- 自有 C++ 几何模块：不可变 BVH、批量厚度查询、盒体并集出口、Manifold 闭合实体切割与断面分割。ABI 5 加入有能量账本的局部内聚近似；支持浅弹坑、出口剥落与受限金属孔缘。`MeshDamageInstance` 在后台生成候选，主线程提交或回滚，详见 [局部毁伤](docs/ultra-local-damage.md) 与 [损伤事务](docs/damage-transactions.md)。
- 可选 Mesh 破坏：TaCZ 穿透后异步生成真实锥形孔、最近表面 UV/颜色和原生碰撞；普通世界存档保存压缩 revision，重启恢复；向追踪玩家限速发送快照，客户端缓存替换网格。配置与验收边界见 [破坏 profile](docs/destruction-profiles.md)。
- LookDev 扩展：Collision、Materials、Ballistics、Destruction、Debug 面板，预览缓存、原始 glTF 几何和服务端数据包导出；原版粒子按材质和耗散能量生成，受每维度每 tick 预算限制。
- 独立 PhyWorks LookDev 工作区；材料强度、内聚功、热容、熔点、载荷和弹丸参数可编辑导出。服务器性能模式只读，客户端可降低碎屑寿命、数量与解算预算。
- 大碎片由服务端刚体求解并保存姿态；ULTRA 小碎屑由服务器发送有界种子配方，客户端本地运动和批渲染。两类碎片的权限与预算见 [碎屑说明](docs/ultra-debris.md)。
- AssimpShowcase 增加真实尺寸的薄壁罐、细木条、薄玻璃、薄钢板、玻璃瓶和路灯；尺寸、质量与实测命令见 [细尺度测试](docs/ultra-local-damage.md#fine-fixtures)。

## 游戏内诊断

以下命令要求权限等级 2：

| 命令 | 行为 |
|---|---|
| /phyworks status | 查看后端可用性与场景数量 |
| /phyworks models | 查看 Assimp 实例接入、待处理与拒绝数量 |
| /phyworks ballistics | 查看 TaCZ 命中、停弹、贯穿、跳弹计数 |
| /phyworks test | 在独立临时场景检查重力、接触、冲量与射线 |
| /phyworks demo | 在玩家上方生成一个真实 PhysX 刚体，以金块显示；替换当前维度的旧演示 |
| /phyworks ray | 查询视线前方 16 米内的 PhyWorks 碰撞体 |
| /phyworks clear | 清理当前维度的临时演示 |
| /phyworks debug true | 每 10 秒输出活动场景统计，false 关闭汇总 |

演示地形只是生成时的快照。它不是完整的方块变化桥接，也尚未接入原版玩家移动碰撞；玩家仍可穿过显示实体。不能据此宣称实体交互碰撞已经完成。

## Java 接口

服务器线程中可使用 ServerPhysics.world(level) 获取该维度场景。模型和弹丸兼容模块只使用 api 包，不能持有 PhysX 原生指针。

```java
PhysicsWorld world = ServerPhysics.world(level);
BodyHandle body = world.addBody(BodyDefinition.box(
        BodyType.DYNAMIC, new Vector3(x, y, z), new Vector3(0.5, 0.5, 0.5), 2));
world.impulse(body, new Vector3(0, 8, 0));
// A world-space contact point also generates angular impulse.
world.impulseAt(body, new Vector3(x, y + 0.4, z), new Vector3(2, 0, 0));
BodyState state = world.state(body);
// The owner must remove the body when its gameplay object is removed.
world.removeBody(body);
```

API 使用米、千克、秒；Box 尺寸为半边长。每个场景使用局部原点；当前服务端场景以世界出生点为原点，支持其周围每轴 8192 米范围。独立后端场景可以通过 WorldSettings 指定其他原点。跨区域场景迁移尚未实现。

## 模型模式与材料

同一世界中可混用两种模式。Assimp 碰撞 profile 中的 `physicsMode` 默认为 `CUBE`，设为 `MESH` 则使用原始静态三角网格。两种模式下玩家移动均使用 AssimpLoader 冻结的 cube；切换模式、网格规则与材料只在下次服务器启动或单人重新进世界时生效。

配置格式、Java/KubeJS 示例、缓存及限制见 [模型与材料接入](docs/assimp-modes.md)。破坏须另外启用 [破坏 profile](docs/destruction-profiles.md)。动态接触使用近似凸包，射线使用破坏后的真实网格；任意凹形刚体的精确接触仍需进一步的凸分解。

## 构建与测试

需要 JDK 17 和 21，可由 Gradle toolchain 查找。使用与相邻 AssimpLoader 工程一致的 ModDevGradle 2.0.148 / Stonecutter 0.9.8。

Windows 自有 C++ 模块需要 Visual Studio 2022 C++ 工具链、CMake 和 Git。先运行：

```powershell
.\tools\build-geometry.ps1
```

脚本下载固定提交的 Manifold，执行 CTest，再将自包含 DLL 放入 native/phyworks_geometry/dist/natives/windows-x86_64。Gradle 会把该目录的 natives 打入两个版本。未构建时厚度查询退回 Java，实时实体切割 API 则明确报缺少原生库；Linux/macOS 自有几何二进制尚未构建。

```powershell
.\gradlew.bat buildAndCollect --console=plain
```

生成 build/distributions/phyworks-1.20.1-0.1.0-forge.jar 与 phyworks-1.21.1-0.1.0-neoforge.jar。

build 会运行真实 PhysX JUnit 测试，以及 releaseNativeSmoke：后者仅使用发布 JAR 内的 native、提取出的嵌套 Java 绑定和 SLF4J API 执行接触/冲量/查询，避免开发 classpath 掩盖打包遗漏。

专服验证使用独立目录，并要求 flat 测试世界、已设置的 EULA 与 loopback server.properties：

```powershell
.\gradlew.bat :1.20.1-forge:runServer -PserverSmoke '-PserverGameDir=run-smoke/1.20.1' --console=plain
.\gradlew.bat :1.21.1-neoforge:runServer -PserverSmoke '-PserverGameDir=run-smoke/1.21.1' --console=plain
.\gradlew.bat :1.20.1-forge:runServer -PwithTacz -PserverTaczSmoke '-PserverGameDir=run-smoke/1.20.1' --console=plain
.\gradlew.bat :1.21.1-neoforge:runServer -PwithTacz -PserverTaczSmoke '-PserverGameDir=run-smoke/1.21.1' --console=plain
.\gradlew.bat :1.20.1-forge:runServer -PwithAssimpLoader -PwithTacz -PserverDamageSmoke '-PdamageSmokePhase=create' '-PserverGameDir=run-smoke/1.20.1' --console=plain
.\gradlew.bat :1.20.1-forge:runServer -PwithAssimpLoader -PwithTacz -PserverDamageSmoke '-PdamageSmokePhase=restore' '-PserverGameDir=run-smoke/1.20.1' --console=plain
```

serverSmoke 只允许 project/run-smoke/ 内的目录。它验证原生场景，再通过真实服务器 tick 推进演示，检查刚体落地/显示实体姿态/240 次步进，然后停止测试服务器。缺少成功标记或出现失败标记时 Gradle 任务失败。

Mesh 破坏测试先 create 后 restore，必须使用同一个测试世界；NeoForge 改用对应任务和 run-smoke/1.21.1 目录。它用真实 TaCZ 子弹在实例上生成两个孔，再重启验证稳定 UUID、revision 和孔洞碰撞。两版本均通过；本测试没有连接图形客户端。

## 验证结果

2026-12-02 至 12-03，Windows 11 amd64：

| 验证 | 1.20.1 Forge | 1.21.1 NeoForge |
|---|---|---|
| 编译与发布打包 | 通过 | 通过 |
| JUnit，原生接触/网格/缓存测试 | 100 项通过 | 100 项通过 |
| 发布 JAR 原生执行 | 通过 | 通过 |
| 隔离开发专服加载及 80 tick 演示 | 通过 | 通过 |
| 原生错误计数 | 0 | 0 |
| 单人真实 TaCZ、碎屑设置、LOOKDEV 与光影 | Oculus 未实测 | Iris 通过 |
| 双客户端木柱碎裂与姿态同步 | 未验证 | 前两阶段通过，最终阶段未完成 |
| 生产 FML 环境加载发布 JAR | 未验证 | 未验证 |

具体证据和未验收范围见 [验证记录](docs/verification-2026-12-03.md)。一次小场景的成功结果不构成性能基准。Linux/macOS 原生库已打包，尚未在这些系统执行。

## 后续阶段

1. 跨 Mesh 支撑连接、关节、各向异性与持久局部应力损伤；当前内聚模型不是有限元。
2. 更精确的动态凹形接触及玩家与移动碎片的交互；玩家 cube 保持会话冻结。
3. 熔化相变、压力波与材料标定；当前热响应止于熔点起始。
4. 更大规模的连续射击性能测试和生产服发布包验收。
5. RigWorks Unity Rigidbody/Collider/Joint 清单导入。

AssimpLoader/Showcase 提供静态 profile 双模式、子网格/材质键和实例生命周期；PhyWorks 拥有物理、材料与 TaCZ 适配。cube 的会话冻结和客户端同步由 AssimpLoader 提供。目标与限制见 [实施清单](docs/mesh-destruction.md)、[刚体断裂](docs/dynamics-fracture.md) 和 [局部毁伤](docs/ultra-local-damage.md)。本轮未修改 RigWorks 与 TACZ 上游源码。

## 共存与授权

当前检测到 PhysicsMod 时会禁用 PhyWorks 原生场景并记录原因：双方共享进程中的 PhysX foundation/JNI 版本协调尚未实现。其他同时初始化 PhysX 的模组也需实际验证，不能直接共用原生指针。

检测到 TaCZ-Ballistic（visceral_block_holes）时，PhyWorks 让出 TaCZ trace hooks，关闭自己的 TaCZ 适配，避免两个 Redirect 冲突和重复扣能。通用物理 API 保持可用；这不是两套弹道系统共同处理同一命中的兼容实现。

PhyWorks 采用 MIT；上游绑定和 SDK 的来源与通知见 [第三方声明](docs/THIRD_PARTY_NOTICES.md)。未复制恢复版 PhysicsMod 的模组实现代码。
