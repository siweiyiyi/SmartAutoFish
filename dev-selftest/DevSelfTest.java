package com.smartautofish;

import com.smartautofish.config.ModConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.io.File;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 开发期游戏内自动验证（仅当环境变量 SAF_SELFTEST=1 时由 SmartAutoFishMod 挂到 END_CLIENT_TICK）。
 *
 * <p>流程：进入世界后传送到高空自建水池 → P1 主手钓鱼至少 2 次（验证自动抛竿 / 咬钩收杆 / 自动重抛 / 战利品入包）
 * → P2 把所有可钓物品设为目标（验证钓到目标自动停止）→ P3 鱼竿只放副手（验证副手收杆）→ 写结果文件并退出。</p>
 */
public final class DevSelfTest {

    private static final List<String> LOG = new ArrayList<>();
    private static final List<String> GAINS = new ArrayList<>();
    private static final List<String> SETUP = new ArrayList<>(Arrays.asList(
            "WAIT 40",
            "time set day",
            "weather clear",
            "gamerule doDaylightCycle false",
            "gamerule doWeatherCycle false",
            "gamerule doMobSpawning false",
            "forceload add -24 -24 24 24",
            "WAIT 40",
            "fill -20 200 -20 20 205 20 minecraft:air",
            "fill -20 197 -20 20 199 20 minecraft:water",
            "fill -1 200 -8 1 200 -5 minecraft:stone",
            "WAIT 20",
            "item replace entity @s hotbar.0 with minecraft:fishing_rod",
            "item replace entity @s weapon.offhand with minecraft:air",
            "tp @s 0.5 201 -5.5 0 25",
            "WAIT 20"
    ));
    /** 原版 1.21.x 钓鱼战利品表（与 ConfigScreen.FISHING_DROPS 一致）。 */
    private static final List<String> LOOT_IDS = Arrays.asList(
            "minecraft:cod", "minecraft:salmon", "minecraft:tropical_fish", "minecraft:pufferfish",
            "minecraft:lily_pad", "minecraft:leather_boots", "minecraft:leather", "minecraft:bone",
            "minecraft:potion", "minecraft:string", "minecraft:fishing_rod", "minecraft:bowl",
            "minecraft:stick", "minecraft:ink_sac", "minecraft:tripwire_hook", "minecraft:rotten_flesh",
            "minecraft:bamboo", "minecraft:name_tag", "minecraft:saddle", "minecraft:bow", "minecraft:book",
            "minecraft:nautilus_shell"
    );

    private static String phase = "WAIT_WORLD";
    private static int phaseTick = 0;
    private static int totalTick = 0;
    private static int setupIndex = 0;
    private static int setupAttempts = 0;
    private static int titleTicks = 0;
    private static int cmdCooldown = 0;
    private static int waitLeft = 0;

    private static Map<String, Integer> invPrev = new HashMap<>();
    private static boolean prevHook = false;

    private static int p1Casts = 0, p1Reels = 0, p1Gains = 0;
    private static int p2Casts = 0, p2Gains = 0;
    private static boolean p2Stopped = false;
    private static int p3Casts = 0, p3Reels = 0, p3Gains = 0;
    private static boolean p3Started = false;
    private static boolean p3SetupSent = false;
    private static int p3SetupStep = 0;
    private static int p3SetupCooldown = 0;

    private static final int P1_TIMEOUT = 2600;
    private static final int P2_TIMEOUT = 2600;
    private static final int P3_TIMEOUT = 2600;
    private static boolean finished = false;

    private DevSelfTest() {
    }

    private static void note(String s) {
        String line = "[" + totalTick + "][" + phase + "] " + s;
        LOG.add(line);
        SmartAutoFishMod.LOGGER.info("[SELFTEST] {}", line);
    }

    /**
     * 用单人存档自带的集成服务端、以控制台权限（4）执行一条原版指令来搭测试场地。
     * 这样不依赖世界是否开启作弊、也不需要 /op，并且指令反馈不会刷到客户端聊天栏。
     * 注意：集成服务端有自己的线程，所以投递到服务端线程执行。
     */
    private static boolean runServerCommand(Minecraft mc, String cmd) {
        var server = mc.getSingleplayerServer();
        if (server == null) return false;
        server.execute(() -> {
            var players = server.getPlayerList().getPlayers();
            if (players.isEmpty()) return;
            var sp = players.get(0);
            server.getCommands().performPrefixedCommand(
                    server.createCommandSourceStack().withEntity(sp).withPermission(4), cmd);
        });
        return true;
    }

    private static Map<String, Integer> snapshot(LocalPlayer p) {
        Map<String, Integer> m = new HashMap<>();
        for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
            ItemStack st = p.getInventory().getItem(i);
            if (!st.isEmpty()) {
                String key = BuiltInRegistries.ITEM.getKey(st.getItem()).toString();
                m.merge(key, st.getCount(), Integer::sum);
            }
        }
        return m;
    }

    public static void tick(Minecraft mc) {
        if (finished) return;
        totalTick++;
        LocalPlayer p = mc.player;
        // 离开世界（退回标题等）：重置状态，下次进世界从头再来
        if (p == null || mc.level == null || p.connection == null) {
            if (!phase.equals("WAIT_WORLD")) {
                note("left world -> reset selftest state");
                phase = "WAIT_WORLD";
                phaseTick = 0; setupIndex = 0; cmdCooldown = 0; waitLeft = 0;
                setupAttempts = 0;
            }
            // 标题界面：3 秒后自动打开自测存档，不依赖鼠标点击
            if (mc.level == null && mc.screen instanceof TitleScreen) {
                titleTicks++;
                if (titleTicks == 60) {
                    note("title screen -> auto open world 'New World'");
                    mc.createWorldOpenFlows().openWorld("New World", () -> note("openWorld failed"));
                }
            }
            return;
        }
        titleTicks = 0;
        if (mc.screen != null) return; // 还在菜单 / 世界加载界面

        AutoFishHandler handler = SmartAutoFishMod.getHandler();

        // ---------- 等待进入世界 ----------
        if (phase.equals("WAIT_WORLD")) {
            phaseTick++;
            if (phaseTick < 20) return;
            note("in world, player pos=" + String.format("%.2f/%.2f/%.2f", p.getX(), p.getY(), p.getZ()));
            phase = "SETUP";
            phaseTick = 0;
            setupIndex = 0;
            cmdCooldown = 0;
            waitLeft = 0;
            return;
        }

        // ---------- 搭建测试场地 ----------
        if (phase.equals("SETUP")) {
            if (waitLeft > 0) { waitLeft--; return; }
            if (setupIndex >= SETUP.size()) {
                // 命令发出后等一会儿回包，再核对是否真的生效
                phase = "VERIFY_SETUP";
                phaseTick = 0;
                return;
            }
            String cmd = SETUP.get(setupIndex);
            if (cmd.startsWith("WAIT ")) {
                waitLeft = Integer.parseInt(cmd.substring(5).trim());
                setupIndex++;
                return;
            }
            if (cmdCooldown > 0) { cmdCooldown--; return; }
            boolean sent = runServerCommand(mc, cmd);
            note((sent ? "srvcmd /" : "cmd failed (no integrated server) /") + cmd);
            setupIndex++;
            cmdCooldown = 3;
            return;
        }

        // ---------- 核对场地是否搭建成功（作弊权限打开前命令会被服务端忽略，这里自动重试） ----------
        if (phase.equals("VERIFY_SETUP")) {
            phaseTick++;
            p.getInventory().selected = 0; // 选到 hotbar.0（鱼竿放这里）
            if (phaseTick < 15) return;
            boolean onArena = p.getY() > 190.0 && p.getMainHandItem().is(Items.FISHING_ROD);
            if (onArena) {
                setupAttempts = 0;
                startP1(mc, p, handler);
            } else {
                setupAttempts++;
                note("setup not applied (y=" + String.format("%.1f", p.getY()) + " mainRod=" + p.getMainHandItem().is(Items.FISHING_ROD)
                        + "), attempt " + setupAttempts + " -> retry in 40 ticks (cheats may be OFF)");
                if (setupAttempts >= 25) {
                    note("give up: setup never applied (no command permission?)");
                    finish(mc);
                } else {
                    phase = "SETUP";
                    phaseTick = 0;
                    setupIndex = 0;
                    cmdCooldown = 0;
                    waitLeft = 40;
                }
            }
            return;
        }

        // ---------- 状态观测 ----------
        FishingHook hook = p.fishing;
        boolean hookNow = hook != null;
        Map<String, Integer> invNow = snapshot(p);

        if (hook != null && totalTick % 10 == 0) {
            note(String.format("[DBG] hook pos=%.2f/%.2f/%.2f inWater=%s onGround=%s vel=%.2f/%.2f/%.2f block=%s nd=%s",
                    hook.getX(), hook.getY(), hook.getZ(), hook.isInWater(), hook.onGround(),
                    hook.getDeltaMovement().x, hook.getDeltaMovement().y, hook.getDeltaMovement().z,
                    mc.level.getBlockState(hook.blockPosition()), hook.getEntityData().getNonDefaultValues()));
        }

        List<String> newGains = new ArrayList<>();
        for (Map.Entry<String, Integer> e : invNow.entrySet()) {
            int delta = e.getValue() - invPrev.getOrDefault(e.getKey(), 0);
            if (delta > 0) newGains.add(e.getKey() + " x" + delta);
        }
        invPrev = invNow;

        // ---------- P1：主手连续钓鱼 ----------
        if (phase.equals("P1")) {
            phaseTick++;
            if (hookNow && !prevHook) { p1Casts++; note("hook appeared (casts=" + p1Casts + ")"); }
            if (!hookNow && prevHook) { p1Reels++; note("hook gone (reels=" + p1Reels + ")"); }
            for (String g : newGains) {
                p1Gains++;
                GAINS.add("P1 " + g);
                note("GAIN " + g);
            }
            prevHook = hookNow;

            if (p1Gains >= 2 && p1Casts >= 2) {
                note("P1 done: gains=" + p1Gains + " casts=" + p1Casts + " reels=" + p1Reels);
                startP2(p);
            } else if (phaseTick > P1_TIMEOUT) {
                note("P1 timeout: gains=" + p1Gains + " casts=" + p1Casts + " reels=" + p1Reels + " enabled=" + handler.isEnabled());
                startP2(p);
            }
            return;
        }

        // ---------- P2：全部战利品设为目标 → 钓到即自动停止 ----------
        if (phase.equals("P2")) {
            phaseTick++;
            if (hookNow && !prevHook) { p2Casts++; note("hook appeared (casts=" + p2Casts + ")"); }
            if (!hookNow && prevHook) { note("hook gone"); }
            prevHook = hookNow;

            if (!p2Stopped) {
                for (String g : newGains) {
                    p2Gains++;
                    GAINS.add("P2 " + g);
                    note("GAIN " + g);
                }
                if (p2Gains > 0) {
                    // 给 handler 的 stop() 留出同一 tick 内生效的时间：下一 tick 再判定
                    if (!handler.isEnabled()) {
                        p2Stopped = true;
                        note("P2 stop confirmed: handler.isEnabled()=false after gain");
                    }
                }
                if (phaseTick > P2_TIMEOUT) {
                    note("P2 timeout: gains=" + p2Gains + " enabled=" + handler.isEnabled());
                    startP3(p);
                }
            } else {
                // 等 5 tick 稳定后进入 P3
                if (phaseTick > 0 && p2DoneTick == 0) p2DoneTick = phaseTick;
                if (phaseTick - p2DoneTick >= 5) {
                    startP3(p);
                }
            }
            return;
        }

        // ---------- P3：鱼竿只放副手 ----------
        if (phase.equals("P3")) {
            phaseTick++;
            if (!p3SetupSent) {
                // 依次执行：主手清空 → 副手放鱼竿 → 等 20 tick 后验证
                if (p3SetupCooldown > 0) { p3SetupCooldown--; return; }
                if (p3SetupStep == 0) {
                    runServerCommand(mc, "item replace entity @s hotbar.0 with minecraft:air");
                    note("srvcmd /item replace hotbar.0 air");
                    p3SetupStep = 1;
                    p3SetupCooldown = 5;
                } else if (p3SetupStep == 1) {
                    runServerCommand(mc, "item replace entity @s weapon.offhand with minecraft:fishing_rod");
                    note("srvcmd /item replace weapon.offhand fishing_rod");
                    p3SetupStep = 2;
                    p3SetupCooldown = 25;
                } else {
                    boolean mainRod = p.getMainHandItem().is(Items.FISHING_ROD);
                    boolean offRod = p.getOffhandItem().is(Items.FISHING_ROD);
                    note("P3 hand check: mainRod=" + mainRod + " offRod=" + offRod + " selected=" + p.getInventory().selected);
                    if (offRod && !mainRod) {
                        p3SetupSent = true;
                        invPrev = snapshot(p);
                        prevHook = p.fishing != null;
                        for (String id : LOOT_IDS) ModConfig.setTargetItem(id, false);
                        if (!handler.isEnabled()) handler.toggle();
                        p3Started = handler.isEnabled();
                        note("P3 handler toggled, enabled=" + handler.isEnabled());
                    } else {
                        note("P3 setup failed (hand mismatch), retry");
                        p3SetupStep = 0;
                        p3SetupCooldown = 20;
                    }
                }
                return;
            }

            if (hookNow && !prevHook) { p3Casts++; note("hook appeared (casts=" + p3Casts + ")"); }
            if (!hookNow && prevHook) { p3Reels++; note("hook gone (reels=" + p3Reels + ")"); }
            prevHook = hookNow;
            for (String g : newGains) {
                p3Gains++;
                GAINS.add("P3 " + g);
                note("GAIN " + g);
            }
            if (p3Gains >= 1) {
                note("P3 done: gains=" + p3Gains + " casts=" + p3Casts + " reels=" + p3Reels);
                finish(mc);
            } else if (phaseTick > P3_TIMEOUT) {
                note("P3 timeout: gains=" + p3Gains + " casts=" + p3Casts + " reels=" + p3Reels + " enabled=" + handler.isEnabled());
                finish(mc);
            }
            return;
        }
    }

    private static int p2DoneTick = 0;

    private static void startP1(Minecraft mc, LocalPlayer p, AutoFishHandler handler) {
        p.getInventory().selected = 0;
        boolean mainRod = p.getMainHandItem().is(Items.FISHING_ROD);
        note("arena ready. mainRod=" + mainRod + " offRod=" + p.getOffhandItem().is(Items.FISHING_ROD)
                + " pos=" + String.format("%.2f/%.2f/%.2f", p.getX(), p.getY(), p.getZ())
                + " rot=" + p.getYRot() + "/" + p.getXRot());
        for (String id : LOOT_IDS) ModConfig.setTargetItem(id, false);
        invPrev = snapshot(p);
        prevHook = p.fishing != null;
        if (!handler.isEnabled()) handler.toggle();
        note("P1 handler toggled, enabled=" + handler.isEnabled());
        phase = "P1";
        phaseTick = 0;
        p1Casts = 0; p1Reels = 0; p1Gains = 0;
    }

    private static void startP2(LocalPlayer p) {
        phase = "P2";
        phaseTick = 0;
        p2Casts = 0; p2Gains = 0; p2Stopped = false; p2DoneTick = 0;
        for (String id : LOOT_IDS) ModConfig.setTargetItem(id, true);
        note("P2 all " + LOOT_IDS.size() + " loot items set as targets; handler enabled=" + SmartAutoFishMod.getHandler().isEnabled());
    }

    private static void startP3(LocalPlayer p) {
        phase = "P3";
        phaseTick = 0;
        p3Casts = 0; p3Reels = 0; p3Gains = 0; p3SetupSent = false; p3SetupStep = 0; p3SetupCooldown = 0; p3Started = false;
        invPrev = snapshot(p);
        prevHook = p.fishing != null;
        for (String id : LOOT_IDS) ModConfig.setTargetItem(id, false);
        note("P3 begin; handler enabled=" + SmartAutoFishMod.getHandler().isEnabled());
    }

    private static void finish(Minecraft mc) {
        if (finished) return;
        finished = true;
        AutoFishHandler handler = SmartAutoFishMod.getHandler();
        boolean p1Pass = p1Gains >= 2 && p1Casts >= 2;
        boolean p1Partial = p1Gains >= 1;
        boolean p2Pass = p2Gains >= 1 && p2Stopped;
        boolean p3Pass = p3Gains >= 1;
        StringBuilder sb = new StringBuilder();
        sb.append("SmartAutoFish 1.3.0 in-game selftest (MC 1.21.1, dev client)\n");
        sb.append("P1 main-hand continuous fishing (need >=2 catches & >=2 casts): ").append(p1Pass ? "PASS" : (p1Partial ? "PARTIAL" : "FAIL"))
                .append("  gains=").append(p1Gains).append(" casts=").append(p1Casts).append(" reels=").append(p1Reels).append("\n");
        sb.append("P2 stop-on-target-item: ").append(p2Pass ? "PASS" : "FAIL")
                .append("  gains=").append(p2Gains).append(" stopped=").append(p2Stopped).append(" enabledAtEnd=").append(handler.isEnabled()).append("\n");
        sb.append("P3 off-hand fishing rod full cycle (need >=1 catch): ").append(p3Pass ? "PASS" : "FAIL")
                .append("  gains=").append(p3Gains).append(" casts=").append(p3Casts).append(" reels=").append(p3Reels).append("\n");
        sb.append("GAINS: ").append(GAINS).append("\n\n");
        sb.append("LOG:\n");
        for (String l : LOG) sb.append(l).append("\n");
        String result = sb.toString();
        try {
            File f = new File(mc.gameDirectory, "selftest-result.txt");
            try (PrintWriter pw = new PrintWriter(f, StandardCharsets.UTF_8)) {
                pw.print(result);
            }
            note("result written: " + f.getAbsolutePath());
        } catch (Exception e) {
            SmartAutoFishMod.LOGGER.error("[SELFTEST] write result failed", e);
        }
        SmartAutoFishMod.LOGGER.info("[SELFTEST] SUMMARY\n{}", result);
        // 异步退出，留时间把日志刷出去
        new Thread(() -> {
            try { Thread.sleep(1500); } catch (InterruptedException ignored) { }
            System.exit(0);
        }, "saf-selftest-exit").start();
    }
}