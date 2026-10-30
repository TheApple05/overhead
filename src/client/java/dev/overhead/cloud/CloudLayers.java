package dev.overhead.cloud;

import dev.overhead.render.AmbientQuad;
import dev.overhead.scene.Observation;
import dev.overhead.scene.SceneSettings;
import dev.overhead.scene.Vec3d;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Client tick-owned, incremental cloud extraction. Published geometry is immutable and world anchored. */
public final class CloudLayers {
    public static final int MAX_QUADS = 4096;
    private final Vec3d[] offsets = {Vec3d.ZERO, Vec3d.ZERO, Vec3d.ZERO};
    private List<AmbientQuad> snapshot = List.of();
    private Build build;
    private Vec3d lastCamera, previewAnchor;
    private int occupied, discarded, samples;
    private long meshBuildNanos;
    private boolean ownsSky;
    private SceneSettings.Performance lastPerformance;

    public void tick(Observation observation, SceneSettings settings, boolean enabled, Vec3d wind) {
        if (!prepare(observation, settings, enabled)) return;
        if (wind == null || !wind.isFinite()) wind = Vec3d.ZERO;
        for (int i = 0; i < offsets.length; i++)
            offsets[i] = offsets[i].add(CloudDensity.velocity(CloudDensity.layers().get(i), wind).multiply(.05));
        if (build == null) build = new Build(observation, settings, offsets, previewAnchor);
        samples = 0;
        // Three X planes per tick: bounded noise work, independent of frame rate and camera rotation.
        for (int count = 0; count < 3 && build.x < build.width; count++, build.x++) {
            for (int y = 0; y < build.height; y++) for (int z = 0; z < build.width; z++) {
                double density = build.preview == null
                        ? build.sampling.sample(build.origin.x() + (build.x + .5) * build.voxel,
                                build.origin.y() + (y + .5) * build.voxel,
                                build.origin.z() + (z + .5) * build.voxel)
                        : CloudDensity.preview(build.origin.add((build.x + .5) * build.voxel,
                                (y + .5) * build.voxel, (z + .5) * build.voxel), build.preview);
                if (build.preview == null) {
                    // Only the extraction rim tapers: world-space puff centers remain unchanged.
                    // Empty outer cells prevent a cloud cut by this finite window gaining a hard wall.
                    double edge = Math.min(Math.min(build.x + .5, build.width - build.x - .5),
                            Math.min(z + .5, build.width - z - .5));
                    double t = Math.clamp(edge / 3, 0, 1);
                    density *= t * t * (3 - 2 * t);
                }
                build.density[CloudDensity.index(build.x, y, z, build.width, build.width)] = (float) density;
                samples++;
            }
        }
        if (build.x == build.width) publish(build, observation);
    }

    /** Apply lifecycle/settings changes without advancing wind or incremental extraction. */
    public void refreshFrozen(Observation observation, SceneSettings settings, boolean enabled) {
        prepare(observation, settings, enabled);
        samples = 0;
    }

    private boolean prepare(Observation observation, SceneSettings settings, boolean enabled) {
        if (!enabled || observation == null || !observation.overworld() || !observation.camera().isFinite()) {
            clear(); return false;
        }
        if (lastCamera != null && observation.camera().distanceTo(lastCamera) > 512) clear();
        if (lastPerformance != settings.performance()) {
            build = null; snapshot = List.of(); occupied = discarded = 0; meshBuildNanos = 0; ownsSky = false;
        }
        lastPerformance = settings.performance();
        lastCamera = observation.camera();
        return true;
    }

    public void preview(Observation observation, SceneSettings settings) {
        clear();
        // Captured once; looking or walking around the fixture never moves these clouds.
        previewAnchor = observation.camera().add(0, 128, -120);
        build = new Build(observation, settings, offsets, previewAnchor);
        lastPerformance = settings.performance();
    }

    private void publish(Build completed, Observation observation) {
        long started = System.nanoTime();
        CloudDensity.Mesh mesh = CloudDensity.shapedMesh(completed.density, completed.width, completed.height,
                completed.width, completed.origin, completed.voxel, completed.cap);
        List<AmbientQuad> next = new ArrayList<>(mesh.faces().size());
        CloudDensity.ColorContext colors = CloudDensity.colorContext(observation.dayFraction(), observation.rain());
        for (CloudDensity.Face face : mesh.faces()) next.add(litFace(face, colors));
        ownsSky = true;
        snapshot = List.copyOf(next);
        occupied = mesh.occupiedCells(); discarded = mesh.discardedCells();
        meshBuildNanos = System.nanoTime() - started;
        build = null;
    }

    static Vec3d faceCenter(CloudDensity.Face face) {
        // Preserve the original successive Vec3d.add additions and final multiplication exactly.
        return new Vec3d(((face.a().x() + face.b().x()) + face.c().x() + face.d().x()) * .25,
                ((face.a().y() + face.b().y()) + face.c().y() + face.d().y()) * .25,
                ((face.a().z() + face.b().z()) + face.c().z() + face.d().z()) * .25);
    }

    static AmbientQuad litFace(CloudDensity.Face face, CloudDensity.ColorContext colors) {
        int color = CloudDensity.color(face.direction(), face.coverage(), colors, faceCenter(face));
        var light = face.lighting();
        // Construct only the final immutable quad. These prelit sky colors still bypass the
        // general scenery daylight multiplier, and retain separate per-corner thickness shading.
        return new AmbientQuad(face.a(), face.b(), face.c(), face.d(), CloudDensity.shadeByThickness(color, light.a()),
                true, false, AmbientQuad.Material.CLOUD, null,
                new AmbientQuad.VertexColors(CloudDensity.shadeByThickness(color, light.b()),
                        CloudDensity.shadeByThickness(color, light.c()), CloudDensity.shadeByThickness(color, light.d())), 0);
    }
    public boolean replacingVanilla() { return ownsSky; }
    public List<AmbientQuad> snapshot() { return snapshot; }
    public int activeCells() { return occupied; }
    public int discardedCells() { return discarded; }
    public int quadCount() { return snapshot.size(); }
    public int sampledCells() { return samples; }
    public long meshBuildNanos() { return meshBuildNanos; }
    public void clear() {
        snapshot = List.of(); build = null; previewAnchor = null; lastCamera = null; lastPerformance = null;
        occupied = discarded = samples = 0; meshBuildNanos = 0; ownsSky = false; Arrays.fill(offsets, Vec3d.ZERO);
    }

    private static final class Build {
        final int width, height, voxel, layers, cap;
        final Vec3d origin, preview;
        final CloudDensity.SamplingContext sampling;
        final double rain;
        final float[] density;
        int x;
        Build(Observation observation, SceneSettings settings, Vec3d[] offsets, Vec3d preview) {
            this.preview = preview; rain = observation.rain();
            voxel = switch (settings.performance()) { case LOW -> 16; case BALANCED -> 12; case HIGH -> 8; };
            width = switch (settings.performance()) { case LOW -> 32; case BALANCED -> 36; case HIGH -> 40; };
            layers = settings.performance() == SceneSettings.Performance.LOW ? 2 : 3;
            sampling = preview == null ? CloudDensity.samplingContext(offsets, layers, rain) : null;
            cap = switch (settings.performance()) { case LOW -> 2048; case BALANCED -> 3072; case HIGH -> MAX_QUADS; };
            double minimumY = preview == null ? 200 : preview.y() - 28;
            double maximumY = preview == null ? (layers == 2 ? 312 : 348) : preview.y() + 72;
            double bottom = Math.floor(minimumY / voxel) * voxel;
            height = (int) Math.ceil((maximumY - bottom) / voxel);
            // A common world grid prevents position changes when the camera turns or crosses a cell.
            double centerX = preview == null ? observation.camera().x() : preview.x();
            double centerZ = preview == null ? observation.camera().z() : preview.z();
            origin = new Vec3d((Math.floor(centerX / voxel) - width / 2) * voxel, bottom,
                    (Math.floor(centerZ / voxel) - width / 2) * voxel);
            density = new float[width * height * width];
        }
    }
}
