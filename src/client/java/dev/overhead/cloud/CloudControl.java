package dev.overhead.cloud;

import net.fabricmc.loader.api.FabricLoader;

/** Render-thread visible ownership flag; no global video options are changed. */
public final class CloudControl {
    private static final boolean EXTERNAL_CLOUDS = FabricLoader.getInstance().isModLoaded("betterclouds")
            || FabricLoader.getInstance().isModLoaded("sfcr")
            || FabricLoader.getInstance().isModLoaded("simpleclouds")
            || FabricLoader.getInstance().isModLoaded("cirrus");
    private static volatile boolean replacingVanilla;
    private CloudControl() { }
    public static boolean externalClouds() { return EXTERNAL_CLOUDS; }
    public static void setReplacingVanilla(boolean active) { replacingVanilla = active && !EXTERNAL_CLOUDS; }
    public static boolean replacingVanilla() { return replacingVanilla; }
}
