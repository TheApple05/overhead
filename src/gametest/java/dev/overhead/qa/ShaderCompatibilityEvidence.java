package dev.overhead.qa;

import dev.overhead.OverheadClient;
import dev.overhead.config.ExpandedSettings;
import dev.overhead.scene.SceneSettings;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Opt-in shader observations only. No shader time, world, saved options or production state is changed. */
public final class ShaderCompatibilityEvidence {
    public static final String PROPERTY = "overhead.qa.shaderCompatibility";
    public static final String LIVE_CLOCK_PROPERTY = "overhead.qa.liveShaderTime";
    public static final String POLICY = "actual-overhead-iris-natural-then-constructed-v2";
    public static final String CLOCK_POLICY = "live-iris-unmodified-beginFrame-v1";
    static final String SUBMISSION_POLICY = "completed-packed-iris-emission-returns-v1";
    static final String[] SUBMISSION_KEYS = {"nativeCalls", "nativeVertices", "lodCalls", "lodVertices",
            "irisEntityCalls", "irisEntityVertices", "irisParticleCalls", "irisParticleVertices",
            "shadowIrisEntityCalls", "shadowIrisEntityVertices", "shadowIrisParticleCalls", "shadowIrisParticleVertices"};
    static final List<String> CHECKPOINTS = List.of("natural-surface-start", "natural-surface-end",
            "natural-underwater-start", "natural-underwater-end", "constructed-pool-start", "constructed-pool-end");
    private static Session session;
    private static Access access;
    private ShaderCompatibilityEvidence() { }

    public static boolean requested() { return Boolean.getBoolean(PROPERTY); }
    public static boolean shouldFreezeShaderTime(String pack, boolean lighting, boolean live) {
        return pack != null && !pack.isEmpty() && !lighting && !live;
    }
    public static void validateRequestedMode() {
        if (!requested()) return;
        for (String required : List.of("overhead.qa.livingOcean", "overhead.qa.earlyOcean", "overhead.qa.earlyOceanFootageOnly",
                "overhead.qa.swarm", "overhead.qa.interactionsOnly", LIVE_CLOCK_PROPERTY))
            require(Boolean.getBoolean(required), "Shader compatibility requires the separate live-clock natural/constructed footage mode");
        for (String forbidden : List.of("overhead.qa.earlyOceanTimingOnly", "overhead.qa.earlyOceanAllocationOnly",
                "overhead.qa.earlyOceanDetailProbe", "overhead.qa.earlyOceanPixelControls", "overhead.qa.surfaceMaterialProbe",
                "overhead.qa.cloudPublicationStages", "overhead.qa.lighting", "overhead.qa.lod", "overhead.qa.events",
                "overhead.qa.waves", "overhead.qa.clouds", "overhead.qa.vivid", "overhead.qa.particular", "overhead.qa.arrows"))
            require(!Boolean.getBoolean(forbidden), "Shader compatibility cannot share another diagnostic mode");
        require(!System.getProperty("overhead.qa.shaderPack", "").isEmpty(), "An exact requested shader ZIP is required");
        require(System.getProperty("overhead.qa.expectedEvidenceJarSha256", "").matches("[0-9a-f]{64}"),
                "An explicit selected production archive SHA is required");
    }

    /** Called once outside capture, on the client thread. All optional reflection is lazy. */
    static void prepare(Map<String, Object> mainReport) {
        if (!requested()) return;
        validateRequestedMode(); require(session == null && access == null, "Shader QA was already prepared");
        try {
            var loader = FabricLoader.getInstance();
            require(loader.isModLoaded("overhead") && loader.isModLoaded("overhead-qa") && loader.isModLoaded("iris")
                    && loader.isModLoaded("sodium") && !loader.isModLoaded("overhead-compat-control")
                    && !loader.isModLoaded("distanthorizons") && !loader.isModLoaded("voxy"), "Unexpected shader QA mod ownership");
            String expected = System.getProperty("overhead.qa.expectedEvidenceJarSha256");
            Path jar = Path.of(System.getProperty("overhead.qa.evidenceJar", ""));
            require(Files.isRegularFile(jar) && Files.size(jar) <= 64L * 1024 * 1024
                    && HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(jar))).equals(expected),
                    "Selected production archive differs from explicit shader QA input");
            Map<?, ?> harness = EarlyOceanEvidenceIdentity.harness(loader);
            access = Access.create();
            session = new Session(expected, System.getProperty("overhead.qa.shaderPack"),
                    String.valueOf(harness.get("sourceSha256")), String.valueOf(harness.get("classSha256")),
                    Boolean.getBoolean("overhead.qa.upstreamNightPrerequisiteBlocked"), Thread.currentThread().threadId());
            mainReport.put("shaderCompatibility", session.ledger);
            if (PhotonPresentationEvidence.requested()) PhotonPresentationEvidence.prepare(mainReport);
        } catch (IllegalStateException error) { throw error; }
        catch (Exception error) { throw new IllegalStateException("Cannot prepare shader compatibility observations", error); }
    }

    static Map<String, Object> irisState() {
        require(requested() && access != null && session != null, "Shader QA state was not prepared");
        session.owner(Thread.currentThread().threadId());
        try { return access.irisState(session.pack); }
        catch (ReflectiveOperationException error) { throw new IllegalStateException("Cannot inspect shader state", error); }
    }

    public static void checkpoint(String name, Minecraft client) {
        if (!requested()) return;
        require(session != null && access != null && client.level != null && client.player != null, "Missing live shader QA world/session");
        session.owner(Thread.currentThread().threadId());
        try {
            Object expanded = OverheadClient.config().expanded();
            Object savedOwner = access.atmosphereOwner.invoke(expanded);
            String atmosphere = ((Enum<?>) savedOwner).name();
            boolean external = bool(access.usesExternalAtmosphere.invoke(savedOwner, true));
            Object waterOptions = access.waterOptions.get(null);
            var saved = new LinkedHashMap<String, Object>();
            saved.put("atmosphereOwner", atmosphere);
            saved.put("layeredClouds", bool(access.layeredClouds.invoke(expanded)));
            saved.put("depthWaterTint", bool(access.depthWaterTint.invoke(expanded)));
            saved.put("depthWaterStrength", number(access.depthWaterStrength.invoke(expanded)));
            saved.put("activity", OverheadClient.config().get().activity());
            saved.put("settingsMatchProductionDefaults", OverheadClient.config().get().equals(SceneSettings.defaults())
                    && expanded.equals(ExpandedSettings.defaults()));
            Map<String, Object> ownership = Map.of("saved", Map.copyOf(saved), "effective", Map.of(
                    "externalAtmosphere", external, "cloudControlReplacingVanilla", bool(access.cloudReplacing.invoke(null)),
                    "depthTintEnabled", bool(access.waterEnabled.invoke(waterOptions)),
                    "nativeCloudSetting", client.options.cloudStatus().get().name()),
                    "fogEvidence", "source_predicate_only_no_fog_buffer_comparison");
            session.add(name, access.irisState(session.pack), access.clock(), ownership, Instant.now().toString());
            if (PhotonPresentationEvidence.requested()) PhotonPresentationEvidence.checkpoint(name);
        } catch (IllegalStateException error) { throw error; }
        catch (ReflectiveOperationException error) { throw new IllegalStateException("Cannot capture shader compatibility boundary", error); }
    }

    static void worldClosedNormally() {
        if (!requested()) return;
        require(session != null, "Shader QA session missing after world close");
        session.owner(Thread.currentThread().threadId()); session.finish();
        if (PhotonPresentationEvidence.requested()) PhotonPresentationEvidence.worldClosedNormally();
    }
    static void clear() { session = null; access = null; if (PhotonPresentationEvidence.requested()) PhotonPresentationEvidence.clear(); }
    static boolean preparedForRegression() { return session != null || access != null; }
    /** Default/inactive callbacks read one nullable field and allocate nothing. */
    public static boolean observesEmissionReturns() { return session != null && session.phaseOpen; }
    public static void emissionBegin(int route, Object packed) {
        if (!observesEmissionReturns()) return;
        require(access != null, "Missing shader emission pass observer");
        long thread = Thread.currentThread().threadId();
        try {
            session.emissionOwner(thread);
            session.emissionBegin(route, packed, route >= 2 && access.shadowPass(), thread);
        } catch (RuntimeException error) { session.emissionViolations++; throw error; }
    }
    public static void emissionReturned(int route, Object packed, int vertices) {
        if (!observesEmissionReturns()) return;
        session.emissionReturned(route, packed, vertices, Thread.currentThread().threadId());
    }
    static boolean bool(Object value) { require(value instanceof Boolean, "Unknown shader QA boolean ABI"); return (boolean) value; }
    static double number(Object value) {
        require(value instanceof Number, "Unknown shader QA numeric ABI");
        double result = ((Number) value).doubleValue(); require(Double.isFinite(result), "Nonfinite shader QA scalar"); return result;
    }
    static boolean storedErrorPresent(Object value) {
        require(value instanceof Optional<?>, "Unknown Iris stored-error ABI"); return ((Optional<?>) value).isPresent();
    }
    private static void require(boolean value, String message) { if (!value) throw new IllegalStateException(message); }

    /** Pure immutable scalar checkpoints; validates order, ownership, clock progression and normal close. */
    static final class Session {
        final String pack;
        final long thread;
        final Map<String, Object> ledger = new LinkedHashMap<>();
        final List<Map<String, Object>> checkpoints = new ArrayList<>(CHECKPOINTS.size());
        final long[] emitted = new long[SUBMISSION_KEYS.length], phaseBaseline = new long[SUBMISSION_KEYS.length];
        final Object[] emitInstances = new Object[8];
        final int[] emitRoutes = new int[8];
        final boolean[] emitShadows = new boolean[8];
        boolean phaseOpen;
        int emitDepth;
        long nestedReturnsIgnored, emissionViolations;
        Session(String production, String pack, String source, String classes, boolean upstreamBlocked, long thread) {
            require(production.matches("[0-9a-f]{64}") && source.matches("[0-9a-f]{64}") && classes.matches("[0-9a-f]{64}")
                    && !pack.isEmpty(), "Incomplete shader QA input identity");
            this.pack = pack; this.thread = thread;
            ledger.put("schemaVersion", 1); ledger.put("policy", POLICY); ledger.put("status", "running");
            ledger.put("productionJarSha256", production); ledger.put("requestedShaderPack", pack);
            ledger.put("qaSourceSha256", source); ledger.put("qaClassSha256", classes); ledger.put("clockPolicy", CLOCK_POLICY);
            ledger.put("upstreamNightPrerequisiteBlocked", upstreamBlocked); ledger.put("checkpoints", List.of());
            ledger.put("naturalBeforeConstructed", false); ledger.put("worldClosedNormally", false);
            ledger.put("timingOrPerformanceAcceptance", false);
        }
        void owner(long actual) { require(actual == thread, "Shader QA client thread changed"); }
        void emissionOwner(long actual) { emissionRequire(actual == thread, "Shader emission client thread changed"); }
        private void emissionRequire(boolean valid, String message) {
            if (!valid) { emissionViolations++; throw new IllegalStateException(message); }
        }
        void emissionBegin(int route, Object packed, boolean shadow, long actualThread) {
            if (!phaseOpen) return;
            emissionOwner(actualThread);
            emissionRequire(route >= 0 && route <= 3 && packed != null && emitDepth < emitInstances.length, "Invalid or over-nested shader emission callback");
            emitInstances[emitDepth] = packed; emitRoutes[emitDepth] = route; emitShadows[emitDepth] = shadow; emitDepth++;
        }
        void emissionReturned(int route, Object packed, int vertices, long actualThread) {
            if (!phaseOpen) return;
            emissionOwner(actualThread);
            emissionRequire(emitDepth > 0 && emitRoutes[emitDepth - 1] == route && emitInstances[emitDepth - 1] == packed,
                    "Unpaired or mismatched completed shader emission");
            emissionRequire(vertices >= 0 && vertices <= 1_000_000 && vertices % 3 == 0, "Invalid completed shader vertex total");
            int slot = --emitDepth; boolean shadow = emitShadows[slot]; emitInstances[slot] = null;
            if (emitDepth > 0) { emissionRequire(++nestedReturnsIgnored <= 1_000_000, "Nested emission count overflow"); return; }
            int category = route >= 2 && shadow ? route + 2 : route;
            long calls = 0, total = 0;
            for (int i = 0; i < emitted.length; i += 2) { calls += emitted[i]; total += emitted[i + 1]; }
            emissionRequire(calls < 1_000_000 && total <= 1_000_000_000_000L - vertices, "Bounded completed shader emission count overflow");
            emitted[category * 2]++; emitted[category * 2 + 1] += vertices;
        }
        private Map<String, Object> submission(boolean end, boolean natural) {
            require(emitDepth == 0 && emissionViolations == 0 && phaseOpen == end, "Shader checkpoint interrupted an emission or failed phase");
            var counters = new LinkedHashMap<String, Long>(); var delta = new LinkedHashMap<String, Long>();
            for (int i = 0; i < emitted.length; i++) {
                counters.put(SUBMISSION_KEYS[i], emitted[i]); delta.put(SUBMISSION_KEYS[i], end ? emitted[i] - phaseBaseline[i] : 0);
            }
            if (end && natural) {
                require(delta.get("irisEntityCalls") + delta.get("irisParticleCalls") > 0
                        && delta.get("irisEntityVertices") + delta.get("irisParticleVertices") > 0,
                        "Natural shader route has no completed positive main-pass Iris emission");
                require(delta.get("nativeCalls") == 0 && delta.get("lodCalls") == 0,
                        "Natural shader route used a native or LOD emitter instead of its Iris route");
            }
            return Map.of("policy", SUBMISSION_POLICY, "counters", Map.copyOf(counters), "phaseDelta", Map.copyOf(delta),
                    "nestedReturnsIgnored", nestedReturnsIgnored, "balanced", true, "gpuCompletionClaimed", false);
        }
        void add(String name, Map<String, Object> iris, Map<String, Object> clock, Map<String, Object> ownership, String utc) {
            require(checkpoints.size() < CHECKPOINTS.size() && CHECKPOINTS.get(checkpoints.size()).equals(name)
                    && ledger.get("status").equals("running"), "Unexpected shader QA phase/order");
            require(Boolean.TRUE.equals(iris.get("irisPresent")) && Boolean.TRUE.equals(iris.get("shaderPackInUse"))
                    && pack.equals(iris.get("packName")) && Boolean.FALSE.equals(iris.get("fallback"))
                    && Boolean.FALSE.equals(iris.get("storedErrorPresent")), "Requested Iris pack is inactive, in fallback or has an error");
            require(CLOCK_POLICY.equals(clock.get("policy")) && number(clock.get("frameTimeCounter")) >= 0
                    && number(clock.get("lastFrameTime")) >= 0, "Invalid live shader clock observation");
            Map<?, ?> saved = (Map<?, ?>) ownership.get("saved"), effective = (Map<?, ?>) ownership.get("effective");
            boolean natural = name.startsWith("natural-");
            require(saved != null && effective != null && saved.get("atmosphereOwner").equals("AUTO")
                    && saved.get("layeredClouds") instanceof Boolean && saved.get("depthWaterTint") instanceof Boolean
                    && number(saved.get("depthWaterStrength")) >= 0 && number(saved.get("depthWaterStrength")) <= 1
                    && number(saved.get("activity")) >= 0
                    && saved.get("settingsMatchProductionDefaults") instanceof Boolean
                    && (!natural || Boolean.TRUE.equals(saved.get("settingsMatchProductionDefaults")))
                    && Boolean.TRUE.equals(effective.get("externalAtmosphere"))
                    && Boolean.FALSE.equals(effective.get("cloudControlReplacingVanilla"))
                    && Boolean.FALSE.equals(effective.get("depthTintEnabled")) && "FANCY".equals(effective.get("nativeCloudSetting"))
                    && "source_predicate_only_no_fog_buffer_comparison".equals(ownership.get("fogEvidence")),
                    "Shader atmosphere ownership/default preferences differ");
            try { Instant.parse(utc); } catch (RuntimeException error) { throw new IllegalStateException("Invalid shader checkpoint time", error); }
            int sequence = checkpoints.size();
            boolean end = name.endsWith("-end");
            Map<String, Object> submission = submission(end, natural);
            if (end) {
                Map<String, Object> start = checkpoints.get(sequence - 1);
                Map<?, ?> previousClock = (Map<?, ?>) start.get("shaderClock");
                require(number(clock.get("frameTimeCounter")) > number(previousClock.get("frameTimeCounter")),
                        "Iris animation clock did not advance or reset/wrapped during the phase");
                require(((Map<?, ?>) start.get("ownership")).get("saved").equals(saved), "Saved preferences changed within shader phase");
                require(!Instant.parse(utc).isBefore(Instant.parse(String.valueOf(start.get("recordedUtc")))), "Shader phase timestamps reversed");
            }
            var entry = new LinkedHashMap<String, Object>();
            entry.put("name", name); entry.put("sequence", sequence); entry.put("phase", natural ? "natural" : "constructed");
            entry.put("populationPolicy", natural ? "production_default_unforced" : "constructed_accelerated_and_preview_diagnostic");
            entry.put("recordedUtc", utc); entry.put("iris", Map.copyOf(iris)); entry.put("shaderClock", Map.copyOf(clock));
            entry.put("ownership", Map.of("saved", Map.copyOf(saved), "effective", Map.copyOf(effective), "fogEvidence", ownership.get("fogEvidence")));
            entry.put("submission", submission);
            checkpoints.add(Map.copyOf(entry)); ledger.put("checkpoints", List.copyOf(checkpoints));
            if (end) phaseOpen = false;
            else { System.arraycopy(emitted, 0, phaseBaseline, 0, emitted.length); phaseOpen = true; }
        }
        void finish() {
            require(checkpoints.size() == CHECKPOINTS.size() && ledger.get("status").equals("running") && !phaseOpen && emitDepth == 0 && emissionViolations == 0,
                    "Incomplete shader QA phases, unfinished emission or duplicate close");
            ledger.put("naturalBeforeConstructed", true); ledger.put("worldClosedNormally", true);
            ledger.put("status", "captures_completed_requires_visual_review");
        }
    }

    /** No optional Iris/atmosphere class is linked before explicit preparation. */
    static final class Access {
        final Object irisApi;
        final Method shaderActive, fallback, pack, storedError, atmosphereOwner, layeredClouds, depthWaterTint,
                depthWaterStrength, usesExternalAtmosphere, cloudReplacing, waterEnabled;
        final Field timer, frameCounter, frameTime, waterOptions;
        final MethodHandle shadow;
        private Access(Object irisApi, Method shaderActive, Method fallback, Method pack, Method storedError,
                       Method atmosphereOwner, Method layeredClouds, Method depthWaterTint, Method depthWaterStrength,
                       Method usesExternalAtmosphere, Method cloudReplacing, Method waterEnabled,
                       Field timer, Field frameCounter, Field frameTime, Field waterOptions, MethodHandle shadow) {
            this.irisApi=irisApi; this.shaderActive=shaderActive; this.fallback=fallback; this.pack=pack; this.storedError=storedError;
            this.atmosphereOwner=atmosphereOwner; this.layeredClouds=layeredClouds; this.depthWaterTint=depthWaterTint;
            this.depthWaterStrength=depthWaterStrength; this.usesExternalAtmosphere=usesExternalAtmosphere; this.cloudReplacing=cloudReplacing;
            this.waterEnabled=waterEnabled; this.timer=timer; this.frameCounter=frameCounter; this.frameTime=frameTime; this.waterOptions=waterOptions;
            this.shadow=shadow;
        }
        static Access create() throws ReflectiveOperationException {
            var loader = ShaderCompatibilityEvidence.class.getClassLoader();
            Class<?> iris = Class.forName("net.irisshaders.iris.Iris", false, loader);
            Class<?> api = Class.forName("net.irisshaders.iris.api.v0.IrisApi", false, loader);
            Class<?> clocks = Class.forName("net.irisshaders.iris.uniforms.SystemTimeUniforms", false, loader);
            Class<?> clock = Class.forName("net.irisshaders.iris.uniforms.SystemTimeUniforms$Timer", false, loader);
            List<Field> candidates = java.util.Arrays.stream(clocks.getDeclaredFields())
                    .filter(field -> Modifier.isStatic(field.getModifiers()) && field.getType() == clock).toList();
            require(candidates.size() == 1, "Unknown Iris timer owner ABI");
            Field timer = candidates.getFirst(); timer.setAccessible(true);
            Field counter = clock.getDeclaredField("frameTimeCounter"), frameTime = clock.getDeclaredField("lastFrameTime");
            require(counter.getType() == float.class && frameTime.getType() == float.class, "Unknown Iris timer scalar ABI");
            counter.setAccessible(true); frameTime.setAccessible(true);
            Class<?> options = ExpandedSettings.class;
            Method owner = options.getMethod("atmosphereOwner");
            Class<?> clouds = Class.forName("dev.overhead.cloud.CloudControl", false, loader);
            Class<?> tint = Class.forName("dev.overhead.water.DepthWaterTint", false, loader);
            Field water = tint.getDeclaredField("options"); water.setAccessible(true);
            Method enabled = water.getType().getDeclaredMethod("enabled"); enabled.setAccessible(true);
            Object instance = api.getMethod("getInstance").invoke(null);
            MethodHandle shadow = MethodHandles.publicLookup().unreflect(api.getMethod("isRenderingShadowPass"))
                    .bindTo(instance).asType(MethodType.methodType(boolean.class));
            return new Access(instance, api.getMethod("isShaderPackInUse"),
                    iris.getMethod("isFallback"), iris.getMethod("getCurrentPackName"), iris.getMethod("getStoredError"), owner,
                    options.getMethod("layeredClouds"), options.getMethod("depthWaterTint"), options.getMethod("depthWaterStrength"),
                    owner.getReturnType().getMethod("usesExternalAtmosphere", boolean.class), clouds.getMethod("replacingVanilla"), enabled,
                    timer, counter, frameTime, water, shadow);
        }
        boolean shadowPass() {
            try { return (boolean) shadow.invokeExact(); }
            catch (Throwable error) { throw new IllegalStateException("Cannot classify the actual Iris emission pass", error); }
        }
        Map<String, Object> irisState(String requested) throws ReflectiveOperationException {
            boolean active = bool(shaderActive.invoke(irisApi)), fallingBack = bool(fallback.invoke(null));
            Object actual = pack.invoke(null); require(actual instanceof String, "Unknown Iris pack-name ABI");
            boolean error = storedErrorPresent(storedError.invoke(null));
            require(active && requested.equals(actual) && !fallingBack && !error, "Requested Iris pack is inactive, in fallback or has an error");
            return Map.of("irisPresent", true, "shaderPackInUse", active, "packName", actual, "fallback", fallingBack, "storedErrorPresent", error);
        }
        Map<String, Object> clock() throws IllegalAccessException {
            Object instance = timer.get(null); require(instance != null, "Missing live Iris timer");
            return Map.of("policy", CLOCK_POLICY, "frameTimeCounter", number(frameCounter.get(instance)), "lastFrameTime", number(frameTime.get(instance)));
        }
    }
}
