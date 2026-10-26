package dev.overhead.render;

import org.junit.jupiter.api.Test;
import javax.imageio.ImageIO;
import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.HashSet;
import static org.junit.jupiter.api.Assertions.*;

class MaterialAtlasTest {
    @Test void aaaLightTexturesRetainTheirSourceAlphaAndPinnedOriginals() throws Exception {
        String root = "/assets/overhead/textures/aaa_particles/";
        try (var manifestStream = getClass().getResourceAsStream(root + "manifest.json")) {
            assertNotNull(manifestStream);
            var manifest = JsonParser.parseString(new String(manifestStream.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
            assertEquals("dda9af0afc60f03ce9228bc1b0246d3e1eccc5d3", manifest.get("commit").getAsString());
            assertEquals("MIT", manifest.getAsJsonObject("license").get("spdx").getAsString());
            assertEquals(2, manifest.getAsJsonArray("files").size());
            for (var entry : manifest.getAsJsonArray("files")) {
                var file = entry.getAsJsonObject();
                assertEquals("preserve-source-alpha", file.get("alphaMode").getAsString());
                try (var originalStream = getClass().getResourceAsStream(root + file.get("filename").getAsString())) {
                    assertNotNull(originalStream);
                    byte[] bytes = originalStream.readAllBytes();
                    assertEquals(file.get("sha256").getAsString(), HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)));
                    var original = ImageIO.read(new java.io.ByteArrayInputStream(bytes));
                    assertTrue(original.getColorModel().hasAlpha(), "Soft light art must retain its true RGBA source alpha");
                    int minimum = 255, maximum = 0;
                    for (int y = 0; y < original.getHeight(); y++) for (int x = 0; x < original.getWidth(); x++) {
                        int alpha = original.getRGB(x, y) >>> 24;
                        minimum = Math.min(minimum, alpha); maximum = Math.max(maximum, alpha);
                    }
                    assertEquals(0, minimum); assertTrue(maximum > 200);
                }
            }
        }
    }

    @Test void enchantedBookGlyphsRetainTheirPinnedCc0Sources() throws Exception {
        String root = "/assets/overhead/textures/enchanted_books/";
        try (var manifestStream = getClass().getResourceAsStream(root + "manifest.json");
             var atlasStream = getClass().getResourceAsStream("/assets/overhead/textures/misc/materials.png")) {
            assertNotNull(manifestStream); assertNotNull(atlasStream);
            var manifest = JsonParser.parseString(new String(manifestStream.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
            assertEquals("29bdb95346a9a2b78b78b2d85a95c534c4ea80a0", manifest.get("commit").getAsString());
            assertEquals("CC0-1.0", manifest.getAsJsonObject("license").get("spdx").getAsString());
            var files = manifest.getAsJsonArray("files");
            assertEquals(3, files.size());
            var atlas = ImageIO.read(atlasStream);
            for (var entry : files) {
                var file = entry.getAsJsonObject();
                var material = AmbientQuad.Material.valueOf(file.get("material").getAsString());
                assertTrue(material.name().startsWith("BOOK_"));
                int slot = file.get("slot").getAsInt(), scale = file.get("integerScale").getAsInt();
                assertEquals(material.firstTile(), slot);
                try (var originalStream = getClass().getResourceAsStream(root + file.get("filename").getAsString())) {
                    assertNotNull(originalStream);
                    byte[] bytes = originalStream.readAllBytes();
                    assertEquals(file.get("sha256").getAsString(), HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)));
                    var original = ImageIO.read(new java.io.ByteArrayInputStream(bytes));
                    int left = slot % MaterialAtlas.COLUMNS * MaterialAtlas.TILE + file.getAsJsonArray("tileOffset").get(0).getAsInt();
                    int top = slot / MaterialAtlas.COLUMNS * MaterialAtlas.TILE + file.getAsJsonArray("tileOffset").get(1).getAsInt();
                    for (int y = 0; y < original.getHeight() * scale; y++) for (int x = 0; x < original.getWidth() * scale; x++)
                        assertEquals(original.getRGB(x / scale, y / scale), atlas.getRGB(left + x, top + y));
                }
            }
        }
    }

    @Test void vendoredSpritesMatchPinnedHashesAndAtlasPixelsWithoutResamplingBlur() throws Exception {
        String root = "/assets/overhead/textures/particular/";
        try (var manifestStream = getClass().getResourceAsStream(root + "manifest.json");
             var atlasStream = getClass().getResourceAsStream("/assets/overhead/textures/misc/materials.png")) {
            assertNotNull(manifestStream); assertNotNull(atlasStream);
            var manifest = JsonParser.parseString(new String(manifestStream.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
            assertEquals("1956ec508e0e4829c02703d6ba3cd65a3f7549e1", manifest.get("commit").getAsString());
            assertFalse(manifest.get("sourceFilesModified").getAsBoolean());
            var files = manifest.getAsJsonArray("files");
            assertEquals(46, files.size());
            var atlas = ImageIO.read(atlasStream);
            for (var entry : files) {
                var file = entry.getAsJsonObject();
                var material = AmbientQuad.Material.valueOf(file.get("material").getAsString());
                int frame = file.get("frame").getAsInt(), scale = file.get("integerScale").getAsInt();
                int slot = file.get("slot").getAsInt();
                assertEquals(material.firstTile() + frame, slot);
                try (var originalStream = getClass().getResourceAsStream(root + file.get("filename").getAsString())) {
                    assertNotNull(originalStream);
                    byte[] bytes = originalStream.readAllBytes();
                    assertEquals(file.get("sha256").getAsString(), HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)));
                    var original = ImageIO.read(new java.io.ByteArrayInputStream(bytes));
                    int left = slot % MaterialAtlas.COLUMNS * MaterialAtlas.TILE + file.getAsJsonArray("tileOffset").get(0).getAsInt();
                    int top = slot / MaterialAtlas.COLUMNS * MaterialAtlas.TILE + file.getAsJsonArray("tileOffset").get(1).getAsInt();
                    for (int y = 0; y < original.getHeight() * scale; y++) for (int x = 0; x < original.getWidth() * scale; x++)
                        assertEquals(original.getRGB(x / scale, y / scale), atlas.getRGB(left + x, top + y),
                                "Imported pixel differs from retained original: " + material + "/" + frame);
                }
            }
        }
        try (var license = getClass().getResourceAsStream("/META-INF/licenses/particular.txt")) {
            assertNotNull(license);
            String text = new String(license.readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(text.contains("GNU LESSER GENERAL PUBLIC LICENSE"));
            assertTrue(text.contains("GNU GENERAL PUBLIC LICENSE"));
            assertTrue(text.contains("Leclowndu93150"));
        }
    }

    @Test void everyMaterialFrameHasItsOwnGutteredTileAndMeaningfulAlpha() throws Exception {
        try (var stream = getClass().getResourceAsStream("/assets/overhead/textures/misc/materials.png")) {
            assertNotNull(stream, "The shared texture must ship with client resources");
            var atlas = ImageIO.read(stream);
            assertEquals(MaterialAtlas.SIZE, atlas.getWidth());
            assertEquals(MaterialAtlas.SIZE, atlas.getHeight());
            var tiles = new HashSet<Integer>();
            for (var material : AmbientQuad.Material.values()) for (int frame = 0; frame < material.frames(); frame++) {
                int tile = material.firstTile() + frame;
                int left = tile % MaterialAtlas.COLUMNS * MaterialAtlas.TILE;
                int top = tile / MaterialAtlas.COLUMNS * MaterialAtlas.TILE;
                assertTrue(tiles.add(tile), "Overlapping animation frames: " + material + "/" + frame);
                assertTrue(MaterialAtlas.u(material, frame, 0) > left / (float) MaterialAtlas.SIZE);
                assertTrue(MaterialAtlas.u(material, frame, 1) < (left + MaterialAtlas.TILE) / (float) MaterialAtlas.SIZE);
                assertTrue(MaterialAtlas.v(material, frame, 0) > top / (float) MaterialAtlas.SIZE);
                assertTrue(MaterialAtlas.v(material, frame, 1) < (top + MaterialAtlas.TILE) / (float) MaterialAtlas.SIZE);
                var colors = new HashSet<Integer>();
                for (int y = 0; y < 64; y += 2) for (int x = 0; x < 64; x += 2)
                    colors.add(atlas.getRGB(left + x, top + y));
                if (material.ordinal() < 15) {
                    assertTrue(material == AmbientQuad.Material.PLAIN ? colors.size() == 1 : colors.size() > 12,
                            "Procedural material lost its surface detail: " + material);
                } else {
                    assertEquals(0, atlas.getRGB(left, top) >>> 24,
                            "Imported finite sprites need transparent atlas borders: " + material);
                    assertTrue(colors.stream().anyMatch(color -> (color >>> 24) < 255),
                            "Sprite became an opaque panel: " + material);
                }
            }
            assertEquals(66, tiles.size());
            int glowX = AmbientQuad.Material.GLOW.firstTile() % MaterialAtlas.COLUMNS * MaterialAtlas.TILE;
            int glowY = AmbientQuad.Material.GLOW.firstTile() / MaterialAtlas.COLUMNS * MaterialAtlas.TILE;
            assertEquals(0, atlas.getRGB(glowX, glowY) >>> 24);
            assertTrue((atlas.getRGB(glowX + 32, glowY + 32) >>> 24) > 220);
        }
    }

    @Test void frameSelectionDoesNotLoopOrReadAnotherSpritesTile() {
        for (var material : AmbientQuad.Material.values()) {
            assertEquals(0, material.frame(-1, 20));
            assertEquals(0, material.frame(0, 20));
            assertEquals(material.frames() - 1, material.frame(20, 20));
            assertEquals(material.frames() - 1, material.frame(Integer.MAX_VALUE, 1));
            assertTrue(material.frame(1, 0) >= 0 && material.frame(1, 0) < material.frames());
            assertEquals(MaterialAtlas.u(material, 0, 0), MaterialAtlas.u(material, -100, -100));
            assertEquals(MaterialAtlas.v(material, material.frames() - 1, 1), MaterialAtlas.v(material, 999, 999));
        }
    }

    @Test void quadTransformsPreserveAnimationAndClampNewMaterialRanges() {
        var zero = dev.overhead.scene.Vec3d.ZERO;
        var animated = new AmbientQuad(zero, zero, zero, zero, -1, true)
                .withMaterial(AmbientQuad.Material.WATER_SPLASH).withFrame(7);
        assertEquals(7, animated.frame());
        assertEquals(7, animated.withPrevious(animated).frame());
        assertEquals(7, animated.withVertexColors(-1, -1, -1, -1).frame());
        assertEquals(6, animated.withMaterial(AmbientQuad.Material.WATER_RIPPLE).frame());
        assertEquals(0, animated.withMaterial(AmbientQuad.Material.PLAIN).frame());
        assertEquals(0, animated.withFrame(-100).frame());
        assertEquals(8, animated.withFrame(999).frame());
    }

    @Test void defaultQuadsKeepPlainMaterialAndExplicitEffectsCanSelectATexture() {
        var zero = dev.overhead.scene.Vec3d.ZERO;
        var plain = new AmbientQuad(zero, zero, zero, zero, -1, true);
        var foam = plain.withMaterial(AmbientQuad.Material.FOAM);
        assertEquals(AmbientQuad.Material.PLAIN, plain.material());
        assertEquals(AmbientQuad.Material.FOAM, foam.material());
        assertEquals(plain.a(), foam.a()); assertEquals(plain.argb(), foam.argb());
    }
}
