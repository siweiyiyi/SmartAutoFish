# SmartAutoFish — 开发期游戏内自测（仅 1.21.1）

`DevSelfTest.java` 是 1.3.0 发布前用来在真实客户端里跑通自动钓鱼全流程的自动化自测脚本。
它**不在发布 jar 里**，存放在本目录，需要时手动挂回 1.21.1 模块的源码再跑。

## 它验证什么

| 用例 | 场景 | 期望 |
|------|------|------|
| P1 主手连续钓鱼 | 主手鱼竿、目标清单为空，连续抛竿 | 至少钓到 1 件战利品并自动重抛 |
| P2 目标物品自动停止 | 目标清单 = 鳕鱼（cod） | 钓到 cod 后 handler 自动停止（`isEnabled()==false`） |
| P3 副手鱼竿 | 鱼竿放副手 | 同样能抛竿、收杆、钓到战利品 |

自测在单人存档里用集成服务端控制台权限（`performPrefixedCommand`，权限 4）搭建水域/石台/发放鱼竿，
不依赖玩家手动操作，也不依赖"允许作弊"开关。PASS/FAIL 与全部日志写入 `fabric-1.21.1/run/selftest-result.txt`，
跑完后客户端自动 `System.exit(0)`。

## 怎么跑

1. 把 `DevSelfTest.java` 复制到 `fabric-1.21.1/src/main/java/com/smartautofish/DevSelfTest.java`。
2. 在 `fabric-1.21.1/src/main/java/com/smartautofish/SmartAutoFishMod.java` 的 `onInitializeClient()` 末尾、`LOGGER.info(...初始化完成...)` 之前加：

```java
        // 开发期游戏内自动验证：只有设置环境变量 SAF_SELFTEST=1 时才挂载
        if ("1".equals(System.getenv("SAF_SELFTEST"))) {
            LOGGER.info("[SmartAutoFish] DevSelfTest enabled (SAF_SELFTEST=1)");
            ClientTickEvents.END_CLIENT_TICK.register(DevSelfTest::tick);
        }
```

3. 设置环境变量 `SAF_SELFTEST=1`，在 `fabric-1.21.1` 目录执行 `gradle runClient`（JDK 21，Gradle 8.10）。
   自测会自己在标题界面打开 `New World` 世界并开始。
4. 查看 `fabric-1.21.1/run/selftest-result.txt`。

## 1.3.0 实测结果（2026-12）

```
P1 PASS gains=2 casts=2 reels=2
P2 PASS gains=1 stopped=true
P3 PASS gains=1 casts=1 reels=1
GAINS [P1 stick x1, P1 cod x1, P2 cod x1, P3 lily_pad x1]
```

（P1 钓到 stick + cod，P2 钓到 cod 后停止，P3 用副手鱼竿钓到 lily_pad。）

跑完请把 `DevSelfTest.java` 从模块源码里删掉、去掉上面那段 hook，再出发布 jar。