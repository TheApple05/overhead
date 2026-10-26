package dev.overhead.config;

import dev.overhead.scene.SceneSettings;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class ConfigStoreTest {
    @TempDir Path directory;

    @Test void missingFileUsesEverydayWithoutWriting() {
        Path file = directory.resolve("overhead.json");
        ConfigStore store = new ConfigStore(file);
        assertEquals(SceneSettings.defaults(), store.load());
        assertEquals(ExpandedSettings.defaults(), store.expanded());
        assertFalse(Files.exists(file));
        assertNull(store.lastError());
    }

    @Test void roundTripIncludesAllIndependentEffects() throws IOException {
        Path file = directory.resolve("config/overhead.json");
        ConfigStore store = new ConfigStore(file);
        SceneSettings scene = new SceneSettings(true, true, false, true, 1.25, 0.5, 1.8, 0.75, 0.17, SceneSettings.Performance.HIGH);
        ExpandedSettings environment = ExpandedSettings.defaults().withDepthWaterStrength(.73);
        for (ExpandedSettings.Effect effect : ExpandedSettings.Effect.values()) environment = environment.with(effect, !environment.enabled(effect));
        store.save(scene, environment);
        ConfigStore reloaded = new ConfigStore(file);
        assertEquals(scene, reloaded.load());
        assertEquals(environment, reloaded.expanded());
        assertTrue(Files.readString(file).contains("\"schemaVersion\": 1"));
        try (var files = Files.list(file.getParent())) { assertEquals(1, files.count()); }
    }

    @Test void malformedFileIsPreservedAndReported() throws IOException {
        Path file = directory.resolve("overhead.json");
        String malformed = "{not valid JSON";
        Files.writeString(file, malformed);
        ConfigStore store = new ConfigStore(file);
        assertEquals(SceneSettings.defaults(), store.load());
        assertNotNull(store.lastError());
        assertEquals(malformed, Files.readString(file));
    }

    @Test void missingAndWrongTypesRetainDefaultsAndLegacyFormatWorks() throws IOException {
        Path file = directory.resolve("overhead.json");
        Files.writeString(file, "{\"aircraft\":false,\"activity\":\"oops\",\"birds\":\"false\",\"performance\":\"unknown\"}");
        SceneSettings settings = new ConfigStore(file).load();
        assertFalse(settings.aircraft());
        assertTrue(settings.birds());
        assertEquals(1, settings.activity());
        assertEquals(SceneSettings.Performance.BALANCED, settings.performance());
    }

    @Test void numbersAreBoundedAndNonfiniteUsesDefault() throws IOException {
        Path file = directory.resolve("overhead.json");
        Files.writeString(file, "{\"scene\":{\"activity\":999,\"birdDensity\":-1,\"soundVolume\":5,\"rareFrequency\":1e999}}");
        SceneSettings settings = new ConfigStore(file).load();
        assertEquals(2, settings.activity());
        assertEquals(0, settings.birdDensity());
        assertEquals(1, settings.soundVolume());
        assertEquals(1, settings.rareFrequency());
    }

    @Test void failedSaveDoesNotPublishDraft() throws IOException {
        Path file = directory.resolve("occupied");
        Files.createDirectory(file);
        Files.writeString(file.resolve("keep.txt"), "preserve");
        ConfigStore store = new ConfigStore(file);
        ExpandedSettings changed = ExpandedSettings.defaults().with(ExpandedSettings.Effect.RAINBOWS, false);
        assertThrows(IOException.class, () -> store.save(SceneSettings.defaults(), changed));
        assertEquals(ExpandedSettings.defaults(), store.expanded());
        assertEquals("preserve", Files.readString(file.resolve("keep.txt")));
        try (var files = Files.list(directory)) { assertEquals(1, files.count()); }
    }

    @Test void changingOneEffectPreservesTheOtherOptions() {
        ExpandedSettings original = ExpandedSettings.defaults().withDepthWaterStrength(.61);
        for (ExpandedSettings.Effect effect : ExpandedSettings.Effect.values()) {
            ExpandedSettings changed = original.with(effect, !original.enabled(effect));
            for (ExpandedSettings.Effect other : ExpandedSettings.Effect.values()) {
                assertEquals(effect == other ? !original.enabled(other) : original.enabled(other), changed.enabled(other));
            }
            assertEquals(.61, changed.depthWaterStrength());
        }
    }

    @Test void olderEnvironmentSettingsGetDepthTintDefaultsWithoutRewriting() throws IOException {
        Path file = directory.resolve("overhead.json");
        String older = "{\"schemaVersion\":1,\"environment\":{\"puddles\":false}}";
        Files.writeString(file, older);
        ConfigStore store = new ConfigStore(file);
        store.load();
        assertFalse(store.expanded().puddles());
        assertTrue(store.expanded().depthWaterTint());
        assertEquals(.35, store.expanded().depthWaterStrength());
        assertEquals(older, Files.readString(file));
    }

    @Test void depthStrengthClampsBoundsAndRejectsInvalidOrNonfiniteValues() throws IOException {
        Path file = directory.resolve("overhead.json");
        String[] inputs = {"-4", "4", "1e999", "\"NaN\"", "null", "false"};
        double[] expected = {0, 1, .35, .35, .35, .35};
        for (int i = 0; i < inputs.length; i++) {
            Files.writeString(file, "{\"environment\":{\"depthWaterTint\":false,\"depthWaterStrength\":" + inputs[i] + "}}");
            ConfigStore store = new ConfigStore(file);
            store.load();
            assertFalse(store.expanded().depthWaterTint());
            assertEquals(expected[i], store.expanded().depthWaterStrength(), inputs[i]);
            assertNull(store.lastError());
        }
    }

    @Test void directStrengthEditsAreSafeAndPreserveEffectPreferences() {
        ExpandedSettings original = ExpandedSettings.defaults().with(ExpandedSettings.Effect.DEPTH_WATER_TINT, false);
        assertEquals(.35, original.withDepthWaterStrength(Double.NaN).depthWaterStrength());
        assertEquals(.35, original.withDepthWaterStrength(Double.POSITIVE_INFINITY).depthWaterStrength());
        assertEquals(0, original.withDepthWaterStrength(-1).depthWaterStrength());
        assertEquals(1, original.withDepthWaterStrength(2).depthWaterStrength());
        assertFalse(original.withDepthWaterStrength(.8).depthWaterTint());
        for (ExpandedSettings.Effect effect : ExpandedSettings.Effect.values()) {
            assertEquals(original.enabled(effect), original.withDepthWaterStrength(.8).enabled(effect));
        }
    }

    @Test void olderJsonEnablesGlowingSwarmsAndSavedOffPreferenceSurvivesReload() throws IOException {
        Path file = directory.resolve("overhead.json");
        String older = "{\"schemaVersion\":1,\"scene\":{\"aircraft\":false},\"environment\":{\"shoreFoam\":false,\"depthWaterStrength\":0.6}}";
        Files.writeString(file, older);
        ConfigStore store = new ConfigStore(file);
        store.load();
        assertTrue(store.expanded().bioluminescence());
        assertFalse(store.get().aircraft());
        assertFalse(store.expanded().shoreFoam());
        assertEquals(.6, store.expanded().depthWaterStrength());
        assertEquals(older, Files.readString(file));

        store.save(store.get(), store.expanded().with(ExpandedSettings.Effect.BIOLUMINESCENCE, false));
        ConfigStore reloaded = new ConfigStore(file);
        reloaded.load();
        assertFalse(reloaded.expanded().bioluminescence());
        assertFalse(reloaded.get().aircraft());
        assertFalse(reloaded.expanded().shoreFoam());
        assertEquals(.6, reloaded.expanded().depthWaterStrength());
        assertTrue(Files.readString(file).contains("\"bioluminescence\": false"));
    }

    @Test void legacyExplicitConstructorKeepsGlowingSwarmsOffWhileProductionDefaultsEnableThem() {
        ExpandedSettings isolated = new ExpandedSettings(false, false, false, false, false, false, false,
                false, false, false, true, false, false, false, false, false, .35);
        assertFalse(isolated.bioluminescence());
        assertTrue(isolated.shoreFoam());
        assertTrue(ExpandedSettings.defaults().bioluminescence());
        assertFalse(isolated.withDepthWaterStrength(.8).bioluminescence());
        assertFalse(isolated.with(ExpandedSettings.Effect.WATER_RIPPLES, true).bioluminescence());
        assertTrue(isolated.with(ExpandedSettings.Effect.BIOLUMINESCENCE, true).bioluminescence());
    }

    @Test void olderJsonEnablesCloudLayersAndSavedOffPreferenceSurvivesReload() throws IOException {
        Path file = directory.resolve("overhead.json");
        String older = "{\"schemaVersion\":1,\"environment\":{\"bioluminescence\":false,\"depthWaterStrength\":0.6}}";
        Files.writeString(file, older);
        ConfigStore store = new ConfigStore(file);
        store.load();
        assertTrue(store.expanded().layeredClouds());
        assertFalse(store.expanded().bioluminescence());
        assertEquals(older, Files.readString(file));

        store.save(store.get(), store.expanded().with(ExpandedSettings.Effect.LAYERED_CLOUDS, false));
        ConfigStore reloaded = new ConfigStore(file);
        reloaded.load();
        assertFalse(reloaded.expanded().layeredClouds());
        assertFalse(reloaded.expanded().bioluminescence());
        assertEquals(.6, reloaded.expanded().depthWaterStrength());
        assertTrue(Files.readString(file).contains("\"layeredClouds\": false"));
    }

    @Test void olderBookSelectionsMigrateWithoutRewritingTheFile() throws IOException {
        Path file = directory.resolve("overhead.json");
        for (boolean oldMotes : new boolean[]{false, true}) {
            String original = "{\"environment\":{\"biomeMotes\":" + oldMotes + ",\"puddles\":false}}";
            Files.writeString(file, original);
            ConfigStore store = new ConfigStore(file); store.load();
            assertEquals(oldMotes, store.expanded().bookGlyphs());
            assertEquals(AtmosphereOwner.AUTO, store.expanded().atmosphereOwner());
            assertFalse(store.expanded().puddles());
            assertEquals(original, Files.readString(file));
        }
    }

    @Test void independentBookPreferenceAndAtmosphereRoundTripWithoutResettingOtherEffects() throws IOException {
        Path file = directory.resolve("overhead.json");
        for (AtmosphereOwner owner : AtmosphereOwner.values()) {
            var environment = ExpandedSettings.defaults().with(ExpandedSettings.Effect.BIOME_MOTES, false)
                    .with(ExpandedSettings.Effect.BOOK_GLYPHS, true).withAtmosphereOwner(owner).withDepthWaterStrength(.64);
            ConfigStore store = new ConfigStore(file); store.save(SceneSettings.defaults(), environment);
            ConfigStore reload = new ConfigStore(file); reload.load();
            assertEquals(environment, reload.expanded());
            assertTrue(reload.expanded().bookGlyphs()); assertFalse(reload.expanded().biomeMotes());
            for (var effect : ExpandedSettings.Effect.values())
                assertEquals(owner, environment.with(effect, !environment.enabled(effect)).atmosphereOwner());
            assertEquals(owner, environment.withDepthWaterStrength(.18).atmosphereOwner());
        }
    }

    @Test void atmosphereModesHaveExplicitExternalFallbackAndInvalidValuesUseAuto() throws IOException {
        assertFalse(AtmosphereOwner.AUTO.usesExternalAtmosphere(false));
        assertTrue(AtmosphereOwner.AUTO.usesExternalAtmosphere(true));
        assertTrue(AtmosphereOwner.SHADER.usesExternalAtmosphere(false));
        assertTrue(AtmosphereOwner.SHADER.usesExternalAtmosphere(true));
        assertFalse(AtmosphereOwner.OVERHEAD.usesExternalAtmosphere(false));
        assertFalse(AtmosphereOwner.OVERHEAD.usesExternalAtmosphere(true));
        Path file = directory.resolve("overhead.json");
        Files.writeString(file, "{\"environment\":{\"atmosphereOwner\":\"unknown\",\"biomeMotes\":false,\"bookGlyphs\":true}}");
        ConfigStore store = new ConfigStore(file); store.load();
        assertEquals(AtmosphereOwner.AUTO, store.expanded().atmosphereOwner()); assertTrue(store.expanded().bookGlyphs());
        assertEquals(AtmosphereOwner.OVERHEAD, AtmosphereOwner.parse(" overhead "));
        assertEquals(AtmosphereOwner.AUTO, AtmosphereOwner.parse(null));
    }

    @Test void bothLegacyExplicitConstructorsKeepCloudsOffAndCopiesPreserveTheSelection() {
        ExpandedSettings older = new ExpandedSettings(false, false, false, false, false, false, false,
                false, false, false, true, false, false, false, false, false, .35);
        ExpandedSettings previous = new ExpandedSettings(false, false, false, false, false, false, false,
                false, false, false, true, false, false, false, false, false, .35, true);
        assertFalse(older.layeredClouds());
        assertFalse(previous.layeredClouds());
        assertTrue(previous.bioluminescence());
        assertTrue(ExpandedSettings.defaults().layeredClouds());
        assertFalse(previous.withDepthWaterStrength(.8).layeredClouds());
        assertFalse(previous.with(ExpandedSettings.Effect.WATER_RIPPLES, true).layeredClouds());
        assertTrue(previous.with(ExpandedSettings.Effect.LAYERED_CLOUDS, true).layeredClouds());
    }
}
