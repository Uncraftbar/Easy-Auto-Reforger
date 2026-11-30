package com.uncraftbar.easyautoreforger.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.uncraftbar.easyautoreforger.EasyAutoReforgerMod;
import net.minecraftforge.fml.loading.FMLPaths;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/** Client preferences, reloaded every time a reforging table opens ({@code config/easyautoreforger-client.json}). */
public final class ClientConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private ClientConfig() {}

    public enum ButtonLocation {
        TOP_RIGHT,
        TOP_LEFT,
        NONE
    }

    public static final class Config {
        public String buttonLocation = ButtonLocation.TOP_RIGHT.name();
        public int buttonOffsetX = 0;
        public int buttonOffsetY = 0;

        public ButtonLocation parsedButtonLocation() {
            try {
                return ButtonLocation.valueOf(buttonLocation.trim().toUpperCase(Locale.ROOT));
            } catch (RuntimeException ignored) {
                EasyAutoReforgerMod.LOGGER.warn("Unknown button location '{}'; using TOP_RIGHT", buttonLocation);
                return ButtonLocation.TOP_RIGHT;
            }
        }
    }

    private static Path file() {
        return FMLPaths.CONFIGDIR.get().resolve("easyautoreforger-client.json");
    }

    public static Config load() {
        Path path = file();
        if (!Files.exists(path)) {
            Config defaults = new Config();
            save(defaults);
            return defaults;
        }
        try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            Config config = GSON.fromJson(reader, Config.class);
            return config == null ? new Config() : config;
        } catch (IOException | RuntimeException exception) {
            EasyAutoReforgerMod.LOGGER.error("Failed to load client configuration", exception);
            return new Config();
        }
    }

    private static void save(Config config) {
        Path path = file();
        try {
            Files.createDirectories(path.getParent());
            try (Writer writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8)) {
                GSON.toJson(config, writer);
            }
        } catch (IOException exception) {
            EasyAutoReforgerMod.LOGGER.error("Failed to create client configuration", exception);
        }
    }
}
