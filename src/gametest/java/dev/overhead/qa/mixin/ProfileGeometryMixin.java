package dev.overhead.qa.mixin;

import dev.overhead.qa.NativeFrameProfiler;
import dev.overhead.qa.IntegratedPixelControl;
import dev.overhead.qa.SurfaceMaterialProbe;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import java.lang.management.ManagementFactory;

@Mixin(targets = "dev.overhead.render.SceneGeometry", remap = false)
public abstract class ProfileGeometryMixin {
    @Unique private static final ThreadLocal<long[]> overheadqa$start = ThreadLocal.withInitial(() -> new long[2]);
    @Unique private static final com.sun.management.ThreadMXBean overheadqa$allocation = overheadqa$allocationBean();
    @Unique private static com.sun.management.ThreadMXBean overheadqa$allocationBean() {
        var bean = ManagementFactory.getThreadMXBean();
        if (!(bean instanceof com.sun.management.ThreadMXBean allocation) || !allocation.isThreadAllocatedMemorySupported()) return null;
        if (!allocation.isThreadAllocatedMemoryEnabled()) allocation.setThreadAllocatedMemoryEnabled(true);
        return allocation;
    }
    @Unique private static long overheadqa$allocatedBytes() {
        return overheadqa$allocation == null ? -1 : overheadqa$allocation.getThreadAllocatedBytes(Thread.currentThread().threadId());
    }
    @Inject(method = "extract", at = @At("HEAD"), cancellable = true, remap = false)
    private static void overheadqa$before(CallbackInfoReturnable<Object> cir) {
        long[] state = overheadqa$start.get();
        if (IntegratedPixelControl.isHidden()) { state[0] = 0; cir.setReturnValue(IntegratedPixelControl.suppressGeometry()); return; }
        if (!NativeFrameProfiler.isActive()) { state[0] = 0; return; }
        state[1] = overheadqa$allocatedBytes(); state[0] = System.nanoTime();
    }
    @Inject(method = "extract", at = @At("RETURN"), cancellable = true, remap = false)
    private static void overheadqa$after(CallbackInfoReturnable<Object> cir) {
        Object original = cir.getReturnValue();
        IntegratedPixelControl.observeVisible(original);
        long[] state = overheadqa$start.get();
        if (state[0] != 0) {
            long duration = System.nanoTime() - state[0], bytes = overheadqa$allocatedBytes();
            NativeFrameProfiler.addExtraction(duration, state[1] < 0 || bytes < 0 ? -1 : Math.max(0, bytes - state[1]));
            state[0] = 0;
        }
        Object submitted = SurfaceMaterialProbe.transform(original);
        if (submitted != original) cir.setReturnValue(submitted);
    }
}
