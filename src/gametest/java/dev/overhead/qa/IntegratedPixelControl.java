package dev.overhead.qa;

import dev.overhead.OverheadClient;
import dev.overhead.scene.SceneManager;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/** QA-only mesh suppression. Existing freeze clears Overhead-owned particles equally for ON/OFF;
 * vanilla/background particles, water tint, fog and world settings are preserved. */
public final class IntegratedPixelControl {
    private static volatile Access access;
    private static volatile boolean active, hidden;
    private static final AtomicLong suppressed = new AtomicLong(), visible = new AtomicLong(), nonempty = new AtomicLong();
    private IntegratedPixelControl() { }

    private record Access(Object empty, Method[] phases, Method vertexCount) { }

    /** ABI validation and empty-buffer construction happen before any control work. */
    static synchronized void prevalidateGeometry() throws ReflectiveOperationException {
        if (access != null) return;
        Class<?> geometry = Class.forName("dev.overhead.render.SceneGeometry");
        Class<?> packed = Class.forName("dev.overhead.render.SceneGeometry$Packed");
        Constructor<?> packedConstructor = packed.getDeclaredConstructor(float[].class, int[].class);
        Constructor<?> geometryConstructor = geometry.getDeclaredConstructor(packed, packed, packed);
        packedConstructor.setAccessible(true); geometryConstructor.setAccessible(true);
        Method[] phases = {geometry.getDeclaredMethod("solid"), geometry.getDeclaredMethod("translucent"), geometry.getDeclaredMethod("surface")};
        for (Method phase : phases) { phase.setAccessible(true); if (phase.getReturnType() != packed) throw new IllegalStateException("Unexpected geometry phase ABI"); }
        Method count = packed.getDeclaredMethod("vertexCount"); count.setAccessible(true);
        if (count.getReturnType() != int.class) throw new IllegalStateException("Unexpected packed vertex-count ABI");
        Object solid = packedConstructor.newInstance(new float[0], new int[0]);
        Object translucent = packedConstructor.newInstance(new float[0], new int[0]);
        Object surface = packedConstructor.newInstance(new float[0], new int[0]);
        Object empty = geometryConstructor.newInstance(solid, translucent, surface);
        for (Method phase : phases) if ((int) count.invoke(phase.invoke(empty)) != 0) throw new IllegalStateException("Empty geometry is not empty");
        access = new Access(empty, phases, count);
    }

    static Scope begin() throws ReflectiveOperationException {
        if (!Boolean.getBoolean("overhead.qa.earlyOceanPixelControls")) throw new IllegalStateException("Pixel controls require their explicit mode");
        prevalidateGeometry();
        Field instance = OverheadClient.class.getDeclaredField("instance"); instance.setAccessible(true);
        Field sceneField = OverheadClient.class.getDeclaredField("scene"); sceneField.setAccessible(true);
        SceneManager scene = (SceneManager) sceneField.get(instance.get(null));
        synchronized (IntegratedPixelControl.class) {
            if (active || hidden) throw new IllegalStateException("Overlapping integrated pixel controls");
            Scope scope = new Scope(scene, scene.isFrozen());
            active = true; hidden = false; resetCounters(); scene.setFrozen(true);
            return scope;
        }
    }

    public static boolean isHidden() { return active && hidden; }
    public static Object suppressGeometry() {
        if (!isHidden() || access == null) throw new IllegalStateException("Mesh suppression was not prepared");
        suppressed.incrementAndGet(); return access.empty;
    }
    public static void observeVisible(Object geometry) {
        if (!active || hidden) return;
        visible.incrementAndGet();
        try {
            for (Method phase : access.phases) if ((int) access.vertexCount.invoke(phase.invoke(geometry)) > 0) {
                nonempty.incrementAndGet(); break;
            }
        } catch (ReflectiveOperationException error) { throw new IllegalStateException("Cannot verify positive mesh control", error); }
    }
    static void select(boolean hide) {
        if (!active) throw new IllegalStateException("Pixel control is inactive");
        resetCounters(); hidden = hide;
    }
    private static void resetCounters() { suppressed.set(0); visible.set(0); nonempty.set(0); }
    static Map<String, Object> counts() {
        return Map.of("meshHidden", isHidden(), "suppressedExtractions", suppressed.get(),
                "visibleExtractions", visible.get(), "nonEmptyExtractions", nonempty.get());
    }
    static boolean flushed(boolean hide) { return hide ? suppressed.get() >= 3 : visible.get() >= 3 && nonempty.get() > 0; }
    static boolean restored() { return !active && !hidden; }
    static Object emptyForRegression() throws ReflectiveOperationException { prevalidateGeometry(); return access.empty; }

    static final class Scope implements AutoCloseable {
        private final SceneManager scene;
        private final boolean previousFrozen;
        private boolean closed;
        Scope(SceneManager scene, boolean previousFrozen) { this.scene = scene; this.previousFrozen = previousFrozen; }
        double time() { return scene.snapshot().timeSeconds(); }
        boolean freezeRestored() { return closed && scene.isFrozen() == previousFrozen; }
        @Override public void close() {
            if (closed) return;
            try { hidden = false; scene.setFrozen(previousFrozen); }
            finally { active = false; closed = true; }
        }
    }
}
