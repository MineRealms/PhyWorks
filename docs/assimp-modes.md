# 模型、材料与弹道配置

## 工程与生命周期

AssimpLoader 提供库接口，Showcase 演示注册实例；PhyWorks 管理材料和物理世界。
`CUBE` 使用拟合盒体做原生简化碰撞，`MESH` 使用原始静态子网格做原生挡弹。
两种模式下玩家移动都继续使用 AssimpLoader 的 cube。

定义放在服务端数据包（世界的 datapacks 目录），不是客户端资源包。
开启服务器/单人世界时冻结配置；`/reload`、F3+T 和 LookDev 编辑不会改动活动世界的碰撞、材料或弹丸规则。
下次服务器重启/重进世界读取新版本。客户端源碰撞由 AssimpLoader 会话快照同步。
实例损伤是另一个生命周期，目前尚未实现损伤存档和拓扑同步。

## Mesh Profile

`data/example/assimp_mesh_collisions/wood_column.json`：

```json
{
  "version": 1,
  "model": "example:assimp_collision_models/models/wood_column.gltf",
  "physicsMode": "MESH",
  "cubeSize": 0.125,
  "fill": "solid",
  "meshIncludes": ["*"],
  "meshExcludes": ["Decoration*"],
  "meshRules": [{"mesh": "Column*", "cubeSize": 0.0625}],
  "materialRules": [
    {"mesh": "Column*", "surface": "phyworks:wood"},
    {"mesh": "Band*", "surface": "phyworks:steel"}
  ]
}
```

模型资源置于 `data/example/assimp_collision_models/models/wood_column.gltf`。
完整 profile 结构与注册方式以相邻 AssimpLoader 的
`docs/guides/MESH_COLLISION_PROFILES.md` 为准。MESH 不接收动态蒙皮。
规则支持 mesh/node/sourceMaterial glob，最后一条匹配的材质规则生效。

## 物理材料

`data/example/phyworks_materials/soft_wood.json`：

```json
{
  "densityKgM3": 700,
  "staticFriction": 0.7,
  "dynamicFriction": 0.55,
  "restitution": 0.08,
  "hardnessMPa": 20,
  "yieldStrengthMPa": 10,
  "penetrationResistance": 0.35,
  "ricochetAngleDegrees": 10,
  "spallFactor": 0.12,
  "fragmentationThresholdJ": 90,
  "impactEffect": "WOOD"
}
```

这些是可调的游戏近似值，未经真实弹道标定。`spallFactor` 和
`fragmentationThresholdJ` 已存储，但尚未驱动游戏实例的结构断裂。
`impactEffect` 支持 NONE、DUST、WOOD、STONE、GLASS、SPARKS，原版粒子每次最多 16 个，
每维度每 tick 最多 256 个。它不提供动态光照或新 shader pass。

## 弹丸与总开关

`data/tacz/phyworks_ballistics/9mm.json`：

```json
{"massGrams":8,"diameterMm":9,"penetrationFactor":1,"ricochetRetention":0.45}
```

该路径对应 `tacz:9mm`；也可以用枪械 ID，优先级为枪械覆盖、弹药覆盖、默认 8g/9mm。
速度读取活动 TaCZ 弹丸，按 blocks/tick × 20 换算 m/s。

`data/phyworks/phyworks_ballistics/settings.json`：

```json
{
  "enabled": true,
  "penetration": true,
  "ricochet": true,
  "impulse": true,
  "particles": true,
  "logHits": false,
  "resistanceScale": 1,
  "fallbackThicknessM": 0.02,
  "maxThicknessM": 4,
  "minEnergyJ": 1,
  "maxInteractions": 8,
  "maxTraceM": 256
}
```

阻力近似为强度 × 弹丸面积 × 实际厚度，再乘材质、服务器与穿甲系数。
损失能量转换剩余速度和动量差；在命中点施加冲量时会产生转矩。
每 tick 最多处理配置数量的后续碰撞；连续穿透和反弹保留剩余飞行时间。
非闭合 Mesh 的缺失出口可能使用显式回退厚度，这不等于真实薄壁计算。
爆炸弹仍由 TaCZ 处理一次，PhyWorks 尚未增加爆炸碎裂。

## Java / KubeJS

KubeJS 的 startup_scripts 可调用相同 Java 注册接口：

```javascript
const Materials = Java.loadClass('cn.minerealms.phyworks.minecraft.PhysicsMaterials')
const Ballistics = Java.loadClass('cn.minerealms.phyworks.minecraft.BallisticsData')
Materials.register('example:soft_wood', JSON.stringify({
  densityKgM3: 700, yieldStrengthMPa: 10, penetrationResistance: 0.35, impactEffect: 'WOOD'
}))
Ballistics.register('tacz:9mm', JSON.stringify({massGrams: 8, diameterMm: 9}))
```

Java 直接调用同样的 `register`，或注册不可变 `PhysicsMaterial`。
优先级：内置默认值、Java/KubeJS 注册、数据包。每会话最多 128 材料、256 弹道条目，
单 JSON 64 KiB；未知字段、非有限数字和超预算输入被拒绝。
不提供每物理子步执行 JavaScript 的入口。原生刚体创建/销毁必须在场景所有者线程。

## LookDev

安装 PhyWorks 和 AssimpLoader 后，工作台出现 PhyWorks 的 Collision、Materials、
Ballistics、Debug 面板。编辑 profile 模式、逐 mesh 网格间距、选择规则、材质与弹药覆盖；
Debug 构建有预算的缓存线框。导出服务端数据包时一并生成静态 glTF 源数据。
将导出结果部署到服务器，下次启动才生效。面板内的损伤/结构断裂编辑尚未实现。
