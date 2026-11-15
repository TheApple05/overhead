package dev.overhead.qa;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/** Pure program-context, completed-return and cleanup checks; no Minecraft, Iris or GPU startup. */
public final class PhotonPresentationRegression {
    private PhotonPresentationRegression() { }
    public interface Callback { void draw(Object pose, Object consumer); }
    public static void main(String[] args) throws Exception {
        if (args.length == 1 && args[0].equals("--inactive")) {
            inactive();
            try { Class.forName("dev.overhead.render.FrameMaterialPolicy", false, PhotonPresentationRegression.class.getClassLoader());
                throw new AssertionError("Older artifact proof unexpectedly includes FrameMaterialPolicy");
            } catch (ClassNotFoundException expected) { }
            System.out.println("productionOriginSha256=" + origin("dev.overhead.render.OverheadRenderer"));
            System.out.println("harnessOriginSha256=" + origin("dev.overhead.qa.PhotonPresentationEvidence"));
            System.out.println("Photon inactive older-artifact regression passed with no FrameMaterialPolicy available"); return;
        }
        inactive(); generation(); delegation(); lifecycle();
        if (args.length == 1 && args[0].equals("--production-abi")) {
            System.out.println(PhotonPresentationEvidence.prevalidateSelectedAbi());
            System.out.println("productionOriginSha256=" + origin("dev.overhead.render.OverheadRenderer"));
            System.out.println("harnessOriginSha256=" + origin("dev.overhead.qa.PhotonPresentationEvidence"));
        }
        System.out.println("Photon presentation regression passed: lazy inactive guard, completed assignment generations, exact-once opaque callback delegation, finally cleanup, actual program/role accounting, legacy versus selected counts, stale/shadow/missing-return failures and six ordered boundaries; no GPU or compatibility claim.");
    }
    private static void inactive() throws java.io.IOException {
        String old = System.getProperty(PhotonPresentationEvidence.PROPERTY);
        try {
            System.setProperty(PhotonPresentationEvidence.PROPERTY, "false");
            PhotonPresentationEvidence.validateRequestedMode();
            PhotonPresentationEvidence.assignmentReturned(null, null);
            PhotonPoolPublication.configure(null, null, null, null);
            PhotonPoolConfigSave.run(null, null, null, null);
            Object callback = new Object(); require(PhotonPresentationEvidence.wrapSubmission(null, callback, false) == callback, "Inactive proxy allocated");
            PhotonPresentationEvidence.callbackBegin(true); PhotonPresentationEvidence.callbackReturned(true);
            PhotonPresentationEvidence.emissionBegin(2, true, null, 15); PhotonPresentationEvidence.emissionReturned(2, true, 3);
            require(!PhotonPresentationEvidence.active(), "Inactive mode prepared a session");
            System.setProperty(PhotonPresentationEvidence.PROPERTY, "true");
            reject(PhotonPresentationEvidence::validateRequestedMode, "Unpinned new mode accepted");
        } finally { PhotonPresentationEvidence.clear(); if (old == null) System.clearProperty(PhotonPresentationEvidence.PROPERTY); else System.setProperty(PhotonPresentationEvidence.PROPERTY, old); }
    }
    private static void generation() {
        var cache = new PhotonPresentationEvidence.Bootstrap(); Object pipeline = new Object();
        require(!cache.current(pipeline, new PhotonPresentationEvidence.Binding("EMISSIVE_ENTITIES", 1)), "Unknown assignment matched");
        cache.assign(pipeline, "ENTITIES_TRANSLUCENT"); var first = cache.bindings.get(pipeline);
        require(cache.current(pipeline, first), "Completed assignment not captured");
        cache.assign(pipeline, "EMISSIVE_ENTITIES");
        require(!cache.current(pipeline, first) && cache.completed == 2, "Reload/new assignment did not invalidate queued context");
        for (int i = 0; i < 15; i++) cache.assign(new Object(), "ENTITIES_TRANSLUCENT");
        reject(() -> cache.assign(new Object(), "EMISSIVE_ENTITIES"), "Unbounded assignments accepted");
        var failed = new PhotonPresentationEvidence.Bootstrap();
        failed.failed(pipeline, "EMISSIVE_ENTITIES", "java.lang.reflect.InvocationTargetException", java.util.List.of("java.lang.IllegalStateException"));
        failed.failed(pipeline, "EMISSIVE_ENTITIES", "java.lang.reflect.InvocationTargetException", java.util.List.of("java.lang.IllegalStateException"));
        require(failed.failures.size() == 1 && failed.failures.getFirst().attempts == 2 && failed.history.isEmpty(),
                "Failed assignment was promoted to a completed binding or retained unbounded duplicate records");
    }
    private static void delegation() throws Exception {
        Object pose = new Object(), consumer = new Object(); AtomicInteger called = new AtomicInteger(), before = new AtomicInteger(), after = new AtomicInteger();
        var method = Callback.class.getMethod("draw", Object.class, Object.class);
        Callback original = (p, c) -> { require(p == pose && c == consumer, "Callback/consumer arguments replaced"); called.incrementAndGet(); };
        Callback wrapped = (Callback) PhotonPresentationEvidence.delegate(Callback.class, method, original, before::incrementAndGet,
                returned -> { require(returned, "Successful callback classified as exceptional"); after.incrementAndGet(); });
        wrapped.draw(pose, consumer);
        require(called.get() == 1 && before.get() == 1 && after.get() == 1, "Callback replayed or lost cleanup");
        RuntimeException same = new IllegalStateException("fixture");
        Callback throwing = (p, c) -> { throw same; };
        Callback failed = (Callback) PhotonPresentationEvidence.delegate(Callback.class, method, throwing, () -> { },
                returned -> { require(!returned, "Throwing callback accepted as completed"); after.incrementAndGet(); });
        try { failed.draw(pose, consumer); throw new AssertionError("Missing original exception"); }
        catch (RuntimeException error) { require(error == same, "Callback exception identity changed"); }
        require(after.get() == 2, "Finally cleanup omitted on exception");
    }
    private static void lifecycle() {
        var valid = session();
        for (int phase = 0; phase < 3; phase++) {
            point(valid, phase * 2); draw(valid, false, true, "ENTITIES_TRANSLUCENT", new int[]{3, 3, 0, 0});
            draw(valid, false, true, "EMISSIVE_ENTITIES", new int[]{0, 0, 3, 0});
            point(valid, phase * 2 + 1);
        }
        valid.finish(); require(Boolean.TRUE.equals(valid.ledger.get("worldClosedNormally")), "Normal close missing");
        reject(valid::finish, "Duplicate close accepted"); reject(() -> point(session(), 4), "Pool preceded natural routes");
        var missing = session(); point(missing, 0); reject(() -> point(missing, 1), "Missing program coverage accepted");
        var wrong = session(); point(wrong, 0); wrong.begin(new PhotonPresentationEvidence.Binding("PARTICLES_TRANSLUCENT", 1), "p", false);
        wrong.callbackBegin(true); wrong.usable(true); reject(() -> wrong.emitBegin(2, true, new int[]{0, 3, 0, 0}), "Entity emitter inferred a program from roles");
        reject(() -> wrong.end(false), "Exceptional callback accepted"); require(wrong.depth == 0, "Failed callback context leaked");
        var noEmitter = session(); point(noEmitter, 0); noEmitter.begin(new PhotonPresentationEvidence.Binding("ENTITIES_TRANSLUCENT", 1), "p", false);
        noEmitter.callbackBegin(true); noEmitter.usable(true); noEmitter.callbackReturned(true);
        reject(() -> noEmitter.end(true), "Usable callback without an actual emitter return accepted"); require(noEmitter.depth == 0, "Rejected callback leaked");
        var stale = session(); point(stale, 0); stale.begin(new PhotonPresentationEvidence.Binding("ENTITIES_TRANSLUCENT", 1), "p", false);
        stale.callbackBegin(true); stale.usable(false); stale.callbackReturned(true); stale.end(true);
        require(stale.counters.get("staleCallbacks") == 1 && stale.counters.get("selectedEntityVertices") == 0, "Stale callback counted forwarded vertices");
        var shadow = session(); point(shadow, 0); draw(shadow, true, true, "ENTITIES_TRANSLUCENT", new int[]{0, 3, 0, 0});
        draw(shadow, false, true, "ENTITIES_TRANSLUCENT", new int[]{0, 3, 0, 0});
        draw(shadow, false, true, "EMISSIVE_ENTITIES", new int[]{0, 0, 3, 0});
        reject(() -> point(shadow, 1), "Shadow emission promoted to a main-view observation");
        var legacy = session(); point(legacy, 0); draw(legacy, false, false, "ENTITIES_TRANSLUCENT", new int[]{3, 0, 0, 0});
        require(legacy.counters.get("legacyEntityVertices") == 3 && legacy.counters.get("selectedEntityVertices") == 0, "Old/new counts double counted");
        var mismatch = session(); point(mismatch, 0); mismatch.begin(new PhotonPresentationEvidence.Binding("EMISSIVE_ENTITIES", 1), "p", false);
        mismatch.callbackBegin(true); mismatch.usable(true); mismatch.emitBegin(2, true, new int[]{0, 0, 3, 0});
        reject(() -> mismatch.emitReturned(2, true, 6), "Nominal source size replaced actual int return");
        var fallback = session();
        Map<String, Object> failedState = Map.of("photon14", true, "emissionReady", false, "emissionLimitation", "retry");
        reject(() -> fallback.checkpointObserved(ShaderCompatibilityEvidence.CHECKPOINTS.getFirst(), policy(), failedState, true), "Unavailable optional assignment accepted");
        require(((Map<?, ?>) fallback.ledger.get("rejectedCheckpoint")).get("optionalState").equals(failedState),
                "Rejected actual readiness values were lost before failure reporting");
        var missingRoles = session(); point(missingRoles, 0);
        draw(missingRoles, false, true, "ENTITIES_TRANSLUCENT", new int[]{3,0,0,0});
        reject(() -> missingRoles.checkpointObserved(ShaderCompatibilityEvidence.CHECKPOINTS.get(1), policy(),
                Map.of("photon14",true,"emissionReady",true,"emissionLimitation",""),true), "Missing role coverage accepted");
        Map<?, ?> rejectedCounts = (Map<?, ?>) missingRoles.ledger.get("rejectedCheckpoint");
        require(((Map<?, ?>) rejectedCounts.get("counters")).get("selectedEntityVertices").equals(3L)
                && ((Map<?, ?>) rejectedCounts.get("phaseDelta")).get("selectedEntityVertices").equals(3L)
                && ((Map<?, ?>) rejectedCounts.get("programRoleDelta")).get("ENTITIES_TRANSLUCENT:LEGACY").equals(3L),
                "Rejected phase lost its actual completed return and role delta");
        var noMarker = session(); point(noMarker, 0); noMarker.begin(new PhotonPresentationEvidence.Binding("ENTITIES_TRANSLUCENT", 1), "p", false);
        reject(() -> noMarker.usable(true), "Missing production callback hook accepted");
        reject(() -> noMarker.end(false), "Missing callback/return accepted"); require(noMarker.depth == 0, "Missing-marker cleanup leaked");
        reject(() -> new PhotonPresentationEvidence.Session(Thread.currentThread().threadId() + 1).owner(), "Wrong owner thread accepted");
        var pending = session(); pending.preparedPolicy = policy();
        reject(() -> point(pending, 0), "Checkpoint interrupted an unfinished submission policy context");
        require(PhotonPresentationEvidence.Access.uniqueField(OneField.class, Object.class).getName().equals("one"), "Exact cached field ABI missing");
        reject(() -> PhotonPresentationEvidence.Access.uniqueField(TwoFields.class, Object.class), "Ambiguous actual field ABI accepted");
    }
    private static final class OneField { Object one; }
    private static final class TwoFields { Object one, two; }
    private static void draw(PhotonPresentationEvidence.Session session, boolean shadow, boolean selected, String program, int[] roles) {
        session.begin(new PhotonPresentationEvidence.Binding(program, 1), "overhead:pipeline/iris/fixture", shadow);
        session.callbackBegin(selected); session.usable(true); session.emitBegin(2, selected, roles);
        session.emitReturned(2, selected, java.util.Arrays.stream(roles).sum()); session.callbackReturned(selected); session.end(true);
    }
    private static PhotonPresentationEvidence.Session session() { return new PhotonPresentationEvidence.Session(Thread.currentThread().threadId()); }
    private static void point(PhotonPresentationEvidence.Session session, int index) {
        session.checkpoint(ShaderCompatibilityEvidence.CHECKPOINTS.get(index), policy(), Map.of("photon14", true, "emissionReady", true, "emissionLimitation", ""));
    }
    private static Map<String, Object> policy() {
        return Map.of("owner", "AUTO", "shadersActive", true, "retainShaderRoles", true, "softHalos", false, "emissiveCores", true, "fallbackReason", "");
    }
    private static void reject(Runnable action, String message) { try { action.run(); } catch (IllegalStateException expected) { return; } throw new AssertionError(message); }
    private static String origin(String name) throws Exception {
        Class<?> type = Class.forName(name, false, PhotonPresentationRegression.class.getClassLoader());
        var path = java.nio.file.Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI());
        return java.nio.file.Files.isRegularFile(path) ? java.util.HexFormat.of().formatHex(
                java.security.MessageDigest.getInstance("SHA-256").digest(java.nio.file.Files.readAllBytes(path))) : "directory";
    }
    private static void require(boolean value, String message) { if (!value) throw new AssertionError(message); }
}
