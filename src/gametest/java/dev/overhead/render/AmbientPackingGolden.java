package dev.overhead.render;

import com.google.gson.GsonBuilder;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.overhead.scene.BirdType;
import dev.overhead.scene.SceneSnapshot;
import dev.overhead.scene.Vec3d;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** CPU output oracle: run this same class with each selected production JAR first on its classpath. */
public final class AmbientPackingGolden {
    private AmbientPackingGolden() { }

    public static void main(String[] args) throws Exception {
        if (args.length != 1) throw new IllegalArgumentException("Expected one output JSON path");
        String expectedClassSha = System.getProperty("overhead.qa.expectedGeometryClassSha256");
        if (expectedClassSha == null || !expectedClassSha.matches("(?i)[0-9a-f]{64}"))
            throw new IllegalArgumentException("A SHA-256 is required in overhead.qa.expectedGeometryClassSha256");
        String actualClassSha;
        try (InputStream resource = SceneGeometry.class.getResourceAsStream("SceneGeometry.class")) {
            require(resource != null, "Loaded geometry class resource is unavailable");
            actualClassSha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(resource.readAllBytes()));
        }
        require(actualClassSha.equalsIgnoreCase(expectedClassSha), "Loaded geometry class does not match its expected SHA-256");
        System.out.println(actualClassSha);
        var fixtures = new LinkedHashMap<String, Object>();
        for (double coordinate : new double[]{0, 29_999_900}) {
            Vec3d origin = new Vec3d(coordinate, 62, -coordinate);
            String location = coordinate == 0 ? "ordinary" : "world30m";
            for (float partial : new float[]{-.25f, 0, .125f, .5f, 1, 1.25f, Float.NaN}) {
                String name = location + "-partial-" + Integer.toHexString(Float.floatToRawIntBits(partial));
                fixtures.put(name, output(SceneGeometry.extract(mixedScene(origin), mixedFaces(origin),
                        camera(origin, false), partial, .81f)));
            }
            fixtures.put(location + "-frustum", output(SceneGeometry.extract(mixedScene(origin), mixedFaces(origin),
                    camera(origin, true), .5f, .81f)));
            fixtures.put(location + "-nearby-policy", output(SceneGeometry.extractWithinRange(mixedScene(origin),
                    mixedFaces(origin), camera(origin, false), .5f, .81f, new RenderRangePolicy(true, 96))));
            for (float brightness : new float[]{-1, Float.NaN, Float.NEGATIVE_INFINITY})
                fixtures.put(location + "-brightness-" + Integer.toHexString(Float.floatToRawIntBits(brightness)),
                        output(SceneGeometry.extract(SceneSnapshot.empty(0), mixedFaces(origin), camera(origin, false), .5f, brightness)));
        }

        // Zero-width ribbons have exactly the same centroid as these ambient faces. Their
        // visible attributes differ, making the original generated-first tie order observable.
        Vec3d a = new Vec3d(0, 0, -20), b = new Vec3d(0, 0, -10);
        var trail = new SceneSnapshot.Trail(3, List.of(new SceneSnapshot.Segment(a, a, 0, .8f, .2f),
                new SceneSnapshot.Segment(b, b, 0, .8f, .2f)));
        var ties = new SceneSnapshot(0, List.of(), List.of(trail), List.of(), List.of(), List.of(), List.of(), List.of());
        var tiedFaces = List.of(new AmbientQuad(a, b, b, a, 0xff123456, true),
                new AmbientQuad(a, b, b, a, 0xffabcdef, true));
        SceneGeometry tied = SceneGeometry.extract(ties, tiedFaces, camera(Vec3d.ZERO, false), .5f, 0);
        require(tied.translucent().vertexCount() == 30, "Tie control must contain three generated and two ambient faces");
        fixtures.put("generated-ambient-stable-ties", output(tied));

        Vec3d origin = new Vec3d(0, 62, 0);
        AmbientQuad ordinary = face(origin.add(0, 0, -8), 0xff789abc, AmbientQuad.Material.FISH, false);
        for (int count : new int[]{0, 1, 16, 17, 42, 43, 85, 86, 8192, 8300}) {
            List<AmbientQuad> source = new ArrayList<>();
            for (int i = 0; i < count; i++) source.add(face(origin.add(0, 0, -8), 0xff000000 | i,
                    i % 2 == 0 ? AmbientQuad.Material.FISH : AmbientQuad.Material.WATER_SPLASH, i % 3 == 0)
                    .withFrame(i % 9).withPrevious(ordinary));
            fixtures.put("source-and-growth-limit-" + count, output(SceneGeometry.extract(SceneSnapshot.empty(0),
                    source, camera(origin, false), .375f, .3f)));
        }

        var malformed = new ArrayList<AmbientQuad>();
        malformed.add(null); malformed.add(ordinary);
        Vec3d[] corners = {ordinary.a(), ordinary.b(), ordinary.c(), ordinary.d()};
        for (int corner = 0; corner < 4; corner++) for (Vec3d invalid : new Vec3d[]{null,
                new Vec3d(Double.NaN, 62, -8), new Vec3d(0, Double.POSITIVE_INFINITY, -8),
                new Vec3d(0, 62, Double.NEGATIVE_INFINITY)}) {
            Vec3d[] copy = corners.clone(); copy[corner] = invalid;
            malformed.add(new AmbientQuad(copy[0], copy[1], copy[2], copy[3], -1, true));
        }
        fixtures.put("malformed-static-corners", output(SceneGeometry.extract(SceneSnapshot.empty(0), malformed,
                camera(origin, false), .5f, 0)));
        for (int corner = 0; corner < 4; corner++) {
            Vec3d[] copy = corners.clone(); copy[corner] = null;
            var invalid = new AmbientQuad(copy[0], copy[1], copy[2], copy[3], -1, true);
            String failure = "none";
            try { SceneGeometry.extract(SceneSnapshot.empty(0), List.of(ordinary.withPrevious(invalid)),
                    camera(origin, false), .5f, 0); }
            catch (RuntimeException expected) { failure = expected.getClass().getName(); }
            fixtures.put("malformed-previous-null-" + corner, failure);
        }

        Object world = new Object();
        var sourceCap = new ArrayList<>(java.util.Collections.nCopies(8191 + 28, ordinary));
        var sourceBatch = AmbientSceneSnapshot.Batch.boundedPrefix(sourceCap, sourceCap.size(),
                List.of(new AmbientSceneSnapshot.Range(8191, 28, true)));
        fixtures.put("whole-animal-source-prefix", snapshotOutput(SceneSnapshot.empty(0), world, sourceBatch,
                camera(origin, false), .5f, RenderRangePolicy.UNRESTRICTED));
        var auroras = new ArrayList<SceneSnapshot.Aurora>();
        for (int i = 0; i < 21; i++) auroras.add(new SceneSnapshot.Aurora(new Vec3d(100, 50, i), 100, 0, .4f, i));
        var sky = new SceneSnapshot(0, List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), auroras);
        var remainder = AmbientSceneSnapshot.Batch.boundedPrefix(java.util.Collections.nCopies(178, ordinary), 178,
                List.of(new AmbientSceneSnapshot.Range(150, 28, true)));
        fixtures.put("whole-animal-output-remainder", snapshotOutput(sky, world, remainder,
                camera(origin, false), .5f, RenderRangePolicy.UNRESTRICTED));
        var swept = List.of(ordinary.withPrevious(face(origin.add(104, 0, -8), -1, AmbientQuad.Material.JELLY, false)));
        var sweptBatch = AmbientSceneSnapshot.Batch.boundedPrefix(swept, 1,
                List.of(new AmbientSceneSnapshot.Range(0, 1, true)));
        fixtures.put("whole-animal-swept-nearby-reject", snapshotOutput(SceneSnapshot.empty(0), world, sweptBatch,
                camera(origin, false), .75f, new RenderRangePolicy(true, 96)));
        var invalidMetadata = AmbientSceneSnapshot.Batch.boundedPrefix(Arrays.asList(ordinary, null), 2,
                List.of(new AmbientSceneSnapshot.Range(0, 3, true)));
        fixtures.put("invalid-metadata-raw-fallback", snapshotOutput(SceneSnapshot.empty(0), world, invalidMetadata,
                camera(origin, false), .5f, RenderRangePolicy.UNRESTRICTED));

        SceneGeometry retained = SceneGeometry.extract(mixedScene(origin), mixedFaces(origin), camera(origin, false), .375f, .6f);
        Map<String, Object> before = output(retained);
        for (int count : new int[]{0, 8192, 1, 43}) SceneGeometry.extract(SceneSnapshot.empty(0),
                java.util.Collections.nCopies(count, ordinary), camera(origin, false), .75f, 0);
        Map<String, Object> after = output(retained);
        require(before.equals(after), "Later extractions changed retained packed arrays");
        fixtures.put("retained-packed-lifetime", after);

        var report = new LinkedHashMap<String, Object>();
        report.put("protocol", "selected-production-packed-output-v1");
        report.put("scope", "CPU geometry and all four vertex emitters; no GPU or compatibility certification");
        report.put("fixtureCount", fixtures.size()); report.put("fixtures", fixtures);
        byte[] payload = (new GsonBuilder().setPrettyPrinting().create().toJson(report) + "\n")
                .getBytes(StandardCharsets.UTF_8);
        String expectedFixture = System.getProperty("overhead.qa.expectedPackingFixture");
        if (expectedFixture != null) {
            if (expectedFixture.isBlank()) throw new IllegalArgumentException("Expected packing fixture path must not be blank");
            Path fixture = Path.of(expectedFixture);
            require(Files.isRegularFile(fixture), "Expected packing fixture file is unavailable");
            require(Arrays.equals(payload, Files.readAllBytes(fixture)),
                    "Packed-output fixture mismatch: deterministic UTF-8 report differs from the expected baseline");
        }
        Path output = Path.of(args[0]).toAbsolutePath();
        Files.createDirectories(output.getParent());
        Files.write(output, payload, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
    }

    private static Object snapshotOutput(SceneSnapshot scene, Object world, AmbientSceneSnapshot.Batch batch,
                                         CameraRenderState camera, float partial, RenderRangePolicy policy) {
        var snapshot = AmbientSceneSnapshot.compose(7, world, List.of(batch),
                new AmbientSceneSnapshot.PublicationWork(batch.boundsEndpointVisits(), 0));
        var extraction = SceneGeometry.extractSnapshotWithinRange(scene, snapshot, world, camera, partial, .35f, policy);
        var result = new LinkedHashMap<String, Object>();
        result.put("geometry", output(extraction.geometry()));
        result.put("counters", extraction.counters().toString());
        return result;
    }

    private static SceneSnapshot mixedScene(Vec3d o) {
        return new SceneSnapshot(12.5,
                List.of(new SceneSnapshot.Bird(3, BirdType.GULL, o.add(-4, 8, -18), o.add(-3, 8.2, -18), .3f, .1f, -.2f, .8f, 1, .9f)),
                List.of(new SceneSnapshot.Trail(7, List.of(
                        new SceneSnapshot.Segment(o.add(2, 14, -24), o.add(2.2, 14, -24), .6f, .7f, .2f),
                        new SceneSnapshot.Segment(o.add(3, 14, -30), o.add(3.2, 14, -30), .8f, .7f, .3f),
                        new SceneSnapshot.Segment(o.add(4, 14, -38), o.add(4.2, 14, -38), 1, .65f, .4f)))),
                List.of(new SceneSnapshot.Aircraft(11, o.add(12, 18, -70), o.add(12.2, 18, -70), .2f, .9f)),
                List.of(new SceneSnapshot.Meteor(13, o.add(-8, 12, -45), o.add(-7, 11, -44), o.add(-18, 18, -55), .8f)),
                List.of(), List.of(new SceneSnapshot.Rainbow(o.add(15, 4, -80), 24, .4f, .3f)),
                List.of(new SceneSnapshot.Aurora(o.add(-10, 20, -90), 30, .7f, .4f, 1.2f)));
    }

    private static List<AmbientQuad> mixedFaces(Vec3d origin) {
        List<AmbientQuad> faces = new ArrayList<>();
        var materials = AmbientQuad.Material.values();
        for (int i = 0; i < 96; i++) {
            Vec3d center = origin.add((i % 7 - 3) * 2.125, (i % 5 - 2) * .75, i % 11 == 0 ? 12 : -8 - i * 2.25);
            AmbientQuad face = face(center, 0xd058d8ff, materials[i % materials.length], i % 4 == 0)
                    .withFrame(i % 9).withVertexColors(0xd058d8ff, 0x8148f5d5, 0x2758d8ff, 0xe179ffae);
            if (i % 2 == 0) face = face.withPrevious(face(center.add(-.03125, .0625, .125), -1, face.material(), face.afterTerrain()));
            if (i % 3 == 0) face = face.withUvRect(new AmbientQuad.UvRect(.2f, .3f, .8f, .7f));
            faces.add(face);
        }
        faces.add(face(origin.add(0, 0, -900), -1, AmbientQuad.Material.CLOUD, false));
        faces.add(face(origin.add(0, 0, -900), -1, AmbientQuad.Material.FISH, false));
        faces.add(face(origin.add(0, 0, -8), 0x00123456, AmbientQuad.Material.BLOOM, true));
        faces.add(face(origin.add(1, 0, -8), 0x00ffffff, AmbientQuad.Material.PLAIN, false));
        return faces;
    }

    private static AmbientQuad face(Vec3d o, int color, AmbientQuad.Material material, boolean surface) {
        return new AmbientQuad(o.add(-.125, -.25, 0), o.add(.375, -.25, 0),
                o.add(.375, .75, 0), o.add(-.125, .75, 0), color, surface, surface, material);
    }
    private static CameraRenderState camera(Vec3d origin, boolean cull) {
        var camera = new CameraRenderState(); camera.pos = new Vec3(origin.x(), origin.y(), origin.z());
        camera.initialized = true; camera.depthFar = 1000;
        camera.cullFrustum = cull ? new Frustum(new Matrix4f(),
                new Matrix4f().perspective((float) Math.PI / 2, 1, .05f, 1024)) : null;
        if (cull) camera.cullFrustum.prepare(origin.x(), origin.y(), origin.z());
        return camera;
    }

    private static Map<String, Object> output(SceneGeometry geometry) {
        var result = new LinkedHashMap<String, Object>();
        var phases = List.of(geometry.solid(), geometry.translucent(), geometry.surface());
        for (int phase = 0; phase < phases.size(); phase++) {
            var packed = phases.get(phase); var emitted = new LinkedHashMap<String, Object>();
            emitted.put("vertices", packed.vertexCount());
            for (int route = 0; route < 4; route++) {
                var consumer = new HashConsumer();
                switch (route) {
                    case 0 -> packed.emit(consumer);
                    case 1 -> packed.emitLod(consumer, new Matrix4f().perspective(1.2f, 1.7f, .05f, 4096, true));
                    case 2 -> packed.emitIrisParticle(consumer);
                    default -> packed.emitIrisEntity(consumer);
                }
                require(consumer.vertices == packed.vertexCount(), "Emitter changed vertex count");
                emitted.put("route" + route, consumer.finish());
            }
            result.put("phase" + phase, emitted);
        }
        return result;
    }

    private static void require(boolean condition, String message) { if (!condition) throw new AssertionError(message); }

    private static final class HashConsumer implements VertexConsumer {
        final MessageDigest digest;
        final DataOutputStream output;
        int vertices;
        HashConsumer() {
            try { digest = MessageDigest.getInstance("SHA-256"); }
            catch (NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
            output = new DataOutputStream(new DigestOutputStream(OutputStream.nullOutputStream(), digest));
        }
        private VertexConsumer values(int tag, int... values) {
            try { output.writeInt(tag); for (int value : values) output.writeInt(value); return this; }
            catch (IOException impossible) { throw new UncheckedIOException(impossible); }
        }
        String finish() { return HexFormat.of().formatHex(digest.digest()); }
        @Override public VertexConsumer addVertex(float x, float y, float z) { vertices++; return values(1, Float.floatToRawIntBits(x), Float.floatToRawIntBits(y), Float.floatToRawIntBits(z)); }
        @Override public VertexConsumer setColor(int color) { return values(2, color); }
        @Override public VertexConsumer setColor(int r, int g, int b, int a) { return setColor(a << 24 | r << 16 | g << 8 | b); }
        @Override public VertexConsumer setUv(float u, float v) { return values(3, Float.floatToRawIntBits(u), Float.floatToRawIntBits(v)); }
        @Override public VertexConsumer setUv1(int u, int v) { return values(4, u, v); }
        @Override public VertexConsumer setUv2(int u, int v) { return values(5, u, v); }
        @Override public VertexConsumer setUv3(float u, float v) { return values(6, Float.floatToRawIntBits(u), Float.floatToRawIntBits(v)); }
        @Override public VertexConsumer setNormal(float x, float y, float z) { return values(7, Float.floatToRawIntBits(x), Float.floatToRawIntBits(y), Float.floatToRawIntBits(z)); }
        @Override public VertexConsumer setLineWidth(float width) { return values(8, Float.floatToRawIntBits(width)); }
    }
}
