package dev.overhead.qa;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;

/** Optional P15-only submitted-surface diagnostic. Never reads or changes a world or source mesh. */
public final class SurfaceMaterialProbe {
    public static final String PROPERTY = "overhead.qa.surfaceMaterialProbe";
    public static final String POLICY = "surface-packed-material-isolation-p15-v1";
    public static final String JAR_SHA = "91dc48435c03ad3a5337eb60cff541399cde9d57a6e3f449b2b0b96aeedda876";
    public enum Mode { ALL, FIFTH_ONLY, QUARTER_ONLY, ALL_BLOOM_CENTER_UV }
    private static volatile Access access;
    private static volatile Selection selection;
    private static Result last;
    private static long generation, observations, owner;
    private SurfaceMaterialProbe() { }

    public static boolean requested() { return Boolean.getBoolean(PROPERTY); }
    public static boolean isActive() { return selection != null; }
    public static Map<String, Object> identity() {
        if (access == null) throw new IllegalStateException("Surface probe ABI was not prepared");
        return access.identity;
    }

    /** False mode does not inspect production classes or allocate reflection state. */
    public static void validateRequestedMode() {
        if (!requested()) return;
        if (!Boolean.getBoolean("overhead.qa.earlyOceanPixelControls")
                || Boolean.getBoolean("overhead.qa.earlyOceanAllocationOnly")
                || Boolean.getBoolean("overhead.qa.earlyOceanTimingOnly")
                || Boolean.getBoolean("overhead.qa.earlyOceanDetailProbe")
                || Boolean.getBoolean("overhead.qa.cloudPublicationStages"))
            throw new IllegalStateException("Surface material probe requires its separate pixels-only diagnostic");
    }

    /** Call on the client thread, outside capture work, only after explicit diagnostic activation. */
    public static void prepare() {
        validateRequestedMode();
        if (!requested()) throw new IllegalStateException("Surface material probe was not requested");
        if (selection != null) throw new IllegalStateException("Cannot prepare an active surface probe");
        String jar = System.getProperty("overhead.qa.evidenceJar");
        if (jar == null || jar.isBlank()) throw new IllegalStateException("Surface probe requires the pinned evidence JAR");
        prevalidateAbi(Path.of(jar));
        owner = Thread.currentThread().threadId();
    }

    /** Explicit CPU-regression entry point; verifies the selected archive and original runtime resources. */
    static synchronized Map<String, Object> prevalidateAbi(Path jar) {
        try {
            if (!Files.isRegularFile(jar) || Files.size(jar) > 64L * 1024 * 1024
                    || !sha(Files.readAllBytes(jar)).equals(JAR_SHA))
                throw new IllegalStateException("Unknown surface-probe production JAR");
            if (access == null) access = Access.create();
            return access.identity;
        } catch (IllegalStateException error) { throw error; }
        catch (Exception error) { throw new IllegalStateException("Cannot prepare surface material ABI", error); }
    }

    public static void select(Mode mode) {
        checkOwner();
        if (!requested() || access == null || mode == null) throw new IllegalStateException("Surface probe is not prepared");
        observations = 0; last = null;
        selection = new Selection(mode, ++generation);
    }

    /** The default RETURN hook is a literal pass-through: no reflection, hashing, copying or counters. */
    public static Object transform(Object geometry) {
        Selection current = selection;
        if (current == null) return geometry;
        checkOwner();
        Result result = copyForMode(geometry, current.mode);
        if (selection != current) throw new IllegalStateException("Surface probe mode changed during extraction");
        last = result; observations++;
        return result.geometry;
    }

    public static boolean flushed(Mode mode) {
        Selection current = selection;
        return current != null && current.mode == mode && last != null && observations >= 3;
    }

    public static Map<String, Object> counts() {
        checkOwner();
        Selection current = selection;
        if (current == null || last == null) throw new IllegalStateException("No observed surface probe extraction");
        var result = new LinkedHashMap<String, Object>(last.audit);
        result.put("selectionGeneration", current.generation); result.put("observedExtractions", observations);
        return Map.copyOf(result);
    }

    /** Idempotent cleanup also works before prepare or after a failed capture. */
    public static void clear() { selection = null; last = null; observations = 0; }
    static boolean preparedForRegression() { return access != null; }
    private static void checkOwner() {
        if (owner == 0 || owner != Thread.currentThread().threadId())
            throw new IllegalStateException("Surface probe client thread changed or was not prepared");
    }
    private record Selection(Mode mode, long generation) { }
    record Result(Object geometry, Map<String, Object> audit) { }

    /** Pure transformation on real Packed instances; no global scene, capture or counter state. */
    static Result copyForMode(Object geometry, Mode mode) {
        Access abi = access;
        if (abi == null || mode == null) throw new IllegalStateException("Surface probe ABI/mode unavailable");
        try {
            if (geometry == null || geometry.getClass() != abi.geometry) throw new IllegalStateException("Unexpected geometry class");
            Object solid = abi.phases[0].invoke(geometry), translucent = abi.phases[1].invoke(geometry), surface = abi.phases[2].invoke(geometry);
            Data a = abi.read(solid, false), b = abi.read(translucent, false), source = abi.read(surface, true);
            if (a.colors.length > 12_288 || b.colors.length + source.colors.length > 65_520)
                throw new IllegalStateException("Surface probe geometry exceeds pinned extraction bounds");
            int quads = source.colors.length / 6;
            int[] kind = new int[quads];
            int fifth = 0, quarter = 0, foam = 0, other = 0, selected = 0;
            var tiles = new LinkedHashMap<String, Integer>();
            for (int q = 0; q < quads; q++) {
                int start = q * 6, tile = validateQuad(source, start);
                tiles.merge(Integer.toString(tile), 1, Integer::sum);
                if (tile == 14) {
                    if (matches(source.uv, start * 2, abi.fifths)) { kind[q] = 1; fifth++; }
                    else if (matches(source.uv, start * 2, abi.quarters)) { kind[q] = 2; quarter++; }
                    else throw new IllegalStateException("Unknown BLOOM UV layout; surface isolation aborted");
                } else if (tile == 3) foam++; else other++;
                if (keep(mode, kind[q])) selected++;
            }
            float[] positions = new float[selected * 18], uv = new float[selected * 12];
            int[] colors = new int[selected * 6];
            byte[] light = source.light == null ? null : new byte[selected * 2];
            int destination = 0;
            for (int q = 0; q < quads; q++) {
                if (!keep(mode, kind[q])) continue;
                System.arraycopy(source.positions, q * 18, positions, destination * 18, 18);
                System.arraycopy(source.colors, q * 6, colors, destination * 6, 6);
                System.arraycopy(source.uv, q * 12, uv, destination * 12, 12);
                if (light != null) System.arraycopy(source.light, q * 2, light, destination * 2, 2);
                if (mode == Mode.ALL_BLOOM_CENTER_UV && kind[q] != 0)
                    for (int vertex = 0; vertex < 6; vertex++) {
                        uv[destination * 12 + vertex * 2] = abi.centerU;
                        uv[destination * 12 + vertex * 2 + 1] = abi.centerV;
                    }
                destination++;
            }
            Object replacement = abi.packedConstructor.newInstance(positions, colors, uv, light);
            Object result = abi.geometryConstructor.newInstance(solid, translucent, replacement);
            if (abi.phases[0].invoke(result) != solid || abi.phases[1].invoke(result) != translucent
                    || positions == source.positions || colors == source.colors || uv == source.uv
                    || light != null && light == source.light)
                throw new IllegalStateException("Surface probe buffer/phase ownership failure");
            Data modified = abi.read(replacement, true);
            String solidDigest = digest(a), translucentDigest = digest(b), sourceDigest = digest(source), modifiedDigest = digest(modified);
            var audit = new LinkedHashMap<String, Object>();
            audit.put("policy", POLICY); audit.put("mode", mode.name());
            audit.put("classification", "Submitted surface tile14 exact fifth/quarter UV layouts; labels do not prove effect ownership");
            audit.put("sourceSurfaceVertices", source.colors.length); audit.put("submittedSurfaceVertices", colors.length);
            audit.put("sourceSolidVertices", a.colors.length); audit.put("sourceTranslucentVertices", b.colors.length);
            audit.put("fifthQuads", fifth); audit.put("quarterQuads", quarter); audit.put("foamQuads", foam); audit.put("otherMaterialQuads", other);
            audit.put("sourceQuads", quads); audit.put("submittedQuads", selected); audit.put("removedQuads", quads - selected);
            audit.put("materialTileQuads", Map.copyOf(tiles));
            audit.put("sourceSurfaceSha256", sourceDigest); audit.put("submittedSurfaceSha256", modifiedDigest);
            audit.put("sourceGeometrySha256", fullDigest(solidDigest, translucentDigest, sourceDigest));
            audit.put("submittedGeometrySha256", fullDigest(solidDigest, translucentDigest, modifiedDigest));
            audit.put("solidSha256", solidDigest); audit.put("translucentSha256", translucentDigest);
            audit.put("digestMethod", "packed-v1: big-endian lengths/raw float bits/int colors/UV/null-light marker; full=SHA256 of ordered solid,translucent,surface hex digests");
            audit.put("solidAndTranslucentIdentityPreserved", true); audit.put("sourceArraysNeverWritten", true);
            audit.put("originalExtractionCountersPreserved", true); audit.put("shaderLightNullPreserved", (source.light == null) == (light == null));
            return new Result(result, Map.copyOf(audit));
        } catch (IllegalStateException error) { throw error; }
        catch (Exception error) { throw new IllegalStateException("Cannot isolate submitted surface materials", error); }
    }

    private static boolean keep(Mode mode, int kind) {
        return switch (mode) { case ALL, ALL_BLOOM_CENTER_UV -> true; case FIFTH_ONLY -> kind == 1; case QUARTER_ONLY -> kind == 2; };
    }
    private static boolean matches(float[] source, int start, float[][] choices) {
        for (float[] choice : choices) {
            boolean match = true;
            for (int i = 0; i < 12; i++) if (bits(source[start + i]) != bits(choice[i])) { match = false; break; }
            if (match) return true;
        }
        return false;
    }
    private static int validateQuad(Data data, int start) {
        for (int coordinate = 0; coordinate < 3; coordinate++)
            if (bits(data.positions[start * 3 + coordinate]) != bits(data.positions[(start + 3) * 3 + coordinate])
                    || bits(data.positions[(start + 2) * 3 + coordinate]) != bits(data.positions[(start + 4) * 3 + coordinate]))
                throw new IllegalStateException("Surface triangle pairing does not preserve quad corners");
        if (data.colors[start] != data.colors[start + 3] || data.colors[start + 2] != data.colors[start + 4])
            throw new IllegalStateException("Surface triangle pairing has mismatched colors");
        int offset = start * 2;
        float u0 = data.uv[offset], v0 = data.uv[offset + 1], u1 = data.uv[offset + 2], v1 = data.uv[offset + 5];
        if (!(u0 < u1 && v0 < v1)) throw new IllegalStateException("Surface UV rectangle is empty or reversed");
        float[] expected = {u0,v0,u1,v0,u1,v1,u0,v0,u1,v1,u0,v1};
        int tile = tile(u0, v0);
        for (int i = 0; i < 12; i++) if (bits(data.uv[offset + i]) != bits(expected[i]))
            throw new IllegalStateException("Unexpected surface UV triangle layout");
        for (int vertex = 1; vertex < 6; vertex++)
            if (tile(data.uv[offset + vertex * 2], data.uv[offset + vertex * 2 + 1]) != tile)
                throw new IllegalStateException("Surface quad crosses atlas material tiles");
        return tile;
    }
    private static int tile(float u, float v) {
        if (!(u >= 0 && u < 1 && v >= 0 && v < 1)) throw new IllegalStateException("Surface UV outside atlas");
        return (int) (v * 16) * 16 + (int) (u * 16);
    }
    private static int bits(float value) { return Float.floatToRawIntBits(value); }
    private record Data(float[] positions, int[] colors, float[] uv, byte[] light) { }

    private static final class Access {
        final Class<?> geometry, packed;
        final Constructor<?> geometryConstructor, packedConstructor;
        final Method[] phases;
        final Field positions, colors, uv, light;
        final float[][] fifths, quarters;
        final float centerU, centerV;
        final Map<String, Object> identity;
        Access(Class<?> geometry, Class<?> packed, Constructor<?> geometryConstructor, Constructor<?> packedConstructor,
               Method[] phases, Field positions, Field colors, Field uv, Field light, float[][] fifths, float[][] quarters,
               float centerU, float centerV, Map<String, Object> identity) {
            this.geometry = geometry; this.packed = packed; this.geometryConstructor = geometryConstructor; this.packedConstructor = packedConstructor;
            this.phases = phases; this.positions = positions; this.colors = colors; this.uv = uv; this.light = light;
            this.fifths = fifths; this.quarters = quarters; this.centerU = centerU; this.centerV = centerV; this.identity = identity;
        }
        @SuppressWarnings({"rawtypes", "unchecked"})
        static Access create() throws Exception {
            var hashes = new LinkedHashMap<String, String>();
            String[][] pins = {
                    {"dev/overhead/render/SceneGeometry", "4801aeac1de89ef81c02802275b6190b74eaf384296f8fd7fba784041a7d70f6"},
                    {"dev/overhead/render/SceneGeometry$Packed", "7ed2e3807493350649bebd93bd1c8fab3e44e16f2e37ea256918516ca0342f6a"},
                    {"dev/overhead/render/SceneGeometry$Builder", "14bc6f02b134a9ffd40e9809e9d3169ecf3d7a2d8a8fbdac70dc85eaca45d792"},
                    {"dev/overhead/render/MaterialAtlas", "0344abdaf5d4a1333ff1cb97dadf765f8af7d3d4acf482e9c33defc190536eb4"},
                    {"dev/overhead/environment/BioluminescentSwarm", "f7eadfdafdc1c0ebc6e109115c11d80f71177e0bfbf102fb8719da8edc1abd78"}};
            for (String[] pin : pins) {
                try (var input = SurfaceMaterialProbe.class.getClassLoader().getResourceAsStream(pin[0] + ".class")) {
                    if (input == null || !sha(input.readAllBytes()).equals(pin[1])) throw new IllegalStateException("Unknown surface probe class: " + pin[0]);
                }
                hashes.put(pin[0], pin[1]);
            }
            Class<?> geometry = Class.forName("dev.overhead.render.SceneGeometry"), packed = Class.forName("dev.overhead.render.SceneGeometry$Packed");
            Constructor<?> gc = geometry.getDeclaredConstructor(packed, packed, packed), pc = packed.getDeclaredConstructor(float[].class, int[].class, float[].class, byte[].class);
            gc.setAccessible(true); pc.setAccessible(true);
            Method[] phases = {geometry.getDeclaredMethod("solid"), geometry.getDeclaredMethod("translucent"), geometry.getDeclaredMethod("surface")};
            for (Method phase : phases) { if (phase.getReturnType() != packed) throw new IllegalStateException("Unknown surface phase ABI"); phase.setAccessible(true); }
            Field positions = field(packed,"positions",float[].class), colors = field(packed,"colors",int[].class), uv = field(packed,"uv",float[].class), light = field(packed,"shaderLight",byte[].class);
            Class<?> atlas = Class.forName("dev.overhead.render.MaterialAtlas"), material = Class.forName("dev.overhead.render.AmbientQuad$Material");
            Object bloom = Enum.valueOf((Class<? extends Enum>) material, "BLOOM");
            if ((int) material.getMethod("firstTile").invoke(bloom) != 14 || (int) material.getMethod("frames").invoke(bloom) != 1)
                throw new IllegalStateException("Unknown BLOOM material ABI");
            for (String name : new String[]{"SIZE","TILE","COLUMNS"}) {
                Field constant = atlas.getDeclaredField(name); constant.setAccessible(true);
                int expected = name.equals("SIZE") ? 1024 : name.equals("TILE") ? 64 : 16;
                if (constant.getInt(null) != expected) throw new IllegalStateException("Unknown material atlas dimensions");
            }
            Method u = atlas.getDeclaredMethod("u", material, int.class, float.class), v = atlas.getDeclaredMethod("v", material, int.class, float.class);
            u.setAccessible(true); v.setAccessible(true);
            float[][] fifths = grid(u,v,bloom,5,new float[]{0,.2f,.4f,.6f,.8f,1});
            float[][] quarters = grid(u,v,bloom,4,new float[]{0,.3f,.7f,1});
            float centerU = (float) u.invoke(null,bloom,0,.5f), centerV = (float) v.invoke(null,bloom,0,.5f);
            return new Access(geometry,packed,gc,pc,phases,positions,colors,uv,light,fifths,quarters,centerU,centerV,
                    Map.of("policy",POLICY,"productionJarSha256",JAR_SHA,"classSha256",Map.copyOf(hashes),"verifiedComplete",true,"readsOrWritesWorldState",false));
        }
        private static Field field(Class<?> owner, String name, Class<?> type) throws Exception {
            Field field = owner.getDeclaredField(name);
            if (field.getType() != type) throw new IllegalStateException("Unknown packed field ABI");
            field.setAccessible(true); return field;
        }
        private static float[][] grid(Method u, Method v, Object material, int segments, float[] edges) throws Exception {
            float[][] result = new float[segments * (edges.length - 1)][];
            for (int x = 0; x < segments; x++) for (int y = 0; y + 1 < edges.length; y++) {
                float u0 = (float) u.invoke(null,material,0,x/(float)segments), u1 = (float) u.invoke(null,material,0,(x+1)/(float)segments);
                float v0 = (float) v.invoke(null,material,0,edges[y]), v1 = (float) v.invoke(null,material,0,edges[y+1]);
                result[x*(edges.length-1)+y] = new float[]{u0,v0,u1,v0,u1,v1,u0,v0,u1,v1,u0,v1};
            }
            return result;
        }
        Data read(Object object, boolean surface) throws Exception {
            if (object == null || object.getClass() != packed) throw new IllegalStateException("Unexpected Packed class");
            float[] p = (float[]) positions.get(object), u = (float[]) uv.get(object); int[] c = (int[]) colors.get(object); byte[] l = (byte[]) light.get(object);
            if (p == null || u == null || c == null || c.length > 65_520 || c.length % (surface ? 6 : 3) != 0
                    || p.length != c.length * 3 || u.length != c.length * 2 || l != null && l.length != c.length / 3)
                throw new IllegalStateException("Malformed Packed lengths or incomplete surface quad");
            for (float value : p) if (!Float.isFinite(value)) throw new IllegalStateException("Nonfinite Packed position");
            for (float value : u) if (!Float.isFinite(value)) throw new IllegalStateException("Nonfinite Packed UV");
            return new Data(p,c,u,l);
        }
    }

    private static String digest(Data data) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        ByteBuffer block = ByteBuffer.allocate(4096);
        put(digest,block,data.positions.length); for (float f : data.positions) put(digest,block,bits(f));
        put(digest,block,data.colors.length); for (int color : data.colors) put(digest,block,color);
        put(digest,block,data.uv.length); for (float f : data.uv) put(digest,block,bits(f));
        put(digest,block,data.light == null ? -1 : data.light.length);
        digest.update(block.array(),0,block.position());
        if (data.light != null) digest.update(data.light);
        return HexFormat.of().formatHex(digest.digest());
    }
    private static void put(MessageDigest digest, ByteBuffer block, int value) {
        if (block.remaining() < 4) { digest.update(block.array(),0,block.position()); block.clear(); }
        block.putInt(value);
    }
    private static String fullDigest(String solid, String translucent, String surface) throws Exception {
        return sha((solid + translucent + surface).getBytes(StandardCharsets.US_ASCII));
    }
    private static String sha(byte[] bytes) throws Exception { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)); }
}
