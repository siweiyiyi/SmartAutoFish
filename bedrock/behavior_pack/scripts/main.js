import { world, system } from "@minecraft/server";

// ==================== 配置 ====================
const CONFIG = {
  biteDetectThreshold: -0.04,  // Y速度低于此值判定为咬钩
  biteCooldown: 40,            // 咬钩提示冷却(tick)
  recastDelay: 60,             // 收杆后提示重新抛竿的延迟(tick)
  checkInterval: 1,            // 检查间隔(tick)
};

// 可钓鱼物品列表(用于目标选择)
const FISHABLE_ITEMS = {
  "cod": "§b生鳕鱼",
  "salmon": "§b生鲑鱼",
  "pufferfish": "§a河豚",
  "tropical_fish": "§d热带鱼",
  "enchanted_book": "§5附魔书",
  "bow": "§6弓",
  "fishing_rod": "§7钓鱼竿",
  "name_tag": "§e命名牌",
  "saddle": "§6鞍",
  "nautilus_shell": "§3鹦鹉螺壳",
  "lily_pad": "§a睡莲",
  "bowl": "§7碗",
  "rotten_flesh": "§8腐肉",
  "stick": "§7木棍",
  "string": "§7线",
  "leather": "§7皮革",
  "glass_bottle": "§7玻璃瓶",
  "bone": "§7骨头",
  "ink_sac": "§7墨囊",
};

// ==================== 状态 ====================
const playerStates = new Map();
const targetItems = new Map(); // playerName -> Set(itemId)

function getPlayerState(player) {
  if (!playerStates.has(player.name)) {
    playerStates.set(player.name, {
      fishing: false,
      hookEntity: null,
      lastHookY: 0,
      lastHookVy: 0,
      biteCooldown: 0,
      recastTimer: 0,
      inventorySnapshot: null,
      stats: { total: 0, items: {} },
    });
  }
  return playerStates.get(player.name);
}

function getPlayerTargets(player) {
  if (!targetItems.has(player.name)) {
    targetItems.set(player.name, new Set());
  }
  return targetItems.get(player.name);
}

// ==================== 物品栏快照 ====================
function snapshotInventory(player) {
  const inv = player.getComponent("inventory").container;
  const snapshot = {};
  for (let i = 0; i < inv.size; i++) {
    const item = inv.getItem(i);
    if (item) {
      const id = item.typeId.replace("minecraft:", "");
      snapshot[id] = (snapshot[id] || 0) + item.amount;
    }
  }
  return snapshot;
}

function diffInventory(before, after) {
  const gained = [];
  for (const [id, count] of Object.entries(after)) {
    const b = before[id] || 0;
    if (count > b) {
      gained.push({ id, amount: count - b });
    }
  }
  return gained;
}

// ==================== 钓鱼钩检测 ====================
function findFishingHook(player) {
  const dimension = player.dimension;
  const entities = dimension.getEntities({
    type: "minecraft:fishing_hook",
    location: player.location,
    maxDistance: 10,
  });
  // 找到属于该玩家的钓鱼钩(最近的)
  let closest = null;
  let minDist = Infinity;
  for (const e of entities) {
    const dist = Math.sqrt(
      Math.pow(e.location.x - player.location.x, 2) +
      Math.pow(e.location.z - player.location.z, 2)
    );
    if (dist < minDist) {
      minDist = dist;
      closest = e;
    }
  }
  return closest;
}

// ==================== 主循环 ====================
system.runInterval(() => {
  for (const player of world.getAllPlayers()) {
    const state = getPlayerState(player);

    // 检查玩家是否手持鱼竿
    const equippable = player.getComponent("equippable");
    const mainHand = equippable?.getEquipment("Mainhand");
    const offHand = equippable?.getEquipment("Offhand");
    const holdingRod =
      (mainHand && mainHand.typeId === "minecraft:fishing_rod") ||
      (offHand && offHand.typeId === "minecraft:fishing_rod");

    if (!holdingRod) {
      if (state.fishing) {
        state.fishing = false;
        state.hookEntity = null;
      }
      continue;
    }

    // 查找钓鱼钩
    const hook = findFishingHook(player);

    if (hook && !state.fishing) {
      // 刚抛竿
      state.fishing = true;
      state.hookEntity = hook;
      state.lastHookY = hook.location.y;
      state.lastHookVy = 0;
      state.biteCooldown = 0;
      state.inventorySnapshot = snapshotInventory(player);
      player.onScreenDisplay.setActionBar("§a[智能钓鱼] 已抛竿，等待鱼咬钩...");
    }

    if (state.fishing && hook) {
      // 检测鱼咬钩: Y速度突变
      const vy = hook.getVelocity().y;
      if (vy < CONFIG.biteDetectThreshold && state.biteCooldown <= 0) {
        // 鱼咬钩了!
        state.biteCooldown = CONFIG.biteCooldown;
        player.onScreenDisplay.setTitle("§c§l鱼咬钩了!", {
          subtitle: "§e快收杆!",
          fadeInDuration: 5,
          stayDuration: 40,
          fadeOutDuration: 10,
        });
        player.runCommandAsync("playsound random.orb @s ~~ ~ 1 1.5");
        world.sendMessage(`§b[智能钓鱼] §e${player.name} §7的鱼咬钩了!`);
      }
      if (state.biteCooldown > 0) state.biteCooldown--;
      state.lastHookVy = vy;
      state.lastHookY = hook.location.y;
    }

    if (state.fishing && !hook) {
      // 钓鱼钩消失了 = 收杆了
      state.fishing = false;
      state.recastTimer = CONFIG.recastDelay;

      // 检测钓到的物品
      const after = snapshotInventory(player);
      if (state.inventorySnapshot) {
        const gained = diffInventory(state.inventorySnapshot, after);
        const targets = getPlayerTargets(player);

        for (const g of gained) {
          const name = FISHABLE_ITEMS[g.id] || g.id;
          state.stats.total++;
          state.stats.items[g.id] = (state.stats.items[g.id] || 0) + g.amount;

          player.onScreenDisplay.setActionBar(`§b[智能钓鱼] 钓到: ${name} x${g.amount}`);
          world.sendMessage(`§b[智能钓鱼] §e${player.name} §7钓到了 ${name} x${g.amount}`);

          // 检查是否是目标物品
          if (targets.has(g.id)) {
            player.onScreenDisplay.setTitle("§a§l钓到目标物品!", {
              subtitle: `${name} x${g.amount} - 可以停止了`,
              fadeInDuration: 10,
              stayDuration: 100,
              fadeOutDuration: 20,
            });
            player.runCommandAsync("playsound random.levelup @s ~~ ~ 1 1");
            world.sendMessage(`§a§l[智能钓鱼] §e${player.name} §a钓到了目标物品: ${name}!`);
          }
        }
      }
      state.inventorySnapshot = null;
    }

    // 重新抛竿提示
    if (state.recastTimer > 0) {
      state.recastTimer--;
      if (state.recastTimer === 0) {
        player.onScreenDisplay.setActionBar("§e[智能钓鱼] 可以再次抛竿了");
      }
    }
  }
}, CONFIG.checkInterval);

// ==================== 聊天命令 ====================
world.beforeEvents.chatSend.subscribe((event) => {
  const msg = event.message;
  if (!msg.startsWith("!fish")) return;

  event.cancel = true;
  const player = event.sender;
  const args = msg.split(" ");
  const targets = getPlayerTargets(player);

  if (args.length === 1 || args[1] === "help") {
    player.sendMessage("§b=== 智能钓鱼 命令 ===");
    player.sendMessage("§7!fish target <物品> §f- 添加/移除目标物品");
    player.sendMessage("§7!fish list §f- 查看当前目标");
    player.sendMessage("§7!fish clear §f- 清除所有目标");
    player.sendMessage("§7!fish stats §f- 查看钓鱼统计");
    player.sendMessage("§7!fish items §f- 列出可钓鱼物品");
    player.sendMessage("§7手持鱼竿时自动启用咬钩提示");
    return;
  }

  if (args[1] === "target" && args[2]) {
    const item = args[2].toLowerCase().replace("minecraft:", "");
    if (targets.has(item)) {
      targets.delete(item);
      player.sendMessage(`§c[智能钓鱼] 移除目标: ${FISHABLE_ITEMS[item] || item}`);
    } else {
      targets.add(item);
      player.sendMessage(`§a[智能钓鱼] 添加目标: ${FISHABLE_ITEMS[item] || item}`);
    }
    return;
  }

  if (args[1] === "list") {
    if (targets.size === 0) {
      player.sendMessage("§7[智能钓鱼] 当前没有设置目标物品");
    } else {
      player.sendMessage("§a[智能钓鱼] 目标物品:");
      for (const id of targets) {
        player.sendMessage(`  §f- ${FISHABLE_ITEMS[id] || id}`);
      }
    }
    return;
  }

  if (args[1] === "clear") {
    targets.clear();
    player.sendMessage("§c[智能钓鱼] 已清除所有目标物品");
    return;
  }

  if (args[1] === "stats") {
    const state = getPlayerState(player);
    player.sendMessage(`§b[智能钓鱼] 钓鱼统计: 共${state.stats.total}次`);
    for (const [id, count] of Object.entries(state.stats.items)) {
      player.sendMessage(`  §f- ${FISHABLE_ITEMS[id] || id}: ${count}`);
    }
    return;
  }

  if (args[1] === "items") {
    player.sendMessage("§b可钓鱼物品列表:");
    for (const [id, name] of Object.entries(FISHABLE_ITEMS)) {
      player.sendMessage(`  §7${id} §f= ${name}`);
    }
    return;
  }

  player.sendMessage("§c未知命令，输入 !fish help 查看帮助");
});

world.afterEvents.playerJoin.subscribe((event) => {
  const player = event.player;
  system.runTimeout(() => {
    player.sendMessage("§b[智能钓鱼] §a已加载! §7输入 !fish help 查看命令，手持鱼竿自动启用咬钩提示");
  }, 40);
});

console.log("[SmartAutoFish] 基岩版脚本已加载 - 智能钓鱼辅助 v1.0");
