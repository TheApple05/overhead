package dev.overhead.qa;

import dev.overhead.cloud.CloudDensity;
import dev.overhead.scene.Vec3d;

import java.io.DataOutputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.IdentityHashMap;
import java.util.List;

/** CPU-only ordered mesh oracle. Run against an explicitly fingerprinted production class. */
public final class CloudMeshGoldenQA {
    public static final String EXPECTED_CLASS_PROPERTY = "overhead.qa.cloudGoldenExpectedClassSha256";
    private static final String PAYLOAD_VERSION = "ordered-cloud-mesh-public-api-v1";
    private static final Vec3d[] OFFSETS = {
            new Vec3d(.125, 0, -.375), new Vec3d(-2.625, 0, 3.8125), new Vec3d(1.0625, 0, -.8125)};
    private static final double[][] LIGHTING = {{.21, 0}, {.76, .7}, {.97, 1}};

    private CloudMeshGoldenQA() { }

    private record Fixture(String name, int nx, int ny, int nz, Vec3d origin, double size, int cap,
                           int kind, int layers, double rain, long seed) { }
    private record Fingerprint(String sha256, int faces, int occupied, int discarded, int distinctPointObjects) { }
    private record Result(String name, Fingerprint fingerprint) { }

    public static void main(String[] args) throws Exception {
        if (args.length != 2 || !args[0].equals("--output"))
            throw new IllegalArgumentException("Use --output <new-local.json> and the required expected class SHA property");
        String expected = System.getProperty(EXPECTED_CLASS_PROPERTY);
        if (expected == null || !expected.matches("[0-9a-f]{64}"))
            throw new IllegalStateException("Select the expected original CloudDensity class SHA256 explicitly");
        String actual;
        try (var input = CloudDensity.class.getResourceAsStream("/dev/overhead/cloud/CloudDensity.class")) {
            if (input == null) throw new IllegalStateException("Missing original CloudDensity class resource");
            actual = hash(input.readAllBytes());
        }
        if (!expected.equals(actual)) throw new IllegalStateException("Loaded CloudDensity differs from the selected original class SHA256");
        Path output = Path.of(args[1]).toAbsolutePath();
        if (!output.getFileName().toString().endsWith(".json") || !Files.isDirectory(output.getParent()) || Files.exists(output))
            throw new IllegalStateException("Choose a new JSON output in an existing explicit directory");
        var results = new ArrayList<Result>();
        for (Fixture fixture : fixtures()) {
            float[] field = density(fixture);
            CloudDensity.Mesh mesh = CloudDensity.shapedMesh(field, fixture.nx, fixture.ny, fixture.nz,
                    fixture.origin, fixture.size, fixture.cap);
            Fingerprint fingerprint = fingerprint(fixture, mesh);
            if (fingerprint.faces > fixture.cap) throw new IllegalStateException("Whole cloud mesh exceeded its selected face cap");
            results.add(new Result(fixture.name, fingerprint));
        }
        retention(results);
        MessageDigest aggregate = MessageDigest.getInstance("SHA-256");
        try (var out = new DataOutputStream(new DigestOutputStream(OutputStream.nullOutputStream(), aggregate))) {
            out.writeUTF(PAYLOAD_VERSION); out.writeInt(results.size());
            for (Result result : results) { out.writeUTF(result.name); out.writeUTF(result.fingerprint.sha256); }
        }
        String payload = HexFormat.of().formatHex(aggregate.digest());
        String expectedPayload = System.getProperty("overhead.qa.cloudGoldenExpectedPayloadSha256");
        if (expectedPayload != null && (!expectedPayload.matches("[0-9a-f]{64}") || !expectedPayload.equals(payload)))
            throw new IllegalStateException("Cloud mesh payload differs from the frozen reference");
        StringBuilder json = new StringBuilder("{\n  \"schemaVersion\":1,\n  \"status\":\"cpu_ordered_cloud_mesh_golden_not_native_acceptance\",\n");
        json.append("  \"payloadVersion\":\"").append(PAYLOAD_VERSION).append("\",\n")
                .append("  \"cloudDensityClassSha256\":\"").append(actual).append("\",\n")
                .append("  \"meshPayloadSha256\":\"").append(payload).append("\",\n")
                .append("  \"fixtureCount\":").append(results.size()).append(",\n  \"fixtures\":[\n");
        for (int i = 0; i < results.size(); i++) {
            Result result = results.get(i); Fingerprint f = result.fingerprint;
            json.append("    {\"name\":\"").append(result.name).append("\",\"sha256\":\"").append(f.sha256)
                    .append("\",\"faces\":").append(f.faces).append(",\"occupiedCells\":").append(f.occupied)
                    .append(",\"discardedCells\":").append(f.discarded)
                    .append(",\"distinctPointObjects\":").append(f.distinctPointObjects).append('}');
            if (i + 1 < results.size()) json.append(',');
            json.append('\n');
        }
        json.append("  ],\n  \"scope\":\"Every ordered raw-double position, direction, coverage, corner optical depth, three publication color contexts, shaded corner colors and corner object-sharing pattern; generic/fractional/far grids, quality/cap/closure/coarsening cases and retained immutable generations. No world, rendering, timing or GPU acceptance.\"\n}\n");
        Files.writeString(output, json, StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
        System.out.println("CPU cloud mesh golden written: fixtures=" + results.size() + "; payload=" + payload);
    }

    private static List<Fixture> fixtures() {
        var fixtures = new ArrayList<Fixture>();
        int[] widths = {32, 36, 40}, heights = {8, 13, 19}, sizes = {16, 12, 8}, caps = {2048, 3072, 4096};
        for (int quality = 0; quality < widths.length; quality++) {
            int size = sizes[quality], n = widths[quality], h = heights[quality];
            for (int place = 0; place < 3; place++) {
                Vec3d origin = place == 0 ? new Vec3d(-n / 2 * size, quality == 2 ? 200 : 192, -n / 2 * size)
                        : place == 1 ? new Vec3d(29_999_500, quality == 2 ? 200 : 192, -29_999_900)
                        : new Vec3d(-32_999_700, quality == 2 ? 200 : 192, 32_999_200);
                fixtures.add(new Fixture("natural-q" + quality + "-p" + place, n, h, n, origin, size,
                        caps[quality], 0, quality == 0 ? 2 : 3, place * .37, 0));
            }
        }
        // The same shaped density is replayed at adjacent caps to expose exact coarsening decisions.
        for (int cap : new int[]{6, 24, 63, 64, 127, 128, 511, 512, 2047, 2048, 3071, 3072, 4095, 4096, 65_536}) {
            fixtures.add(new Fixture("checker-cap-" + cap, 19, 11, 17, new Vec3d(-216, 192, 144), 12,
                    cap, 1, 3, 0, 0));
        }
        int completeSolidFaces = 2 * (19 * 11 + 11 * 17 + 19 * 17);
        for (int cap = completeSolidFaces - 1; cap <= completeSolidFaces + 1; cap++)
            fixtures.add(new Fixture("exact-budget-" + cap, 19, 11, 17, new Vec3d(1, 193, -17), 12,
                    cap, 3, 3, 0, 0));
        for (int kind = 1; kind <= 4; kind++) for (int place = 0; place < 3; place++) {
            Vec3d origin = place == 0 ? new Vec3d(-48, 192, -32)
                    : place == 1 ? new Vec3d(32_999_800, 192, -32_999_900)
                    : new Vec3d(-29_999_901, 224, 29_999_897);
            fixtures.add(new Fixture("integral-kind" + kind + "-p" + place, 11, 7, 9, origin, 8,
                    4096, kind, 3, 0, 0x4f76657268656164L + place));
        }
        // All sixteen binary patterns of one ambiguous lattice face, in each plane.
        for (int plane = 0; plane < 3; plane++) for (int mask = 0; mask < 16; mask++)
            fixtures.add(new Fixture("diagonal-plane" + plane + "-mask" + mask, 3, 3, 3,
                    new Vec3d(-8, 208, 16), 8, 4096, 5, plane, 0, mask));
        double[][] generic = {{-.125, 192.5, .375, 7.25}, {29_999_897.125, 274.125, -29_999_901.375, 12},
                {-29_999_897.375, 192.5, 29_999_901.625, .5}, {33_000_001, 192, 0, 8},
                {-33_000_001, 192, 0, 12}, {1e100, 224, -1e100, 8}, {-0.0, 0, -0.0, 8},
                {0, -0.0, 0, 12}, {0, 192, 0, 1.5}, {0, 192, 0, 3}, {0, 192, 0, 32},
                {0, 192, 0, 64}};
        for (int i = 0; i < generic.length; i++) {
            double[] g = generic[i];
            fixtures.add(new Fixture("generic-" + i, 11, 7, 9, new Vec3d(g[0], g[1], g[2]), g[3],
                    i % 2 == 0 ? 65_536 : 64, 2, 3, 0, 0x51ac1L + i));
        }
        // Empty, single-cell and outer-boundary surfaces, including special float threshold inputs.
        for (int kind : new int[]{6, 7, 8})
            fixtures.add(new Fixture("boundary-kind" + kind, 9, 5, 7, Vec3d.ZERO, 16,
                    2048, kind, 3, 0, 0));
        fixtures.add(new Fixture("positive-world-endpoint", 11, 7, 9,
                new Vec3d(33_000_000 - 11 * 8, 192, 33_000_000 - 9 * 8), 8, 4096, 2, 3, 0, 29));
        fixtures.add(new Fixture("negative-world-endpoint", 11, 7, 9,
                new Vec3d(-33_000_000, 192, -33_000_000), 8, 4096, 2, 3, 0, 31));
        fixtures.add(new Fixture("outside-world-endpoint", 11, 7, 9,
                new Vec3d(33_000_001 - 11 * 8, 192, 0), 8, 4096, 2, 3, 0, 37));
        fixtures.add(new Fixture("large-integral-size", 1, 1, 1,
                new Vec3d(-33_000_000, -33_000_000, -33_000_000), 66_000_000, 6, 3, 3, 0, 0));
        fixtures.add(new Fixture("oversized-dimension-fallback", 65, 3, 3,
                new Vec3d(0, 192, 0), 8, 4096, 2, 3, 0, 41));
        return List.copyOf(fixtures);
    }

    private static float[] density(Fixture f) {
        float[] field = new float[f.nx * f.ny * f.nz];
        long random = f.seed;
        for (int y = 0; y < f.ny; y++) for (int z = 0; z < f.nz; z++) for (int x = 0; x < f.nx; x++) {
            int i = CloudDensity.index(x, y, z, f.nx, f.nz);
            random ^= random << 13; random ^= random >>> 7; random ^= random << 17;
            field[i] = switch (f.kind) {
                case 0 -> natural(f, x, y, z);
                case 1 -> ((x + y + z) & 1) == 0 ? .6f + .01f * y : 0;
                case 2 -> (random & 7) < 3 ? .8f : 0;
                case 3 -> 1;
                case 4 -> x == 0 || y == 0 || z == 0 || x == f.nx - 1 || y == f.ny - 1 || z == f.nz - 1 ? 1 : 0;
                case 5 -> 0;
                case 6 -> 0;
                case 7 -> x == 0 && y == 0 && z == 0 ? 1 : 0;
                case 8 -> switch (i % 7) { case 0 -> Float.NaN; case 1 -> Float.POSITIVE_INFINITY;
                    case 2 -> Float.NEGATIVE_INFINITY; case 3 -> -.0f; case 4 -> (float) CloudDensity.THRESHOLD;
                    case 5 -> Math.nextUp((float) CloudDensity.THRESHOLD); default -> Math.nextDown((float) CloudDensity.THRESHOLD); };
                default -> throw new IllegalStateException("Unknown fixed fixture");
            };
        }
        if (f.kind == 5) {
            int[][] positions = f.layers == 0 ? new int[][]{{0, 0, 1}, {1, 0, 1}, {0, 1, 1}, {1, 1, 1}}
                    : f.layers == 1 ? new int[][]{{0, 1, 0}, {1, 1, 0}, {0, 1, 1}, {1, 1, 1}}
                    : new int[][]{{1, 0, 0}, {1, 1, 0}, {1, 0, 1}, {1, 1, 1}};
            for (int bit = 0; bit < 4; bit++) if ((f.seed & 1L << bit) != 0) {
                int[] p = positions[bit]; field[CloudDensity.index(p[0], p[1], p[2], f.nx, f.nz)] = 1;
            }
        }
        return field;
    }

    private static float natural(Fixture f, int x, int y, int z) {
        double value = CloudDensity.sample(f.origin.add((x + .5) * f.size, (y + .5) * f.size,
                (z + .5) * f.size), OFFSETS, f.layers, f.rain);
        double edge = Math.min(Math.min(x + .5, f.nx - x - .5), Math.min(z + .5, f.nz - z - .5));
        double t = Math.clamp(edge / 3, 0, 1);
        value *= t * t * (3 - 2 * t);
        return (float) value;
    }

    private static Fingerprint fingerprint(Fixture fixture, CloudDensity.Mesh mesh) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        var identities = new IdentityHashMap<Vec3d, Integer>();
        try (var out = new DataOutputStream(new DigestOutputStream(OutputStream.nullOutputStream(), digest))) {
            out.writeUTF(PAYLOAD_VERSION); out.writeUTF(fixture.name);
            out.writeInt(fixture.nx); out.writeInt(fixture.ny); out.writeInt(fixture.nz);
            point(out, fixture.origin); bits(out, fixture.size); out.writeInt(fixture.cap);
            out.writeInt(mesh.faces().size()); out.writeInt(mesh.occupiedCells()); out.writeInt(mesh.discardedCells());
            for (CloudDensity.Face face : mesh.faces()) {
                for (Vec3d point : new Vec3d[]{face.a(), face.b(), face.c(), face.d()}) {
                    point(out, point); Integer identity = identities.get(point);
                    if (identity == null) { identity = identities.size(); identities.put(point, identity); }
                    out.writeInt(identity);
                }
                out.writeInt(face.direction()); bits(out, face.coverage());
                var light = face.lighting();
                bits(out, light.a()); bits(out, light.b()); bits(out, light.c()); bits(out, light.d());
                // Mirrors the ordered public-API inputs used by CloudLayers, without invoking client classes.
                Vec3d center = new Vec3d(((face.a().x() + face.b().x()) + face.c().x() + face.d().x()) * .25,
                        ((face.a().y() + face.b().y()) + face.c().y() + face.d().y()) * .25,
                        ((face.a().z() + face.b().z()) + face.c().z() + face.d().z()) * .25);
                for (double[] context : LIGHTING) {
                    int color = CloudDensity.color(face.direction(), face.coverage(), context[0], context[1], center);
                    out.writeInt(color);
                    out.writeInt(CloudDensity.shadeByThickness(color, light.a()));
                    out.writeInt(CloudDensity.shadeByThickness(color, light.b()));
                    out.writeInt(CloudDensity.shadeByThickness(color, light.c()));
                    out.writeInt(CloudDensity.shadeByThickness(color, light.d()));
                }
            }
        }
        return new Fingerprint(HexFormat.of().formatHex(digest.digest()), mesh.faces().size(),
                mesh.occupiedCells(), mesh.discardedCells(), identities.size());
    }

    private static void retention(List<Result> results) throws Exception {
        Fixture fixture = new Fixture("retained-generation", 13, 9, 11, new Vec3d(-48, 192, 24), 12,
                512, 1, 3, 0, 0);
        float[] field = density(fixture);
        CloudDensity.Mesh retained = CloudDensity.shapedMesh(field, fixture.nx, fixture.ny, fixture.nz,
                fixture.origin, fixture.size, fixture.cap);
        Fingerprint first = fingerprint(fixture, retained);
        if (retained.faces().isEmpty()) throw new IllegalStateException("Retained fixture must publish a complete cloud");
        try { retained.faces().add(retained.faces().getFirst()); throw new IllegalStateException("Published cloud list is mutable"); }
        catch (UnsupportedOperationException expected) { }
        CloudDensity.Mesh repeated = CloudDensity.shapedMesh(field, fixture.nx, fixture.ny, fixture.nz,
                fixture.origin, fixture.size, fixture.cap);
        if (!first.equals(fingerprint(fixture, repeated)) || retained.faces().getFirst().a() == repeated.faces().getFirst().a())
            throw new IllegalStateException("Different cloud generations share a mutable point cache or differ in ordered payload");
        for (int generation = 0; generation < 4; generation++) {
            Arrays.fill(field, generation % 2 == 0 ? 0 : 1);
            CloudDensity.shapedMesh(field, fixture.nx, fixture.ny, fixture.nz,
                    fixture.origin.add(generation * 12, 0, 0), fixture.size, generation % 2 == 0 ? 64 : 512);
            if (!first.equals(fingerprint(fixture, retained))) throw new IllegalStateException("A retained mesh changed after input reuse/later generations");
        }
        results.add(new Result(fixture.name, first));
    }

    private static void point(DataOutputStream out, Vec3d point) throws Exception {
        bits(out, point.x()); bits(out, point.y()); bits(out, point.z());
    }
    private static void bits(DataOutputStream out, double value) throws Exception { out.writeLong(Double.doubleToRawLongBits(value)); }
    private static String hash(byte[] bytes) throws Exception { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)); }
}
