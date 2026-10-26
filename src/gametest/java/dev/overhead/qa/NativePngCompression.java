package dev.overhead.qa;

import org.lwjgl.stb.STBImageWrite;

import java.util.Map;

/** One lossless PNG compression setting lease in the isolated QA process. */
final class NativePngCompression implements AutoCloseable {
    static final int REQUESTED_LEVEL = 1;
    static final int FORCED_FILTER_NONE = 0;
    private static NativePngCompression owner;
    private final int previousLevel;
    private final int previousFilter;
    private volatile boolean restored;

    private NativePngCompression(int previousLevel, int previousFilter) {
        this.previousLevel = previousLevel;
        this.previousFilter = previousFilter;
    }

    static synchronized NativePngCompression acquire() {
        if (owner != null) throw new IllegalStateException("Overlapping native PNG recording lifetimes");
        var lease = new NativePngCompression(STBImageWrite.stbi_write_png_compression_level.get(0),
                STBImageWrite.stbi_write_force_png_filter.get(0));
        STBImageWrite.stbi_write_png_compression_level.put(0, REQUESTED_LEVEL);
        STBImageWrite.stbi_write_force_png_filter.put(0, FORCED_FILTER_NONE);
        owner = lease;
        return lease;
    }

    Map<String, Object> report() {
        return Map.of("method", "NativeImage.writeToFile through STB PNG; lossless pixels unchanged",
                "requestedStbCompressionLevel", REQUESTED_LEVEL, "previousStbCompressionLevel", previousLevel,
                "effectiveBuiltInStbQuality", 5, "forcedPngFilter", FORCED_FILTER_NONE,
                "pngFilterLabel", "None; adaptive five-filter search disabled", "previousStbPngFilter", previousFilter,
                "semantics", "STB quality setting, not java.util.zip BEST_SPEED; the built-in STB compressor clamps values below 5",
                "lifetime", "isolated QA process; previous global value restored only after all bounded PNG writer tasks terminate",
                "previousGlobalValueRestored", restored);
    }

    @Override public void close() {
        synchronized (NativePngCompression.class) {
            if (restored) return;
            if (owner != this) throw new IllegalStateException("Native PNG compression lease lost its owner");
            STBImageWrite.stbi_write_png_compression_level.put(0, previousLevel);
            STBImageWrite.stbi_write_force_png_filter.put(0, previousFilter);
            restored = true;
            owner = null;
        }
    }
}
