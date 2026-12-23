# Smart Auto Fish — 智能自动钓鱼

Minecraft 自动钓鱼模组：Java 版（Fabric，客户端模组）与基岩版（Addon）双版本。
自动检测鱼咬钩、自动收杆抛竿，可按物品清单"钓到目标即停"，带游戏内配置界面。

作者：**siweiyiyi** ｜ 许可证：[MIT](LICENSE)

## 功能特性

- 自动检测鱼咬钩并收杆，收杆后自动重抛
- 自选目标掉落物清单：钓到清单内物品后自动停止
- 游戏内可视化配置界面（勾选目标物品）
- 主手 / 副手鱼竿都可用；副手鱼竿同样能收杆
- 浮标未入水、等待咬钩超时会自动收杆重抛
- 收杆反应延迟 2–4 tick、重抛间隔 15–35 tick（随机化，不是机械定值）
- 纯客户端模组，服务端不需要安装
- 钓鱼统计记录

## 支持的版本（1.3.0）

| 模块 | 编译目标 | 发布的 jar 覆盖 | Java | Loom |
|------|---------|----------------|------|------|
| `fabric-1.21.1` | 1.21.1 | 1.21.1 | 21 | 1.8.9 |
| `fabric-1.21.2` | 1.21.8 | 1.21.2 – 1.21.8 | 21 | 1.10.1 |
| `fabric-1.21.9` | 1.21.10 | 1.21.9 – 1.21.10 | 21 | 1.13.3 |
| `fabric-1.21.11` | 1.21.11 | 1.21.11 | 21 | 1.13.3 |
| `fabric-26.1` | 26.1.2 | 26.1 – 26.1.2 | 25 | 1.18.2 |
| `fabric-26.2` | 26.2 | 26.2 | 25 | 1.18.2 |
| `fabric-26.3` | 26.3 | 26.3 | 25 | 1.18.2 |

基岩版：`bedrock/` 目录为行为包 + 资源包（脚本 API `@minecraft/server` 1.14.0）。把 `behavior_pack` 与 `resource_pack` 两个文件夹一起压缩成 zip、扩展名改为 `.mcaddon`，即可直接导入。

依赖版本（Loader / Fabric API / Minecraft）见各模块自己的 `gradle.properties`。

## 安装与使用

### Java 版（Fabric）

1. 安装对应版本的 Fabric Loader 与 Fabric API
2. 把对应版本的 `smartautofish-<MC版本>-1.3.0.jar` 放进 `mods` 文件夹
3. 启动游戏

按键：

- **V**：开 / 关自动钓鱼
- **I**（手持鱼竿时）：打开目标物品配置界面，勾选想要的目标物品，钓到后自动停止

### 基岩版（Addon）

1. 将 `bedrock/behavior_pack` 和 `bedrock/resource_pack` 导入世界（或直接安装 `.mcaddon`）
2. 开启「假日创作者」和「Beta API」实验性功能
3. 手持鱼竿时自动提示咬钩；聊天命令：`!fish help` / `!fish target <物品>` / `!fish list` / `!fish stats` / `!fish items`

## 目录结构

```
SmartAutoFish/
├── fabric-1.21.1/ … fabric-26.3/   7 个独立的 Fabric Gradle 工程（各自含 settings.gradle / build.gradle / gradle.properties）
│   └── src/main/java/com/smartautofish/
│       ├── SmartAutoFishMod.java   入口：注册按键、挂载 tick、初始化配置
│       ├── AutoFishHandler.java    状态机：抛竿/等咬钩/收杆/等战利品/重抛/停止
│       ├── config/ModConfig.java   配置读写（目标清单、开关等）
│       └── gui/ConfigScreen.java   配置界面
├── bedrock/                        基岩版行为包 + 资源包
├── dev-selftest/                   1.21.1 开发期游戏内自动化自测（不随发布 jar 分发）
├── VERSIONS.md                     已构建版本产物清单
├── LICENSE                         MIT
└── README.md
```

> 仓库根目录**没有**聚合构建：每个 `fabric-*` 都是独立 Gradle 工程，进入对应目录单独构建。

## 构建

```bash
cd fabric-1.21.1          # 或任意 fabric-* 模块
gradle build              # 产物：build/libs/smartautofish-1.3.0.jar
```

- 1.21.x 模块：JDK 21；`fabric-1.21.1` 用 Gradle 8.10，其余 1.21.x 用 Gradle 9.x
- 26.x 模块：JDK 25（Gradle 9.x；如果 Gradle 本身跑在 JDK 21 上，加 `-Dorg.gradle.java.home=<jdk25 路径>`）
- 首次构建需要联网下载 Loom / Minecraft / Fabric API 依赖

## 游戏内验证

1.3.0 在 Minecraft 1.21.1 开发客户端（`gradle runClient`）里做过自动化自测，脚本与步骤见 [`dev-selftest/README.md`](dev-selftest/README.md)：

| 用例 | 结果 |
|------|------|
| P1 主手连续钓鱼 | PASS（钓到 stick、cod 各 1，自动重抛） |
| P2 钓到目标物品自动停止 | PASS（钓到 cod 后自动停止） |
| P3 副手鱼竿 | PASS（钓到 lily_pad） |

## 更新日志

### 1.3.0

- 咬钩判定改用原版公开的实体同步数据 API（`SynchedEntityData#getNonDefaultValues()`），移除全部反射调用
- 记录抛竿所用的手，修复副手鱼竿收不了杆
- 收杆后先等战利品飞进背包再判定钓获，不再漏报 / 漏判目标物品
- 收杆反应延迟 2–4 tick、重抛间隔 15–35 tick，均为随机值
- 浮标未入水 / 等待咬钩超时会自动收杆重抛；开启后自动抛竿
- 配置界面的可钓物品清单按原版战利品表修正（补齐皮革靴子、竹子等）

## 许可证

[MIT](LICENSE) © 2026 siweiyiyi