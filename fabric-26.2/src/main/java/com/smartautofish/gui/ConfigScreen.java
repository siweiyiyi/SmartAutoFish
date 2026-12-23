package com.smartautofish.gui;

import com.smartautofish.config.ModConfig;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

public class ConfigScreen extends Screen {
    private final Screen parent;
    private final List<Button> itemButtons = new ArrayList<>();
    private static final int ITEMS_PER_COL = 10;

    public ConfigScreen(Screen parent) {
        super(Component.literal("智能钓鱼 - 目标物品配置"));
        this.parent = parent;
    }

    private static String getItemName(String itemId) {
        Identifier id = Identifier.tryParse(itemId);
        if (id != null) {
            var itemOpt = BuiltInRegistries.ITEM.get(id);
            if (itemOpt.isPresent()) {
                return new ItemStack(itemOpt.get().value()).getHoverName().getString();
            }
        }
        return itemId;
    }

    @Override
    protected void init() {
        itemButtons.clear();

        List<String> uniqueItems = new ArrayList<>();
        for (String item : ModConfig.FISHABLE_ITEMS) {
            if (!uniqueItems.contains(item)) uniqueItems.add(item);
        }

        int cols = (int) Math.ceil((double) uniqueItems.size() / ITEMS_PER_COL);
        int btnWidth = Math.min(180, (this.width - 40) / cols);
        int btnHeight = 20;
        int startX = (this.width - btnWidth * cols - (cols - 1) * 4) / 2;
        int startY = 40;

        for (int i = 0; i < uniqueItems.size(); i++) {
            final String itemId = uniqueItems.get(i);
            final String itemName = getItemName(itemId);
            int col = i / ITEMS_PER_COL;
            int row = i % ITEMS_PER_COL;
            int x = startX + col * (btnWidth + 4);
            int y = startY + row * (btnHeight + 2);

            Button btn = Button.builder(
                    Component.literal(getItemLabel(itemId, itemName)),
                    b -> {
                        boolean newState = !ModConfig.isTargetItem(itemId);
                        ModConfig.setTargetItem(itemId, newState);
                        b.setMessage(Component.literal(getItemLabel(itemId, itemName)));
                    }
            ).bounds(x, y, btnWidth, btnHeight).build();

            itemButtons.add(btn);
            addRenderableWidget(btn);
        }

        int buttonY = this.height - 35;
        int bw = 90;
        int gap = 8;
        int totalW = bw * 3 + gap * 2;
        int bx = (this.width - totalW) / 2;

        addRenderableWidget(Button.builder(Component.literal("全选"), b -> {
            for (String itemId : uniqueItems) ModConfig.setTargetItem(itemId, true);
            refreshButtons(uniqueItems);
        }).bounds(bx, buttonY, bw, 20).build());

        addRenderableWidget(Button.builder(Component.literal("全不选"), b -> {
            for (String itemId : uniqueItems) ModConfig.setTargetItem(itemId, false);
            refreshButtons(uniqueItems);
        }).bounds(bx + bw + gap, buttonY, bw, 20).build());

        addRenderableWidget(Button.builder(Component.literal("完成"), b -> {
            ModConfig.save();
            this.minecraft.gui.setScreen(parent);
        }).bounds(bx + (bw + gap) * 2, buttonY, bw, 20).build());
    }

    private String getItemLabel(String itemId, String itemName) {
        return (ModConfig.isTargetItem(itemId) ? "§a✔ " : "§7  ") + itemName;
    }

    private void refreshButtons(List<String> uniqueItems) {
        for (int i = 0; i < itemButtons.size() && i < uniqueItems.size(); i++) {
            String itemId = uniqueItems.get(i);
            itemButtons.get(i).setMessage(Component.literal(getItemLabel(itemId, getItemName(itemId))));
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        super.extractRenderState(graphics, mouseX, mouseY, delta);
        graphics.text(this.font, this.title.getString(),
                this.width / 2 - this.font.width(this.title.getString()) / 2, 15, 0xFFFFFF, true);
        graphics.text(this.font, "§7勾选目标掉落物，钓到后自动停止",
                this.width / 2 - 70, 28, 0xAAAAAA, false);
        graphics.text(this.font, "§e当前目标数: " + ModConfig.getTargetItems().size(),
                10, this.height - 15, 0xFFFF00, false);
    }
}
