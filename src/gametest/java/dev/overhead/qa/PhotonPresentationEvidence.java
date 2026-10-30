package dev.overhead.qa;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Functional observations of the frozen P25 candidate, never performance or GPU completion. */
public final class PhotonPresentationEvidence {
    public static final String PROPERTY = "overhead.qa.photonPresentation";
    public static final String PRODUCTION_SHA = "a02fd8fb55be32382ac99dbc30b3150e2fa66bd8a6d489466350d1ee5a658c66";
    public static final String POLICY = "photon-p25-observed-program-selected-returns-v2";
    static final List<String> PROGRAMS = List.of("ENTITIES_TRANSLUCENT", "EMISSIVE_ENTITIES", "PARTICLES_TRANSLUCENT");
    static final List<String> ROLES = List.of("LEGACY", "LIT_BODY", "ORGANISM_CORE", "SOFT_HALO");
    static final List<String> COUNT_KEYS = List.of("legacyCallbacks", "selectedCallbacks", "staleCallbacks", "shadowCallbacks",
            "legacyNativeCalls", "legacyNativeVertices", "legacyLodCalls", "legacyLodVertices",
            "legacyEntityCalls", "legacyEntityVertices", "legacyParticleCalls", "legacyParticleVertices",
            "selectedNativeCalls", "selectedNativeVertices", "selectedLodCalls", "selectedLodVertices",
            "selectedEntityCalls", "selectedEntityVertices", "selectedParticleCalls", "selectedParticleVertices",
            "shadowVertices", "staleVertices");
    private static Bootstrap bootstrap;
    private static Session session;
    private static Access access;
    private PhotonPresentationEvidence() { }
    // Constants inline even when an older exact harness deliberately omits the body observer class.
    private static boolean bodyMode() { return Boolean.getBoolean(PhotonBodyMinimumEvidence.PROPERTY)
            || Boolean.getBoolean(PhotonBodyMinimumEvidence.MAXIMUM_PROPERTY) || Boolean.getBoolean(PhotonBodyMinimumEvidence.ARRIVAL_PROPERTY); }
    public static boolean requested() { return Boolean.getBoolean(PROPERTY) || bodyMode(); }
    public static void validateRequestedMode() {
        if (!requested()) return;
        if (bodyMode()) { PhotonBodyMinimumEvidence.validateRequestedMode(); return; }
        ShaderCompatibilityEvidence.validateRequestedMode();
        require(ShaderCompatibilityEvidence.requested() && PRODUCTION_SHA.equals(System.getProperty("overhead.qa.expectedEvidenceJarSha256"))
                && "photon_v1.4.zip".equals(System.getProperty("overhead.qa.shaderPack"))
                && !ShaderMaterialDiagnosticEvidence.requested(), "Photon presentation requires its exact separate P25 functional recipe");
    }
    public static void assignmentReturned(Object pipeline, Object program) {
        if (!requested()) return;
        require(pipeline != null && program instanceof Enum<?> value
                && value.getDeclaringClass().getName().equals("net.irisshaders.iris.api.v0.IrisProgram"), "Unknown actual Iris assignment arguments");
        String name = ((Enum<?>) program).name();
        require(PROGRAMS.contains(name), "Unexpected completed Iris program");
        if (bootstrap == null) bootstrap = new Bootstrap();
        bootstrap.assign(pipeline, name);
    }
    /** Failed calls record only copied type names; the identical original error is rethrown by the hook. */
    public static void assignmentFailed(Object pipeline, Object program, Throwable error) {
        if (!requested()) return;
        if (bootstrap == null) bootstrap = new Bootstrap();
        String name = program instanceof Enum<?> value ? value.name() : "unknown";
        var causes = new ArrayList<String>(); Throwable cause = error;
        for (int depth = 0; depth < 4 && cause.getCause() != null; depth++) {
            cause = cause.getCause(); causes.add(cause.getClass().getName());
        }
        bootstrap.failed(pipeline, name, error.getClass().getName(), List.copyOf(causes));
    }
    public static void assignmentFailureObserverRejected() {
        if (bootstrap == null) bootstrap = new Bootstrap();
        bootstrap.failureObservationValid = false;
    }
    static void prepare(Map<String, Object> report) {
        if (!requested()) return;
        validateRequestedMode(); require(session == null, "Photon session already prepared");
        try {
            access = Access.create();
            if (bodyMode()) { var descriptor=PhotonBodyMinimumEvidence.selected(); session=new Session(Thread.currentThread().threadId(),
                    descriptor.presentationPolicy(),descriptor.floor(),descriptor.productionSha()); }
            else session=new Session(Thread.currentThread().threadId());
            require(bootstrap != null && !bootstrap.bindings.isEmpty(), "No completed startup Iris assignments observed");
            session.ledger.put("startupAssignmentCount", bootstrap.completed);
            session.ledger.put("startupBindings", access.bindings(bootstrap));
            session.ledger.put("productionJarSha256", bodyMode() ? session.bodyProductionSha : PRODUCTION_SHA);
            session.ledger.put("fieldAbi", access.fieldAbi);
            report.put("photonPresentation", session.ledger);
            if (bodyMode()) PhotonBodyMinimumEvidence.prepare(report);
            if (Boolean.getBoolean(NaturalAnimalReceipt.PROPERTY)) NaturalAnimalReceipt.prepare(report);
        } catch (ReflectiveOperationException error) { throw new IllegalStateException("Incomplete exact P25 observation ABI", error); }
    }
    /** Called with the actual type and original callback, never a role-derived guess. */
    public static <T> T wrapSubmission(Object renderType, T original, boolean afterTerrain) {
        if (!requested() || session == null || !session.phaseOpen) return original;
        Session owner = session; owner.owner();
        try {
            Object setup = access.renderSetup.get(renderType), pipeline = access.pipeline.get(setup);
            Binding binding = bootstrap.bindings.get(pipeline);
            require(binding != null, "Submitted render pipeline has no observed completed Iris assignment");
            String location = String.valueOf(access.pipelineLocation.invoke(pipeline));
            require(location.startsWith("overhead:pipeline/iris/"), "Unknown submitted production pipeline location");
            owner.observeBinding(location, binding, afterTerrain);
            Map<String, Object> capturedPolicy = owner.preparedPolicy;
            Object proxy = delegate(access.callback, access.callbackMethod, original, () -> {
                require(bootstrap.current(pipeline, binding), "Queued callback outlived its observed program assignment generation");
                boolean shadow;
                try { shadow = access.shadow(); }
                catch (ReflectiveOperationException error) { throw new IllegalStateException("Cannot inspect actual callback shadow state", error); }
                owner.begin(binding, location, shadow);
                if (bodyMode()) PhotonBodyMinimumEvidence.contextBegin(binding.program(), location,
                        ((Number) capturedPolicy.get("bodyBlockLightFloor")).intValue(), shadow);
            }, returned -> { try { owner.end(returned); }
                finally { if (bodyMode()) PhotonBodyMinimumEvidence.contextEnd(returned); } });
            @SuppressWarnings("unchecked") T result = (T) proxy; return result;
        } catch (ReflectiveOperationException error) { throw new IllegalStateException("Cannot observe actual submitted RenderType pipeline", error); }
    }
    public static void callbackBegin(boolean selected) { if (session != null && session.phaseOpen) session.callbackBegin(selected); }
    public static void callbackReturned(boolean selected) { if (session != null && session.phaseOpen) session.callbackReturned(selected); }
    public static void usableReturned(boolean usable) { if (session != null && session.phaseOpen) {
        session.usable(usable); if (bodyMode()) PhotonBodyMinimumEvidence.usableReturned(usable);
    } }
    public static boolean active() { return session != null && session.phaseOpen; }
    public static boolean hasCallbackContext() { return active() && session.depth > 0; }
    public static void preparedBegin(Object prepared) {
        if (!active()) return;
        session.owner(); session.guard(session.preparedPolicy == null, "Nested selected submission preparation");
        try {
            session.preparedPolicy = access.policy(access.preparedPolicy.invoke(prepared));
            Object state = access.preparedState.invoke(prepared);
            session.preparedOptional = access.optionalState(access.stateIris.invoke(state));
            if (Boolean.getBoolean(NaturalAnimalReceipt.PROPERTY)) NaturalAnimalReceipt.prepared(prepared);
        } catch (ReflectiveOperationException | RuntimeException error) {
            session.preparedPolicy = null; session.preparedOptional = null;
            throw new IllegalStateException("Cannot inspect actual PreparedFrame policy", error);
        }
    }
    public static void preparedEnd() {
        if (!active()) return;
        session.owner(); session.preparedPolicy = null; session.preparedOptional = null;
    }
    public static void emissionBegin(int route, boolean selected, Object packed, int mask) {
        if (!active()) return;
        try { session.emitBegin(route, selected, access.roles(packed, selected ? mask : 15)); }
        catch (ReflectiveOperationException error) { throw new IllegalStateException("Cannot inspect admitted immutable role partition", error); }
    }
    public static void emissionReturned(int route, boolean selected, int vertices) { if (active()) session.emitReturned(route, selected, vertices); }
    /** Receipts use the actual completed assignment context; masks never decide the observed program. */
    public static void naturalEmissionReturned(Object packed,int mask,int actual) {
        if (!Boolean.getBoolean(NaturalAnimalReceipt.PROPERTY) || !active()) return;
        Draw draw=session.current();
        NaturalAnimalReceipt.emitted(packed,mask,actual,draw.binding.program(),draw.shadow,Boolean.TRUE.equals(draw.usable));
    }
    static void checkpoint(String name) {
        if (!requested()) return;
        require(session != null && access != null, "Photon checkpoint before preparation");
        try {
            session.ledger.put("completedAssignments", access.assignments(bootstrap));
            session.ledger.put("assignmentFailures", access.failures(bootstrap));
            session.ledger.put("assignmentFailureObservationValid", bootstrap.failureObservationValid);
            Map<String, Object> policy = access.policy(), optionalState = access.optionalState();
            session.checkpointObserved(name, policy, optionalState, bootstrap.failureObservationValid);
            if (bodyMode()) PhotonBodyMinimumEvidence.checkpoint(name);
            if (Boolean.getBoolean(NaturalAnimalReceipt.PROPERTY)) NaturalAnimalReceipt.checkpoint(name);
        }
        catch (ReflectiveOperationException error) { throw new IllegalStateException("Cannot inspect extracted immutable material policy", error); }
    }
    static void worldClosedNormally() { if (requested()) { require(session != null, "Missing Photon session"); session.finish();
        if (bodyMode()) PhotonBodyMinimumEvidence.worldClosedNormally();
        if (Boolean.getBoolean(NaturalAnimalReceipt.PROPERTY)) NaturalAnimalReceipt.worldClosedNormally(); } }
    static void clear() { session = null; access = null; bootstrap = null; if (bodyMode()) PhotonBodyMinimumEvidence.clear();
        if (Boolean.getBoolean(NaturalAnimalReceipt.PROPERTY)) NaturalAnimalReceipt.clear(); }
    /** Metadata only: no class initialization, Iris API calls, client startup or GPU access. */
    public static Map<String, Object> prevalidateSelectedAbi() throws ReflectiveOperationException {
        ClassLoader loader = PhotonPresentationEvidence.class.getClassLoader();
        Class<?> renderer = Class.forName("dev.overhead.render.OverheadRenderer", false, loader);
        Class<?> packed = Class.forName("dev.overhead.render.SceneGeometry$Packed", false, loader);
        Class<?> vertex = Class.forName("com.mojang.blaze3d.vertex.VertexConsumer", false, loader);
        Class<?> matrix = Class.forName("org.joml.Matrix4fc", false, loader);
        for (String name : List.of("emitNativeSelected", "emitIrisParticleSelected", "emitIrisEntitySelected", "emitLodSelected")) {
            List<Method> methods = Arrays.stream(packed.getDeclaredMethods()).filter(method -> method.getName().equals(name)).toList();
            require(methods.size() == 1 && methods.getFirst().getReturnType() == int.class, "Missing/overloaded selected int emitter ABI");
            require(methods.getFirst().equals(name.equals("emitLodSelected") ? packed.getDeclaredMethod(name, vertex, matrix, int.class)
                    : packed.getDeclaredMethod(name, vertex, int.class)), "Unexpected selected emitter descriptor");
        }
        List<Method> callbacks = Arrays.stream(renderer.getDeclaredMethods()).filter(method -> method.getName().startsWith("lambda$selectedDraw$")).toList();
        require(callbacks.size() == 1 && callbacks.getFirst().getName().equals("lambda$selectedDraw$0")
                && callbacks.getFirst().getReturnType() == void.class, "Unexpected selected callback ABI");
        Class<?> renderType = Class.forName("net.minecraft.client.renderer.rendertype.RenderType", false, loader);
        Class<?> setup = Class.forName("net.minecraft.client.renderer.rendertype.RenderSetup", false, loader);
        Class<?> pipeline = Class.forName("com.mojang.renderpearl.api.pipeline.RenderPipeline", false, loader);
        Field setupField = Access.uniqueField(renderType, setup), pipelineField = Access.uniqueField(setup, pipeline);
        return Map.of("selectedEmitterMethods", 4, "selectedCallbacks", 1,
                "renderSetupField", setupField.getDeclaringClass().getName() + "." + setupField.getName(),
                "pipelineField", pipelineField.getDeclaringClass().getName() + "." + pipelineField.getName());
    }
    private static void require(boolean valid, String message) { if (!valid) throw new IllegalStateException(message); }

    /** Opaque arguments, including the original consumer, are forwarded exactly once and untouched. */
    static Object delegate(Class<?> callback, Method expected, Object original, Runnable before,
                           java.util.function.Consumer<Boolean> after) {
        return Proxy.newProxyInstance(callback.getClassLoader(), new Class<?>[]{callback}, (self, method, args) -> {
            if (method.getDeclaringClass() == Object.class) return switch (method.getName()) {
                case "hashCode" -> System.identityHashCode(self); case "equals" -> self == args[0];
                default -> "overhead-photon-observed-callback";
            };
            require(method.equals(expected), "Unknown custom geometry callback method");
            before.run(); boolean returned = false;
            try { Object result = method.invoke(original, args); returned = true; return result; }
            catch (InvocationTargetException error) { throw error.getCause(); }
            finally { after.accept(returned); }
        });
    }

    record Binding(String program, long generation) { }
    record Assignment(Object pipeline, Binding binding) { }
    static final class AssignmentFailure {
        final Object pipeline; final String program, exceptionClass; final List<String> causeClasses;
        long attempts = 1;
        AssignmentFailure(Object pipeline, String program, String exceptionClass, List<String> causeClasses) {
            this.pipeline = pipeline; this.program = program; this.exceptionClass = exceptionClass; this.causeClasses = causeClasses;
        }
    }
    static final class Bootstrap {
        final IdentityHashMap<Object, Binding> bindings = new IdentityHashMap<>();
        final List<Assignment> history = new ArrayList<>();
        final List<AssignmentFailure> failures = new ArrayList<>();
        boolean failureObservationValid = true;
        long completed;
        boolean current(Object pipeline, Binding binding) { return bindings.get(pipeline) == binding; }
        void assign(Object pipeline, String program) {
            require(bindings.containsKey(pipeline) || bindings.size() < 16, "Unbounded optional pipeline inventory");
            require(++completed <= 4096, "Unbounded completed assignment generations");
            Binding binding = new Binding(program, completed); bindings.put(pipeline, binding); history.add(new Assignment(pipeline, binding));
        }
        void failed(Object pipeline, String program, String exceptionClass, List<String> causeClasses) {
            require(pipeline != null && PROGRAMS.contains(program) && causeClasses.size() <= 4, "Unknown failed assignment ABI");
            for (AssignmentFailure failure : failures) {
                if (failure.pipeline == pipeline && failure.program.equals(program) && failure.exceptionClass.equals(exceptionClass)
                        && failure.causeClasses.equals(causeClasses)) {
                    require(++failure.attempts <= 1_000_000, "Failed assignment count overflow"); return;
                }
            }
            require(failures.size() < 64, "Failed assignment observation bound exceeded");
            failures.add(new AssignmentFailure(pipeline, program, exceptionClass, List.copyOf(causeClasses)));
        }
    }
    static final class Draw {
        final Binding binding; final String pipeline; final boolean shadow;
        Boolean selected, usable; boolean callbackReturned, emitting; int route, emitted;
        int[] roleVertices;
        Draw(Binding binding, String pipeline, boolean shadow) { this.binding = binding; this.pipeline = pipeline; this.shadow = shadow; }
    }
    /** Pure bounded lifecycle ledger. No masks are used to decide a program. */
    static final class Session {
        final long thread; final boolean bodyMinimum; final int bodyFloor; final String bodyProductionSha;
        final Map<String, Object> ledger = new LinkedHashMap<>();
        final Map<String, Long> counters = zeroCounts(), baseline = zeroCounts();
        final Map<String, Long> programRoles = zeroProgramRoles(), roleBaseline = zeroProgramRoles();
        final List<Map<String, Object>> checkpoints = new ArrayList<>(), bindings = new ArrayList<>();
        final Draw[] stack = new Draw[4]; int depth; boolean phaseOpen, closed; long violations;
        Map<String, Object> preparedPolicy, preparedOptional;
        Session(long thread) {
            this(thread, false);
        }
        Session(long thread, boolean bodyMinimum) {
            this(thread, bodyMinimum ? PhotonBodyMinimumEvidence.PRESENTATION_POLICY : POLICY, bodyMinimum ? 192 : 0,
                    bodyMinimum ? PhotonBodyMinimumEvidence.PRODUCTION_SHA : PRODUCTION_SHA);
        }
        Session(long thread, String policy, int floor, String productionSha) {
            this.thread = thread; this.bodyMinimum = floor != 0; this.bodyFloor=floor; this.bodyProductionSha=productionSha; ledger.put("schemaVersion", 1);
            ledger.put("policy", policy); ledger.put("status", "running");
            ledger.put("checkpoints", List.of()); ledger.put("worldClosedNormally", false); ledger.put("gpuCompletionClaimed", false);
            ledger.put("performanceAcceptance", false);
        }
        void owner() { guard(Thread.currentThread().threadId() == thread, "Photon observer thread changed"); }
        void guard(boolean valid, String message) { if (!valid) { violations++; throw new IllegalStateException(message); } }
        void add(String key, long amount) {
            long old = counters.get(key); guard(amount >= 0 && old <= 1_000_000_000_000L - amount, "Photon count overflow"); counters.put(key, old + amount);
        }
        Draw current() { owner(); guard(depth > 0, "Emission/callback has no observed submission context"); return stack[depth - 1]; }
        void begin(Binding binding, String pipeline, boolean shadow) {
            owner(); guard(phaseOpen && !closed && depth < stack.length, "Unbounded or inactive callback context");
            stack[depth++] = new Draw(binding, pipeline, shadow);
        }
        void observeBinding(String pipeline, Binding binding, boolean afterTerrain) {
            owner(); guard(preparedPolicy != null && preparedOptional != null, "Actual submitted PreparedFrame policy is missing");
            Map<String, Object> row = Map.of("pipeline", pipeline, "program", binding.program(),
                    "assignmentGeneration", binding.generation(), "afterTerrain", afterTerrain,
                    "framePolicy", preparedPolicy, "optionalState", preparedOptional);
            if (!bindings.contains(row)) { guard(bindings.size() < 128, "Unbounded actual program/pipeline contexts"); bindings.add(row); }
        }
        void callbackBegin(boolean selected) {
            Draw draw = current(); guard(draw.selected == null, "Nested/duplicate production callback marker"); draw.selected = selected;
            add(selected ? "selectedCallbacks" : "legacyCallbacks", 1); if (draw.shadow) add("shadowCallbacks", 1);
        }
        void callbackReturned(boolean selected) {
            Draw draw = current(); guard(draw.selected != null && draw.selected == selected && !draw.callbackReturned && !draw.emitting,
                    "Missing/duplicate production callback return"); draw.callbackReturned = true;
        }
        void usable(boolean usable) {
            Draw draw = current(); guard(draw.selected != null && draw.usable == null, "Missing or repeated actual stillUsable return");
            draw.usable = usable; if (!usable) add("staleCallbacks", 1);
        }
        void emitBegin(int route, boolean selected, int[] roles) {
            Draw draw = current(); guard(route >= 0 && route < 4 && draw.selected != null && draw.selected == selected
                    && Boolean.TRUE.equals(draw.usable) && !draw.emitting && draw.emitted == 0, "Unscoped/nested/stale emitter");
            guard(roles.length == 4 && Arrays.stream(roles).allMatch(value -> value >= 0 && value % 3 == 0), "Invalid role partition");
            String expected = route == 3 ? "PARTICLES_TRANSLUCENT" : "ENTITIES_TRANSLUCENT";
            guard(route >= 2 && (draw.binding.program().equals(expected) || route == 2 && draw.binding.program().equals("EMISSIVE_ENTITIES")),
                    "Actual assigned program differs from the completed emitter route");
            draw.emitting = true; draw.route = route; draw.roleVertices = roles.clone();
        }
        void emitReturned(int route, boolean selected, int vertices) {
            Draw draw = current(); guard(draw.emitting && draw.route == route && draw.selected == selected && vertices >= 0
                    && vertices % 3 == 0 && vertices == Arrays.stream(draw.roleVertices).sum(), "Incomplete or mismatched actual selected return");
            draw.emitting = false; draw.emitted++; String family = selected ? "selected" : "legacy";
            String routeName = switch (route) { case 0 -> "Native"; case 1 -> "Lod"; case 2 -> "Entity"; default -> "Particle"; };
            add(family + routeName + "Calls", 1); add(family + routeName + "Vertices", vertices);
            if (draw.shadow) add("shadowVertices", vertices);
            else for (int role = 0; role < 4; role++) {
                String key = draw.binding.program() + ":" + ROLES.get(role);
                long old = programRoles.get(key); guard(old <= 1_000_000_000_000L - draw.roleVertices[role], "Program-role count overflow");
                programRoles.put(key, old + draw.roleVertices[role]);
            }
        }
        void end(boolean returned) {
            Draw draw = current(); stack[--depth] = null;
            guard(returned && draw.selected != null && draw.callbackReturned && draw.usable != null && !draw.emitting
                    && (draw.usable ? draw.emitted == 1 : draw.emitted == 0), "Failed/incomplete or missing production callback/emitter return");
        }
        void checkpoint(String name, Map<String, Object> policy, Map<String, Object> optionalState) {
            owner(); guard(!closed && violations == 0 && depth == 0 && preparedPolicy == null && checkpoints.size() < 6
                    && ShaderCompatibilityEvidence.CHECKPOINTS.get(checkpoints.size()).equals(name), "Photon checkpoint order/lifecycle differs");
            boolean end = name.endsWith("-end"); guard(phaseOpen == end, "Photon phase boundary differs");
            var delta = difference(counters, baseline, end); var roles = difference(programRoles, roleBaseline, end);
            var expectedPolicy = new LinkedHashMap<String,Object>(Map.of("owner", "AUTO", "shadersActive", true, "retainShaderRoles", true, "softHalos", false,
                    "emissiveCores", true, "fallbackReason", ""));
            if (bodyMinimum) expectedPolicy.put("bodyBlockLightFloor", bodyFloor);
            guard(policy.equals(expectedPolicy), "Photon extracted policy is not ready/default shader ownership");
            guard(optionalState.equals(Map.of("photon14", true, "emissionReady", true, "emissionLimitation", "")),
                    "Actual frame optional assignment state is not ready");
            if (end) {
                guard(delta.get("selectedCallbacks") > 0 && delta.get("selectedEntityVertices") > 0
                        && roles.get("ENTITIES_TRANSLUCENT:LIT_BODY") > 0 && roles.get("EMISSIVE_ENTITIES:ORGANISM_CORE") > 0,
                        "Missing actual ordinary/core program coverage in captured phase");
                guard(roles.get("ENTITIES_TRANSLUCENT:SOFT_HALO") == 0 && roles.get("EMISSIVE_ENTITIES:SOFT_HALO") == 0
                        && roles.get("ENTITIES_TRANSLUCENT:ORGANISM_CORE") == 0
                        && roles.get("EMISSIVE_ENTITIES:LIT_BODY") == 0 && roles.get("EMISSIVE_ENTITIES:LEGACY") == 0
                        && delta.get("shadowVertices") == 0 && delta.get("staleVertices") == 0, "Invalid actual role/program/shadow routing");
            }
            checkpoints.add(Map.of("name", name, "policy", Map.copyOf(policy), "optionalState", Map.copyOf(optionalState), "counters", Map.copyOf(counters),
                    "phaseDelta", delta, "programRoleVertices", Map.copyOf(programRoles), "programRoleDelta", roles,
                    "actualBindings", List.copyOf(bindings), "balanced", true));
            ledger.put("checkpoints", List.copyOf(checkpoints));
            phaseOpen = !end; if (!end) { baseline.putAll(counters); roleBaseline.putAll(programRoles); }
        }
        void checkpointObserved(String name, Map<String, Object> policy, Map<String, Object> optionalState, boolean failureObservationValid) {
            // Preserve the actual rejected values before any strict phase/policy guard can throw.
            boolean end = name.endsWith("-end");
            ledger.put("rejectedCheckpoint", Map.of("name", name, "policy", Map.copyOf(policy), "optionalState", Map.copyOf(optionalState),
                    "counters", Map.copyOf(counters), "phaseDelta", difference(counters, baseline, end),
                    "programRoleVertices", Map.copyOf(programRoles), "programRoleDelta", difference(programRoles, roleBaseline, end)));
            guard(failureObservationValid, "Assignment failure observation was incomplete");
            checkpoint(name, policy, optionalState); ledger.remove("rejectedCheckpoint");
        }
        void finish() {
            owner(); guard(checkpoints.size() == 6 && !phaseOpen && depth == 0 && violations == 0 && !closed, "Incomplete Photon close");
            closed = true; ledger.put("worldClosedNormally", true); ledger.put("status", "runtime_observed_requires_natural_visual_review");
        }
    }
    static Map<String, Long> zeroCounts() { var result = new LinkedHashMap<String, Long>(); for (String key : COUNT_KEYS) result.put(key, 0L); return result; }
    static Map<String, Long> zeroProgramRoles() {
        var result = new LinkedHashMap<String, Long>(); for (String program : PROGRAMS) for (String role : ROLES) result.put(program + ":" + role, 0L); return result;
    }
    private static Map<String, Long> difference(Map<String, Long> values, Map<String, Long> start, boolean end) {
        var result = new LinkedHashMap<String, Long>(); values.forEach((key, value) -> result.put(key, end ? value - start.get(key) : 0)); return Map.copyOf(result);
    }
    /** Cached field ABI discovers exactly one owned setup/pipeline field; it never guesses a program. */
    static final class Access {
        final Field renderSetup, pipeline, frameIris; final Method pipelineLocation, callbackMethod, materialPolicy, roleAt, vertexCount;
        final Method preparedPolicy, preparedState, stateIris;
        final Class<?> callback; final Object iris; final Method shadowPass; final Map<String, Object> fieldAbi;
        Access(Field renderSetup, Field pipeline, Method pipelineLocation, Class<?> callback, Method callbackMethod,
               Method materialPolicy, Method roleAt, Method vertexCount, Object iris, Method shadowPass, Field frameIris,
               Method preparedPolicy, Method preparedState, Method stateIris) {
            this.renderSetup = renderSetup; this.pipeline = pipeline; this.pipelineLocation = pipelineLocation;
            this.callback = callback; this.callbackMethod = callbackMethod; this.materialPolicy = materialPolicy;
            this.roleAt = roleAt; this.vertexCount = vertexCount; this.iris = iris; this.shadowPass = shadowPass;
            this.frameIris = frameIris;
            this.preparedPolicy = preparedPolicy; this.preparedState = preparedState; this.stateIris = stateIris;
            fieldAbi = Map.of("renderSetupField", renderSetup.getDeclaringClass().getName() + "." + renderSetup.getName(),
                    "pipelineField", pipeline.getDeclaringClass().getName() + "." + pipeline.getName());
        }
        static Access create() throws ReflectiveOperationException {
            ClassLoader loader = PhotonPresentationEvidence.class.getClassLoader();
            Class<?> renderType = Class.forName("net.minecraft.client.renderer.rendertype.RenderType", false, loader);
            Class<?> setup = Class.forName("net.minecraft.client.renderer.rendertype.RenderSetup", false, loader);
            Class<?> pipeline = Class.forName("com.mojang.renderpearl.api.pipeline.RenderPipeline", false, loader);
            Class<?> callback = Class.forName("net.minecraft.client.renderer.SubmitNodeCollector$CustomGeometryRenderer", false, loader);
            List<Method> methods = Arrays.stream(callback.getMethods()).filter(method -> Modifier.isAbstract(method.getModifiers())).toList();
            require(methods.size() == 1 && methods.getFirst().getReturnType() == void.class && methods.getFirst().getParameterCount() == 2,
                    "Unknown actual geometry callback ABI");
            Class<?> renderer = Class.forName("dev.overhead.render.OverheadRenderer", false, loader);
            Class<?> packed = Class.forName("dev.overhead.render.SceneGeometry$Packed", false, loader);
            Method roleAt = packed.getDeclaredMethod("roleAtTriangle", int.class), count = packed.getDeclaredMethod("vertexCount");
            roleAt.setAccessible(true); count.setAccessible(true);
            Class<?> api = Class.forName("net.irisshaders.iris.api.v0.IrisApi"); Object iris = api.getMethod("getInstance").invoke(null);
            Field frameIris = renderer.getDeclaredField("frameIris"); frameIris.setAccessible(true);
            Class<?> prepared = Class.forName("dev.overhead.render.OverheadRenderer$PreparedFrame", false, loader);
            Class<?> state = Class.forName("dev.overhead.render.OverheadRenderer$FrameState", false, loader);
            Method preparedPolicy = prepared.getDeclaredMethod("materialPolicy"), preparedState = prepared.getDeclaredMethod("state"), stateIris = state.getDeclaredMethod("iris");
            preparedPolicy.setAccessible(true); preparedState.setAccessible(true); stateIris.setAccessible(true);
            return new Access(uniqueField(renderType, setup), uniqueField(setup, pipeline), pipeline.getMethod("getLocation"), callback,
                    methods.getFirst(), renderer.getMethod("frameMaterialPolicy"), roleAt, count, iris, api.getMethod("isRenderingShadowPass"), frameIris,
                    preparedPolicy, preparedState, stateIris);
        }
        static Field uniqueField(Class<?> owner, Class<?> type) {
            List<Field> matches = new ArrayList<>();
            for (Class<?> current = owner; current != null; current = current.getSuperclass())
                for (Field field : current.getDeclaredFields()) if (!Modifier.isStatic(field.getModifiers()) && field.getType() == type) matches.add(field);
            require(matches.size() == 1, "Ambiguous/missing actual RenderType/RenderSetup field ABI");
            Field field = matches.getFirst(); field.setAccessible(true); return field;
        }
        boolean shadow() throws ReflectiveOperationException { return (boolean) shadowPass.invoke(iris); }
        List<Map<String, Object>> bindings(Bootstrap source) throws ReflectiveOperationException {
            var rows = new java.util.TreeMap<String, Map<String, Object>>();
            for (var entry : source.bindings.entrySet()) {
                String location = String.valueOf(pipelineLocation.invoke(entry.getKey()));
                require(rows.put(location, Map.of("pipeline", location, "program", entry.getValue().program(),
                        "assignmentGeneration", entry.getValue().generation())) == null, "Duplicate actual pipeline location");
            }
            return List.copyOf(rows.values());
        }
        List<Map<String, Object>> assignments(Bootstrap source) throws ReflectiveOperationException {
            var rows = new ArrayList<Map<String, Object>>(source.history.size());
            for (Assignment assignment : source.history)
                rows.add(Map.of("pipeline", String.valueOf(pipelineLocation.invoke(assignment.pipeline())),
                        "program", assignment.binding().program(), "assignmentGeneration", assignment.binding().generation()));
            return List.copyOf(rows);
        }
        List<Map<String, Object>> failures(Bootstrap source) throws ReflectiveOperationException {
            var rows = new ArrayList<Map<String, Object>>(source.failures.size());
            for (AssignmentFailure failure : source.failures)
                rows.add(Map.of("pipeline", String.valueOf(pipelineLocation.invoke(failure.pipeline)), "program", failure.program,
                        "exceptionClass", failure.exceptionClass, "causeClasses", failure.causeClasses, "attempts", failure.attempts));
            return List.copyOf(rows);
        }
        Map<String, Object> optionalState() throws ReflectiveOperationException {
            return optionalState(frameIris.get(null));
        }
        Map<String, Object> optionalState(Object state) throws ReflectiveOperationException {
            require(state != null, "No actual frozen main-frame Iris state");
            var values = new LinkedHashMap<String, Object>();
            for (String key : List.of("photon14", "emissionReady", "emissionLimitation")) {
                Method method = state.getClass().getDeclaredMethod(key); method.setAccessible(true); values.put(key, method.invoke(state));
            }
            return Map.copyOf(values);
        }
        int[] roles(Object packed, int mask) throws ReflectiveOperationException {
            require(mask >= 0 && mask <= 15, "Unknown selected role mask"); int count = (int) vertexCount.invoke(packed);
            require(count >= 0 && count <= 65_520 && count % 3 == 0, "Incomplete packed topology"); int[] roles = new int[4];
            for (int triangle = 0; triangle < count / 3; triangle++) {
                Object role = roleAt.invoke(packed, triangle); require(role instanceof Enum<?>, "Unknown actual packed role ABI");
                int index = ((Enum<?>) role).ordinal(); require(index >= 0 && index < 4, "Unknown packed role");
                if ((mask & (1 << index)) != 0) roles[index] += 3;
            }
            return roles;
        }
        Map<String, Object> policy() throws ReflectiveOperationException {
            return policy(materialPolicy.invoke(null));
        }
        Map<String, Object> policy(Object policy) throws ReflectiveOperationException {
            var values = new LinkedHashMap<String, Object>();
            for (String key : List.of("owner", "shadersActive", "retainShaderRoles", "softHalos", "emissiveCores", "fallbackReason")) {
                Object value = policy.getClass().getMethod(key).invoke(policy); values.put(key, value instanceof Enum<?> owner ? owner.name() : value);
            }
            if (bodyMode()) values.put("bodyBlockLightFloor", policy.getClass().getMethod("bodyBlockLightFloor").invoke(policy));
            return Map.copyOf(values);
        }
    }
}
