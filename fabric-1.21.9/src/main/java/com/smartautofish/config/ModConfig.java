package com.smartautofish.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import net.minecraft.client.Minecraft;

import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.lang.reflect.Type;
import java.util.HashSet;
import java.util.Set;

public class ModConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static Set<String> targetItems = new HashSet<>();
    private static File configFile;

    public static void load() {
        try {
            File configDir = new File(Minecraft.getInstance().gameDirectory, "config");
            if (!configDir.exists()) configDir.mkdirs();
            configFile = new File(configDir, "smartautofish.json");

            if (configFile.exists()) {
                FileReader reader = new FileReader(configFile);
                Type type = new TypeToken<HashSet<String>>(){}.getType();
                Set<String> loaded = GSON.fromJson(reader, type);
                if (loaded != null) targetItems = loaded;
                reader.close();
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    public static void save() {
        try {
            if (configFile == null) {
                File configDir = new File(Minecraft.getInstance().gameDirectory, "config");
                configFile = new File(configDir, "smartautofish.json");
            }
            FileWriter writer = new FileWriter(configFile);
            GSON.toJson(targetItems, writer);
            writer.close();
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    public static boolean isTargetItem(String itemId) {
        return targetItems.contains(itemId);
    }

    public static void setTargetItem(String itemId, boolean enabled) {
        if (enabled) targetItems.add(itemId);
        else targetItems.remove(itemId);
    }

    public static Set<String> getTargetItems() { return targetItems; }
}
