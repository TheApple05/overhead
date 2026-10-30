package dev.overhead.qa;

import dev.overhead.render.AmbientQuad;
import dev.overhead.scene.Vec3d;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** QA-only prefix observation. It never requests the compatibility object view of compact faces. */
public final class BenchmarkLogicalFaces {
    public static final String POLICY = "logical-ocean-prefix-no-compatibility-expansion-v1";
    public static final String PROPERTY = "overhead.qa.logicalPrefixObservation";
    private static final String COMPACT = "dev.overhead.render.AmbientFaceList";
    private static final String COLUMN = "dev.overhead.render.PlanktonColumn";
    private static boolean discovered;
    private static Access runtimeAccess;
    private BenchmarkLogicalFaces() { }

    /** All optional linkage/ABI work happens before reset, warmup and measurement. */
    static synchronized Session prepare() {
        if (!discovered) { runtimeAccess = discover(BenchmarkLogicalFaces.class.getClassLoader()); discovered = true; }
        return new Session(runtimeAccess);
    }

    static Access discover(ClassLoader loader) {
        Class<?> list;
        try { list = Class.forName(COMPACT, false, loader); }
        catch (ClassNotFoundException absent) { return null; }
        try { return new ReflectiveAccess(list, loader); }
        catch (ReflectiveOperationException | LinkageError error) {
            throw new IllegalStateException("Unsupported compact logical-face ABI", error);
        }
    }

    /** Typed scalar seam also permits pure regression tests without linking compact production classes. */
    interface Access {
        boolean supports(List<AmbientQuad> faces);
        Object cursor(List<AmbientQuad> faces);
        void select(Object cursor, int index);
        AmbientQuad quad(Object cursor);
        Object column(Object cursor);
        int sprite(Object cursor);
        double coordinate(Object column, int face, int corner, int axis);
        int color(Object column, int face);
        AmbientQuad.Material material(int face);
        long[] counters();
        Map<String, Object> abi();
    }

    static final class Session {
        private final Access access;
        private final long thread = Thread.currentThread().threadId();
        private long checks, faces, rawComparisons, sharedColumns, scalarComparisons, failures;
        private Counter beforeReset, afterWarmup, routeEnd;
        Session(Access access) { this.access = access; }
        void beforeReset() {
            owner(); require(beforeReset == null && afterWarmup == null && routeEnd == null, "Duplicate logical observer reset");
            beforeReset = counter();
        }
        void afterWarmup() {
            owner(); require(beforeReset != null && afterWarmup == null && routeEnd == null, "Logical observer warmup order changed");
            afterWarmup = counter(); Counter.delta(beforeReset, afterWarmup);
        }
        void finish() {
            owner(); require(afterWarmup != null && routeEnd == null, "Logical observer finish order changed");
            routeEnd = counter(); Counter.delta(afterWarmup, routeEnd);
        }
        boolean prefixEquals(List<AmbientQuad> whole, List<AmbientQuad> prefix) {
            owner(); require(afterWarmup != null && routeEnd == null, "Logical prefix check outside its measured route");
            Objects.requireNonNull(whole); Objects.requireNonNull(prefix); checks++;
            if (whole.size() < prefix.size()) { failures++; return false; }
            Reader left = new Reader(whole, access), right = new Reader(prefix, access);
            for (int index = 0; index < prefix.size(); index++) {
                left.select(index); right.select(index); faces++;
                boolean equal;
                if (left.column == null && right.column == null) {
                    rawComparisons++; equal = Objects.equals(left.quad, right.quad);
                } else if (left.column != null && left.column == right.column && left.sprite == right.sprite) {
                    sharedColumns++; equal = true; // The same immutable scalar face at the same source index.
                } else {
                    scalarComparisons++; equal = equalScalar(left, right);
                }
                if (!equal) { failures++; return false; }
            }
            return true;
        }
        Map<String, Object> report() {
            require(routeEnd != null, "Logical observer has not finished");
            var result = new LinkedHashMap<String, Object>();
            result.put("policy", POLICY); result.put("completePrefixSemantics", true);
            result.put("checks", checks); result.put("comparedFaces", faces); result.put("rawComparisons", rawComparisons);
            result.put("sharedImmutableColumnComparisons", sharedColumns); result.put("scalarComparisons", scalarComparisons);
            result.put("failedChecks", failures); result.put("additionalWorldQueries", 0);
            result.put("compactAbi", access == null ? Map.of("available", false, "reason", "selected-production-has-no-compact-list-class") : access.abi());
            result.put("compatibilityCounters", Map.of("beforeReset", beforeReset.report(), "afterWarmup", afterWarmup.report(),
                    "routeEnd", routeEnd.report(), "warmupDelta", Counter.delta(beforeReset, afterWarmup).report(),
                    "routeDelta", Counter.delta(afterWarmup, routeEnd).report()));
            result.put("scope", "QA descriptor/scalar comparison at END_CLIENT_TICK after production simulation. No production work is relocated. Inclusive production simulation/publication spans remain unchanged. Cumulative counters observe compatibility expansion anywhere, not just this helper; absent counters are not measured zeros. QA cursor/counter observation remains in process/JFR workload.");
            return Map.copyOf(result);
        }
        private Counter counter() { return access == null ? Counter.ABSENT : Counter.observed(access.counters()); }
        private void owner() { require(Thread.currentThread().threadId() == thread, "Logical observer client thread changed"); }
    }

    private static final class Reader {
        final List<AmbientQuad> faces;
        final Access access;
        final Object cursor;
        AmbientQuad quad;
        Object column;
        int sprite;
        Reader(List<AmbientQuad> faces, Access access) {
            this.faces = faces; this.access = access;
            cursor = access != null && access.supports(faces) ? access.cursor(faces) : null;
            require(cursor != null || !faces.getClass().getName().startsWith(COMPACT), "Compact list cannot fall back to compatibility get");
        }
        void select(int index) {
            if (cursor == null) { quad = faces.get(index); column = null; sprite = -1; return; }
            access.select(cursor, index); quad = access.quad(cursor); column = access.column(cursor); sprite = access.sprite(cursor);
            require(column == null ? sprite == -1 : quad == null && sprite >= 0 && sprite < 5, "Invalid logical face descriptor");
        }
        double coordinate(int corner, int axis) {
            if (column != null) return access.coordinate(column, sprite, corner, axis);
            Vec3d point = switch (corner) { case 0 -> quad.a(); case 1 -> quad.b(); case 2 -> quad.c(); case 3 -> quad.d(); default -> throw new IndexOutOfBoundsException(); };
            return switch (axis) { case 0 -> point.x(); case 1 -> point.y(); case 2 -> point.z(); default -> throw new IndexOutOfBoundsException(); };
        }
        int color() { return column == null ? quad.argb() : access.color(column, sprite); }
        AmbientQuad.Material material() { return column == null ? quad.material() : access.material(sprite); }
    }

    private static boolean equalScalar(Reader a, Reader b) {
        if (a.column == null && a.quad == null || b.column == null && b.quad == null) return false;
        // A compact sprite has exactly the historical default flags/metadata. Explicit vertex
        // colors, UVs or previous poses must not be silently equated with those defaults.
        if (a.column == null && !compactMetadata(a.quad) || b.column == null && !compactMetadata(b.quad)) return false;
        if (a.color() != b.color() || a.material() != b.material()) return false;
        for (int corner = 0; corner < 4; corner++) for (int axis = 0; axis < 3; axis++)
            if (Double.doubleToLongBits(a.coordinate(corner, axis)) != Double.doubleToLongBits(b.coordinate(corner, axis))) return false;
        return true;
    }
    private static boolean compactMetadata(AmbientQuad quad) {
        return quad.emissive() && !quad.afterTerrain() && quad.previous() == null && quad.vertexColors() == null
                && quad.frame() == 0 && quad.uvRect() == null && quad.a() != null && quad.b() != null && quad.c() != null && quad.d() != null;
    }

    private record Counter(boolean available, long faces, long cornerVectors, long cacheArrays, long cacheReferenceSlots) {
        static final Counter ABSENT = new Counter(false, 0, 0, 0, 0);
        static Counter observed(long[] values) {
            require(values != null && values.length == 4 && values[0] >= 0 && values[1] >= 0 && values[2] >= 0 && values[3] >= 0
                    && values[0] <= Long.MAX_VALUE / 4 && values[1] == values[0] * 4, "Invalid cumulative compatibility counters");
            return new Counter(true, values[0], values[1], values[2], values[3]);
        }
        static Counter delta(Counter before, Counter after) {
            require(before.available == after.available, "Compatibility counter availability changed");
            if (!before.available) return ABSENT;
            require(after.faces >= before.faces && after.cornerVectors >= before.cornerVectors && after.cacheArrays >= before.cacheArrays
                    && after.cacheReferenceSlots >= before.cacheReferenceSlots, "Cumulative compatibility counters decreased");
            return new Counter(true, after.faces-before.faces, after.cornerVectors-before.cornerVectors,
                    after.cacheArrays-before.cacheArrays, after.cacheReferenceSlots-before.cacheReferenceSlots);
        }
        Map<String, Object> report() {
            return available ? Map.of("available", true, "faces", faces, "cornerVectors", cornerVectors,
                    "cacheArrays", cacheArrays, "cacheReferenceSlots", cacheReferenceSlots) : Map.of("available", false);
        }
    }

    private static final class ReflectiveAccess implements Access {
        final Class<?> list, column;
        final MethodHandle create, select, quad, getColumn, sprite, coordinate, color, material, counters;
        final MethodHandle[] counterValues = new MethodHandle[4];
        ReflectiveAccess(Class<?> list, ClassLoader loader) throws ReflectiveOperationException {
            this.list = list; column = Class.forName(COLUMN, false, loader);
            Class<?> cursor = Class.forName(COMPACT + "$Cursor", false, loader);
            Class<?> work = Class.forName(COMPACT + "$CompatibilityWork", false, loader);
            require(List.class.isAssignableFrom(list) && Modifier.isFinal(list.getModifiers()) && Modifier.isFinal(column.getModifiers())
                    && work.isRecord() && column.getField("FACES").getInt(null) == 5, "Unexpected compact type inventory");
            create = handle(list, "cursor", true, cursor, List.class).asType(MethodType.methodType(Object.class, List.class));
            select = handle(cursor, "select", false, void.class, int.class).asType(MethodType.methodType(void.class, Object.class, int.class));
            quad = handle(cursor, "quad", false, AmbientQuad.class).asType(MethodType.methodType(AmbientQuad.class, Object.class));
            getColumn = handle(cursor, "column", false, column).asType(MethodType.methodType(Object.class, Object.class));
            sprite = handle(cursor, "sprite", false, int.class).asType(MethodType.methodType(int.class, Object.class));
            coordinate = handle(column, "coordinate", false, double.class, int.class, int.class, int.class)
                    .asType(MethodType.methodType(double.class, Object.class, int.class, int.class, int.class));
            color = handle(column, "color", false, int.class, int.class).asType(MethodType.methodType(int.class, Object.class, int.class));
            material = handle(column, "material", true, AmbientQuad.Material.class, int.class);
            counters = handle(list, "compatibilityWork", true, work).asType(MethodType.methodType(Object.class));
            String[] names = {"faces", "cornerVectors", "cacheArrays", "cacheReferenceSlots"};
            for (int index=0; index<names.length; index++) counterValues[index]=handle(work,names[index],false,long.class)
                    .asType(MethodType.methodType(long.class,Object.class));
            Counter.observed(counters());
        }
        private static MethodHandle handle(Class<?> owner, String name, boolean isStatic, Class<?> result, Class<?>... parameters)
                throws ReflectiveOperationException {
            Method method = owner.getMethod(name, parameters);
            require(method.getReturnType() == result && Modifier.isStatic(method.getModifiers()) == isStatic,
                    "Unexpected compact method signature: " + name);
            return MethodHandles.publicLookup().unreflect(method);
        }
        @Override public boolean supports(List<AmbientQuad> faces) { return list.isInstance(faces); }
        @Override public Object cursor(List<AmbientQuad> faces) { try { return (Object)create.invokeExact((List)faces); } catch(Throwable e){throw failure(e);} }
        @Override public void select(Object value,int index) { try {select.invokeExact(value,index);}catch(Throwable e){throw failure(e);} }
        @Override public AmbientQuad quad(Object value) { try{return (AmbientQuad)quad.invokeExact(value);}catch(Throwable e){throw failure(e);} }
        @Override public Object column(Object value) { try{return (Object)getColumn.invokeExact(value);}catch(Throwable e){throw failure(e);} }
        @Override public int sprite(Object value) { try{return (int)sprite.invokeExact(value);}catch(Throwable e){throw failure(e);} }
        @Override public double coordinate(Object value,int face,int corner,int axis) { try{return (double)coordinate.invokeExact(value,face,corner,axis);}catch(Throwable e){throw failure(e);} }
        @Override public int color(Object value,int face) { try{return (int)color.invokeExact(value,face);}catch(Throwable e){throw failure(e);} }
        @Override public AmbientQuad.Material material(int face) { try{return (AmbientQuad.Material)material.invokeExact(face);}catch(Throwable e){throw failure(e);} }
        @Override public long[] counters() {
            try { Object value=(Object)counters.invokeExact();long[] result=new long[4];
                for(int index=0;index<result.length;index++)result[index]=(long)counterValues[index].invokeExact(value);return result;
            }catch(Throwable e){throw failure(e);}
        }
        @Override public Map<String,Object> abi() { return Map.of("available",true,"listType",list.getName(),"columnType",column.getName(),
                "completeScalarCursorAndCounters",true,"initialization","before-reset-warmup-and-measurement"); }
        private static IllegalStateException failure(Throwable error) { return new IllegalStateException("Compact logical-face observation failed",error); }
    }
    private static void require(boolean value,String message) { if(!value)throw new IllegalStateException(message); }
}
