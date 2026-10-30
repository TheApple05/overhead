package dev.overhead.render;

import dev.overhead.scene.Vec3d;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.world.phys.AABB;

import java.util.AbstractList;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collections;
import java.util.List;
import java.util.RandomAccess;

/** Immutable CPU geometry publication. It owns no world access, depth state or GPU resources. */
public final class AmbientSceneSnapshot {
    public static final int SOURCE_QUAD_LIMIT = 8_192;
    public static final int CLOUD_GROUP_SIZE = 64;

    /** Producer-local face range. Only complete animals require atomic admission. */
    public record Range(int firstQuad, int quadCount, boolean wholeAnimal, ShaderMaterialRoles.Layout shaderRoles) {
        public Range { shaderRoles=ShaderMaterialRoles.orLegacy(shaderRoles,quadCount); }
        public Range(int firstQuad,int quadCount,boolean wholeAnimal) {
            this(firstQuad,quadCount,wholeAnimal,ShaderMaterialRoles.Layout.LEGACY);
        }
    }
    public record MeshGroup(int firstQuad, int quadCount, boolean wholeAnimal, AABB sweptBounds,
                            ShaderMaterialRoles.Layout shaderRoles) {
        public MeshGroup { shaderRoles=ShaderMaterialRoles.orLegacy(shaderRoles,quadCount); }
        public MeshGroup(int firstQuad,int quadCount,boolean wholeAnimal,AABB sweptBounds) {
            this(firstQuad,quadCount,wholeAnimal,sweptBounds,ShaderMaterialRoles.Layout.LEGACY);
        }
    }
    public record PublicationWork(long boundsEndpointVisits, int cloudBatchesBuilt) {
        public static final PublicationWork NONE = new PublicationWork(0, 0);
    }
    public record FrameCounters(long generation, int sourcePrefixFaces, int groupsTested, int groupsRejected,
                                int facesRejectedByGroups, int unknownBoundsGroups, int invalidMetadataBatches,
                                int animalsRejectedBySourceCap, int animalsRejectedByOutputBudget,
                                int facesDeliveredToInterpolation, int interpolatedVertices, boolean staleWorld) {
        public static final FrameCounters EMPTY = new FrameCounters(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, false);
    }

    /** Faces and their derived bounds always belong to this same immutable batch. */
    public static final class Batch {
        private final List<AmbientQuad> faces;
        private final List<MeshGroup> groups;
        private final long boundsEndpointVisits;
        private final boolean invalidMetadata;

        private Batch(List<AmbientQuad> faces, List<MeshGroup> groups, long visits, boolean invalidMetadata) {
            this.faces = faces; this.groups = groups; boundsEndpointVisits = visits; this.invalidMetadata = invalidMetadata;
        }
        public List<AmbientQuad> faces() { return faces; }
        public List<MeshGroup> groups() { return groups; }
        public long boundsEndpointVisits() { return boundsEndpointVisits; }
        public boolean invalidMetadata() { return invalidMetadata; }

        public static Batch raw(List<AmbientQuad> source) {
            return new Batch(immutableFaces(source), List.of(), 0, false);
        }

        /** Missing/overlapping/out-of-range metadata leaves the entire batch on its raw path. */
        public static Batch boundedPrefix(List<AmbientQuad> source, int prefixFaces, List<Range> ranges) {
            List<AmbientQuad> faces = immutableFaces(source);
            if (prefixFaces < 0 || prefixFaces > faces.size() || ranges == null)
                return new Batch(faces, List.of(), 0, true);
            int end = 0;
            for (Range range : ranges) {
                if (range == null || range.firstQuad < end || range.quadCount <= 0
                        || range.firstQuad < 0 || (long) range.firstQuad + range.quadCount > prefixFaces)
                    return new Batch(faces, List.of(), 0, true);
                end = range.firstQuad + range.quadCount;
            }
            List<MeshGroup> groups = new ArrayList<>(ranges.size());
            AmbientFaceList.Cursor cursor = AmbientFaceList.cursor(faces);
            long visits = 0;
            for (Range range : ranges) {
                BoundResult result = bounds(cursor, range.firstQuad, range.quadCount);
                visits += result.visits;
                groups.add(new MeshGroup(range.firstQuad, range.quadCount, range.wholeAnimal, result.box, range.shaderRoles));
            }
            return new Batch(faces, List.copyOf(groups), visits, false);
        }

        private static Batch clouds(List<AmbientQuad> source) {
            List<AmbientQuad> faces = immutableFaces(source);
            List<Range> ranges = new ArrayList<>((faces.size() + CLOUD_GROUP_SIZE - 1) / CLOUD_GROUP_SIZE);
            for (int first = 0; first < faces.size(); first += CLOUD_GROUP_SIZE)
                ranges.add(new Range(first, Math.min(CLOUD_GROUP_SIZE, faces.size() - first), false));
            return boundedPrefix(faces, faces.size(), ranges);
        }
    }

    /** Tick-owned cache: immutable CloudLayers publications are keyed only by exact list identity. */
    public static final class CloudCache {
        private List<AmbientQuad> source;
        private Batch batch;
        private long builds;
        public Batch get(List<AmbientQuad> publishedClouds) {
            if (batch == null || source != publishedClouds) {
                batch = Batch.clouds(publishedClouds); source = publishedClouds; builds++;
            }
            return batch;
        }
        public long builds() { return builds; }
        public void clear() { source = null; batch = null; builds = 0; }
    }

    private record PlacedBatch(int firstQuad, Batch batch) { }
    private final long generation;
    private final Object worldIdentity;
    private final List<AmbientQuad> rawFaces;
    private final List<PlacedBatch> batches;
    private final PublicationWork publicationWork;

    private AmbientSceneSnapshot(long generation, Object worldIdentity, List<AmbientQuad> faces,
                                 List<PlacedBatch> batches, PublicationWork work) {
        this.generation = generation; this.worldIdentity = worldIdentity;
        rawFaces = faces; this.batches = batches; publicationWork = work;
    }
    public static AmbientSceneSnapshot empty(long generation) {
        return new AmbientSceneSnapshot(generation, null, List.of(), List.of(), PublicationWork.NONE);
    }
    public static AmbientSceneSnapshot compose(long generation, Object worldIdentity, List<Batch> ordered,
                                                PublicationWork work) {
        int total = 0;
        for (Batch batch : ordered) if (batch != null) total = Math.addExact(total, batch.faces.size());
        List<List<AmbientQuad>> faces = new ArrayList<>(ordered.size());
        List<PlacedBatch> placed = new ArrayList<>(ordered.size());
        int first = 0;
        for (Batch batch : ordered) {
            if (batch == null) continue;
            placed.add(new PlacedBatch(first, batch));
            faces.add(batch.faces); first += batch.faces.size();
        }
        return new AmbientSceneSnapshot(generation, worldIdentity, AmbientFaceList.concatenate(faces), List.copyOf(placed),
                work == null ? PublicationWork.NONE : work);
    }
    public long generation() { return generation; }
    /** Preserves the historical published list, including source faces beyond the render prefix. */
    public List<AmbientQuad> rawFaces() { return rawFaces; }
    public PublicationWork publicationWork() { return publicationWork; }
    boolean matchesWorld(Object currentWorld) { return currentWorld != null && worldIdentity == currentWorld; }

    private static List<AmbientQuad> immutableFaces(List<AmbientQuad> source) {
        return AmbientFaceList.immutable(source);
    }

    private record BoundResult(AABB box, long visits) { }
    private static BoundResult bounds(AmbientFaceList.Cursor cursor, int first, int count) {
        double minX = Double.POSITIVE_INFINITY, minY = minX, minZ = minX;
        double maxX = Double.NEGATIVE_INFINITY, maxY = maxX, maxZ = maxX;
        long visits = 0;
        for (int i = first; i < first + count; i++) {
            cursor.select(i);
            PlanktonColumn column = cursor.column();
            if (column != null) {
                int face = cursor.sprite();
                for (int corner = 0; corner < 4; corner++) {
                    visits++;
                    double x = column.coordinate(face, corner, 0), y = column.coordinate(face, corner, 1), z = column.coordinate(face, corner, 2);
                    if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) return new BoundResult(null, visits);
                    minX = Math.min(minX, x); minY = Math.min(minY, y); minZ = Math.min(minZ, z);
                    maxX = Math.max(maxX, x); maxY = Math.max(maxY, y); maxZ = Math.max(maxZ, z);
                }
                continue;
            }
            AmbientQuad q = cursor.quad();
            if (q == null) return new BoundResult(null, visits);
            AmbientQuad.Previous previous = q.previous();
            for (int corner = 0; corner < (previous == null ? 4 : 8); corner++) {
                Vec3d point = switch (corner) {
                    case 0 -> q.a(); case 1 -> q.b(); case 2 -> q.c(); case 3 -> q.d();
                    case 4 -> previous.a(); case 5 -> previous.b(); case 6 -> previous.c(); default -> previous.d();
                };
                visits++;
                if (point == null || !point.isFinite()) return new BoundResult(null, visits);
                if (corner >= 4) {
                    Vec3d current = switch (corner) { case 4 -> q.a(); case 5 -> q.b(); case 6 -> q.c(); default -> q.d(); };
                    if (!Double.isFinite(current.x() - point.x()) || !Double.isFinite(current.y() - point.y())
                            || !Double.isFinite(current.z() - point.z())) return new BoundResult(null, visits);
                }
                minX = Math.min(minX, point.x()); minY = Math.min(minY, point.y()); minZ = Math.min(minZ, point.z());
                maxX = Math.max(maxX, point.x()); maxY = Math.max(maxY, point.y()); maxZ = Math.max(maxZ, point.z());
            }
        }
        double magnitude = Math.max(Math.max(Math.max(Math.abs(minX), Math.abs(maxX)),
                Math.max(Math.abs(minY), Math.abs(maxY))), Math.max(Math.abs(minZ), Math.abs(maxZ)));
        // fl(a + fl(fl(b-a)*t)), 0<=t<=1: each rounding contributes at most one
        // ulp at endpoint magnitude (two for the bounded difference); four ulps
        // conservatively cover cancellation, including 30-million -> .1 endpoints.
        double padding = Math.ulp(magnitude) * 4;
        minX -= padding; minY -= padding; minZ -= padding;
        maxX += padding; maxY += padding; maxZ += padding;
        if (!Double.isFinite(minX) || !Double.isFinite(minY) || !Double.isFinite(minZ)
                || !Double.isFinite(maxX) || !Double.isFinite(maxY) || !Double.isFinite(maxZ)) return new BoundResult(null, visits);
        return new BoundResult(new AABB(minX, minY, minZ, maxX, maxY, maxZ), visits);
    }

    /** Lightweight immutable marker; preparation happens inside the profiled legacy extract call. */
    static final class FaceView extends AbstractList<AmbientQuad> implements RandomAccess {
        final AmbientSceneSnapshot snapshot;
        final Object currentWorld;
        final RenderRangePolicy rangePolicy;
        final boolean retainShaderRoles;
        private final List<AmbientQuad> faces;
        FrameCounters counters = FrameCounters.EMPTY;
        FaceView(AmbientSceneSnapshot snapshot, Object currentWorld) {
            this(snapshot, currentWorld, RenderRangePolicy.UNRESTRICTED);
        }
        FaceView(AmbientSceneSnapshot snapshot, Object currentWorld, RenderRangePolicy rangePolicy) {
            this(snapshot,currentWorld,rangePolicy,false);
        }
        FaceView(AmbientSceneSnapshot snapshot,Object currentWorld,RenderRangePolicy rangePolicy,boolean retainShaderRoles) {
            this.snapshot = snapshot; this.currentWorld = currentWorld;
            this.rangePolicy = rangePolicy; this.retainShaderRoles=retainShaderRoles; faces = snapshot.rawFaces;
        }
        FaceView(List<AmbientQuad> faces, RenderRangePolicy rangePolicy) {
            snapshot = null; currentWorld = null; this.faces = faces; this.rangePolicy = rangePolicy; retainShaderRoles=false;
        }
        @Override public AmbientQuad get(int index) {
            if (index < 0 || index >= size()) throw new IndexOutOfBoundsException(index);
            return faces.get(index);
        }
        @Override public int size() { return Math.min(faces.size(), SOURCE_QUAD_LIMIT); }
        Prepared prepare(Frustum frustum, Vec3d camera) {
            Trace trace = new Trace(snapshot == null ? 0 : snapshot.generation, size());
            return snapshot == null ? new Prepared(faces, new BitSet(), List.of(), trace)
                    : snapshot.prepare(currentWorld, frustum, camera, rangePolicy, trace, retainShaderRoles);
        }
    }

    private Prepared prepare(Object currentWorld, Frustum frustum, Vec3d camera, RenderRangePolicy rangePolicy, Trace trace,
                             boolean retainShaderRoles) {
        if (!matchesWorld(currentWorld)) {
            trace.staleWorld = true;
            return new Prepared(List.of(), new BitSet(), List.of(), trace);
        }
        int limit = trace.sourcePrefixFaces;
        BitSet rejected = new BitSet(limit);
        List<Range> animals = new ArrayList<>();
        for (PlacedBatch placed : batches) {
            Batch batch = placed.batch;
            if (batch.invalidMetadata) { trace.invalidMetadataBatches++; continue; }
            for (MeshGroup group : batch.groups) {
                int first = placed.firstQuad + group.firstQuad, end = first + group.quadCount;
                if (first >= limit) break;
                if (group.wholeAnimal && end > limit) {
                    rejected.set(first, limit); trace.animalsRejectedBySourceCap++; continue;
                }
                if (group.wholeAnimal) animals.add(new Range(first, group.quadCount, true, group.shaderRoles));
                if (group.sweptBounds == null) trace.unknownBoundsGroups++;
                // An animal is admitted as a whole. Unknown bounds cannot prove it nearby;
                // unrestricted extraction retains the historical per-face fallback.
                boolean testRange = group.wholeAnimal && rangePolicy.nearbyOnly();
                boolean testFrustum = group.sweptBounds != null && frustum != null;
                if (testRange || testFrustum) trace.groupsTested++;
                boolean outsideRange = testRange && !rangePolicy.allows(group.sweptBounds, camera);
                boolean outsideFrustum = testFrustum && !frustum.isVisible(group.sweptBounds);
                if (outsideRange || outsideFrustum) {
                    rejected.set(first, Math.min(limit, end)); trace.groupsRejected++;
                    trace.facesRejectedByGroups += Math.min(limit, end) - first;
                }
            }
        }
        return new Prepared(rawFaces, rejected, List.copyOf(animals), trace,
                retainShaderRoles ? batches : List.of());
    }

    /** Extraction-local cursor/counters. Published faces, bounds and masks are never mutated. */
    static final class Prepared {
        private final List<AmbientQuad> faces;
        private final BitSet rejected;
        private final List<Range> animals;
        private final List<PlacedBatch> roleBatches;
        private final AmbientFaceList.Cursor cursor;
        final Trace trace;
        private int animalCursor;
        private int roleBatchCursor,roleGroupCursor,previousRoleIndex=-1;
        Prepared(List<AmbientQuad> faces, BitSet rejected, List<Range> animals, Trace trace) {
            this(faces,rejected,animals,trace,List.of());
        }
        private Prepared(List<AmbientQuad> faces,BitSet rejected,List<Range> animals,Trace trace,List<PlacedBatch> roleBatches) {
            this.faces = faces; this.rejected = rejected; this.animals = animals; this.trace = trace;
            this.roleBatches=roleBatches;
            cursor=AmbientFaceList.cursor(faces);
        }
        int size() { return Math.min(faces.size(),trace.sourcePrefixFaces); }
        AmbientQuad face(int index) {
            if(index<0 || index>=size())throw new IndexOutOfBoundsException(index);
            return rejected.get(index) ? null : faces.get(index);
        }
        boolean select(int index) {
            if(index<0 || index>=size())throw new IndexOutOfBoundsException(index);
            if(rejected.get(index))return false;
            cursor.select(index);return true;
        }
        AmbientQuad selectedFace() { return cursor.quad(); }
        PlanktonColumn selectedColumn() { return cursor.column(); }
        int selectedSprite() { return cursor.sprite(); }
        /** Walk existing immutable groups by original source index; rejected faces never shift roles. */
        ShaderMaterialRoles.Role roleAt(int index) {
            if(index<0 || index>=size() || rejected.get(index))return ShaderMaterialRoles.Role.LEGACY;
            if(index<previousRoleIndex) {roleBatchCursor=0;roleGroupCursor=0;}
            previousRoleIndex=index;
            while(roleBatchCursor<roleBatches.size()) {
                PlacedBatch placed=roleBatches.get(roleBatchCursor);
                if(index>=placed.firstQuad+placed.batch.faces.size()) {roleBatchCursor++;roleGroupCursor=0;continue;}
                if(index<placed.firstQuad || placed.batch.invalidMetadata)return ShaderMaterialRoles.Role.LEGACY;
                int local=index-placed.firstQuad;
                List<MeshGroup> groups=placed.batch.groups;
                while(roleGroupCursor<groups.size()) {
                    MeshGroup group=groups.get(roleGroupCursor);
                    if(local>=group.firstQuad+group.quadCount) {roleGroupCursor++;continue;}
                    return local<group.firstQuad ? ShaderMaterialRoles.Role.LEGACY : group.shaderRoles.roleAt(local-group.firstQuad);
                }
                return ShaderMaterialRoles.Role.LEGACY;
            }
            return ShaderMaterialRoles.Role.LEGACY;
        }
        int skipAnimal(int index, int remainingQuads) {
            while (animalCursor < animals.size()
                    && animals.get(animalCursor).firstQuad + animals.get(animalCursor).quadCount <= index) animalCursor++;
            if (animalCursor < animals.size()) {
                Range animal = animals.get(animalCursor);
                if (animal.firstQuad == index && !rejected.get(index) && animal.quadCount > remainingQuads) {
                    trace.animalsRejectedByOutputBudget++;
                    return index + animal.quadCount;
                }
            }
            return index;
        }
        void delivering(AmbientQuad q) {
            trace.facesDeliveredToInterpolation++;
            if (q.previous() != null) trace.interpolatedVertices += 4;
        }
        void deliveringCompact() { trace.facesDeliveredToInterpolation++; }
    }

    static final class Trace {
        final long generation;
        final int sourcePrefixFaces;
        int groupsTested, groupsRejected, facesRejectedByGroups, unknownBoundsGroups, invalidMetadataBatches,
                animalsRejectedBySourceCap, animalsRejectedByOutputBudget, facesDeliveredToInterpolation, interpolatedVertices;
        boolean staleWorld;
        Trace(long generation, int sourcePrefixFaces) { this.generation = generation; this.sourcePrefixFaces = sourcePrefixFaces; }
        FrameCounters finish() {
            return new FrameCounters(generation, sourcePrefixFaces, groupsTested, groupsRejected, facesRejectedByGroups,
                    unknownBoundsGroups, invalidMetadataBatches, animalsRejectedBySourceCap, animalsRejectedByOutputBudget,
                    facesDeliveredToInterpolation, interpolatedVertices, staleWorld);
        }
    }
}
