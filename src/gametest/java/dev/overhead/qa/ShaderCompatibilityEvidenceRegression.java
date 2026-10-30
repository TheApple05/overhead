package dev.overhead.qa;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/** Pure shader protocol/clock/ownership/lifecycle checks. Does not initialize Iris, Minecraft or graphics. */
public final class ShaderCompatibilityEvidenceRegression {
    private static final String SHA = "a".repeat(64), PACK = "example.zip";
    private ShaderCompatibilityEvidenceRegression() { }
    public static void main(String[] args) {
        require(!ShaderCompatibilityEvidence.preparedForRegression(), "Inactive helper eagerly prepared optional state");
        require(!ShaderCompatibilityEvidence.observesEmissionReturns(), "Inactive emission observer was enabled");
        ShaderCompatibilityEvidence.emissionBegin(2, new Object()); ShaderCompatibilityEvidence.emissionReturned(2, new Object(), 3);
        Object old = System.getProperty(ShaderCompatibilityEvidence.PROPERTY);
        try {
            System.setProperty(ShaderCompatibilityEvidence.PROPERTY, "false");
            ShaderCompatibilityEvidence.validateRequestedMode(); ShaderCompatibilityEvidence.checkpoint("unused", null);
            ShaderCompatibilityEvidence.worldClosedNormally(); ShaderCompatibilityEvidence.clear();
            require(!ShaderCompatibilityEvidence.preparedForRegression(), "Inactive path linked optional reflection");
        } finally { if (old == null) System.clearProperty(ShaderCompatibilityEvidence.PROPERTY); else System.setProperty(ShaderCompatibilityEvidence.PROPERTY, old.toString()); }
        require(ShaderCompatibilityEvidence.shouldFreezeShaderTime(PACK, false, false), "Legacy shader clock default changed");
        require(!ShaderCompatibilityEvidence.shouldFreezeShaderTime(PACK, false, true)
                && !ShaderCompatibilityEvidence.shouldFreezeShaderTime(PACK, true, false)
                && !ShaderCompatibilityEvidence.shouldFreezeShaderTime("", false, false), "Explicit live/lighting/no-pack clock routing changed");
        verifyModeGuards();
        verifyEmissionCounters();
        require(!ShaderCompatibilityEvidence.storedErrorPresent(Optional.empty())
                && ShaderCompatibilityEvidence.storedErrorPresent(Optional.of("fixture")), "Iris Optional error classification changed");
        reject(() -> ShaderCompatibilityEvidence.storedErrorPresent("Optional.empty"), "Stringified error accepted");
        reject(() -> ShaderCompatibilityEvidence.storedErrorPresent(null), "Unknown/null error ABI accepted");
        reject(() -> ShaderCompatibilityEvidence.bool("false"), "String boolean accepted");
        reject(() -> ShaderCompatibilityEvidence.number(Double.NaN), "Nonfinite clock accepted");
        var valid = session(false);
        for (int i = 0; i < 6; i++) add(valid, i, i + 1, ownership(i < 4));
        valid.finish();
        require(valid.ledger.get("status").equals("captures_completed_requires_visual_review")
                && valid.ledger.get("naturalBeforeConstructed").equals(true)
                && valid.ledger.get("worldClosedNormally").equals(true)
                && valid.ledger.get("timingOrPerformanceAcceptance").equals(false), "Completed run overstated its scope or skipped normal close");
        reject(valid::finish, "Duplicate close accepted");
        reject(() -> add(valid, 0, 10, ownership(true)), "Closed session resumed");
        var blocked = session(true); require(blocked.ledger.get("upstreamNightPrerequisiteBlocked").equals(true), "Arc upstream block was lost");
        reject(blocked::finish, "No-phase session accepted normal close");
        reject(() -> blocked.owner(2), "Wrong client thread accepted");
        reject(() -> add(session(false), 4, 1, ownership(false)), "Constructed pool preceded natural ocean");
        var frozen = session(false); add(frozen, 0, 20, ownership(true));
        reject(() -> add(frozen, 1, 20, ownership(true)), "Frozen shader clock accepted");
        reject(() -> add(frozen, 1, 1, ownership(true)), "Reset/wrapped shader clock silently certified");
        for (String flag : new String[]{"shaderPackInUse", "irisPresent", "fallback", "storedErrorPresent"}) {
            Map<String,Object> state = new LinkedHashMap<>(iris()); state.put(flag, !((boolean)state.get(flag)));
            reject(() -> session(false).add(ShaderCompatibilityEvidence.CHECKPOINTS.getFirst(), state, clock(1), ownership(true), time(0)), "Invalid Iris flag accepted");
        }
        var wrongPack = new LinkedHashMap<>(iris()); wrongPack.put("packName", "other.zip");
        reject(() -> session(false).add(ShaderCompatibilityEvidence.CHECKPOINTS.getFirst(), wrongPack, clock(1), ownership(true), time(0)), "Wrong pack accepted");
        for (String key : new String[]{"externalAtmosphere", "cloudControlReplacingVanilla", "depthTintEnabled", "nativeCloudSetting"}) {
            var changed = ownership(true); var effective = new LinkedHashMap<>((Map<String,Object>) changed.get("effective"));
            effective.put(key, key.equals("nativeCloudSetting") ? "OFF" : !((boolean)effective.get(key)));
            changed.put("effective", effective);
            reject(() -> add(session(false), 0, 1, changed), "Unexpected effective atmosphere accepted");
        }
        var preferences = session(false); add(preferences, 0, 1, ownership(true));
        var changed = ownership(true); var saved = new LinkedHashMap<>((Map<String,Object>) changed.get("saved"));
        saved.put("depthWaterStrength", .4); changed.put("saved", saved);
        reject(() -> add(preferences, 1, 2, changed), "Saved preferences changed within a phase");
        reject(() -> add(session(false), 0, 1, ownership(false)), "Constructed settings passed as natural defaults");
        var immutable = session(false); var mutable = ownership(true); add(immutable, 0, 1, mutable); mutable.put("fogEvidence", "changed");
        require(((Map<?,?>)immutable.checkpoints.getFirst().get("ownership")).get("fogEvidence").equals("source_predicate_only_no_fog_buffer_comparison"), "Checkpoint retained mutable caller map");
        System.out.println("Shader compatibility protocol regression passed: unchanged legacy/live clock routing, lazy inactive path, strict typed Iris state, six ordered natural/pool boundaries, live counter progression, saved/effective ownership, immutable observations, upstream block, thread and normal-close guards; no Minecraft/Iris startup.");
    }
    private static void verifyModeGuards() {
        String[] required = {"overhead.qa.livingOcean", "overhead.qa.earlyOcean", "overhead.qa.earlyOceanFootageOnly",
                "overhead.qa.swarm", "overhead.qa.interactionsOnly", ShaderCompatibilityEvidence.LIVE_CLOCK_PROPERTY};
        String[] forbidden = {"overhead.qa.earlyOceanTimingOnly", "overhead.qa.earlyOceanAllocationOnly", "overhead.qa.earlyOceanDetailProbe",
                "overhead.qa.earlyOceanPixelControls", "overhead.qa.surfaceMaterialProbe", "overhead.qa.cloudPublicationStages",
                "overhead.qa.lighting", "overhead.qa.lod", "overhead.qa.events", "overhead.qa.waves", "overhead.qa.clouds",
                "overhead.qa.vivid", "overhead.qa.particular", "overhead.qa.arrows"};
        Map<String,String> previous = new LinkedHashMap<>();
        for (String name : required) previous.put(name, System.getProperty(name));
        for (String name : forbidden) previous.put(name, System.getProperty(name));
        for (String name : new String[]{ShaderCompatibilityEvidence.PROPERTY, "overhead.qa.shaderPack", "overhead.qa.expectedEvidenceJarSha256"})
            previous.put(name, System.getProperty(name));
        try {
            System.setProperty(ShaderCompatibilityEvidence.PROPERTY,"true");
            for (String name : required) System.setProperty(name,"true");
            for (String name : forbidden) System.setProperty(name,"false");
            System.setProperty("overhead.qa.shaderPack",PACK); System.setProperty("overhead.qa.expectedEvidenceJarSha256",SHA);
            ShaderCompatibilityEvidence.validateRequestedMode();
            for (String name : required) {
                System.clearProperty(name); reject(ShaderCompatibilityEvidence::validateRequestedMode,"Missing required shader mode accepted");
                System.setProperty(name,"true");
            }
            for (String name : forbidden) {
                System.setProperty(name,"true"); reject(ShaderCompatibilityEvidence::validateRequestedMode,"Conflicting shader diagnostic accepted");
                System.setProperty(name,"false");
            }
            System.setProperty("overhead.qa.shaderPack",""); reject(ShaderCompatibilityEvidence::validateRequestedMode,"Absent pack accepted");
            System.setProperty("overhead.qa.shaderPack",PACK); System.setProperty("overhead.qa.expectedEvidenceJarSha256","wrong");
            reject(ShaderCompatibilityEvidence::validateRequestedMode,"Missing explicit production identity accepted");
            require(!ShaderCompatibilityEvidence.preparedForRegression(),"Mode guards prepared runtime reflection");
        } finally {
            previous.forEach((name,value) -> { if(value==null) System.clearProperty(name); else System.setProperty(name,value); });
        }
    }
    private static ShaderCompatibilityEvidence.Session session(boolean blocked) {
        return new ShaderCompatibilityEvidence.Session(SHA, PACK, SHA, SHA, blocked, 1);
    }
    private static void add(ShaderCompatibilityEvidence.Session session, int index, double counter, Map<String,Object> owner) {
        if (index % 2 == 1) {
            Object packed = new Object(); session.emissionBegin(2, packed, false, 1); session.emissionReturned(2, packed, 6, 1);
        }
        session.add(ShaderCompatibilityEvidence.CHECKPOINTS.get(index), iris(), clock(counter), owner, time(index));
    }
    @SuppressWarnings("unchecked")
    private static void verifyEmissionCounters() {
        Object packed = new Object();
        var counters = session(false);
        counters.emissionBegin(2, packed, false, 1); counters.emissionReturned(2, packed, 6, 1);
        require(counters.emitted[4] == 0, "Outside-phase emission was counted");
        add(counters, 0, 1, ownership(true));
        counters.emissionBegin(2, packed, false, 1);
        counters.emissionBegin(3, packed, false, 1); counters.emissionReturned(3, packed, 6, 1);
        counters.emissionReturned(2, packed, 6, 1);
        require(counters.emitted[4] == 1 && counters.emitted[5] == 6 && counters.emitted[6] == 0
                && counters.nestedReturnsIgnored == 1, "Nested return was double-counted");
        counters.add(ShaderCompatibilityEvidence.CHECKPOINTS.get(1), iris(), clock(2), ownership(true), time(1));
        var submission = (Map<String,Object>)counters.checkpoints.get(1).get("submission");
        var delta = (Map<String,Long>)submission.get("phaseDelta");
        require(delta.get("irisEntityCalls") == 1 && delta.get("irisEntityVertices") == 6
                && submission.get("gpuCompletionClaimed").equals(false), "Completed CPU vertices were not distinct from GPU completion");
        for (int kind = -1; kind < 4; kind++) {
            var invalid = session(false); add(invalid, 0, 1, ownership(true));
            if (kind >= 0) {
                invalid.emissionBegin(kind, packed, kind >= 2, 1);
                invalid.emissionReturned(kind, packed, 6, 1);
            }
            reject(() -> invalid.add(ShaderCompatibilityEvidence.CHECKPOINTS.get(1), iris(), clock(2), ownership(true), time(1)),
                    "Zero/native/LOD/shadow-only returns satisfied natural main-pass submission");
        }
        var zero = session(false); add(zero, 0, 1, ownership(true)); zero.emissionBegin(2, packed, false, 1); zero.emissionReturned(2, packed, 0, 1);
        reject(() -> zero.add(ShaderCompatibilityEvidence.CHECKPOINTS.get(1), iris(), clock(2), ownership(true), time(1)), "Zero vertices satisfied positive submission");
        var unpaired = session(false); add(unpaired, 0, 1, ownership(true));
        reject(() -> unpaired.emissionReturned(2, packed, 6, 1), "Unpaired emission return accepted");
        var mismatch = session(false); add(mismatch, 0, 1, ownership(true)); mismatch.emissionBegin(2, packed, false, 1);
        reject(() -> mismatch.emissionReturned(3, packed, 6, 1), "Wrong route return accepted");
        reject(() -> mismatch.emissionReturned(2, new Object(), 6, 1), "Wrong Packed instance return accepted");
        reject(() -> mismatch.emissionReturned(2, packed, 4, 1), "Incomplete triangle count accepted");
        reject(() -> mismatch.emissionReturned(2, packed, 6, 2), "Wrong emission thread accepted");
        reject(() -> mismatch.add(ShaderCompatibilityEvidence.CHECKPOINTS.get(1), iris(), clock(2), ownership(true), time(1)),
                "Exception/unfinished emission became a completed checkpoint");
        var bounded = session(false); add(bounded, 0, 1, ownership(true)); bounded.emitted[4] = 1_000_000;
        bounded.emissionBegin(2, packed, false, 1);
        reject(() -> bounded.emissionReturned(2, packed, 6, 1), "Completed callback capacity overflow accepted");
        var tooDeep = session(false); add(tooDeep, 0, 1, ownership(true));
        for (int i=0;i<8;i++) tooDeep.emissionBegin(2, packed, false, 1);
        reject(() -> tooDeep.emissionBegin(2, packed, false, 1), "Emission stack capacity overflow accepted");
    }
    private static String time(int index) { return Instant.parse("2026-10-29T00:00:00Z").plusSeconds(index).toString(); }
    private static Map<String,Object> iris() { return Map.of("irisPresent", true, "shaderPackInUse", true, "packName", PACK, "fallback", false, "storedErrorPresent", false); }
    private static Map<String,Object> clock(double counter) { return Map.of("policy", ShaderCompatibilityEvidence.CLOCK_POLICY, "frameTimeCounter", counter, "lastFrameTime", .016); }
    private static LinkedHashMap<String,Object> ownership(boolean defaults) {
        return new LinkedHashMap<>(Map.of("saved", Map.of("atmosphereOwner", "AUTO", "layeredClouds", defaults, "depthWaterTint", defaults,
                "depthWaterStrength", .35, "activity", defaults ? 1.0 : 0.0, "settingsMatchProductionDefaults", defaults),
                "effective", Map.of("externalAtmosphere", true, "cloudControlReplacingVanilla", false, "depthTintEnabled", false, "nativeCloudSetting", "FANCY"),
                "fogEvidence", "source_predicate_only_no_fog_buffer_comparison"));
    }
    private static void reject(Runnable action, String message) { try { action.run(); throw new AssertionError(message); } catch (IllegalStateException expected) { } }
    private static void require(boolean value, String message) { if (!value) throw new AssertionError(message); }
}
