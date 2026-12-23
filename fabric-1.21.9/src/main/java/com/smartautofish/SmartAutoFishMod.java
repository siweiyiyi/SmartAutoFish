package com.smartautofish;

import com.smartautofish.config.ModConfig;
import com.smartautofish.gui.ConfigScreen;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Items;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class SmartAutoFishMod implements ClientModInitializer {
    public static final String MOD_ID = "smartautofish";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    private static KeyMapping toggleKey;
    private static KeyMapping configKey;
    private static AutoFishHandler handler;

    @Override
    public void onInitializeClient() {
        ModConfig.load();
        handler = new AutoFishHandler();

        toggleKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
                "key.autofish.toggle",
                GLFW.GLFW_KEY_V,
                new KeyMapping.Category(ResourceLocation.parse("category.autofish"))
        ));

        configKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
                "key.autofish.config",
                GLFW.GLFW_KEY_I,
                new KeyMapping.Category(ResourceLocation.parse("category.autofish"))
        ));

        // START_TICK 最高优先级处理 I 键
        ClientTickEvents.START_CLIENT_TICK.register(client -> {
            while (configKey.consumeClick()) {
                if (client.player != null && isHoldingFishingRod(client)) {
                    client.setScreen(new ConfigScreen(null));
                }
            }
        });

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (toggleKey.consumeClick()) {
                handler.toggle();
                if (client.player != null) {
                    client.player.displayClientMessage(
                            Component.literal(handler.isEnabled() ? "§a[智能钓鱼] 已开启" : "§c[智能钓鱼] 已关闭"),
                            false
                    );
                }
            }
            handler.tick(client);
        });

        LOGGER.info("[SmartAutoFish] 初始化完成 (1.21.x)");
    }

    private boolean isHoldingFishingRod(Minecraft mc) {
        if (mc.player == null) return false;
        return mc.player.getMainHandItem().is(Items.FISHING_ROD)
                || mc.player.getOffhandItem().is(Items.FISHING_ROD);
    }

    public static AutoFishHandler getHandler() { return handler; }
}
