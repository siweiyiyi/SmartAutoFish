package com.smartautofish;

import com.smartautofish.config.ModConfig;
import com.smartautofish.gui.ConfigScreen;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Items;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class SmartAutoFishMod implements ClientModInitializer {
    public static final String MOD_ID = "smartautofish";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    private static KeyMapping toggleKey;
    private static KeyMapping openGuiKey;
    private static AutoFishHandler handler;

    @Override
    public void onInitializeClient() {
        LOGGER.info("[SmartAutoFish] 正在初始化...");

        ModConfig.load();
        handler = new AutoFishHandler();

        KeyMapping.Category category = KeyMapping.Category.register(
                Identifier.tryParse(MOD_ID + ":category")
        );

        InputConstants.Type keyType = InputConstants.Type.KEYBOARD;

        // V键 - 开关自动钓鱼
        toggleKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.smartautofish.toggle",
                keyType,
                InputConstants.KEY_V,
                category
        ));

        // I键 - 唤出自动钓鱼界面（手持鱼竿时，优先级最高）
        openGuiKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.smartautofish.gui",
                keyType,
                InputConstants.KEY_I,
                category
        ));

        // START_TICK 最高优先级处理 I 键
        ClientTickEvents.START_CLIENT_TICK.register(client -> {
            if (client.player == null || client.gui.screen() != null) return;
            boolean holdingRod = client.player.getMainHandItem().is(Items.FISHING_ROD)
                    || client.player.getOffhandItem().is(Items.FISHING_ROD);
            if (holdingRod) {
                while (openGuiKey.consumeClick()) {
                    client.gui.setScreen(new ConfigScreen(null));
                    return;
                }
            }
        });

        // END_TICK 处理其他逻辑
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (client.player == null) return;
            while (toggleKey.consumeClick()) {
                handler.toggle();
                client.player.sendSystemMessage(
                        Component.literal(handler.isEnabled() ? "§a[智能钓鱼] 已开启" : "§c[智能钓鱼] 已关闭")
                );
            }
            handler.tick(client);
        });

        LOGGER.info("[SmartAutoFish] 初始化完成 | V键开关 | I键(手持鱼竿)打开配置");
    }

    public static AutoFishHandler getHandler() {
        return handler;
    }
}
