# PhyWorks

独立的 Minecraft 原生物理基础设施。当前版本 0.1.0 完成 PhysX 接入阶段，目标为 Forge 1.20.1 / NeoForge 1.21.1，使用 Stonecutter 共享源码。

## 当前可用

- PhysX 5.2.1 / physx-jni 2.2.2，CPU 解算；发布包自带配套 native。
- 与 Minecraft 无关的 Java API：静态、运动学、动态刚体，多个局部 Box 组成的复合碰撞体，接触材质，质量与惯性，冲量，姿态与最近射线命中。
- 服务端按维度按需创建场景；60 Hz 固定步进，每个 Minecraft tick 最多补算 4 步。
- 世界与句柄隔离、线程限制、关闭时资源释放、刚体/形状/材质数量预算。
- 临时金块刚体演示：对周围加载地形做有限碰撞快照，用原版 BlockDisplay 显示姿态；30 秒后清理，不写入世界存档。
- 原生初始化/错误、场景关闭、演示创建日志和可切换的运行汇总。

## 游戏内诊断

以下命令要求权限等级 2：

| 命令 | 行为 |
|---|---|
| /phyworks status | 查看后端可用性与场景数量 |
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
BodyState state = world.state(body);
// The owner must remove the body when its gameplay object is removed.
world.removeBody(body);
```

API 使用米、千克、秒；Box 尺寸为半边长。每个场景使用局部原点；当前服务端场景以世界出生点为原点，支持其周围每轴 8192 米范围。独立后端场景可以通过 WorldSettings 指定其他原点。跨区域场景迁移尚未实现。

## 构建与测试

需要 JDK 17 和 21，可由 Gradle toolchain 查找。使用与相邻 AssimpLoader 工程一致的 ModDevGradle 2.0.148 / Stonecutter 0.9.8。

```powershell
.\gradlew.bat buildAndCollect --console=plain
```

生成 build/distributions/phyworks-1.20.1-0.1.0-forge.jar 与 phyworks-1.21.1-0.1.0-neoforge.jar。

build 会运行真实 PhysX JUnit 测试，以及 releaseNativeSmoke：后者仅使用发布 JAR 内的 native、提取出的嵌套 Java 绑定和 SLF4J API 执行接触/冲量/查询，避免开发 classpath 掩盖打包遗漏。

专服验证使用独立目录，并要求 flat 测试世界、已设置的 EULA 与 loopback server.properties：

```powershell
.\gradlew.bat :1.20.1-forge:runServer -PserverSmoke '-PserverGameDir=run-smoke/1.20.1' --console=plain
.\gradlew.bat :1.21.1-neoforge:runServer -PserverSmoke '-PserverGameDir=run-smoke/1.21.1' --console=plain
```

serverSmoke 只允许 project/run-smoke/ 内的目录。它验证原生场景，再通过真实服务器 tick 推进演示，检查刚体落地/显示实体姿态/240 次步进，然后停止测试服务器。缺少成功标记或出现失败标记时 Gradle 任务失败。

## 验证结果

2026-12-02 至 12-03，Windows 11 amd64：

| 验证 | 1.20.1 Forge | 1.21.1 NeoForge |
|---|---|---|
| 编译与发布打包 | 通过 | 通过 |
| JUnit，8 项/目标 | 通过 | 通过 |
| 发布 JAR 原生执行 | 通过 | 通过 |
| 隔离开发专服加载及 80 tick 演示 | 通过 | 通过 |
| 原生错误计数 | 0 | 0 |
| 客户端截图、多人追踪、Iris/Oculus | 未验证 | 未验证 |
| 生产 FML 环境加载发布 JAR | 未验证 | 未验证 |

一次小场景的成功结果不构成性能基准。Linux/macOS 原生库已打包，尚未在这些系统执行。

## 后续阶段

1. AssimpLoader Mesh/cube 烘焙适配、玩家移动碰撞和正式区块碰撞桥接。
2. JSON/Java/KubeJS profile、世界会话冻结和服务器碰撞缓存同步。
3. RigWorks Unity Rigidbody/Collider/Joint 清单转换。
4. 通用弹丸材料响应和可选 TACZ 适配，贯穿、跳弹及单一爆炸处理。
5. 稀疏弹孔、破片连接图、预烘焙/实时混合破坏、状态保存和多人同步。

这些功能尚未实现，具体合同见 [调研报告](docs/research-report.zh-CN.md)。AssimpLoader、AssimpShowcase、RigWorks 与 TACZ 本轮未修改。

## 共存与授权

当前检测到 PhysicsMod 时会禁用 PhyWorks 原生场景并记录原因：双方共享进程中的 PhysX foundation/JNI 版本协调尚未实现。其他同时初始化 PhysX 的模组也需实际验证，不能直接共用原生指针。

PhyWorks 采用 MIT；上游绑定和 SDK 的来源与通知见 [第三方声明](docs/THIRD_PARTY_NOTICES.md)。未复制恢复版 PhysicsMod 的模组实现代码。
