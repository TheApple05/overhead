package dev.overhead.qa;

import dev.overhead.environment.BioluminescentSwarm;
import dev.overhead.render.AmbientQuad;
import dev.overhead.render.ShaderMaterialRoles;
import dev.overhead.scene.Vec3d;
import java.util.ArrayList;
import java.util.List;

/** Pure publication ownership/metadata checks; never ticks a swarm, reads terrain or initializes Iris. */
public final class PhotonPoolPublicationRegression {
    private PhotonPoolPublicationRegression() { }
    public static void main(String[] args) throws Exception {
        Object world = new Object(); var cache = new PhotonPoolPublication.Cache(world);
        AmbientQuad face = new AmbientQuad(new Vec3d(0,0,-8), new Vec3d(1,0,-8), new Vec3d(1,1,-8), new Vec3d(0,1,-8), -1, true);
        var source = new ArrayList<>(List.of(face, face, face));
        var halo = ShaderMaterialRoles.uniform(1, ShaderMaterialRoles.Role.SOFT_HALO);
        var animal = ShaderMaterialRoles.layout(2, new ShaderMaterialRoles.Span(0,1,ShaderMaterialRoles.Role.LIT_BODY),
                new ShaderMaterialRoles.Span(1,1,ShaderMaterialRoles.Role.ORGANISM_CORE));
        var effects = List.of(new BioluminescentSwarm.VisibleEffect("existing", Vec3d.ZERO, 1, 0, 1, halo));
        var animals = List.of(new BioluminescentSwarm.VisibleAnimal(7, Vec3d.ZERO, 1, false, 1, 2, animal));
        var first = cache.snapshot(true, source, effects, animals);
        require(first == cache.snapshot(true, source, effects, animals), "Identical producer identities rebuilt publication");
        require(first.rawFaces().size() == 3, "Existing source was changed");
        for (int index = 0; index < 3; index++) require(first.rawFaces().get(index) == source.get(index), "A source face was regenerated");
        var field = first.getClass().getDeclaredField("worldIdentity"); field.setAccessible(true);
        require(field.get(first) == world && cache.world == world, "Captured world ownership was replaced");
        // The public immutable batch owns the complete original ranges/layouts.
        var placedField = first.getClass().getDeclaredField("batches"); placedField.setAccessible(true);
        List<?> placed = (List<?>) placedField.get(first); Object placement = placed.getFirst();
        var batchMethod = placement.getClass().getDeclaredMethod("batch"); batchMethod.setAccessible(true);
        var batch = (dev.overhead.render.AmbientSceneSnapshot.Batch) batchMethod.invoke(placement);
        require(batch.groups().size() == 2 && !batch.groups().getFirst().wholeAnimal() && batch.groups().get(1).wholeAnimal(),
                "Complete producer groups lost their atomic-animal flag");
        require(batch.groups().getFirst().shaderRoles() == halo && batch.groups().get(1).shaderRoles() == animal,
                "Producer semantic layouts were inferred or replaced");
        var off = cache.snapshot(false, source, effects, animals);
        require(off != first && off.rawFaces().isEmpty() && off.generation() > first.generation(), "OFF did not invalidate visible geometry");
        require(off == cache.snapshot(false, source, effects, animals), "Repeated OFF state rebuilt publication");
        var again = cache.snapshot(true, source, effects, animals);
        require(again != first && again != off && again.rawFaces().equals(first.rawFaces()), "ON did not republish the same original source");
        var offAgain = cache.snapshot(false, source, effects, animals);
        require(offAgain != off && offAgain.rawFaces().isEmpty(), "OFF/ON/OFF reused a stale nonempty publication");
        var nextSource = List.copyOf(source);
        var changedSource = cache.snapshot(true, nextSource, effects, animals);
        require(changedSource != again, "New immutable source identity did not invalidate cache");
        var nextEffects = List.copyOf(new ArrayList<>(effects));
        var changedEffects = cache.snapshot(true, nextSource, nextEffects, animals);
        require(changedEffects != changedSource, "New producer effect metadata identity did not invalidate cache");
        var nextAnimals = List.copyOf(new ArrayList<>(animals));
        require(cache.snapshot(true, nextSource, nextEffects, nextAnimals) != changedEffects, "New animal metadata identity did not invalidate cache");
        source.clear(); require(first.rawFaces().size() == 3 && first.rawFaces().getFirst() == face, "Retained publication aliased mutable fixture input");
        reject(() -> cache.snapshot(true, List.of(face), effects, animals), "Incomplete animal source range accepted");
        require(first.rawFaces().size() == 3 && batch.groups().get(1).quadCount() == 2, "Later publications changed a retained complete animal");
        System.out.println("Photon pool publication regression passed: exact source faces, original complete semantic ranges, captured world, identity cache, retained generation and OFF/ON/OFF invalidation; no simulation, terrain, Iris or GPU.");
    }
    private static void reject(Runnable action, String message) { try { action.run(); } catch (IllegalStateException expected) { return; } throw new AssertionError(message); }
    private static void require(boolean value, String message) { if (!value) throw new AssertionError(message); }
}
