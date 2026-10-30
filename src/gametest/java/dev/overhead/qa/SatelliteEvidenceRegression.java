package dev.overhead.qa;

import dev.overhead.scene.SceneSnapshot;
import dev.overhead.scene.Vec3d;
import dev.overhead.render.RenderCapabilities;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.TypeInsnNode;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipFile;

/** CPU fixtures test guards only; they never become native population/visibility evidence. */
public final class SatelliteEvidenceRegression {
    private static int checks;
    private static void check(boolean value, String message) { if (!value) throw new AssertionError(message); checks++; }
    private static void rejected(Runnable action) {
        try { action.run(); } catch (IllegalStateException expected) { checks++; return; }
        throw new AssertionError("Guard accepted invalid input");
    }
    private static SceneSnapshot.Satellite pass(long id, int count) {
        var lights = new ArrayList<SceneSnapshot.SatelliteLight>();
        for (int i = 0; i < count; i++) lights.add(new SceneSnapshot.SatelliteLight(new Vec3d(i, 50, -30), new Vec3d(i + .01, 50, -30), .8f));
        return new SceneSnapshot.Satellite(id, count > 1, lights);
    }
    private static SceneSnapshot scene(List<SceneSnapshot.Satellite> passes) {
        return new SceneSnapshot(17, List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), passes);
    }
    public static void main(String[] args) throws Exception {
        if (args.length > 1) throw new IllegalArgumentException("Optional one explicitly selected frozen preview21 JAR for the separate inactive legacy proof");
        boolean actualLegacyProof = args.length == 1;
        String previous = System.getProperty("overhead.qa.satellites");
        try {
            System.clearProperty("overhead.qa.satellites");
            var plugin = new SatelliteQaMixinPlugin();
            check(!plugin.shouldApplyMixin("absent.legacy.Target", "absent.new.Satellite"), "Inactive hook resolved new API");
            new SatelliteGameTest().runTest(null); checks++;
            if (actualLegacyProof) legacy(Path.of(args[0]));
            System.setProperty("overhead.qa.satellites", "true");
            check(plugin.shouldApplyMixin("dev.overhead.render.SceneGeometry", "dev.overhead.qa.mixin.SatelliteSceneFilterMixin"), "Missing selected hook");
            check(!plugin.shouldApplyMixin("wrong.Target", "dev.overhead.qa.mixin.SatelliteSceneFilterMixin"), "Wrong target accepted");
            rejected(() -> plugin.shouldApplyMixin("wrong.Target", "unknown.Hook"));
            check(SatelliteEvidence.counts(scene(List.of(pass(-1, 12), pass(-2, 1), pass(-3, 1)))).get("totalPoints") == 14, "Cap boundary");
            rejected(() -> SatelliteEvidence.counts(scene(List.of(pass(-1, 7)))));
            rejected(() -> SatelliteEvidence.counts(scene(List.of(pass(-1, 13)))));
            rejected(() -> SatelliteEvidence.counts(scene(List.of(pass(-1, 8), pass(-2, 8)))));
            rejected(() -> SatelliteEvidence.counts(scene(List.of(pass(-1, 1), pass(-2, 1), pass(-3, 1)))));
            rejected(() -> SatelliteEvidence.counts(scene(List.of(pass(-1, 1), pass(-1, 1)))));
            var invalid = new SceneSnapshot.Satellite(-1, false, List.of(new SceneSnapshot.SatelliteLight(Vec3d.ZERO, new Vec3d(Double.NaN, 0, 0), .8f)));
            rejected(() -> SatelliteEvidence.counts(scene(List.of(invalid))));
            var source = scene(List.of(pass(-1, 8)));
            check(SatelliteEvidence.filter(source) == source, "Inactive filter changed snapshot");
            SatelliteEvidence.start(); SatelliteEvidence.worldStarted();
            SatelliteEvidence.bindControl(source); SatelliteEvidence.hide(true);
            SceneSnapshot filtered = SatelliteEvidence.filter(source);
            check(filtered.satellites().isEmpty() && SatelliteEvidence.other(source).equals(filtered), "Pixel filter changed other scene fields");
            check(source.satellites().size() == 1, "Pixel filter mutated natural source");
            SatelliteEvidence.hide(false); check(SatelliteEvidence.filter(source) == source, "ON did not retain original source");
            rejected(() -> SatelliteEvidence.filter(scene(List.of(pass(-2, 8)))));
            SatelliteEvidence.emitted(0, 6); checks++;
            rejected(() -> SatelliteEvidence.emitted(0, 0));
            SatelliteEvidence.worldReturned(); rejected(() -> SatelliteEvidence.emitted(0, 6));
            SatelliteEvidence.stop();
            check(SatelliteEvidence.tree(Map.of("b", "2", "a", "1")).equals(SatelliteEvidence.tree(Map.of("a", "1", "b", "2"))), "Unstable tree order");
            check(!SatelliteEvidence.tree(Map.of("a", "1")).equals(SatelliteEvidence.tree(Map.of("a", "2"))), "Tree did not bind bytes");
            SatelliteVisualFixture.checkWindow(Map.of("presentationEligible", true, "width", 1920, "height", 1080)); checks++;
            rejected(() -> SatelliteVisualFixture.checkWindow(Map.of("presentationEligible", false, "width", 1920, "height", 1080)));
            backendAttestation();
            readiness();
            sourceAbi();
            System.out.println("Satellite CPU guards passed: checks=" + checks + "; actualLegacyProof="
                    + (actualLegacyProof ? "selected_frozen_preview21" : "not_requested") + "; no native visibility/performance acceptance");
        } finally {
            SatelliteEvidence.stop();
            if (previous == null) System.clearProperty("overhead.qa.satellites"); else System.setProperty("overhead.qa.satellites", previous);
        }
    }
    private static RenderCapabilities caps(RenderCapabilities.Backend backend, RenderCapabilities.ShaderRoute shader,
                                            RenderCapabilities.LodProvider lod, long frame) {
        return new RenderCapabilities(frame, backend, shader, lod,
                RenderCapabilities.DepthConvention.FORWARD_ZERO_TO_ONE, false, "");
    }
    private static Map<String, Object> readinessView(long frame, int matrix) {
        return Map.of("nativeReady", true, "completedWorldFrames", frame, "latestProjection", Map.of(
                "cameraSha256", "a".repeat(64), "projectionSha256", String.format(java.util.Locale.ROOT, "%064x", matrix),
                "camera", Map.of("x", .5, "y", 385.62, "z", .5), "sourceSceneTimeSeconds", 0.0));
    }
    private static final Map<String, Double> EYE = Map.of("x", .5, "y", 385.62, "z", .5);
    private static final Map<String, Object> WINDOW = Map.of("width", 1920, "height", 1080,
            "presentationEligible", true, "iconified", false, "vsync", false, "configuredFpsLimit", 60);
    private static void readiness() {
        Object world = new Object(), player = new Object(); long owner = Thread.currentThread().threadId();
        var settling = new SatelliteEvidence.NativeReadiness(world, player, owner);
        for (int i = 0; i < 7; i++) check(!settling.poll(world, player, owner, i * .05,
                readinessView(i + 2, i), EYE, EYE, WINDOW), "Slewing projection became ready");
        for (int i = 7; i < 16; i++) check(!settling.poll(world, player, owner, i * .05,
                readinessView(i + 2, 7), EYE, EYE, WINDOW), "Fewer than10 matchingticks accepted");
        check(settling.poll(world, player, owner, .8, readinessView(18, 7), EYE, EYE, WINDOW), "10stableticks failed readiness");
        check(((List<?>) settling.report().get("observations")).size() == 17, "Startup slew observations were discarded");
        check(settling.report().get("nativeCameraWritten").equals(false) && settling.report().get("sourceClockReset").equals(false), "Readiness changed production inputs");
        var duplicate = new SatelliteEvidence.NativeReadiness(world, player, owner);
        for (int i = 0; i < 25; i++) check(!duplicate.poll(world, player, owner, 0,
                readinessView(i + 2, 1), EYE, EYE, WINDOW), "Duplicate productiontick counted");
        check(duplicate.report().get("distinctProductionTicks").equals(1), "Duplicate time consumed distincttick budget");
        var noFrame = new SatelliteEvidence.NativeReadiness(world, player, owner);
        for (int i = 0; i < 20; i++) check(!noFrame.poll(world, player, owner, i * .05,
                readinessView(2, 1), EYE, EYE, WINDOW), "Stale native frame qualified");
        var reset = new SatelliteEvidence.NativeReadiness(world, player, owner);
        for (int i = 0; i < 9; i++) check(!reset.poll(world, player, owner, i * .05,
                readinessView(i + 2, 1), EYE, EYE, WINDOW), "Early readiness");
        check(!reset.poll(world, player, owner, .4, readinessView(12, 2), EYE, EYE, WINDOW), "Duplicate-tick matrix change ignored");
        check(reset.report().get("consecutiveStableTicks").equals(0), "Duplicate change did not reset streak");
        for (int i = 9; i < 18; i++) check(!reset.poll(world, player, owner, i * .05,
                readinessView(i + 4, 2), EYE, EYE, WINDOW), "Reset streak shortened10tick requirement");
        check(reset.poll(world, player, owner, .9, readinessView(22, 2), EYE, EYE, WINDOW), "Reset streak could not recover");
        var gap = new SatelliteEvidence.NativeReadiness(world, player, owner);
        gap.poll(world, player, owner, 0, readinessView(2, 1), EYE, EYE, WINDOW);
        gap.poll(world, player, owner, .1, readinessView(3, 1), EYE, EYE, WINDOW);
        check(gap.report().get("consecutiveStableTicks").equals(1), "Skipped real productiontick counted consecutive");
        rejected(() -> gap.poll(new Object(), player, owner, .15, readinessView(4, 1), EYE, EYE, WINDOW));
        rejected(() -> gap.poll(world, new Object(), owner, .15, readinessView(4, 1), EYE, EYE, WINDOW));
        rejected(() -> gap.poll(world, player, owner + 1, .15, readinessView(4, 1), EYE, EYE, WINDOW));
        var polls = new SatelliteEvidence.NativeReadiness(world, player, owner);
        for (int i = 0; i < 400; i++) polls.poll(world, player, owner, 0, readinessView(2, 1), EYE, EYE, WINDOW);
        rejected(() -> polls.poll(world, player, owner, 0, readinessView(2, 1), EYE, EYE, WINDOW));
        var bound = new SatelliteEvidence.NativeReadiness(world, player, owner);
        for (int i = 0; i < 200; i++) bound.poll(world, player, owner, i * .05, readinessView(i + 2, i), EYE, EYE, WINDOW);
        rejected(() -> bound.poll(world, player, owner, 10, readinessView(202, 201), EYE, EYE, WINDOW));
        var clockBound = new SatelliteEvidence.NativeReadiness(world, player, owner);
        clockBound.poll(world, player, owner, 0, readinessView(2, 1), EYE, EYE, WINDOW);
        rejected(() -> clockBound.poll(world, player, owner, 11, readinessView(3, 1), EYE, EYE, WINDOW));
    }
    private static void backendAttestation() {
        var ordinary = caps(RenderCapabilities.Backend.OTHER, RenderCapabilities.ShaderRoute.NONE, RenderCapabilities.LodProvider.NONE, 1);
        var proven = SatelliteEvidence.attestBackend("OpenGL", "LWJGL version 3.4.3-snapshot", ordinary);
        check(proven.get("accepted").equals(true) && proven.get("rawCapabilityBackend").equals("OTHER"), "Independent actual OpenGL proof failed");
        check(SatelliteEvidence.attestBackend("OpenGL", "LWJGL version test", caps(RenderCapabilities.Backend.OPENGL,
                RenderCapabilities.ShaderRoute.NONE, RenderCapabilities.LodProvider.NONE, 1)).get("accepted").equals(true), "OpenGL diagnostic rejected");
        for (String actual : new String[]{"Vulkan", "unknown", "", "LWJGL"}) check(
                SatelliteEvidence.attestBackend(actual, "LWJGL version test", ordinary).get("accepted").equals(false), "Inferred OpenGL from library alone");
        for (var invalid : List.of(caps(RenderCapabilities.Backend.UNINITIALIZED, RenderCapabilities.ShaderRoute.NONE, RenderCapabilities.LodProvider.NONE, 1),
                caps(RenderCapabilities.Backend.VULKAN, RenderCapabilities.ShaderRoute.NONE, RenderCapabilities.LodProvider.NONE, 1),
                caps(RenderCapabilities.Backend.OTHER, RenderCapabilities.ShaderRoute.UNAVAILABLE, RenderCapabilities.LodProvider.NONE, 1),
                caps(RenderCapabilities.Backend.OTHER, RenderCapabilities.ShaderRoute.ENTITIES, RenderCapabilities.LodProvider.NONE, 1),
                caps(RenderCapabilities.Backend.OTHER, RenderCapabilities.ShaderRoute.NONE, RenderCapabilities.LodProvider.VOXY, 1),
                caps(RenderCapabilities.Backend.OTHER, RenderCapabilities.ShaderRoute.NONE, RenderCapabilities.LodProvider.NONE, 0))) check(
                SatelliteEvidence.attestBackend("OpenGL", "LWJGL version test", invalid).get("accepted").equals(false), "Accepted unsupported native route");
    }
    private static byte[] bytes(String name) throws Exception {
        try (var input = SatelliteEvidenceRegression.class.getClassLoader().getResourceAsStream(name.replace('.', '/') + ".class")) {
            if (input == null) throw new AssertionError("Missing compiled QA class"); return input.readAllBytes();
        }
    }
    private static void sourceAbi() throws Exception {
        for (String name : List.of("dev.overhead.qa.SatelliteVisualFixture", "dev.overhead.qa.SatelliteVisualFixture$Driver")) {
            var node = new ClassNode(); new ClassReader(bytes(name)).accept(node, 0);
            for (var method : node.methods) for (var instruction : method.instructions) {
                if (instruction instanceof MethodInsnNode call && call.owner.equals("dev/overhead/scene/SceneManager"))
                    check(!Set.of("<init>", "tick", "preview", "clear", "setSatellites").contains(call.name), "QA creates/advances/injects population");
                if (instruction instanceof TypeInsnNode allocation && allocation.getOpcode() == Opcodes.NEW)
                    check(!allocation.desc.equals("dev/overhead/scene/SceneManager") && !allocation.desc.equals("java/util/Random"), "QA substitutes RNG/scene");
            }
        }
        var entry = new ClassNode(); new ClassReader(bytes("dev.overhead.qa.SatelliteGameTest")).accept(entry, 0);
        var run = entry.methods.stream().filter(m -> m.name.equals("runTest")).findFirst().orElseThrow();
        var calls = new ArrayList<MethodInsnNode>();
        for (var instruction : run.instructions) if (instruction instanceof MethodInsnNode call) calls.add(call);
        check(calls.getFirst().owner.equals("java/lang/Boolean") && calls.getFirst().name.equals("getBoolean"), "Entry point runs before mode guard");
        check(calls.stream().anyMatch(c -> c.owner.equals("dev/overhead/qa/SatelliteVisualFixture") && c.name.equals("run")), "Entry does not reach selected fixture");
    }
    private static void legacy(Path jar) throws Exception {
        check(SatelliteEvidence.sha(Files.readAllBytes(jar)).equals("e21610b3163e471f12467ec894e78bbfd907ad41d02ffe29cf182ccd182c2664"), "Wrong frozen P21 archive");
        try (var archive = new ZipFile(jar.toFile())) {
            var forbidden = new ArrayList<String>();
            ClassLoader loader = new ClassLoader(SatelliteEvidenceRegression.class.getClassLoader()) {
                @Override protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                    synchronized (getClassLoadingLock(name)) {
                        Class<?> loaded = findLoadedClass(name); if (loaded != null) return loaded;
                        try {
                            byte[] content;
                            if (name.equals("dev.overhead.qa.SatelliteGameTest") || name.equals("dev.overhead.qa.SatelliteQaMixinPlugin")) content = bytes(name);
                            else if (name.startsWith("dev.overhead.scene.")) {
                                var entry = archive.getEntry(name.replace('.', '/') + ".class");
                                if (entry == null) { forbidden.add(name); throw new ClassNotFoundException(name); }
                                try (var input = archive.getInputStream(entry)) { content = input.readAllBytes(); }
                            } else if (name.startsWith("dev.overhead.qa.Satellite")) {
                                forbidden.add(name); throw new ClassNotFoundException(name);
                            } else return super.loadClass(name, resolve);
                            Class<?> selected = defineClass(name, content, 0, content.length); if (resolve) resolveClass(selected); return selected;
                        } catch (ClassNotFoundException error) { throw error; }
                        catch (Exception error) { throw new ClassNotFoundException(name, error); }
                    }
                }
            };
            Class<?> snapshot = Class.forName("dev.overhead.scene.SceneSnapshot", false, loader);
            check(snapshot.getRecordComponents().length == 8, "Legacy loader did not select old snapshot");
            Class<?> plugin = Class.forName("dev.overhead.qa.SatelliteQaMixinPlugin", true, loader);
            check(plugin.getMethod("shouldApplyMixin", String.class, String.class).invoke(plugin.getConstructor().newInstance(), "old.Target", "new.Hook").equals(false), "Inactive old-JAR hook applied");
            Class<?> entry = Class.forName("dev.overhead.qa.SatelliteGameTest", true, loader);
            var run = entry.getMethod("runTest", net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext.class);
            run.invoke(entry.getConstructor().newInstance(), new Object[]{null});
            check(forbidden.isEmpty(), "Inactive launch resolved satellite-only class: " + forbidden);
        }
    }
}
