package com.smartautofish.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import com.smartautofish.SmartAutoFishMod;
import net.minecraft.client.Minecraft;

import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;

public class ModConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Type SET_TYPE = new TypeToken<Set<String>>() {}.getType();

    private static Set<String> targetItems = new HashSet<>();
    private static Path configPath;

    // 可钓鱼获得的所有物品（用于GUI列表）
    // 原版 26.x 钓鱼战利品表（用于配置界面列表）：鱼 4 种 + 垃圾 13 种 + 宝藏 6 种（fishing_rod 重复只列一次）
    public static final String[] FISHABLE_ITEMS = {
            // 鱼
            "minecraft:cod", "minecraft:salmon", "minecraft:tropical_fish", "minecraft:pufferfish",
            // 垃圾
            "minecraft:lily_pad", "minecraft:leather_boots", "minecraft:leather", "minecraft:bone",
            "minecraft:potion", "minecraft:string", "minecraft:fishing_rod", "minecraft:bowl",
            "minecraft:stick", "minecraft:ink_sac", "minecraft:tripwire_hook", "minecraft:rotten_flesh",
            "minecraft:bamboo",
            // 宝藏
            "minecraft:name_tag", "minecraft:saddle", "minecraft:bow", "minecraft:book", "minecraft:nautilus_shell"
    };

    public static void load() {
        try {
            configPath = Minecraft.getInstance().gameDirectory.toPath()
                    .resolve("config").resolve("smartautofish.json");
            if (Files.exists(configPath)) {
                String json = Files.readString(configPath);
                Set<String> loaded = GSON.fromJson(json, SET_TYPE);
                if (loaded != null) {
                    targetItems = loaded;
                }
            }
            SmartAutoFishMod.LOGGER.info("[SmartAutoFish] 配置已加载，目标物品数: {}", targetItems.size());
        } catch (IOException e) {
            SmartAutoFishMod.LOGGER.error("[SmartAutoFish] 配置加载失败: {}", e.getMessage());
        }
    }

    public static void save() {
        try {
            if (configPath == null) {
                configPath = Minecraft.getInstance().gameDirectory.toPath()
                        .resolve("config").resolve("smartautofish.json");
            }
            Files.createDirectories(configPath.getParent());
            Files.writeString(configPath, GSON.toJson(targetItems));
            SmartAutoFishMod.LOGGER.info("[SmartAutoFish] 配置已保存");
        } catch (IOException e) {
            SmartAutoFishMod.LOGGER.error("[SmartAutoFish] 配置保存失败: {}", e.getMessage());
        }
    }

    public static boolean isTargetItem(String itemId) {
        return targetItems.contains(itemId);
    }

    public static void setTargetItem(String itemId, boolean target) {
        if (target) {
            targetItems.add(itemId);
        } else {
            targetItems.remove(itemId);
        }
    }

    public static Set<String> getTargetItems() {
        return targetItems;
    }

    public static void clearTargets() {
        targetItems.clear();
    }
}
