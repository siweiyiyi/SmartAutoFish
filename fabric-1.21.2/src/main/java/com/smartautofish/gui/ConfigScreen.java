package com.smartautofish.gui;

import com.smartautofish.config.ModConfig;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Checkbox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public class ConfigScreen extends Screen {
    private final Screen parent;
    private final List<ItemCheckbox> checkboxes = new ArrayList<>();
    private int scrollOffset = 0;
    private static final int ITEMS_PER_PAGE = 10;

    // 原版 1.21.x 钓鱼战利品表：鱼 4 种 + 垃圾 13 种 + 宝藏 6 种（fishing_rod 在垃圾和宝藏里重复出现，这里只列一次）
    private static final String[] FISHING_DROPS = {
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

    public ConfigScreen(Screen parent) {
        super(Component.literal("智能自动钓鱼 - 目标物品配置"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        checkboxes.clear();
        int y = 40;
        for (String itemId : FISHING_DROPS) {
            ResourceLocation id = ResourceLocation.tryParse(itemId);
            if (id == null) continue;
            var itemOpt = BuiltInRegistries.ITEM.get(id);
            Item item = itemOpt.isPresent() ? itemOpt.get().value() : null;
            if (item == null || item == Items.AIR) continue;
            String name = new ItemStack(item).getHoverName().getString();
            boolean checked = ModConfig.isTargetItem(itemId);
            ItemCheckbox cb = new ItemCheckbox(itemId, name, checked, item);
            checkboxes.add(cb);
        }
        checkboxes.sort(Comparator.comparing(c -> c.name));

        addRenderableWidget(Button.builder(Component.literal("保存"), b -> {
            for (ItemCheckbox cb : checkboxes) {
                ModConfig.setTargetItem(cb.itemId, cb.checkbox.selected());
            }
            ModConfig.save();
            minecraft.setScreen(parent);
        }).bounds(width / 2 - 100, height - 40, 95, 20).build());

        addRenderableWidget(Button.builder(Component.literal("取消"), b -> {
            minecraft.setScreen(parent);
        }).bounds(width / 2 + 5, height - 40, 95, 20).build());

        rebuildCheckboxes();
    }

    private void rebuildCheckboxes() {
        children().removeIf(w -> w instanceof Checkbox);
        int startY = 40;
        int visibleCount = Math.min(ITEMS_PER_PAGE, checkboxes.size() - scrollOffset);
        for (int i = 0; i < visibleCount; i++) {
            ItemCheckbox cb = checkboxes.get(scrollOffset + i);
            int x = width / 2 - 120;
            int y = startY + i * 24;
            cb.checkbox = Checkbox.builder(Component.literal(cb.name), font)
                    .pos(x, y)
                    .selected(cb.checked)
                    .onValueChange((checkbox, selected) -> cb.checked = selected)
                    .build();
            addRenderableWidget(cb.checkbox);
        }
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        int maxOffset = Math.max(0, checkboxes.size() - ITEMS_PER_PAGE);
        scrollOffset = Math.max(0, Math.min(maxOffset, scrollOffset - (int)vertical));
        rebuildCheckboxes();
        return true;
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics, mouseX, mouseY, partialTick);
        graphics.drawCenteredString(font, title, width / 2, 15, 0xFFFFFF);

        int startY = 40;
        int visibleCount = Math.min(ITEMS_PER_PAGE, checkboxes.size() - scrollOffset);
        for (int i = 0; i < visibleCount; i++) {
            ItemCheckbox cb = checkboxes.get(scrollOffset + i);
            int x = width / 2 - 140;
            int y = startY + i * 24;
            graphics.renderItem(new ItemStack(cb.item), x, y);
        }

        if (checkboxes.size() > ITEMS_PER_PAGE) {
            String scrollHint = String.format("滚动查看更多 (%d/%d)", scrollOffset + 1,
                    Math.min(scrollOffset + ITEMS_PER_PAGE, checkboxes.size()));
            graphics.drawCenteredString(font, scrollHint, width / 2, height - 60, 0xAAAAAA);
        }

        super.render(graphics, mouseX, mouseY, partialTick);
    }

    private static class ItemCheckbox {
        final String itemId;
        final String name;
        final Item item;
        boolean checked;
        Checkbox checkbox;

        ItemCheckbox(String itemId, String name, boolean checked, Item item) {
            this.itemId = itemId;
            this.name = name;
            this.checked = checked;
            this.item = item;
        }
    }
}
