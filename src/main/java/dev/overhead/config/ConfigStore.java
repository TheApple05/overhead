package dev.overhead.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.overhead.scene.SceneSettings;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.Objects;

/** Versioned local settings with transactional publication after a successful disk save. */
public final class ConfigStore {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private final Path file;
    private volatile SceneSettings settings = SceneSettings.defaults();
    private volatile ExpandedSettings expanded = ExpandedSettings.defaults();
    private volatile String lastError;

    public ConfigStore(Path file) { this.file = Objects.requireNonNull(file).toAbsolutePath(); }
    public SceneSettings get() { return settings; }
    public ExpandedSettings expanded() { return expanded; }
    public String lastError() { return lastError; }

    public synchronized SceneSettings load() {
        SceneSettings defaults = SceneSettings.defaults();
        settings = defaults;
        expanded = ExpandedSettings.defaults();
        lastError = null;
        if (!Files.exists(file)) return settings;
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            JsonObject root = JsonParser.parseReader(reader).getAsJsonObject();
            JsonObject scene = object(root, "scene", root);
            SceneSettings.Performance performance;
            try {
                performance = SceneSettings.Performance.valueOf(string(scene, "performance", "BALANCED").toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ex) { performance = SceneSettings.Performance.BALANCED; }
            SceneSettings loaded = new SceneSettings(
                    bool(scene, "birds", defaults.birds()), bool(scene, "contrails", defaults.contrails()),
                    bool(scene, "aircraft", defaults.aircraft()), bool(scene, "meteors", defaults.meteors()),
                    number(scene, "activity", defaults.activity()), number(scene, "birdDensity", defaults.birdDensity()),
                    number(scene, "contrailFrequency", defaults.contrailFrequency()), number(scene, "rareFrequency", defaults.rareFrequency()),
                    number(scene, "soundVolume", defaults.soundVolume()), performance).sanitized();
            JsonObject env = object(root, "environment", new JsonObject());
            ExpandedSettings d = ExpandedSettings.defaults();
            ExpandedSettings loadedExpanded = new ExpandedSettings(
                    bool(env, "rainbows", d.rainbows()), bool(env, "meteorShowers", d.meteorShowers()),
                    bool(env, "auroras", d.auroras()),
                    bool(env, "fireflies", d.fireflies()), bool(env, "butterflies", d.butterflies()),
                    bool(env, "fallingLeaves", d.fallingLeaves()), bool(env, "biomeMotes", d.biomeMotes()),
                    bool(env, "weather", d.weather()), bool(env, "windSmoke", d.windSmoke()),
                    bool(env, "waterRipples", d.waterRipples()), bool(env, "shoreFoam", d.shoreFoam()),
                    bool(env, "puddles", d.puddles()), bool(env, "footprints", d.footprints()),
                    bool(env, "bubblePop", d.bubblePop()), bool(env, "lightShafts", d.lightShafts()),
                    bool(env, "depthWaterTint", d.depthWaterTint()), number(env, "depthWaterStrength", d.depthWaterStrength()),
                    bool(env, "bioluminescence", d.bioluminescence()),
                    bool(env, "layeredClouds", d.layeredClouds()),
                    bool(env, "bookGlyphs", bool(env, "biomeMotes", d.biomeMotes())),
                    AtmosphereOwner.parse(string(env, "atmosphereOwner", "AUTO")),
                    bool(env, "satellites", loaded.aircraft()),
                    bool(env, "satelliteTrains", loaded.contrails()));
            settings = loaded;
            expanded = loadedExpanded;
        } catch (IOException | RuntimeException ex) {
            lastError = "Could not read " + file.getFileName() + "; using defaults. " + ex.getMessage();
        }
        return settings;
    }

    public synchronized void save(SceneSettings next) throws IOException { save(next, expanded); }

    public synchronized void save(SceneSettings next, ExpandedSettings nextExpanded) throws IOException {
        SceneSettings clean = Objects.requireNonNull(next).sanitized();
        Objects.requireNonNull(nextExpanded);
        JsonObject root = new JsonObject();
        root.addProperty("schemaVersion", 1);
        root.add("scene", GSON.toJsonTree(clean));
        root.add("environment", GSON.toJsonTree(nextExpanded));
        Files.createDirectories(file.getParent());
        Path temporary = Files.createTempFile(file.getParent(), "overhead-", ".tmp");
        try {
            try (Writer writer = Files.newBufferedWriter(temporary, StandardCharsets.UTF_8)) {
                GSON.toJson(root, writer);
                writer.write('\n');
            }
            try {
                Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException ex) {
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
            }
            settings = clean;
            expanded = nextExpanded;
            lastError = null;
        } catch (IOException ex) {
            lastError = "Could not save " + file.getFileName() + ": " + ex.getMessage();
            throw ex;
        } finally { Files.deleteIfExists(temporary); }
    }

    private static JsonObject object(JsonObject root, String key, JsonObject fallback) {
        JsonElement value = root.get(key);
        return value != null && value.isJsonObject() ? value.getAsJsonObject() : fallback;
    }

    private static boolean bool(JsonObject root, String key, boolean fallback) {
        JsonElement value = root.get(key);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isBoolean() ? value.getAsBoolean() : fallback;
    }

    private static double number(JsonObject root, String key, double fallback) {
        JsonElement value = root.get(key);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) return fallback;
        double number = value.getAsDouble();
        return Double.isFinite(number) ? number : fallback;
    }

    private static String string(JsonObject root, String key, String fallback) {
        JsonElement value = root.get(key);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString() ? value.getAsString() : fallback;
    }
}
