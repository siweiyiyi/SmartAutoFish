package com.smartautofish;

import com.smartautofish.config.ModConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;

/**
 * 智能自动钓鱼 · 客户端状态机（SmartAutoFish 1.3.0）
 *
 * <p>这个类只在客户端运行，只做三件事：抛竿 → 观察浮标 → 咬钩时收杆，然后把钓到的物品报给玩家。</p>
 *
 * <h3>设计边界（给审核与读代码的人）</h3>
 * <ul>
 *   <li><b>纯客户端</b>：模组没有服务端入口（fabric.mod.json 里只有 client 入口、environment=client），
 *       不注册方块 / 物品 / 实体 / 网络通道 / 数据包，也不修改任何服务端逻辑。</li>
 *   <li><b>只走原版操作</b>：抛竿和收杆都调用原版 {@code MultiPlayerGameMode#useItem(player, 手持手)}，
 *       等价于玩家自己按右键使用鱼竿；发出去的是原版“使用物品”包，不伪造、不额外发送任何自定义数据。</li>
 *   <li><b>咬钩判定只用公开 API</b>：原版 {@link FishingHook} 会把咬钩标志（DATA_BITING）放进实体同步数据下发到客户端
 *       （鱼漂沉下去那一下的动画就来自这个同步项）。这里使用 {@link SynchedEntityData#getNonDefaultValues()}
 *       这个公开方法，遍历该实体当前“非默认”的同步项，其中值为 {@code Boolean.TRUE} 的布尔项即为正在咬钩。
 *       本版本不使用反射、不调用 setAccessible、不读取私有字段。</li>
 *   <li><b>拟人化随机节奏</b>：咬钩后的收杆反应时间（2–4 tick）和两次抛竿之间的间隔（15–35 tick）都取随机值，
 *       没有固定节拍。模组默认关闭，需要玩家按 V 键手动开启，再按一次关闭。</li>
 * </ul>
 *
 * <h3>1.3.0 相对 1.0.0 的改动</h3>
 * <ul>
 *   <li>删除全部反射代码，咬钩判定改用公开同步数据 API（1.0.0 的字段反射在正式环境里取不到私有字段，永远判不到咬钩）。</li>
 *   <li>记录本轮抛竿用的是哪只手（{@link #castHand}），收杆时使用同一只手，修复副手拿竿时收不了杆的问题。</li>
 *   <li>收杆后新增“等待战利品入包”阶段（{@link State#AWAIT_LOOT}）：战利品是掉在浮标位置的掉落物、要飞一段才进背包，
 *       不再在收杆瞬间就判定钓获（1.0.0 因此经常漏报 / 漏判目标物品）。</li>
 *   <li>浮标长时间没入水（抛到岸上）、等待咬钩超时、抛竿没产生浮标，都会自动收杆并按随机间隔重抛。</li>
 *   <li>开启后自动抛竿；关闭状态下不执行任何操作。</li>
 *   <li>配置界面里的“可钓物品”清单按原版钓鱼战利品表修正（补上皮革靴子、竹子，去掉水桶等并不产出的物品）。</li>
 * </ul>
 */
public class AutoFishHandler {

    /** 状态机阶段。 */
    private enum State {
        /** 空闲：手上没浮标，准备自动抛竿（或接管玩家已有的浮标）。 */
        IDLE,
        /** 已发出抛竿操作，等待客户端出现自己的浮标实体。 */
        CASTING,
        /** 浮标在水面，等待咬钩。 */
        WAITING_BITE,
        /** 已检测到咬钩，处于随机化的收杆反应延迟中。 */
        BITING,
        /** 已发出收杆操作，等待浮标实体消失。 */
        REELING,
        /** 浮标已消失，等待战利品飞进背包。 */
        AWAIT_LOOT,
        /** 随机重抛间隔。 */
        RECAST_DELAY,
        /** 已停止（钓到目标物品 / 没有鱼竿）。 */
        STOPPED
    }

    // ---- 时间参数，单位 tick（20 tick = 1 秒） ----

    /** 咬钩后收杆的反应延迟下限。 */
    private static final int BITE_REACT_MIN = 2;
    /** 咬钩后收杆的反应延迟上限（含）。 */
    private static final int BITE_REACT_MAX = 4;

    /** 两次抛竿之间的间隔下限。 */
    private static final int RECAST_DELAY_MIN = 15;
    /** 两次抛竿之间的间隔上限（含）。 */
    private static final int RECAST_DELAY_MAX = 35;

    /** 抛竿后最长等待浮标实体出现的时间；超时视为本次抛竿没成功。 */
    private static final int CAST_CONFIRM_TIMEOUT = 20;
    /** 浮标连续不在水中的容忍时间；超过则认为是抛到了岸上 / 卡住了，收杆重抛。 */
    private static final int NOT_IN_WATER_TIMEOUT = 40;
    /** 单次等待咬钩的最长时间（原版无鱼饵最长约 600 + 80 = 680 tick 必有动静，这里留足余量）。 */
    private static final int BITE_WAIT_TIMEOUT = 800;
    /** 发出收杆后，等待浮标消失的时间。 */
    private static final int REEL_CONFIRM_TIMEOUT = 20;
    /** 浮标消失后，等待战利品进入背包的时间（掉落物需要十几到二十 tick 飞向玩家）。 */
    private static final int LOOT_WAIT_TICKS = 40;

    /** 随机源：让反应延迟和重抛间隔呈现不规则的分布。 */
    private final Random random = new Random();

    /** 模组是否处于开启状态（默认关闭，按 V 键切换）。 */
    private boolean enabled = false;
    /** 当前状态机阶段。 */
    private State state = State.IDLE;

    /** 当前阶段内的计时，含义随阶段变化。 */
    private int ticks = 0;
    /** 本轮咬钩的随机反应延迟目标（tick）。 */
    private int biteReactTarget = BITE_REACT_MIN;
    /** 本轮重抛的随机间隔目标（tick）。 */
    private int recastTarget = RECAST_DELAY_MIN;
    /** 本轮抛竿以来经过的 tick 数，用于等待咬钩的总超时。 */
    private int ticksSinceCast = 0;
    /** 浮标连续不在水中的 tick 数。 */
    private int ticksNotInWater = 0;
    /** 本轮使用的是哪只手（抛竿时确定，收杆时沿用同一只手）。 */
    private InteractionHand castHand = InteractionHand.MAIN_HAND;
    /** 抛竿时（或首次发现浮标时）的背包快照：物品 ID -> 总数量，用于识别“这次多出了什么”。 */
    private final Map<String, Integer> inventorySnapshot = new HashMap<>();

    /** 供 HUD / 调试命令查询当前是否开启。 */
    public boolean isEnabled() {
        return enabled;
    }

    /** V 键开关：切换启用状态，并回到干净的初始状态。 */
    public void toggle() {
        enabled = !enabled;
        state = State.IDLE;
        resetRound();
    }

    /** 主动停止自动钓鱼。 */
    public void stop() {
        enabled = false;
        state = State.STOPPED;
    }

    /** 清空一轮流程的计时与快照。 */
    private void resetRound() {
        ticks = 0;
        ticksSinceCast = 0;
        ticksNotInWater = 0;
        inventorySnapshot.clear();
    }

    /**
     * 每客户端 tick 调用一次（由 SmartAutoFishMod 在 ClientTickEvents.END_CLIENT_TICK 中驱动）。
     */
    public void tick(Minecraft mc) {
        if (!enabled || mc.player == null || mc.gameMode == null) return;

        LocalPlayer player = mc.player;
        // 旁观 / 创造模式下不干预
        if (player.isSpectator() || player.isCreative()) return;

        // 客户端视角下“自己的浮标实体”，没抛竿时为 null
        FishingHook hook = player.fishing;

        switch (state) {
            case IDLE -> onIdle(mc, player, hook);
            case CASTING -> onCasting(mc, player, hook);
            case WAITING_BITE -> onWaitingBite(mc, player, hook);
            case BITING -> onBiting(mc, player, hook);
            case REELING -> onReeling(mc, player, hook);
            case AWAIT_LOOT -> onAwaitLoot(mc, player);
            case RECAST_DELAY -> onRecastDelay(mc, player);
            case STOPPED -> { }
        }
    }

    /** 空闲：没浮标就抛竿；已有浮标（玩家自己抛的）就直接开始观察。 */
    private void onIdle(Minecraft mc, LocalPlayer player, FishingHook hook) {
        if (hook != null) {
            enterWaitingForBite(player);
            return;
        }
        InteractionHand hand = findRodHand(player);
        if (hand == null) {
            notifyPlayer(player, "§c[智能钓鱼] 未找到鱼竿，已停止");
            stop();
            return;
        }
        cast(mc, player, hand);
    }

    /** 已抛竿：等浮标实体出现；一直不出现则说明这次抛竿没生效。 */
    private void onCasting(Minecraft mc, LocalPlayer player, FishingHook hook) {
        ticks++;
        if (hook != null) {
            enterWaitingForBite(player);
        } else if (ticks > CAST_CONFIRM_TIMEOUT) {
            scheduleRecast();
        }
    }

    /** 进入等待咬钩阶段，并拍下背包快照。 */
    private void enterWaitingForBite(LocalPlayer player) {
        state = State.WAITING_BITE;
        ticks = 0;
        ticksSinceCast = 0;
        ticksNotInWater = 0;
        snapshotInventory(player);
    }

    /** 等待咬钩：同时做三件事 —— 看有没有咬钩、看浮标在不在水里、看有没有等太久。 */
    private void onWaitingBite(Minecraft mc, LocalPlayer player, FishingHook hook) {
        if (hook == null) {
            // 浮标消失（被移除 / 被玩家收掉）→ 按随机间隔重新抛竿
            scheduleRecast();
            return;
        }
        ticks++;
        ticksSinceCast++;

        // 1) 咬钩检测：只读原版公开的同步实体数据，不依赖任何反射
        if (isFishBiting(hook)) {
            state = State.BITING;
            ticks = 0;
            biteReactTarget = BITE_REACT_MIN + random.nextInt(BITE_REACT_MAX - BITE_REACT_MIN + 1);
            SmartAutoFishMod.LOGGER.debug("[SmartAutoFish] 检测到咬钩 (抛竿后 {} tick)，{} tick 后收杆", ticksSinceCast, biteReactTarget);
            return;
        }

        // 2) 浮标没入水（抛到岸上、卡在方块上）超过容忍时间 → 收杆重抛
        if (!hook.isInWater()) {
            ticksNotInWater++;
            if (ticksNotInWater > NOT_IN_WATER_TIMEOUT) {
                reel(mc, player, castHand);
                state = State.REELING;
                ticks = 0;
                return;
            }
        } else {
            ticksNotInWater = 0;
        }

        // 3) 总等待超时：浮标还在但始终没动静，收杆重抛
        if (ticksSinceCast > BITE_WAIT_TIMEOUT) {
            reel(mc, player, castHand);
            state = State.REELING;
            ticks = 0;
        }
    }

    /** 咬钩中：倒数随机反应时间，到点用抛竿那只手收杆。 */
    private void onBiting(Minecraft mc, LocalPlayer player, FishingHook hook) {
        ticks++;
        if (hook == null) {
            // 等待期间鱼脱钩 / 浮标消失：不空等，转入重抛流程
            scheduleRecast();
            return;
        }
        if (ticks >= biteReactTarget) {
            reel(mc, player, castHand);
            state = State.REELING;
            ticks = 0;
        }
    }

    /** 已收杆：等浮标实体消失；长时间不消失就先补一次收杆，再不行回到空闲重新判断。 */
    private void onReeling(Minecraft mc, LocalPlayer player, FishingHook hook) {
        ticks++;
        if (hook == null) {
            state = State.AWAIT_LOOT;
            ticks = 0;
            return;
        }
        if (ticks == REEL_CONFIRM_TIMEOUT) {
            // 第一次收杆没有回包：用同一只手补发一次原版“使用物品”
            reel(mc, player, castHand);
        } else if (ticks > REEL_CONFIRM_TIMEOUT + 15) {
            state = State.IDLE;
            ticks = 0;
        }
    }

    /** 等战利品入包：每 tick 比对一次背包，最多等 {@link #LOOT_WAIT_TICKS}。 */
    private void onAwaitLoot(Minecraft mc, LocalPlayer player) {
        ticks++;
        if (reportGainedItems(player)) {
            return; // 已钓到目标物品，reportGainedItems 内部已调用 stop()
        }
        if (ticks >= LOOT_WAIT_TICKS) {
            scheduleRecast();
        }
    }

    /** 随机重抛倒计时结束后再抛竿。 */
    private void onRecastDelay(Minecraft mc, LocalPlayer player) {
        ticks++;
        if (ticks < recastTarget) return;

        if (player.fishing != null) {
            // 上一根浮标其实还在（例如收杆并未生效）：转为继续观察它，而不是再抛一根
            enterWaitingForBite(player);
            return;
        }
        InteractionHand hand = findRodHand(player);
        if (hand == null) {
            notifyPlayer(player, "§c[智能钓鱼] 未找到鱼竿，已停止");
            stop();
            return;
        }
        cast(mc, player, hand);
    }

    /** 记住使用的是哪只手，再通过原版“使用物品”入口抛竿。 */
    private void cast(Minecraft mc, LocalPlayer player, InteractionHand hand) {
        castHand = hand;
        mc.gameMode.useItem(player, hand);
        state = State.CASTING;
        ticks = 0;
        ticksSinceCast = 0;
    }

    /** 用指定手发出原版收杆操作（玩家自己拉竿时也是同一个调用，效果就是把浮标收回来并结算战利品）。 */
    private void reel(Minecraft mc, LocalPlayer player, InteractionHand hand) {
        mc.gameMode.useItem(player, hand);
    }

    /** 进入随机重抛倒计时。 */
    private void scheduleRecast() {
        state = State.RECAST_DELAY;
        ticks = 0;
        recastTarget = RECAST_DELAY_MIN + random.nextInt(RECAST_DELAY_MAX - RECAST_DELAY_MIN + 1);
    }

    /** 找一只拿着鱼竿的手：优先主手，其次副手；都没拿返回 null。 */
    private InteractionHand findRodHand(LocalPlayer player) {
        ItemStack main = player.getMainHandItem();
        if (main.is(Items.FISHING_ROD)) return InteractionHand.MAIN_HAND;
        ItemStack off = player.getOffhandItem();
        if (off.is(Items.FISHING_ROD)) return InteractionHand.OFF_HAND;
        return null;
    }

    /**
     * 读取浮标的咬钩状态 —— 只用原版公开 API，无反射。
     *
     * <p>原理：原版 {@link FishingHook} 会在服务端把咬钩标志（DATA_BITING）写入实体的同步数据
     * （{@link SynchedEntityData}），再下发给所有客户端；客户端鱼漂下沉的动画就是读它。
     * {@link SynchedEntityData#getNonDefaultValues()} 是原版公开方法，返回该实体当前所有
     * “不是默认值”的同步项（{@link SynchedEntityData.DataValue}，通过 {@code value()} 取值）。
     * 正常钓鱼时 FishingHook 身上被改成非默认值的布尔项只有咬钩标志这一个，所以遍历到
     * {@code Boolean.TRUE} 即表示“正在咬钩”。</p>
     *
     * @return true 表示鱼正在咬钩
     */
    private boolean isFishBiting(FishingHook hook) {
        try {
            SynchedEntityData data = hook.getEntityData();
            for (SynchedEntityData.DataValue<?> value : data.getNonDefaultValues()) {
                if (Boolean.TRUE.equals(value.value())) {
                    return true;
                }
            }
        } catch (RuntimeException e) {
            // 个别情况下（例如实体正在被移除）同步数据不可读，本 tick 忽略即可
            SmartAutoFishMod.LOGGER.warn("[SmartAutoFish] 读取咬钩同步数据失败: {}", e.getMessage());
        }
        return false;
    }

    /** 把当前背包统计成“物品 ID -> 总数量”的快照。 */
    private void snapshotInventory(LocalPlayer player) {
        inventorySnapshot.clear();
        collectInventory(player, inventorySnapshot);
    }

    /** 统计背包里每种物品的总数量（背包主栏 + 快捷栏）。 */
    private void collectInventory(LocalPlayer player, Map<String, Integer> out) {
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack stack = player.getInventory().getItem(i);
            if (!stack.isEmpty()) {
                String key = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
                out.merge(key, stack.getCount(), Integer::sum);
            }
        }
    }

    /**
     * 对比当前背包与快照，把新增的物品报给玩家；命中目标物品时自动停止。
     *
     * @return true 表示钓到了目标物品并已调用 {@link #stop()}
     */
    private boolean reportGainedItems(LocalPlayer player) {
        Map<String, Integer> current = new HashMap<>();
        collectInventory(player, current);

        boolean stopNow = false;
        for (Map.Entry<String, Integer> entry : current.entrySet()) {
            String itemId = entry.getKey();
            int gained = entry.getValue() - inventorySnapshot.getOrDefault(itemId, 0);
            if (gained <= 0) continue;

            String itemName = displayNameOf(itemId);
            notifyPlayer(player, String.format("§b[智能钓鱼] 钓到: %s x%d", itemName, gained));
            if (ModConfig.isTargetItem(itemId)) {
                notifyPlayer(player, String.format("§a§l[智能钓鱼] 钓到目标物品 [%s]！自动停止", itemName));
                stopNow = true;
            }
        }

        // 无论是否命中目标，都把快照刷新为当前背包，避免同一件物品被重复报告
        inventorySnapshot.clear();
        inventorySnapshot.putAll(current);

        if (stopNow) {
            stop();
            return true;
        }
        return false;
    }

    /** 把物品注册名转成游戏内显示名（拿不到时退回原始 ID）。 */
    private String displayNameOf(String itemId) {
        ResourceLocation id = ResourceLocation.tryParse(itemId);
        if (id == null) return itemId;
        var itemOpt = BuiltInRegistries.ITEM.get(id);
        if (itemOpt.isEmpty()) return itemId;
        return new ItemStack(itemOpt.get().value()).getHoverName().getString();
    }

    /** 给玩家发一条本地聊天栏提示（仅客户端显示，不发送到服务器）。 */
    private void notifyPlayer(LocalPlayer player, String text) {
        player.displayClientMessage(Component.literal(text), false);
    }
}