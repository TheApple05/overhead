package dev.overhead.config;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;
import dev.overhead.OverheadClient;

/** Loaded only through Mod Menu's optional entrypoint. */
public final class OverheadModMenu implements ModMenuApi {
    @Override
    public ConfigScreenFactory<?> getModConfigScreenFactory() {
        return parent -> new OverheadSettingsScreen(parent, OverheadClient.config());
    }
}
