package dev.overhead.arrow;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** Verifies the packaged art's provenance and complete transitive resource graph. */
class ArrowAssetsTest {
    private static final Path PACK = Path.of("src/client/resources/resourcepacks/arrow_art");

    @Test void everyImportedResourceMatchesItsPinnedProvenanceAndKeepsItsLicense() throws Exception {
        var manifest = JsonParser.parseString(Files.readString(Path.of("docs/data/arrow-assets.json"))).getAsJsonObject();
        assertEquals("MIT", manifest.getAsJsonObject("sources").getAsJsonObject("brays").get("license").getAsString());
        assertEquals("3f3a99cb1afb2b99c3a8edbfc6810613196933d0", manifest.getAsJsonObject("sources").getAsJsonObject("brays").get("revision").getAsString());
        assertEquals("e2033a0d81e91a218bb0fce13f2aefc45abe3f6b", manifest.getAsJsonObject("sources").getAsJsonObject("real-arrow-tip").get("revision").getAsString());
        Set<Path> packaged = new HashSet<>();
        for (var entry : manifest.getAsJsonArray("files")) {
            var file = entry.getAsJsonObject();
            Path path = Path.of(file.get("target").getAsString()).normalize();
            assertTrue(path.startsWith(PACK), "Imported path escapes its built-in pack: " + path);
            assertTrue(packaged.add(path), "Duplicate import record: " + path);
            byte[] content = Files.readAllBytes(path);
            assertEquals(file.get("targetSha256").getAsString(), HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content)), path.toString());
            if (!file.get("modified").getAsBoolean()) assertEquals(file.get("sourceSha256").getAsString(), file.get("targetSha256").getAsString());
            assertFalse(path.toString().replace('\\', '/').contains("/shaders/"), "Core shader overrides were imported");
        }
        assertTrue(packaged.size() >= 70, "The documented transitive model/texture closure is incomplete");
        for (String source : Set.of("brays-better-bow-and-arrows", "real-arrow-tip")) {
            byte[] rootLicense = Files.readAllBytes(Path.of("src/main/resources/META-INF/licenses/" + source + ".txt"));
            assertArrayEquals(rootLicense, Files.readAllBytes(PACK.resolve("licenses/" + source + ".txt")));
            assertTrue(new String(rootLicense, java.nio.charset.StandardCharsets.UTF_8).contains("Permission is hereby granted"));
        }
    }

    @Test void modelGraphHasEveryRequiredModelAndTextureIncludingAnimatedSidecars() throws Exception {
        Set<String> models = new HashSet<>(), textures = new HashSet<>();
        try (var paths = Files.walk(PACK.resolve("assets"))) {
            for (Path path : paths.filter(p -> p.toString().endsWith(".json")).toList())
                dependencies(JsonParser.parseString(Files.readString(path)), models, textures);
        }
        assertTrue(models.size() >= 40 && textures.size() >= 15, "Dependency traversal omitted the imported model family");
        for (String model : models) {
            // This generated parent is the one intentional game-provided root.
            if (model.equals("minecraft:item/generated")) continue;
            assertTrue(Files.isRegularFile(resource(model, "models", ".json")), "Unresolved model/parent: " + model);
        }
        for (String texture : textures) assertTrue(Files.isRegularFile(resource(texture, "textures", ".png")), "Unresolved texture: " + texture);
        try (var paths = Files.walk(PACK.resolve("assets"))) {
            for (Path path : paths.filter(p -> p.toString().endsWith(".png.mcmeta")).toList()) {
                assertTrue(Files.isRegularFile(Path.of(path.toString().replace(".mcmeta", ""))));
                assertTrue(JsonParser.parseString(Files.readString(path)).getAsJsonObject().has("animation"));
            }
        }
    }

    @Test void itemDefinitionsUseRegisteredOverheadPropertiesAndAllVanillaEntryPoints() throws Exception {
        for (String item : Set.of("bow", "crossbow", "arrow", "spectral_arrow", "tipped_arrow")) {
            String content = Files.readString(PACK.resolve("assets/minecraft/items/" + item + ".json"));
            assertTrue(JsonParser.parseString(content).getAsJsonObject().has("model"));
            assertFalse(content.contains("real_arrow_tip:"), "An external-mod property survived adaptation: " + item);
            if (item.equals("bow") || item.equals("crossbow")) {
                assertTrue(content.contains("overhead:arrow_charge_type"));
                assertTrue(content.contains("overhead:arrow_projectile"));
                assertTrue(content.contains("minecraft:spectral_arrow"));
                assertTrue(content.contains("minecraft:tipped_arrow"));
            }
        }
        String crossbow = Files.readString(PACK.resolve("assets/minecraft/items/crossbow.json"));
        assertTrue(crossbow.contains("minecraft:multishot") && crossbow.contains("crossbow_tipped_multishot"));
        assertTrue(Files.exists(PACK.resolve("assets/overhead/arrow_art.marker")), "Reload activation marker is absent");
    }

    private static Path resource(String reference, String kind, String suffix) {
        String[] id = reference.split(":", 2);
        return PACK.resolve("assets/" + id[0] + "/" + kind + "/" + id[1] + suffix);
    }
    private static String id(String name) { return name.contains(":") ? name : "minecraft:" + name; }
    private static void dependencies(JsonElement element, Set<String> models, Set<String> textures) {
        if (element.isJsonObject()) for (var entry : element.getAsJsonObject().entrySet()) {
            JsonElement value = entry.getValue();
            if ((entry.getKey().equals("model") || entry.getKey().equals("parent")) && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()) models.add(id(value.getAsString()));
            else if (entry.getKey().equals("textures") && value.isJsonObject()) {
                for (var texture : value.getAsJsonObject().entrySet()) if (texture.getValue().isJsonPrimitive()) {
                    String name = texture.getValue().getAsString(); if (!name.startsWith("#")) textures.add(id(name));
                }
            } else dependencies(value, models, textures);
        } else if (element.isJsonArray()) for (var child : element.getAsJsonArray()) dependencies(child, models, textures);
    }
}
