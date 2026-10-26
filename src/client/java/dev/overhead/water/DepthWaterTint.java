package dev.overhead.water;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.chunk.RenderSectionRegion;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Original depth shading of the existing water tint. Worker threads read only their supplied
 * renderer snapshot and one immutable settings value; no live world or chunk cache is accessed.
 */
public final class DepthWaterTint {
    private static final String SODIUM_SNAPSHOT = "net.caffeinemc.mods.sodium.client.world.LevelSlice";
    private static final boolean EXTERNAL_BATHYMETRY = FabricLoader.getInstance().isModLoaded("bathymetry");
    private static volatile Options options = new Options(false, DepthTintMath.DEFAULT_STRENGTH);

    private record Options(boolean enabled, double strength) { }

    private DepthWaterTint() { }

    /** Call on the client thread; a true result means existing chunk meshes need a rebuild. */
    public static boolean configure(boolean enabled, double strength) {
        Options next = new Options(enabled && !EXTERNAL_BATHYMETRY, DepthTintMath.normalizeStrength(strength));
        if (next.equals(options)) return false;
        options = next;
        return true;
    }

    public static boolean externalBathymetryPresent() { return EXTERNAL_BATHYMETRY; }

    public static int apply(BlockAndTintGetter snapshot, BlockPos position, int original) {
        Options current = options;
        if (!current.enabled || current.strength <= 0 || snapshot == null || position == null) return original;
        // Both verified mesh builders supply a three-section-wide immutable view. The 12-block
        // downward scan and one-block horizontal stencil stay inside its neighboring sections.
        // Other providers (live ClientLevel, particles, unknown LOD renderers) keep their own tint.
        if (!(snapshot instanceof RenderSectionRegion) && !snapshot.getClass().getName().equals(SODIUM_SNAPSHOT)) return original;
        int minimumY = snapshot.getMinY();
        long maximumY = (long) minimumY + snapshot.getHeight();
        if (position.getY() < minimumY || position.getY() >= maximumY) return original;
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        int center = depth(snapshot, position.getX(), position.getY(), position.getZ(), minimumY, maximumY, cursor);
        if (center == 0) return original;
        double smoothed = DepthTintMath.smoothDepth(center,
                depth(snapshot, position.getX(), position.getY(), position.getZ() - 1, minimumY, maximumY, cursor),
                depth(snapshot, position.getX() + 1, position.getY(), position.getZ(), minimumY, maximumY, cursor),
                depth(snapshot, position.getX(), position.getY(), position.getZ() + 1, minimumY, maximumY, cursor),
                depth(snapshot, position.getX() - 1, position.getY(), position.getZ(), minimumY, maximumY, cursor));
        return DepthTintMath.tint(original, smoothed, current.strength);
    }

    private static int depth(BlockAndTintGetter snapshot, int x, int y, int z, int minimumY,
                             long maximumY, BlockPos.MutableBlockPos cursor) {
        cursor.set(x, y, z);
        BlockState surface = snapshot.getBlockState(cursor);
        // Flowing water, waterlogged blocks, lava, and submerged tint calls remain unchanged.
        if (!surface.is(Blocks.WATER) || !surface.getFluidState().isSource()) return 0;
        if ((long) y + 1 < maximumY && snapshot.getFluidState(cursor.set(x, y + 1, z)).is(FluidTags.WATER)) return 0;
        return DepthTintMath.columnDepth(y, minimumY, offset -> offset == 0
                || snapshot.getFluidState(cursor.set(x, y - offset, z)).is(FluidTags.WATER));
    }
}
