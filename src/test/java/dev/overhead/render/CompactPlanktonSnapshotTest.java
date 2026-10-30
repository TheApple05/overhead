package dev.overhead.render;

import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.overhead.scene.SceneSnapshot;
import dev.overhead.scene.Vec3d;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static dev.overhead.render.ShaderMaterialRoles.Role.*;
import static org.junit.jupiter.api.Assertions.*;

class CompactPlanktonSnapshotTest {
    private static final Object WORLD = new Object();
    private static final ShaderMaterialRoles.Layout PLANKTON = ShaderMaterialRoles.layout(5,
            new ShaderMaterialRoles.Span(0, 1, SOFT_HALO), new ShaderMaterialRoles.Span(1, 4, ORGANISM_CORE));

    @Test void logicalListsAndCursorsKeepMixedOrderWithoutExpandingCompatibilityGeometry() {
        var a = quad(new Vec3d(0, 0, -10), 0xff112233, AmbientQuad.Material.FISH, false);
        var b = quad(new Vec3d(0, 0, -20), 0xff445566, AmbientQuad.Material.GLOW, false);
        var c = quad(new Vec3d(0, 0, -30), 0xff778899, AmbientQuad.Material.FOAM, true);
        var raw = new ArrayList<AmbientQuad>(Collections.nCopies(13, null));
        raw.set(0, a); raw.set(6, b); raw.set(12, c);
        var first = column(1, faces(Vec3d.ZERO));
        var second = column(7, faces(new Vec3d(3, 4, -8)));
        var columns = new ArrayList<>(List.of(first, second));
        var before = AmbientFaceList.compatibilityWork();
        var published = AmbientFaceList.compact(raw, columns);
        var combined = AmbientFaceList.concatenate(List.of(List.of(), published, List.of(a), List.of()));
        var drawn = new ArrayList<AmbientQuad>(Collections.nCopies(combined.size(), null));
        drawn.add(c);
        var environment = AmbientFaceList.reservedPrefix(combined, drawn);
        raw.clear(); columns.clear(); drawn.clear();
        assertEquals(13, published.size()); assertEquals(14, combined.size()); assertEquals(15, environment.size());
        var cursor = AmbientFaceList.cursor(environment);
        for (int index = 0; index < environment.size(); index++) {
            cursor.select(index);
            if (index >= 1 && index <= 5) {
                assertSame(first, cursor.column()); assertEquals(index - 1, cursor.sprite()); assertNull(cursor.quad());
            } else if (index >= 7 && index <= 11) {
                assertSame(second, cursor.column()); assertEquals(index - 7, cursor.sprite()); assertNull(cursor.quad());
            } else {
                assertNull(cursor.column()); assertEquals(-1, cursor.sprite());
                assertSame(index == 0 || index == 13 ? a : index == 6 ? b : c, cursor.quad());
            }
        }
        assertEquals(before, AmbientFaceList.compatibilityWork());
        assertThrows(UnsupportedOperationException.class, () -> published.add(a));
        assertThrows(UnsupportedOperationException.class, () -> environment.set(0, c));
        assertThrows(IndexOutOfBoundsException.class, () -> cursor.select(environment.size()));
    }

    @Test void legacyExpansionHasStableIdentitiesAndExplicitFaceVectorAndArrayCosts() {
        var raw = new ArrayList<AmbientQuad>(Collections.nCopies(6, null));
        var marker = quad(new Vec3d(0, 0, -3), -1, AmbientQuad.Material.GLOW, false);
        raw.set(0, marker);
        var source = AmbientFaceList.compact(raw, List.of(column(1, faces(Vec3d.ZERO))));
        var composed = AmbientFaceList.concatenate(List.of(List.of(marker), source));
        var before = AmbientFaceList.compatibilityWork();
        assertSame(marker, composed.get(0)); assertSame(marker, source.get(0));
        assertEquals(before, AmbientFaceList.compatibilityWork());
        AmbientQuad first = source.get(1);
        var once = AmbientFaceList.compatibilityWork();
        assertEquals(before.faces() + 1, once.faces());
        assertEquals(before.cornerVectors() + 4, once.cornerVectors());
        assertEquals(before.cacheArrays() + 1, once.cacheArrays());
        assertEquals(before.cacheReferenceSlots() + 6, once.cacheReferenceSlots());
        assertSame(first, composed.get(2)); assertSame(first, source.get(1));
        assertEquals(once, AmbientFaceList.compatibilityWork());
        assertNotSame(first, source.get(2));
        assertEquals(once.faces() + 1, AmbientFaceList.compatibilityWork().faces());
        assertEquals(once.cacheArrays(), AmbientFaceList.compatibilityWork().cacheArrays());
    }

    @Test void theLegacyPrefixEqualityUsedByV5ReportsItsExpansionInsteadOfHidingIt() {
        var placeholders = new ArrayList<AmbientQuad>(Collections.nCopies(5, null));
        var ocean = AmbientFaceList.compact(placeholders, List.of(column(0, faces(Vec3d.ZERO))));
        var drawn = new ArrayList<AmbientQuad>(placeholders);
        drawn.add(quad(new Vec3d(0, 0, -2), -1, AmbientQuad.Material.GLOW, false));
        var environment = AmbientFaceList.reservedPrefix(ocean, drawn);
        var before = AmbientFaceList.compatibilityWork();
        assertEquals(ocean, environment.subList(0, ocean.size()));
        var expanded = AmbientFaceList.compatibilityWork();
        assertEquals(before.faces() + 5, expanded.faces());
        assertEquals(before.cornerVectors() + 20, expanded.cornerVectors());
        assertEquals(before.cacheArrays() + 1, expanded.cacheArrays());
        assertEquals(before.cacheReferenceSlots() + 5, expanded.cacheReferenceSlots());
        assertEquals(ocean, environment.subList(0, ocean.size()));
        assertEquals(expanded, AmbientFaceList.compatibilityWork());
    }

    @Test void compatibilityCachesBelongToEachGenerationAndExposeTheirOwnArrayCosts() {
        var first = AmbientFaceList.compact(new ArrayList<>(Collections.nCopies(5, null)), List.of(column(0, faces(Vec3d.ZERO))));
        var next = AmbientFaceList.compact(new ArrayList<>(Collections.nCopies(5, null)), List.of(column(0, faces(new Vec3d(7, 3, -9)))));
        var before = AmbientFaceList.compatibilityWork();
        AmbientQuad retained = first.get(1);
        var once = AmbientFaceList.compatibilityWork();
        assertEquals(before.faces() + 1, once.faces());
        assertEquals(before.cacheArrays() + 1, once.cacheArrays());
        assertEquals(before.cacheReferenceSlots() + 5, once.cacheReferenceSlots());
        assertNotSame(retained, next.get(1));
        var twice = AmbientFaceList.compatibilityWork();
        assertEquals(once.faces() + 1, twice.faces());
        assertEquals(once.cornerVectors() + 4, twice.cornerVectors());
        assertEquals(once.cacheArrays() + 1, twice.cacheArrays());
        assertEquals(once.cacheReferenceSlots() + 5, twice.cacheReferenceSlots());
        assertSame(retained, first.get(1));
        assertEquals(twice, AmbientFaceList.compatibilityWork());
        assertNotEquals(retained.a(), next.get(1).a());
    }

    @Test void boundsAndEveryEmitterMatchTheObjectPathAcrossSortRangeFrustumAndRoleModes() {
        for (double coordinate : new double[]{-29_999_900, 0, 29_999_900}) {
            Vec3d origin = new Vec3d(coordinate, 62, -coordinate);
            var fixture = mixed(origin);
            var before = AmbientFaceList.compatibilityWork();
            var ordinaryBatch = AmbientSceneSnapshot.Batch.boundedPrefix(fixture.raw(), fixture.raw().size(), fixture.ranges());
            var compactBatch = AmbientSceneSnapshot.Batch.boundedPrefix(fixture.compact(), fixture.compact().size(), fixture.ranges());
            assertEquals(ordinaryBatch.boundsEndpointVisits(), compactBatch.boundsEndpointVisits());
            for (int group = 0; group < ordinaryBatch.groups().size(); group++)
                sameBounds(ordinaryBatch.groups().get(group).sweptBounds(), compactBatch.groups().get(group).sweptBounds());
            var expected = publication(ordinaryBatch);
            var actual = publication(compactBatch);
            var scene = trail(origin);
            for (boolean frustum : new boolean[]{false, true}) for (float partial : new float[]{0, .375f, 1}) {
                for (var range : List.of(RenderRangePolicy.UNRESTRICTED, new RenderRangePolicy(true, 64)))
                    for (boolean roles : new boolean[]{false, true}) {
                        var old = extract(scene, expected, origin, frustum, partial, range, roles, WORLD);
                        var next = extract(scene, actual, origin, frustum, partial, range, roles, WORLD);
                        equivalent(old.geometry(), next.geometry());
                        assertEquals(old.counters(), next.counters());
                        if (roles) sameRoles(old.geometry(), next.geometry());
                        else for (var phase : phases(next.geometry())) assertFalse(phase.hasShaderRoles());
                    }
            }
            // The historical list-only extractor is also a supported input path.
            equivalent(SceneGeometry.extract(scene, fixture.raw(), camera(origin, false), .375f, .8f),
                    SceneGeometry.extract(scene, fixture.compact(), camera(origin, false), .375f, .8f));
            assertEquals(before, AmbientFaceList.compatibilityWork(), "Bounds, compose and extraction must not use lazy get()");
        }
    }

    @Test void faceRejectionsRemainIndependentAndDoNotShiftLaterCoreRoles() {
        var raw = List.of(quad(new Vec3d(0, 0, -12), 0x00112233, PlanktonColumn.material(0), false),
                quad(new Vec3d(0, 0, -20), 0xff223344, PlanktonColumn.material(1), false),
                quad(new Vec3d(0, 0, 20), 0xff334455, PlanktonColumn.material(2), false),
                quad(new Vec3d(70, 0, -25), 0xff445566, PlanktonColumn.material(3), false),
                quad(new Vec3d(0, 0, -40), 0xff556677, PlanktonColumn.material(4), false));
        var source = AmbientFaceList.compact(new ArrayList<>(Collections.nCopies(5, null)), List.of(column(0, raw)));
        var ranges = List.of(new AmbientSceneSnapshot.Range(0, 5, false, PLANKTON));
        var near = new RenderRangePolicy(true, 64);
        var before = AmbientFaceList.compatibilityWork();
        var expected = extract(SceneSnapshot.empty(0), publication(AmbientSceneSnapshot.Batch.boundedPrefix(raw, 5, ranges)),
                Vec3d.ZERO, true, 0, near, true, WORLD);
        var actual = extract(SceneSnapshot.empty(0), publication(AmbientSceneSnapshot.Batch.boundedPrefix(source, 5, ranges)),
                Vec3d.ZERO, true, 0, near, true, WORLD);
        equivalent(expected.geometry(), actual.geometry()); assertEquals(expected.counters(), actual.counters());
        assertEquals(12, actual.geometry().translucent().vertexCount());
        assertEquals(12, actual.geometry().translucent().vertexCountForRole(ORGANISM_CORE));
        assertEquals(0, actual.geometry().translucent().vertexCountForRole(SOFT_HALO));
        assertEquals(before, AmbientFaceList.compatibilityWork());
    }

    @Test void generatedFacesStillWinDistanceTiesBeforeRawAndCompactSourceRoles() {
        var fixture = mixed(Vec3d.ZERO);
        var source = publication(AmbientSceneSnapshot.Batch.boundedPrefix(fixture.compact(), fixture.compact().size(), fixture.ranges()));
        var before = AmbientFaceList.compatibilityWork();
        var actual = extract(trail(Vec3d.ZERO), source, Vec3d.ZERO, false, .5f, RenderRangePolicy.UNRESTRICTED, true, WORLD).geometry();
        var expected = List.of(LEGACY, LEGACY, LEGACY, LEGACY, LEGACY, LEGACY, LIT_BODY, LIT_BODY,
                SOFT_HALO, SOFT_HALO, ORGANISM_CORE, ORGANISM_CORE, ORGANISM_CORE, ORGANISM_CORE,
                ORGANISM_CORE, ORGANISM_CORE, ORGANISM_CORE, ORGANISM_CORE);
        var roles = new ArrayList<ShaderMaterialRoles.Role>();
        for (int triangle = 0; triangle < actual.translucent().vertexCount() / 3; triangle++)
            roles.add(actual.translucent().roleAtTriangle(triangle));
        assertEquals(expected, roles);
        assertEquals(before, AmbientFaceList.compatibilityWork());
    }

    @Test void malformedMetadataAndUnknownScalarBoundsKeepValidNeighborFaces() {
        var raw = new ArrayList<>(faces(Vec3d.ZERO));
        AmbientQuad valid = raw.get(2);
        raw.set(2, new AmbientQuad(new Vec3d(Double.NaN, valid.a().y(), valid.a().z()), valid.b(), valid.c(), valid.d(),
                valid.argb(), true, false, valid.material()));
        var compactColumn = column(0, raw);
        raw.add(quad(new Vec3d(0, 0, -9), 0xffabcdef, AmbientQuad.Material.FOAM, true));
        var placeholders = new ArrayList<AmbientQuad>(Collections.nCopies(5, null)); placeholders.add(raw.getLast());
        var compact = AmbientFaceList.compact(placeholders, List.of(compactColumn));
        var before = AmbientFaceList.compatibilityWork();
        for (boolean malformed : new boolean[]{false, true}) {
            var ranges = List.of(new AmbientSceneSnapshot.Range(0, malformed ? 7 : 5, false, PLANKTON));
            var expectedBatch = AmbientSceneSnapshot.Batch.boundedPrefix(raw, raw.size(), ranges);
            var actualBatch = AmbientSceneSnapshot.Batch.boundedPrefix(compact, compact.size(), ranges);
            assertEquals(expectedBatch.boundsEndpointVisits(), actualBatch.boundsEndpointVisits());
            if (!malformed) assertNull(actualBatch.groups().getFirst().sweptBounds());
            var expected = extract(SceneSnapshot.empty(0), publication(expectedBatch), Vec3d.ZERO, true, .5f,
                    RenderRangePolicy.UNRESTRICTED, true, WORLD);
            var actual = extract(SceneSnapshot.empty(0), publication(actualBatch), Vec3d.ZERO, true, .5f,
                    RenderRangePolicy.UNRESTRICTED, true, WORLD);
            equivalent(expected.geometry(), actual.geometry()); sameRoles(expected.geometry(), actual.geometry());
            assertEquals(expected.counters(), actual.counters());
            assertEquals(30, actual.geometry().translucent().vertexCount() + actual.geometry().surface().vertexCount());
            assertEquals(malformed ? 1 : 0, actual.counters().invalidMetadataBatches());
            assertEquals(malformed ? 0 : 1, actual.counters().unknownBoundsGroups());
        }
        assertEquals(before, AmbientFaceList.compatibilityWork());
    }

    @Test void everyNonFiniteCompactCornerIsRejectedBeforeEveryEmitter() {
        var before=AmbientFaceList.compatibilityWork();
        for(int face=0;face<5;face++)for(int corner=0;corner<4;corner++)for(int axis=0;axis<3;axis++)
            for(double invalid:new double[]{Double.NaN,Double.NEGATIVE_INFINITY,Double.POSITIVE_INFINITY}) {
                var raw=new ArrayList<>(faces(Vec3d.ZERO));
                AmbientQuad original=raw.get(face);
                Vec3d[] points={original.a(),original.b(),original.c(),original.d()};
                Vec3d p=points[corner];
                points[corner]=new Vec3d(axis==0?invalid:p.x(),axis==1?invalid:p.y(),axis==2?invalid:p.z());
                raw.set(face,new AmbientQuad(points[0],points[1],points[2],points[3],original.argb(),true,false,original.material()));
                var compact=AmbientFaceList.compact(new ArrayList<>(Collections.nCopies(5,null)),List.of(column(0,raw)));
                var ranges=List.of(new AmbientSceneSnapshot.Range(0,5,false,PLANKTON));
                var expected=extract(SceneSnapshot.empty(0),publication(AmbientSceneSnapshot.Batch.boundedPrefix(raw,5,ranges)),
                        Vec3d.ZERO,false,.5f,RenderRangePolicy.UNRESTRICTED,true,WORLD);
                var actual=extract(SceneSnapshot.empty(0),publication(AmbientSceneSnapshot.Batch.boundedPrefix(compact,5,ranges)),
                        Vec3d.ZERO,false,.5f,RenderRangePolicy.UNRESTRICTED,true,WORLD);
                assertEquals(24,actual.geometry().translucent().vertexCount());
                equivalent(expected.geometry(),actual.geometry());sameRoles(expected.geometry(),actual.geometry());
            }
        assertEquals(before,AmbientFaceList.compatibilityWork());
    }

    @Test void sourcePrefixCanCutAColumnPerFaceWithoutPromotingItToAnAtomicAnimal() {
        var behind = quad(new Vec3d(0, 0, 10), -1, AmbientQuad.Material.GLOW, false);
        var columnFaces = faces(Vec3d.ZERO);
        for (int admitted = 1; admitted <= 4; admitted++) {
            int first = AmbientSceneSnapshot.SOURCE_QUAD_LIMIT - admitted;
            var raw = new ArrayList<>(Collections.nCopies(first, behind)); raw.addAll(columnFaces);
            var placeholders = new ArrayList<>(Collections.nCopies(first + 5, (AmbientQuad) null));
            for (int index = 0; index < first; index++) placeholders.set(index, behind);
            var compact = AmbientFaceList.compact(placeholders, List.of(column(first, columnFaces)));
            var ranges = List.of(new AmbientSceneSnapshot.Range(0, first, false), new AmbientSceneSnapshot.Range(first, 5, false, PLANKTON));
            var before = AmbientFaceList.compatibilityWork();
            var expected = extract(SceneSnapshot.empty(0), publication(AmbientSceneSnapshot.Batch.boundedPrefix(raw, raw.size(), ranges)),
                    Vec3d.ZERO, true, .5f, RenderRangePolicy.UNRESTRICTED, true, WORLD);
            var actual = extract(SceneSnapshot.empty(0), publication(AmbientSceneSnapshot.Batch.boundedPrefix(compact, compact.size(), ranges)),
                    Vec3d.ZERO, true, .5f, RenderRangePolicy.UNRESTRICTED, true, WORLD);
            equivalent(expected.geometry(), actual.geometry()); sameRoles(expected.geometry(), actual.geometry());
            assertEquals(expected.counters(), actual.counters());
            assertEquals(admitted * 6, actual.geometry().translucent().vertexCount());
            assertEquals(0, actual.counters().animalsRejectedBySourceCap());
            assertEquals(before, AmbientFaceList.compatibilityWork());
        }
    }

    @Test void aFollowingAnimalStillRequiresItsWholeRemainingSourceAndOutputBudgets() throws Exception {
        var face = quad(new Vec3d(0, 0, -10), -1, AmbientQuad.Material.FISH, false);
        var raw = new ArrayList<>(Collections.nCopies(183, face));
        var columnFaces = faces(Vec3d.ZERO);
        for (int index = 0; index < 5; index++) raw.set(150 + index, columnFaces.get(index));
        var placeholders = new ArrayList<>(raw);
        for (int index = 150; index < 155; index++) placeholders.set(index, null);
        var compact = AmbientFaceList.compact(placeholders, List.of(column(150, columnFaces)));
        var ranges = List.of(new AmbientSceneSnapshot.Range(0, 150, false), new AmbientSceneSnapshot.Range(150, 5, false, PLANKTON),
                new AmbientSceneSnapshot.Range(155, 28, true, ShaderMaterialRoles.uniform(28, ORGANISM_CORE)));
        List<SceneSnapshot.Aurora> auroras = new ArrayList<>();
        for (int index = 0; index < 21; index++) auroras.add(new SceneSnapshot.Aurora(new Vec3d(100, 50, index), 100, 0, .4f, index));
        var sky = new SceneSnapshot(0, List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), auroras);
        var before = AmbientFaceList.compatibilityWork();
        var expected = extract(sky, publication(AmbientSceneSnapshot.Batch.boundedPrefix(raw, raw.size(), ranges)),
                Vec3d.ZERO, false, 0, RenderRangePolicy.UNRESTRICTED, true, WORLD);
        var actual = extract(sky, publication(AmbientSceneSnapshot.Batch.boundedPrefix(compact, compact.size(), ranges)),
                Vec3d.ZERO, false, 0, RenderRangePolicy.UNRESTRICTED, true, WORLD);
        assertEquals(expected.counters(), actual.counters());
        assertEquals(1, actual.counters().animalsRejectedByOutputBudget());
        assertEquals(155, actual.counters().facesDeliveredToInterpolation());
        assertEquals((21 * 512 + 155) * 6, actual.geometry().translucent().vertexCount());
        assertEquals(expected.geometry().translucent().vertexCount(), actual.geometry().translucent().vertexCount());
        assertEquals(24, actual.geometry().translucent().vertexCountForRole(ORGANISM_CORE));
        assertEquals(6, actual.geometry().translucent().vertexCountForRole(SOFT_HALO));
        var ordinary = extract(sky, publication(AmbientSceneSnapshot.Batch.boundedPrefix(compact, compact.size(), ranges)),
                Vec3d.ZERO, false, 0, RenderRangePolicy.UNRESTRICTED, false, WORLD);
        assertEquals(actual.counters(), ordinary.counters(), "Role queries must not refill rejected geometry or change admission");
        for (int phase = 0; phase < 3; phase++)
            sameStoredAttributes(phases(ordinary.geometry()).get(phase), phases(actual.geometry()).get(phase));
        assertEquals(before, AmbientFaceList.compatibilityWork());

        int prefix = 8170;
        var behind = quad(new Vec3d(0, 0, 10), -1, AmbientQuad.Material.GLOW, false);
        var source = new ArrayList<>(Collections.nCopies(prefix, behind));
        source.addAll(Collections.nCopies(5, null)); source.addAll(Collections.nCopies(28, face));
        var clipped = AmbientFaceList.compact(source, List.of(column(prefix, columnFaces)));
        var clippedRanges = List.of(new AmbientSceneSnapshot.Range(0, prefix, false),
                new AmbientSceneSnapshot.Range(prefix, 5, false, PLANKTON), new AmbientSceneSnapshot.Range(prefix + 5, 28, true));
        var output = extract(SceneSnapshot.empty(0), publication(AmbientSceneSnapshot.Batch.boundedPrefix(clipped, clipped.size(), clippedRanges)),
                Vec3d.ZERO, true, 0, RenderRangePolicy.UNRESTRICTED, true, WORLD);
        assertEquals(1, output.counters().animalsRejectedBySourceCap());
        assertEquals(30, output.geometry().translucent().vertexCount());
        assertEquals(before, AmbientFaceList.compatibilityWork());
    }

    @Test void retainedScalarAndPackedGenerationsSurviveNewPublicationsAndWorldChanges() {
        var fixture = mixed(Vec3d.ZERO);
        var before = AmbientFaceList.compatibilityWork();
        var retained = publication(AmbientSceneSnapshot.Batch.boundedPrefix(fixture.compact(), fixture.compact().size(), fixture.ranges()));
        var first = extract(SceneSnapshot.empty(0), retained, Vec3d.ZERO, false, .375f, RenderRangePolicy.UNRESTRICTED, true, WORLD).geometry();
        var recorded = record(first.translucent(), 3);
        var nextFixture = mixed(new Vec3d(30, -4, -80));
        var next = publication(AmbientSceneSnapshot.Batch.boundedPrefix(nextFixture.compact(), nextFixture.compact().size(), nextFixture.ranges()));
        extract(SceneSnapshot.empty(0), next, Vec3d.ZERO, false, .9f, RenderRangePolicy.UNRESTRICTED, true, WORLD);
        assertEquals(recorded, record(first.translucent(), 3));
        equivalent(first, extract(SceneSnapshot.empty(0), retained, Vec3d.ZERO, false, .375f, RenderRangePolicy.UNRESTRICTED, true, WORLD).geometry());
        assertThrows(UnsupportedOperationException.class, () -> retained.rawFaces().clear());
        var stale = extract(trail(Vec3d.ZERO), retained, Vec3d.ZERO, false, 0, RenderRangePolicy.UNRESTRICTED, true, new Object());
        assertTrue(stale.counters().staleWorld());
        assertEquals(0, stale.geometry().solid().vertexCount() + stale.geometry().translucent().vertexCount() + stale.geometry().surface().vertexCount());
        assertEquals(before, AmbientFaceList.compatibilityWork());
    }

    private record Fixture(List<AmbientQuad> raw, List<AmbientQuad> compact, List<AmbientSceneSnapshot.Range> ranges) { }
    private static Fixture mixed(Vec3d origin) {
        var raw = new ArrayList<AmbientQuad>();
        Vec3d a = origin.add(0, 0, -20), b = origin.add(0, 0, -10);
        raw.add(new AmbientQuad(a, b, b, a, 0xff112233, true, false, AmbientQuad.Material.FISH));
        var sprites = new ArrayList<AmbientQuad>();
        for (int face = 0; face < 5; face++) sprites.add(new AmbientQuad(a, b, b, a, 0x90445566 + face * 0x10101,
                true, false, PlanktonColumn.material(face)));
        raw.addAll(sprites);
        raw.add(quad(origin.add(1, 0, -6), 0xd0778899, AmbientQuad.Material.FOAM, true).withFrame(0));
        var placeholders = new ArrayList<>(raw);
        for (int index = 1; index < 6; index++) placeholders.set(index, null);
        var compact = AmbientFaceList.compact(placeholders, List.of(column(1, sprites)));
        var ranges = List.of(new AmbientSceneSnapshot.Range(0, 1, true, ShaderMaterialRoles.uniform(1, LIT_BODY)),
                new AmbientSceneSnapshot.Range(1, 5, false, PLANKTON),
                new AmbientSceneSnapshot.Range(6, 1, false, ShaderMaterialRoles.uniform(1, SOFT_HALO)));
        return new Fixture(List.copyOf(raw), compact, ranges);
    }
    private static List<AmbientQuad> faces(Vec3d origin) {
        var faces = new ArrayList<AmbientQuad>();
        for (int face = 0; face < 5; face++) faces.add(quad(origin.add(face * .15, face * .04, -12 - face),
                0xb0445566 + face * 0x10101, PlanktonColumn.material(face), false));
        return List.copyOf(faces);
    }
    private static PlanktonColumn column(int first, List<AmbientQuad> faces) {
        assertEquals(5, faces.size());
        var scratch = new PlanktonColumn.Scratch();
        for (int face = 0; face < 5; face++) {
            var quad = faces.get(face); scratch.color(face, quad.argb());
            var points = List.of(quad.a(), quad.b(), quad.c(), quad.d());
            for (int corner = 0; corner < 4; corner++) {
                Vec3d point = points.get(corner); scratch.vertex(face, corner, point.x(), point.y(), point.z());
            }
        }
        return scratch.freeze(first);
    }
    private static AmbientSceneSnapshot publication(AmbientSceneSnapshot.Batch batch) {
        return AmbientSceneSnapshot.compose(1, WORLD, List.of(batch), new AmbientSceneSnapshot.PublicationWork(batch.boundsEndpointVisits(), 0));
    }
    private static SceneGeometry.SnapshotExtraction extract(SceneSnapshot scene, AmbientSceneSnapshot source, Vec3d origin,
                                                           boolean frustum, float partial, RenderRangePolicy range, boolean roles, Object world) {
        return roles ? SceneGeometry.extractSnapshotWithShaderRolesWithinRange(scene, source, world, camera(origin, frustum), partial, .8f, range)
                : SceneGeometry.extractSnapshotWithinRange(scene, source, world, camera(origin, frustum), partial, .8f, range);
    }
    private static SceneSnapshot trail(Vec3d origin) {
        Vec3d a = origin.add(0, 0, -20), b = origin.add(0, 0, -10);
        var trail = new SceneSnapshot.Trail(3, List.of(new SceneSnapshot.Segment(a, a, 0, .8f, .2f), new SceneSnapshot.Segment(b, b, 0, .8f, .2f)));
        return new SceneSnapshot(0, List.of(), List.of(trail), List.of(), List.of(), List.of(), List.of(), List.of());
    }
    private static CameraRenderState camera(Vec3d origin, boolean frustum) {
        var camera = new CameraRenderState();
        camera.initialized = true; camera.pos = new Vec3(origin.x(), origin.y(), origin.z()); camera.depthFar = 1000;
        camera.cullFrustum = frustum ? new Frustum(new Matrix4f(), new Matrix4f().perspective((float) Math.PI / 2, 1, .05f, 1024)) : null;
        if (frustum) camera.cullFrustum.prepare(origin.x(), origin.y(), origin.z());
        return camera;
    }
    private static AmbientQuad quad(Vec3d origin, int color, AmbientQuad.Material material, boolean surface) {
        return new AmbientQuad(origin.add(-.2, -.2, 0), origin.add(.2, -.2, 0), origin.add(.2, .2, 0), origin.add(-.2, .2, 0),
                color, true, surface, material);
    }
    private static void sameBounds(AABB a, AABB b) {
        assertNotNull(a); assertNotNull(b);
        double[] first = {a.minX, a.minY, a.minZ, a.maxX, a.maxY, a.maxZ};
        double[] second = {b.minX, b.minY, b.minZ, b.maxX, b.maxY, b.maxZ};
        for (int index = 0; index < first.length; index++)
            assertEquals(Double.doubleToRawLongBits(first[index]), Double.doubleToRawLongBits(second[index]));
    }
    private static List<SceneGeometry.Packed> phases(SceneGeometry geometry) { return List.of(geometry.solid(), geometry.translucent(), geometry.surface()); }
    private static void sameRoles(SceneGeometry a, SceneGeometry b) {
        for (int phase = 0; phase < 3; phase++) {
            var first = phases(a).get(phase); var second = phases(b).get(phase);
            assertEquals(first.vertexCount(), second.vertexCount());
            for (int triangle = 0; triangle < first.vertexCount() / 3; triangle++) assertEquals(first.roleAtTriangle(triangle), second.roleAtTriangle(triangle));
        }
    }
    private static void sameStoredAttributes(SceneGeometry.Packed a, SceneGeometry.Packed b) throws Exception {
        for (String name : List.of("positions", "uv")) {
            var field = SceneGeometry.Packed.class.getDeclaredField(name); field.setAccessible(true);
            float[] first = (float[]) field.get(a), second = (float[]) field.get(b);
            assertEquals(first.length, second.length);
            for (int index = 0; index < first.length; index++)
                assertEquals(Float.floatToRawIntBits(first[index]), Float.floatToRawIntBits(second[index]));
        }
        var colors = SceneGeometry.Packed.class.getDeclaredField("colors"); colors.setAccessible(true);
        assertArrayEquals((int[]) colors.get(a), (int[]) colors.get(b));
        var light = SceneGeometry.Packed.class.getDeclaredField("shaderLight"); light.setAccessible(true);
        assertArrayEquals((byte[]) light.get(a), (byte[]) light.get(b));
    }
    private static void equivalent(SceneGeometry a, SceneGeometry b) {
        for (int phase = 0; phase < 3; phase++) for (int route = 0; route < 4; route++)
            assertEquals(record(phases(a).get(phase), route), record(phases(b).get(phase), route));
    }
    private static List<String> record(SceneGeometry.Packed packed, int route) {
        var recorder = new Recorder();
        switch (route) {
            case 0 -> packed.emit(recorder);
            case 1 -> packed.emitLod(recorder, new Matrix4f().perspective(1.2f, 1.7f, .05f, 4096, true));
            case 2 -> packed.emitIrisParticle(recorder);
            default -> packed.emitIrisEntity(recorder);
        }
        return recorder.attributes;
    }
    private static final class Recorder implements VertexConsumer {
        final List<String> attributes = new ArrayList<>();
        private VertexConsumer values(String name, float... values) {
            var text = new StringBuilder(name);
            for (float value : values) text.append(':').append(Float.floatToRawIntBits(value));
            attributes.add(text.toString()); return this;
        }
        @Override public VertexConsumer addVertex(float x, float y, float z) { return values("v", x, y, z); }
        @Override public VertexConsumer setColor(int color) { attributes.add("c:" + color); return this; }
        @Override public VertexConsumer setColor(int r, int g, int b, int a) { return setColor(a << 24 | r << 16 | g << 8 | b); }
        @Override public VertexConsumer setUv(float u, float v) { return values("uv", u, v); }
        @Override public VertexConsumer setUv1(int u, int v) { attributes.add("uv1:" + u + ':' + v); return this; }
        @Override public VertexConsumer setUv2(int u, int v) { attributes.add("uv2:" + u + ':' + v); return this; }
        @Override public VertexConsumer setUv3(float u, float v) { return values("uv3", u, v); }
        @Override public VertexConsumer setNormal(float x, float y, float z) { return values("n", x, y, z); }
        @Override public VertexConsumer setLineWidth(float width) { return values("line", width); }
    }
}
