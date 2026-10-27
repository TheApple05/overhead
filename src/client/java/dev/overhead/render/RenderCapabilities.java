package dev.overhead.render;

/** Effective rendering route for one main frame; diagnostics are not a compatibility certification. */
public record RenderCapabilities(long frame, Backend backend, ShaderRoute shaderRoute, LodProvider lodProvider,
                                 DepthConvention depthConvention, boolean extendedDepth, String fallbackReason,
                                 boolean lodInstalled, RenderRangePolicy rangePolicy) {
    public enum Backend { OPENGL, VULKAN, OTHER, UNINITIALIZED }
    public enum ShaderRoute { NONE, ENTITIES, KAPPA_53_PARTICLES, UNAVAILABLE }
    public enum LodProvider { NONE, DISTANT_HORIZONS, VOXY, COMBINED }
    public enum DepthConvention { SHADER_DEFINED, REVERSE_ZERO_TO_ONE, REVERSE_NEGATIVE_ONE_TO_ONE,
        FORWARD_ZERO_TO_ONE, FORWARD_NEGATIVE_ONE_TO_ONE }

    /** Retains the original diagnostic constructor for callers without an options snapshot. */
    public RenderCapabilities(long frame, Backend backend, ShaderRoute shaderRoute, LodProvider lodProvider,
                              DepthConvention depthConvention, boolean extendedDepth, String fallbackReason) {
        this(frame, backend, shaderRoute, lodProvider, depthConvention, extendedDepth, fallbackReason,
                lodProvider != LodProvider.NONE, RenderRangePolicy.resolve(lodProvider != LodProvider.NONE, extendedDepth, 0));
    }

    static RenderCapabilities from(long frame, String backendName, IrisCompat.State iris, LodCompat.Status lod, boolean extended) {
        return from(frame, backendName, iris, lod, extended, !lod.provider().equals("none"), 0);
    }

    static RenderCapabilities from(long frame, String backendName, IrisCompat.State iris, LodCompat.Status lod,
                                   boolean extended, boolean installed, int nativeChunks) {
        ShaderRoute route = !iris.active() ? ShaderRoute.NONE : !iris.available() ? ShaderRoute.UNAVAILABLE
                : iris.particles() ? ShaderRoute.KAPPA_53_PARTICLES : ShaderRoute.ENTITIES;
        LodProvider provider = switch (lod.provider()) {
            case "distanthorizons" -> LodProvider.DISTANT_HORIZONS;
            case "voxy" -> LodProvider.VOXY;
            case "voxy+distanthorizons" -> LodProvider.COMBINED;
            default -> LodProvider.NONE;
        };
        boolean reverse = iris.active() ? iris.reverseZ() : lod.reverseZ();
        boolean zeroOne = iris.active() || lod.zeroToOne();
        DepthConvention depth = iris.active() ? DepthConvention.SHADER_DEFINED : reverse ? (zeroOne ? DepthConvention.REVERSE_ZERO_TO_ONE
                : DepthConvention.REVERSE_NEGATIVE_ONE_TO_ONE) : (zeroOne ? DepthConvention.FORWARD_ZERO_TO_ONE
                : DepthConvention.FORWARD_NEGATIVE_ONE_TO_ONE);
        String name = backendName.toLowerCase(java.util.Locale.ROOT);
        Backend backend = name.contains("opengl") ? Backend.OPENGL : name.contains("vulkan") ? Backend.VULKAN
                : name.isBlank() ? Backend.UNINITIALIZED : Backend.OTHER;
        boolean effectiveExtended = extended && !iris.active() && iris.available() && lod.nativeExtendedSky()
                && provider != LodProvider.COMBINED;
        RenderRangePolicy range = RenderRangePolicy.resolve(installed, effectiveExtended, nativeChunks);
        String reason = iris.available() ? lod.limitation() : iris.limitation();
        if (range.nearbyOnly() && reason.isBlank())
            reason = "Installed LOD depth is unverified; scenery is limited to the native nearby radius.";
        return new RenderCapabilities(frame, backend, route, provider,
                depth, effectiveExtended, reason, installed, range);
    }
}
