package dev.overhead.config;

import dev.overhead.scene.SceneSettings;
import dev.overhead.cloud.CloudControl;
import dev.overhead.render.OverheadRenderer;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.packs.PackSelectionScreen;
import net.minecraft.network.chat.Component;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleSupplier;

/** Edits a private draft; only Apply publishes it to the running scene. */
public final class OverheadSettingsScreen extends Screen {
    private final Screen parent;
    private final ConfigStore store;
    private SceneSettings draft;
    private ExpandedSettings environment;
    private Category category = Category.SKY;
    private int page;
    private int pages = 1;
    private String status;

    private enum Category {
        SKY("Sky"), ENVIRONMENT("Environment"), WATER("Water & ground");
        final String label;
        Category(String label) { this.label = label; }
    }

    private interface Control { AbstractWidget create(int x, int y, int width); }

    public OverheadSettingsScreen(Screen parent, ConfigStore store) {
        super(Component.literal("Overhead"));
        this.parent = parent;
        this.store = store;
        this.draft = store.get();
        this.environment = store.expanded();
        if (store.lastError() != null) status = "Config could not be read; editing defaults.";
    }

    @Override
    protected void init() {
        int contentWidth = Math.min(450, width - 16);
        int left = (width - contentWidth) / 2;
        int tabWidth = (contentWidth - 8) / 3;
        for (Category tab : Category.values()) {
            Button button = Button.builder(Component.literal(tab.label), ignored -> {
                category = tab;
                page = 0;
                rebuildWidgets();
            }).bounds(left + tab.ordinal() * (tabWidth + 4), 32, tabWidth, 20).build();
            button.active = category != tab;
            addRenderableWidget(button);
        }

        List<Control> controls = controls();
        int columns = contentWidth >= 340 ? 2 : 1;
        int rows = Math.max(1, (height - 136) / 24);
        int capacity = rows * columns;
        pages = Math.max(1, (controls.size() + capacity - 1) / capacity);
        page = Math.min(page, pages - 1);
        int cellWidth = (contentWidth - (columns - 1) * 6) / columns;
        for (int i = page * capacity; i < Math.min(controls.size(), (page + 1) * capacity); i++) {
            int cell = i - page * capacity;
            addRenderableWidget(controls.get(i).create(left + (cell % columns) * (cellWidth + 6),
                    64 + (cell / columns) * 24, cellWidth));
        }

        Button previous = Button.builder(Component.literal("< Previous"), ignored -> { page--; rebuildWidgets(); })
                .bounds(left, height - 53, Math.min(94, contentWidth / 3), 20).build();
        previous.active = page > 0;
        addRenderableWidget(previous);
        Button next = Button.builder(Component.literal("Next >"), ignored -> { page++; rebuildWidgets(); })
                .bounds(left + contentWidth - Math.min(94, contentWidth / 3), height - 53, Math.min(94, contentWidth / 3), 20).build();
        next.active = page + 1 < pages;
        addRenderableWidget(next);

        int footerWidth = (contentWidth - 8) / 3;
        addRenderableWidget(Button.builder(Component.literal("Apply"), ignored -> apply())
                .bounds(left, height - 27, footerWidth, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Cancel"), ignored -> onClose())
                .bounds(left + footerWidth + 4, height - 27, footerWidth, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Reset"), ignored -> {
            draft = SceneSettings.defaults();
            environment = ExpandedSettings.defaults();
            status = "Defaults restored in draft. Apply to save.";
            rebuildWidgets();
        }).bounds(left + (footerWidth + 4) * 2, height - 27, footerWidth, 20)
                .tooltip(Tooltip.create(Component.literal("Reset all categories to Everyday / Balanced. Apply to save; Cancel to discard."))).build());
    }

    private List<Control> controls() {
        List<Control> result = new ArrayList<>();
        switch (category) {
            case SKY -> {
                result.add((x, y, w) -> Button.builder(Component.literal(atmosphereLabel()), button -> {
                    var owners = AtmosphereOwner.values();
                    environment = environment.withAtmosphereOwner(owners[(environment.atmosphereOwner().ordinal() + 1) % owners.length]);
                    rebuildWidgets();
                }).bounds(x, y, w, 20).tooltip(Tooltip.create(Component.literal(
                        "Auto lets active shaders own clouds, water color, fog and explicit soft ocean halos. Recognized cloud companions and Bathymetry retain their effects. Shader also hides those halos without a pack. Overhead retains its atmosphere and halos; disable overlapping shader clouds yourself. Animal bodies and luminous cores remain. Saved effect toggles are preserved."))).build());
                result.add((x, y, w) -> Button.builder(Component.literal("Preset: " + presetLabel()), ignored -> {
                    boolean everyday = !(draft.contrails() || draft.aircraft()
                            || environment.satellites() || environment.satelliteTrains());
                    draft = new SceneSettings(true, everyday, everyday, true, draft.activity(), draft.birdDensity(),
                            draft.contrailFrequency(), draft.rareFrequency(), draft.soundVolume(), draft.performance());
                    environment = environment.withModernSkyPreset(everyday);
                    rebuildWidgets();
                }).bounds(x, y, w, 20).tooltip(Tooltip.create(Component.literal("Both presets enable birds and shooting stars. Natural disables aircraft, contrails, satellites and satellite trains; Everyday enables them. Intensity and other environment settings are preserved."))).build());
                result.add((x, y, w) -> Button.builder(Component.literal("Performance: " + titleCase(draft.performance().name())), ignored -> {
                    SceneSettings.Performance[] values = SceneSettings.Performance.values();
                    draft = new SceneSettings(draft.birds(), draft.contrails(), draft.aircraft(), draft.meteors(), draft.activity(), draft.birdDensity(),
                            draft.contrailFrequency(), draft.rareFrequency(), draft.soundVolume(), values[(draft.performance().ordinal() + 1) % values.length]);
                    rebuildWidgets();
                }).bounds(x, y, w, 20).tooltip(Tooltip.create(Component.literal("Caps active groups, birds, trails, and nearby effects. Balanced is recommended."))).build());
                result.add(slider("Overall activity", () -> draft.activity(), 2, value -> setNumber(0, value)));
                result.add(slider("Bird density", () -> draft.birdDensity(), 2, value -> setNumber(1, value)));
                result.add(slider("Contrail frequency", () -> draft.contrailFrequency(), 2, value -> setNumber(2, value)));
                result.add(slider("Rare events", () -> draft.rareFrequency(), 2, value -> setNumber(3, value)));
                result.add(slider("Bird volume", () -> draft.soundVolume(), 1, value -> setNumber(4, value)));
                result.add(toggle("Birds", () -> draft.birds(), () -> setSkyToggle(0), "Ambient flocks, gulls, raptors, and migration formations."));
                result.add(toggle("Contrails", () -> draft.contrails(), () -> setSkyToggle(1), "Long-lived trails drift and break up in the wind."));
                result.add(toggle("Aircraft", () -> draft.aircraft(), () -> setSkyToggle(2), "Hide the aircraft silhouette while keeping contrails enabled."));
                result.add(toggle("Shooting stars", () -> draft.meteors(), () -> setSkyToggle(3), "Brief silent streaks on clear nights."));
                result.add(satelliteEffect("Satellites", ExpandedSettings.Effect.SATELLITES, "Steady pale lights crossing the clear twilight and night sky."));
                result.add(satelliteEffect("Satellite trains", ExpandedSettings.Effect.SATELLITE_TRAINS, "Occasional aligned trains of steady lights. Independent from individual satellites."));
                result.add(effect("Rainbows", ExpandedSettings.Effect.RAINBOWS, "Soft rainbow arcs after rain clears in daylight."));
                result.add(effect("Meteor showers", ExpandedSettings.Effect.METEOR_SHOWERS, "Rare clusters of shooting stars. Respects the shooting stars toggle."));
                result.add(effect("Auroras", ExpandedSettings.Effect.AURORAS, "Slow ribbons of color over cold biomes on clear nights."));
                boolean externalClouds = CloudControl.externalClouds()
                        || environment.atmosphereOwner().usesExternalAtmosphere(OverheadRenderer.shaderPackInUse());
                result.add(effect(externalClouds ? "Clouds / External" : "Layered clouds", ExpandedSettings.Effect.LAYERED_CLOUDS,
                        externalClouds ? "Another atmosphere renderer currently owns clouds. This switch preserves your saved Overhead preference."
                        : "Drifting cloud layers blend into shared shapes and replace vanilla clouds."));
            }
            case ENVIRONMENT -> {
                result.add((x, y, w) -> Button.builder(Component.literal("Resource packs..."), ignored ->
                        minecraft.gui.setScreen(new PackSelectionScreen(minecraft.getResourcePackRepository(), packs -> {
                            minecraft.options.updateResourcePacks(packs);
                            minecraft.gui.setScreen(this);
                        }, minecraft.getResourcePackDirectory(), Component.translatable("resourcePack.title"))))
                        .bounds(x, y, w, 20).tooltip(Tooltip.create(Component.literal(
                                "Manage visual packs. Packed Packs can provide profiles when installed. Overhead settings remain in draft."))).build());
                result.add(effect("Fireflies", ExpandedSettings.Effect.FIREFLIES, "Tiny lights near foliage on calm evenings."));
                result.add(effect("Butterflies", ExpandedSettings.Effect.BUTTERFLIES, "Small fluttering visitors near flowers and grass."));
                result.add(effect("Falling leaves", ExpandedSettings.Effect.FALLING_LEAVES, "Leaves drift beneath nearby trees."));
                result.add(effect("Ambient motes", ExpandedSettings.Effect.BIOME_MOTES, "Restrained floating dust, pollen and spores."));
                result.add(effect("Book glyphs", ExpandedSettings.Effect.BOOK_GLYPHS, "Matching cosmetic glyphs around Mending, Feather Falling and Frost Walker books. Independent from ambient motes."));
                result.add(effect("Weather detail", ExpandedSettings.Effect.WEATHER, "Local precipitation and wind-driven weather particles."));
                result.add(effect("Wind smoke", ExpandedSettings.Effect.WIND_SMOKE, "Campfire smoke moves with the same wind as the sky."));
                result.add(effect("Light shafts", ExpandedSettings.Effect.LIGHT_SHAFTS, "Decorative sunbeams near foliage. Off by default; not shader-based volumetric lighting."));
            }
            case WATER -> {
                boolean bathymetry = FabricLoader.getInstance().isModLoaded("bathymetry");
                boolean external = environment.atmosphereOwner().usesExternalAtmosphere(OverheadRenderer.shaderPackInUse());
                String depthDescription = bathymetry
                        ? "Bathymetry is installed, so Overhead automatically disables its own depth tint. Saved preferences are retained."
                        : external ? "The external atmosphere currently owns water color and fog. This switch keeps your saved Overhead preference for use when Overhead owns the atmosphere."
                        : "Deeper water becomes darker while preserving its biome color. With Living ocean, nighttime ocean fog blends to deep teal. Only your client view changes.";
                result.add((x, y, w) -> {
                    Button button = Button.builder(Component.literal(bathymetry ? "Depth tint: Bathymetry" : "Depth tint: " + (environment.depthWaterTint() ? "On" : "Off") + (external ? " / External" : "")), pressed -> {
                        environment = environment.with(ExpandedSettings.Effect.DEPTH_WATER_TINT, !environment.depthWaterTint());
                        pressed.setMessage(Component.literal("Depth tint: " + (environment.depthWaterTint() ? "On" : "Off") + (external ? " / External" : "")));
                    }).bounds(x, y, w, 20).tooltip(Tooltip.create(Component.literal(depthDescription))).build();
                    button.active = !bathymetry;
                    return button;
                });
                result.add((x, y, w) -> {
                    ValueSlider slider = new ValueSlider(x, y, w, "Depth strength", environment.depthWaterStrength(), 1,
                            value -> environment = environment.withDepthWaterStrength(value));
                    slider.active = !bathymetry;
                    slider.setTooltip(Tooltip.create(Component.literal(bathymetry ? depthDescription
                            : "How strongly water darkens with depth. Default: 35%. Apply rebuilds visible water meshes; this does not change world data.")));
                    return slider;
                });
                result.add(effect("Water ripples", ExpandedSettings.Effect.WATER_RIPPLES, "Surface rings and movement wakes."));
                result.add(effect("Shore foam", ExpandedSettings.Effect.SHORE_FOAM, "Small breaking foam bands along loaded shorelines."));
                result.add(effect("Living ocean", ExpandedSettings.Effect.BIOLUMINESCENCE, "Nighttime plankton blooms, glowing currents, fish, jellyfish and luminous surface water."));
                result.add(effect("Puddles", ExpandedSettings.Effect.PUDDLES, "Temporary cosmetic wet patches during rain. No blocks change."));
                result.add(effect("Footprints", ExpandedSettings.Effect.FOOTPRINTS, "Temporary impressions on suitable nearby surfaces."));
                result.add(effect("Bubble pops", ExpandedSettings.Effect.BUBBLE_POP, "Small rings as underwater bubbles reach the surface."));
            }
        }
        return result;
    }

    private Control effect(String name, ExpandedSettings.Effect effect, String description) {
        return toggle(name, () -> environment.enabled(effect),
                () -> {
                    environment = environment.with(effect, !environment.enabled(effect));
                    if (effect == ExpandedSettings.Effect.SATELLITES || effect == ExpandedSettings.Effect.SATELLITE_TRAINS)
                        rebuildWidgets();
                }, description);
    }

    private Control satelliteEffect(String name, ExpandedSettings.Effect effect, String description) {
        boolean waiting = OverheadRenderer.renderCapabilities().rangePolicy().nearbyOnly();
        return effect(name + (waiting ? " / Depth wait" : ""), effect, description
                + (waiting ? " Currently hidden: installed LOD terrain depth is unverified. Your saved selection is preserved."
                : " Hidden whenever installed LOD terrain depth is unverified; no DH or Voxy visibility certification is implied."));
    }

    private String atmosphereLabel() {
        String selected = titleCase(environment.atmosphereOwner().name());
        boolean external = environment.atmosphereOwner().usesExternalAtmosphere(OverheadRenderer.shaderPackInUse());
        boolean companion = CloudControl.externalClouds() || FabricLoader.getInstance().isModLoaded("bathymetry");
        return "Atmosphere: " + selected + (environment.atmosphereOwner() == AtmosphereOwner.AUTO
                ? external ? " / Shader" : companion ? " / Companions" : " / Overhead" : "");
    }

    private Control toggle(String label, BooleanSupplier enabled, Runnable change, String description) {
        return (x, y, w) -> Button.builder(Component.literal(label + ": " + (enabled.getAsBoolean() ? "On" : "Off")), button -> {
            change.run();
            button.setMessage(Component.literal(label + ": " + (enabled.getAsBoolean() ? "On" : "Off")));
        }).bounds(x, y, w, 20).tooltip(Tooltip.create(Component.literal(description))).build();
    }

    private Control slider(String label, DoubleSupplier current, double max, DoubleConsumer change) {
        return (x, y, w) -> new ValueSlider(x, y, w, label, current.getAsDouble(), max, change);
    }

    private void setNumber(int field, double value) {
        draft = new SceneSettings(draft.birds(), draft.contrails(), draft.aircraft(), draft.meteors(),
                field == 0 ? value : draft.activity(), field == 1 ? value : draft.birdDensity(),
                field == 2 ? value : draft.contrailFrequency(), field == 3 ? value : draft.rareFrequency(),
                field == 4 ? value : draft.soundVolume(), draft.performance());
    }

    private void setSkyToggle(int field) {
        draft = new SceneSettings(field == 0 ? !draft.birds() : draft.birds(),
                field == 1 ? !draft.contrails() : draft.contrails(), field == 2 ? !draft.aircraft() : draft.aircraft(),
                field == 3 ? !draft.meteors() : draft.meteors(), draft.activity(), draft.birdDensity(),
                draft.contrailFrequency(), draft.rareFrequency(), draft.soundVolume(), draft.performance());
        // The preset's label depends on these two independent switches.
        rebuildWidgets();
    }

    private void apply() {
        try {
            store.save(draft, environment);
            onClose();
        } catch (IOException ex) {
            status = "Save failed. Your draft is still here.";
        }
    }

    @Override public void onClose() { minecraft.gui.setScreen(parent); }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
        graphics.centeredText(font, title, width / 2, 10, 0xFFF2EDDE);
        graphics.centeredText(font, "Ambient details, at your pace", width / 2, 21, 0xFFAAAFA9);
        graphics.centeredText(font, (page + 1) + " / " + pages, width / 2, height - 47, 0xFFE3E7DF);
        if (status != null) graphics.centeredText(font, status, width / 2, height - 65, 0xFFFFCE88);
    }

    private static String titleCase(String value) { return value.charAt(0) + value.substring(1).toLowerCase(Locale.ROOT); }

    private String presetLabel() {
        if (!draft.birds() || !draft.meteors() || draft.contrails() != draft.aircraft()
                || environment.satellites() != draft.aircraft()
                || environment.satelliteTrains() != draft.contrails()) return "Custom";
        return draft.contrails() ? "Everyday" : "Natural";
    }

    private static final class ValueSlider extends AbstractSliderButton {
        private final String label;
        private final double maximum;
        private final DoubleConsumer change;
        ValueSlider(int x, int y, int width, String label, double initial, double maximum, DoubleConsumer change) {
            super(x, y, width, 20, Component.empty(), initial / maximum);
            this.label = label;
            this.maximum = maximum;
            this.change = change;
            updateMessage();
        }
        @Override protected void updateMessage() { setMessage(Component.literal(label + ": " + Math.round(value * maximum * 100) + "%")); }
        @Override protected void applyValue() { change.accept(Math.round(value * maximum * 100) / 100.0); }
    }
}
