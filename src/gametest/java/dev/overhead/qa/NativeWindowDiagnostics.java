package dev.overhead.qa;

import net.minecraft.client.Minecraft;
import org.lwjgl.sdl.SDLError;
import org.lwjgl.sdl.SDLVideo;
import java.util.LinkedHashMap;
import java.util.Map;

/** Window/limiter evidence and an explicit isolated-test restore. QA source set only. */
public final class NativeWindowDiagnostics {
    private NativeWindowDiagnostics() { }

    /** Restore only this native test client's SDL window, never another Minecraft instance. */
    public static Map<String, Object> restore(Minecraft client) {
        if (!Boolean.getBoolean("overhead.qa.livingOcean") || client.level == null) {
            throw new IllegalStateException("Window restore is restricted to the isolated living-ocean game test");
        }
        var result = new LinkedHashMap<String, Object>();
        result.put("before", read(client));
        long handle = client.getWindow().handle();
        boolean shown = SDLVideo.SDL_ShowWindow(handle);
        result.put("showSucceeded", shown);
        if (!shown) result.put("showError", String.valueOf(SDLError.SDL_GetError()));
        boolean restored = SDLVideo.SDL_RestoreWindow(handle);
        result.put("restoreSucceeded", restored);
        if (!restored) result.put("restoreError", String.valueOf(SDLError.SDL_GetError()));
        boolean raised = SDLVideo.SDL_RaiseWindow(handle);
        result.put("raiseSucceeded", raised);
        if (!raised) result.put("raiseError", String.valueOf(SDLError.SDL_GetError()));
        // No SDL_SyncWindow: wait ordinary game ticks so SDL can deliver visibility events
        // without blocking the event thread. Call read() again after that settling period.
        result.put("immediateAfter", read(client));
        return Map.copyOf(result);
    }

    public static Map<String, Object> read(Minecraft client) {
        var result = new LinkedHashMap<String, Object>();
        var window = client.getWindow();
        var tracker = client.getFramerateLimitTracker();
        result.put("capturedNanoTime", System.nanoTime());
        result.put("qaThrottleOverride", Boolean.getBoolean("overhead.qa.livingOcean") && client.level != null);
        result.put("throttleReason", tracker.getThrottleReason().name());
        result.put("effectiveFpsLimit", tracker.getFramerateLimit());
        result.put("configuredFpsLimit", client.options.framerateLimit().get());
        result.put("inactivityMode", client.options.inactivityFpsLimit().get().name());
        result.put("vsync", client.options.enableVsync().get());
        result.put("iconified", window.isIconified());
        result.put("focused", window.isFocused());
        result.put("exclusiveFullscreen", window.isExclusiveFullscreen());
        long flags = SDLVideo.SDL_GetWindowFlags(window.handle());
        result.put("sdlWindowFlags", Long.toUnsignedString(flags));
        result.put("sdlHidden", (flags & SDLVideo.SDL_WINDOW_HIDDEN) != 0);
        result.put("sdlMinimized", (flags & SDLVideo.SDL_WINDOW_MINIMIZED) != 0);
        result.put("sdlInputFocus", (flags & SDLVideo.SDL_WINDOW_INPUT_FOCUS) != 0);
        result.put("presentationEligible", (flags & (SDLVideo.SDL_WINDOW_HIDDEN | SDLVideo.SDL_WINDOW_MINIMIZED)) == 0
                && !window.isIconified() && (window.isFocused() || !window.isExclusiveFullscreen())
                && window.getWidth() > 0 && window.getHeight() > 0);
        result.put("framebufferWidth", window.getWidth());
        result.put("framebufferHeight", window.getHeight());
        result.put("nativeFramePacing", NativeFrameProfiler.framePacing());
        return Map.copyOf(result);
    }
}
