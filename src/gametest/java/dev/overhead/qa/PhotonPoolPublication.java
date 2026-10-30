package dev.overhead.qa;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/** Opt-in fixture metadata only. Inactive older artifacts never resolve the nested role-aware code. */
public final class PhotonPoolPublication {
    private PhotonPoolPublication() { }
    public static void configure(Object renderer, Object swarm, AtomicBoolean draw, Object capturedWorld) {
        if (!PhotonPresentationEvidence.requested()) return;
        if (renderer == null || swarm == null || draw == null || capturedWorld == null)
            throw new IllegalStateException("Missing captured pool publication inputs");
        Active.configure(renderer, swarm, draw, capturedWorld);
    }
    private static final class Active {
        static void configure(Object renderer, Object swarm, AtomicBoolean draw, Object capturedWorld) {
            var target = (dev.overhead.render.OverheadRenderer) renderer;
            var source = (dev.overhead.environment.BioluminescentSwarm) swarm;
            var cache = new Cache(capturedWorld);
            target.setAmbientSnapshotSupplier(() -> cache.snapshot(draw.get(), source.snapshot(), source.visibleEffects(), source.visibleAnimals()));
        }
    }
    /** All inputs are already immutable producer publications; no tick, mesh or world method runs here. */
    static final class Cache {
        final Object world;
        private Object previousFaces, previousEffects, previousAnimals;
        private boolean previousDraw;
        private long generation;
        private dev.overhead.render.AmbientSceneSnapshot published;
        Cache(Object world) { this.world = java.util.Objects.requireNonNull(world, "captured world"); }
        dev.overhead.render.AmbientSceneSnapshot snapshot(boolean draw, List<dev.overhead.render.AmbientQuad> faces,
                List<dev.overhead.environment.BioluminescentSwarm.VisibleEffect> effects,
                List<dev.overhead.environment.BioluminescentSwarm.VisibleAnimal> animals) {
            java.util.Objects.requireNonNull(faces); java.util.Objects.requireNonNull(effects); java.util.Objects.requireNonNull(animals);
            if (published != null && draw == previousDraw && faces == previousFaces && effects == previousEffects && animals == previousAnimals)
                return published;
            if (draw) {
                var ranges = new java.util.ArrayList<dev.overhead.render.AmbientSceneSnapshot.Range>(effects.size() + animals.size());
                for (var effect : effects) ranges.add(new dev.overhead.render.AmbientSceneSnapshot.Range(
                        effect.firstQuad(), effect.quadCount(), false, effect.shaderRoles()));
                for (var animal : animals) ranges.add(new dev.overhead.render.AmbientSceneSnapshot.Range(
                        animal.firstQuad(), animal.quadCount(), true, animal.shaderRoles()));
                var batch = dev.overhead.render.AmbientSceneSnapshot.Batch.boundedPrefix(faces, faces.size(), ranges);
                if (batch.invalidMetadata()) throw new IllegalStateException("Pool producer metadata differs from its exact source publication");
                published = dev.overhead.render.AmbientSceneSnapshot.compose(++generation, world, List.of(batch),
                        new dev.overhead.render.AmbientSceneSnapshot.PublicationWork(batch.boundsEndpointVisits(), 0));
            } else published = dev.overhead.render.AmbientSceneSnapshot.compose(++generation, world, List.of(),
                    dev.overhead.render.AmbientSceneSnapshot.PublicationWork.NONE);
            previousDraw = draw; previousFaces = faces; previousEffects = effects; previousAnimals = animals;
            return published;
        }
    }
}
