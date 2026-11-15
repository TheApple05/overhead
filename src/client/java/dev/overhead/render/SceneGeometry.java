package dev.overhead.render;

import dev.overhead.scene.BirdType;
import dev.overhead.scene.SceneSnapshot;
import dev.overhead.scene.Vec3d;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.phys.AABB;

import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

/** Original articulated meshes and bounded, sorted atmospheric geometry. */
record SceneGeometry(SceneGeometry.Packed solid, SceneGeometry.Packed translucent, SceneGeometry.Packed surface) {
    private static final int MAX_SOLID_VERTICES = 12_288;
    private static final int MAX_TRANSLUCENT_VERTICES = 65_520;
    private static final int MAX_QUADS = MAX_TRANSLUCENT_VERTICES / 6;
    private static final byte FULLBRIGHT_LIGHT = (byte) 0xff;
    private static final byte SKY_ONLY_LIGHT = (byte) 0xf0;
    private static final AtomicLong QUEUE_EPOCH = new AtomicLong();
    private static final ThreadLocal<QueueScratch> QUEUES = new ThreadLocal<>();
    // Shared local-space low-poly body: forward is +X, wings extend along Z.
    private static final double[][] BODY = {{.65,0,0},{-.5,0,0},{-.1,.13,0},{-.1,-.1,0},
            {-.05,0,.13},{-.05,0,-.13}};
    private static final int[][] BODY_FACES = {{0,2,4},{0,4,3},{0,3,5},{0,5,2},
            {1,4,2},{1,3,4},{1,5,3},{1,2,5}};

    record SnapshotExtraction(SceneGeometry geometry, AmbientSceneSnapshot.FrameCounters counters) { }

    /** Keep exactly one profiled extract method; group preparation runs inside that method. */
    static SnapshotExtraction extractSnapshot(SceneSnapshot scene, AmbientSceneSnapshot ambient, Object currentWorld,
                                               CameraRenderState camera, float partialTicks, float starBrightness) {
        return extractSnapshotWithinRange(scene, ambient, currentWorld, camera, partialTicks, starBrightness,
                RenderRangePolicy.UNRESTRICTED);
    }

    static SnapshotExtraction extractSnapshotWithinRange(SceneSnapshot scene, AmbientSceneSnapshot ambient, Object currentWorld,
                                                         CameraRenderState camera, float partialTicks, float starBrightness,
                                                         RenderRangePolicy rangePolicy) {
        var view = new AmbientSceneSnapshot.FaceView(ambient, currentWorld, rangePolicy);
        SceneGeometry geometry = extract(scene, view, camera, partialTicks, starBrightness);
        return new SnapshotExtraction(geometry, view.counters);
    }

    /** Opt-in semantic metadata only: admission, attributes and all four emitters remain unchanged. */
    static SnapshotExtraction extractSnapshotWithShaderRolesWithinRange(SceneSnapshot scene, AmbientSceneSnapshot ambient, Object currentWorld,
                                                                        CameraRenderState camera, float partialTicks, float starBrightness,
                                                                        RenderRangePolicy rangePolicy) {
        var view=new AmbientSceneSnapshot.FaceView(ambient,currentWorld,rangePolicy,true);
        SceneGeometry geometry=extract(scene,view,camera,partialTicks,starBrightness);
        return new SnapshotExtraction(geometry,view.counters);
    }

    static SceneGeometry extractWithinRange(SceneSnapshot scene, List<AmbientQuad> ambient, CameraRenderState camera,
                                            float partialTicks, float starBrightness, RenderRangePolicy rangePolicy) {
        return extract(scene, new AmbientSceneSnapshot.FaceView(ambient, rangePolicy), camera, partialTicks, starBrightness);
    }

    static SceneGeometry extract(SceneSnapshot scene, List<AmbientQuad> ambient,
                                 CameraRenderState cameraState, float partialTicks, float starBrightness) {
        Vec3d camera = new Vec3d(cameraState.pos.x(), cameraState.pos.y(), cameraState.pos.z());
        RenderRangePolicy rangePolicy = ambient instanceof AmbientSceneSnapshot.FaceView view
                ? view.rangePolicy : RenderRangePolicy.UNRESTRICTED;
        AmbientSceneSnapshot.Prepared grouped = ambient instanceof AmbientSceneSnapshot.FaceView view
                ? view.prepare(cameraState.cullFrustum, camera) : null;
        boolean retainShaderRoles=ambient instanceof AmbientSceneSnapshot.FaceView view && view.retainShaderRoles;
        if (grouped != null && grouped.trace.staleWorld) scene = SceneSnapshot.empty(0);
        Context context = new Context(camera, cameraState.cullFrustum,
                Math.max(64, cameraState.depthFar * .96), Math.clamp(partialTicks, 0, 1),
                Math.max(.22f, 1 - starBrightness * 1.3f), rangePolicy);
        QueueScratch queues = acquireQueues();
        boolean completed = false;
        try {
            Builder opaque = Builder.opaque(MAX_SOLID_VERTICES);
            ArrayList<Quad> transparent = new ArrayList<>();
            ArrayList<Quad> surfaces = new ArrayList<>();
            AmbientQueue ambientTransparent = queues.transparent;
            AmbientQueue ambientSurfaces = queues.surfaces;
            for (var bird : scene.birds()) bird(opaque, bird, context);
            for (var aircraft : scene.aircraft()) aircraft(opaque, aircraft, context);
            for (var trail : scene.trails()) trail(transparent, trail, context);
            for (var meteor : scene.meteors()) meteor(transparent, meteor, context);
            for (var rainbow : scene.rainbows()) rainbow(transparent, rainbow, context);
            for (var aurora : scene.auroras()) aurora(transparent, aurora, context);
            satellites(transparent, scene.satellites(), context);
            int ambientLimit = grouped == null ? Math.min(ambient.size(), 8_192) : grouped.size();
            AmbientFaceList.Cursor compactCursor=grouped==null && ambient instanceof AmbientFaceList ? AmbientFaceList.cursor(ambient):null;
            for (int i = 0; i < ambientLimit
                    && transparent.size() + surfaces.size() + ambientTransparent.size + ambientSurfaces.size < MAX_QUADS; i++) {
                if (grouped != null) {
                    int next = grouped.skipAnimal(i, MAX_QUADS - transparent.size() - surfaces.size()
                            - ambientTransparent.size - ambientSurfaces.size);
                    if (next > i) { i = next - 1; continue; }
                }
                AmbientQuad q;
                PlanktonColumn column=null;int sprite=-1;
                if(grouped!=null) {
                    if(!grouped.select(i))continue;
                    column=grouped.selectedColumn();sprite=grouped.selectedSprite();q=grouped.selectedFace();
                } else if(compactCursor!=null) {
                    compactCursor.select(i);column=compactCursor.column();sprite=compactCursor.sprite();q=compactCursor.quad();
                } else q=ambient.get(i);
                if(column!=null) {
                    if(!rangePolicy.allowsQuad(column,sprite,camera))continue;
                    if(grouped!=null)grouped.deliveringCompact();
                    byte shaderRole=retainShaderRoles ? ShaderMaterialRoles.code(grouped.roleAt(i)):0;
                    ambientTransparent.add(column,sprite,transparent.size(),context,shaderRole);
                    continue;
                }
                if (q == null || !rangePolicy.allowsQuad(q, camera)) continue;
                if (grouped != null) grouped.delivering(q);
                byte shaderRole=retainShaderRoles ? ShaderMaterialRoles.code(grouped.roleAt(i)) : 0;
                if (q.afterTerrain()) ambientSurfaces.add(q, surfaces.size(), context,shaderRole);
                else ambientTransparent.add(q, transparent.size(), context,shaderRole);
            }
            // Whole segments are sorted, not entire trails; crossed trails remain consistently ordered.
            transparent.sort(Comparator.comparingDouble(Quad::distanceSquared).reversed());
            surfaces.sort(Comparator.comparingDouble(Quad::distanceSquared).reversed());
            ambientTransparent.sort(); ambientSurfaces.sort();
            // Accepted faces already determine the exact vertex count. Their arrays belong to this
            // extraction and can be handed off without growing or copying submitted storage.
            int translucentQuads = transparent.size() + ambientTransparent.size;
            Builder translucent = new Builder(MAX_TRANSLUCENT_VERTICES, translucentQuads * 6);
            pack(transparent, ambientTransparent, translucent, context);
            Builder surface = new Builder(MAX_TRANSLUCENT_VERTICES - translucentQuads * 6,
                    (surfaces.size() + ambientSurfaces.size) * 6);
            pack(surfaces, ambientSurfaces, surface, context);
            SceneGeometry geometry = new SceneGeometry(opaque.finish(), translucent.finish(), surface.finish());
            if (ambient instanceof AmbientSceneSnapshot.FaceView view) view.counters = grouped.trace.finish();
            completed = true;
            return geometry;
        } finally {
            queues.release(completed);
        }
    }

    /** Generated faces precede ambient faces in the original stable global sort. */
    private static void pack(List<Quad> generated, AmbientQueue ambient, Builder out, Context context) {
        int generatedIndex = 0, ambientIndex = 0;
        while (generatedIndex < generated.size() || ambientIndex < ambient.size) {
            if (ambientIndex == ambient.size || generatedIndex < generated.size()
                    && Double.compare(generated.get(generatedIndex).distanceSquared,
                    ambient.distance(ambientIndex)) >= 0) {
                out.quad(generated.get(generatedIndex++), context.camera);
            } else {
                int slot = ambient.slot(ambientIndex++);
                Object source=ambient.faces[slot];
                if(source instanceof PlanktonColumn column)
                    out.quad(column,ambient.compactFaces[slot],ambient.distances[slot],context,
                            ambient.shaderRoles==null?0:ambient.shaderRoles[slot]);
                else if(ambient.shaderRoles==null)out.quad((AmbientQuad)source,ambient.distances[slot],context);
                else out.quad((AmbientQuad)source,ambient.distances[slot],context,ambient.shaderRoles[slot]);
            }
        }
    }

    private static void bird(Builder out, SceneSnapshot.Bird bird, Context ctx) {
        if (!ctx.rangePolicy.allowsSpan(bird.previous(), bird.position(), bird.scale() * 3, ctx.camera)) return;
        Vec3d origin = bird.previous().lerp(bird.position(), ctx.partial);
        float alpha = bird.alpha() * ctx.fade(origin);
        if (alpha <= .002 || !ctx.visible(origin, origin, bird.scale() * 3)) return;
        int base = switch (bird.type()) {
            case GULL -> 0xfff3eee1;
            case RAPTOR -> 0xffa47543;
            case MIGRATING -> 0xff87938e;
            case SMALL -> new int[]{0xff539bc8, 0xffbb7045, 0xff8fba55, 0xff8672ae, 0xffc3a35c}[(int) Math.floorMod(bird.id(), 5)];
        };
        int breast = switch (bird.type()) {
            case GULL -> 0xfffff6e2;
            case RAPTOR -> 0xffe6c595;
            case MIGRATING -> 0xffc5b79b;
            case SMALL -> bird.id() % 2 == 0 ? 0xffedb77d : 0xffe1d8ab;
        };
        int wing = bird.type() == BirdType.GULL ? 0xffa5b7c5 : base;
        int tips = bird.type() == BirdType.GULL ? 0xff3e536a : shade(base, .55f);
        base = alpha(shade(base, ctx.daylight), alpha);
        breast = alpha(shade(breast, ctx.daylight), alpha);
        wing = alpha(shade(wing, ctx.daylight), alpha);
        tips = alpha(shade(tips, ctx.daylight), alpha);
        out.material = AmbientQuad.Material.FEATHER;
        Transform transform = new Transform(origin, bird.yaw(), bird.pitch(), bird.bank(), bird.scale());
        boolean distant = origin.distanceTo(ctx.camera) > 210;
        if (!distant) {
            for (int[] face : BODY_FACES) {
                out.triangle(transform.point(BODY[face[0]]), transform.point(BODY[face[1]]),
                        transform.point(BODY[face[2]]), face[1] == 3 || face[2] == 3 ? breast : base, ctx.camera);
            }
            // Tail shape follows the flight silhouette: a short, broad fan for a raptor,
            // a narrow gull tail and a forked small-bird tail, instead of the same triangle.
            double tailLength = switch (bird.type()) { case RAPTOR -> .76; case GULL -> .88; case MIGRATING -> 1.02; case SMALL -> .86; };
            double tailSpan = switch (bird.type()) { case RAPTOR -> .34; case GULL -> .19; case MIGRATING -> .18; case SMALL -> .25; };
            double tailCenter = bird.type() == BirdType.SMALL ? -.61 : -tailLength - .065;
            Vec3d tailRoot = transform.point(-.34, 0, 0), tailNotch = transform.point(tailCenter, .015, 0);
            out.triangle(tailRoot, transform.point(-tailLength, .015, -tailSpan), tailNotch, shade(base, .86f), ctx.camera);
            out.triangle(tailRoot, tailNotch, transform.point(-tailLength, .015, tailSpan), shade(base, .86f), ctx.camera);
            int beak = alpha(shade(bird.type() == BirdType.GULL ? 0xfff0be4c : 0xffd99a42, ctx.daylight), alpha);
            out.material = AmbientQuad.Material.BODY;
            out.triangle(transform.point(.58, .035, -.055), transform.point(.91, .005, 0),
                    transform.point(.58, .035, .055), beak, ctx.camera);
            for (int side : new int[]{-1, 1}) {
                int eye = alpha(0xff17232b, alpha);
                out.triangle(transform.point(.42, .095, side * .072), transform.point(.49, .072, side * .072),
                        transform.point(.42, .052, side * .085), eye, ctx.camera);
            }
            out.material = AmbientQuad.Material.FEATHER;
        }
        double reach = switch (bird.type()) { case RAPTOR -> 1.65; case GULL -> 1.45; case MIGRATING -> 1.35; case SMALL -> 1.05; };
        double tipSweep = switch (bird.type()) { case GULL -> -.78; case RAPTOR -> -.28; case MIGRATING -> -.37; case SMALL -> -.31; };
        double trailingChord = bird.type() == BirdType.RAPTOR ? -.57 : bird.type() == BirdType.GULL ? -.30 : -.38;
        for (int side : new int[]{-1, 1}) {
            double flap = bird.wingAngle() * (bird.type() == BirdType.SMALL ? 1.08 : bird.type() == BirdType.GULL ? .90 : 1);
            // Gulls hold an arched inner wing and swept pointed tips while gliding.
            // The broad raptor wing and compact small-bird wing keep distinct outlines
            // even in the distant two-triangle silhouette.
            double elbowY = Math.sin(flap) * reach * .58 + (bird.type() == BirdType.GULL ? .10 : 0);
            double elbowZ = Math.cos(flap) * reach * .58 * side;
            double tipY = elbowY + Math.sin(flap * .72 - (bird.type() == BirdType.GULL ? .26 : .12)) * reach * .45;
            double tipZ = elbowZ + Math.cos(flap * .72 - .12) * reach * .45 * side;
            Vec3d shoulder = transform.point(.18, .025, side * .09);
            Vec3d trailing = transform.point(-.32, .025, side * .12);
            Vec3d tip = transform.point(tipSweep, tipY, tipZ);
            if (distant) {
                out.triangle(shoulder, tip, trailing, base, ctx.camera);
            } else {
                Vec3d elbow = transform.point(.04, elbowY, elbowZ);
                Vec3d elbowBack = transform.point(trailingChord, elbowY, elbowZ * .96);
                out.triangle(shoulder, elbow, elbowBack, breast, wing, wing, ctx.camera);
                out.triangle(shoulder, elbowBack, trailing, breast, wing, base, ctx.camera);
                out.triangle(elbow, tip, elbowBack, wing, tips, tips, ctx.camera);
                // Separate tapered flight feathers and a light coverts band give the articulated
                // silhouette recognizable color and surface detail, including without shaders.
                for (int feather = 0; feather < 4; feather++) {
                    double f = (feather + .3) / 4;
                    Vec3d root = elbowBack.lerp(tip, f * .86);
                    Vec3d end = root.add(transform.point(-.12, -.006, side * .035).subtract(origin));
                    Vec3d next = elbowBack.lerp(tip, Math.min(1, f + .14));
                    out.triangle(root, end, next, feather % 2 == 0 ? tips : shade(tips, 1.2f), ctx.camera);
                }
                // The raptor's outermost trailing feather gives it a distinct broad silhouette.
                if (bird.type() == BirdType.RAPTOR) {
                    out.triangle(elbowBack, tip, transform.point(-.59, tipY - .03, tipZ * .93),
                            shade(base, .72f), ctx.camera);
                }
            }
        }
    }

    private static void aircraft(Builder out, SceneSnapshot.Aircraft aircraft, Context ctx) {
        if (!ctx.rangePolicy.allowsSpan(aircraft.previous(), aircraft.position(), 7, ctx.camera)) return;
        Vec3d origin = aircraft.previous().lerp(aircraft.position(), ctx.partial);
        float opacity = aircraft.alpha() * ctx.fade(origin);
        if (opacity < .002 || !ctx.visible(origin, origin, 7)) return;
        Transform t = new Transform(origin, aircraft.yaw(), 0, 0, 1.2);
        int body = alpha(shade(0xff7c8891, ctx.daylight), opacity);
        out.material = AmbientQuad.Material.BODY;
        // Six original flat silhouette triangles, deliberately tiny at cruising altitude.
        out.triangle(t.point(1.2, 0, 0), t.point(-.9, 0, -.12), t.point(-.9, 0, .12), body, ctx.camera);
        out.triangle(t.point(.25, 0, 0), t.point(-.36, 0, -1.15), t.point(-.5, 0, 0), body, ctx.camera);
        out.triangle(t.point(.25, 0, 0), t.point(-.36, 0, 1.15), t.point(-.5, 0, 0), body, ctx.camera);
        out.triangle(t.point(-.65, 0, 0), t.point(-1.08, 0, -.42), t.point(-1.03, 0, .42), body, ctx.camera);
        out.triangle(t.point(-.55, 0, 0), t.point(-1.02, .40, 0), t.point(-1.1, 0, 0), body, ctx.camera);
        int stripe = alpha(shade(0xff5fa7c5, ctx.daylight), opacity);
        out.triangle(t.point(.9, .012, -.035), t.point(-.8, .012, -.04), t.point(-.8, .012, .04), stripe, ctx.camera);
    }

    private static void trail(List<Quad> out, SceneSnapshot.Trail trail, Context ctx) {
        var segments = trail.segments();
        int count = Math.min(segments.size(), 192);
        if (count < 2) return;
        if (ctx.rangePolicy.nearbyOnly()) {
            for (int i = 0; i < count; i++) {
                var knot = segments.get(i);
                if (!ctx.rangePolicy.allowsSpan(knot.previous(), knot.position(), knot.width() * 2, ctx.camera)) return;
            }
        }
        Vec3d[] points = new Vec3d[count];
        Vec3d[][] bands = new Vec3d[count][4];
        int[] colors = new int[count];
        for (int i = 0; i < count; i++) points[i] = segments.get(i).previous().lerp(segments.get(i).position(), ctx.partial);
        for (int i = 0; i < count; i++) {
            var knot = segments.get(i);
            Vec3d tangent = points[Math.min(count - 1, i + 1)].subtract(points[Math.max(0, i - 1)]);
            Vec3d side = cross(tangent, points[i].subtract(ctx.camera)).normalized();
            if (side.lengthSquared() < 1e-10) side = new Vec3d(-tangent.z(), 0, tangent.x()).normalized();
            // Evaluate every shared knot once. Adjacent ribbons now have identical edges
            // and alpha, avoiding the old segment-index opacity seams on curved trails.
            double noise = points[i].x() * .085 + points[i].z() * .063 + trail.id() * .73;
            double taper = count <= 3 ? .55 : Math.min(1, Math.min(i / 3.0, (count - 1 - i) / 2.0));
            double left = knot.width() * (.78 + .22 * Math.sin(noise)) * (.14 + .86 * taper);
            double right = knot.width() * (.80 + .20 * Math.sin(noise * 1.31 + 2)) * (.14 + .86 * taper);
            bands[i][0] = points[i].subtract(side.multiply(left));
            bands[i][1] = points[i].subtract(side.multiply(left * .52));
            bands[i][2] = points[i].add(side.multiply(right * .52));
            bands[i][3] = points[i].add(side.multiply(right));
            float breakup = (float)(.72 + .28 * Math.sin(noise * .79));
            int rgb = rgb(1, 1 - knot.warmth() * .16f, 1 - knot.warmth() * .31f);
            colors[i] = alpha(rgb, knot.alpha() * ctx.fade(points[i]) * breakup * (float)taper);
        }
        for (int i = 1; i < count; i++) {
            var previous = segments.get(i - 1);
            var current = segments.get(i);
            if (points[i - 1].distanceTo(points[i]) < 1e-8) continue;
            if (!ctx.visible(points[i - 1], points[i], Math.max(previous.width(), current.width()) * 2)) continue;
            for (int band = 0; band < 3; band++) {
                int ca = colors[i - 1], cb = colors[i];
                addQuad(out, bands[i - 1][band], bands[i][band], bands[i][band + 1], bands[i - 1][band + 1],
                        band == 0 ? ca & 0xffffff : ca, band == 0 ? cb & 0xffffff : cb,
                        band == 2 ? cb & 0xffffff : cb, band == 2 ? ca & 0xffffff : ca, ctx);
            }
        }
    }

    private static void meteor(List<Quad> out, SceneSnapshot.Meteor meteor, Context ctx) {
        if (!ctx.rangePolicy.allowsSpan(meteor.previous(), meteor.position(), 4, ctx.camera)
                || !ctx.rangePolicy.allowsSpan(meteor.tail(), meteor.tail(), 4, ctx.camera)) return;
        Vec3d head = meteor.previous().lerp(meteor.position(), ctx.partial);
        if (!ctx.visible(head, meteor.tail(), 4)) return;
        float opacity = meteor.alpha() * ctx.fade(head);
        Vec3d tail = meteor.tail();
        ribbon(out, tail, head, .05, .52, alpha(0xff8cbfff, 0), alpha(0xffd9f3ff, opacity), ctx);
        ribbon(out, tail.lerp(head, .3), head, .15, 1.5,
                alpha(0xff68a3fa, 0), alpha(0xff94cdff, opacity * .17f), ctx);
    }

    private static void satellites(List<Quad> out, List<SceneSnapshot.Satellite> passes, Context ctx) {
        // Distant-terrain depth is not established by ordinary nearby depth testing.
        if (ctx.rangePolicy.nearbyOnly()) return;
        int points = 0, trains = 0, singles = 0;
        for (var pass : passes) {
            int count = pass.lights().size();
            if (pass.train() ? trains >= 1 || count < 8 || count > 12 : singles >= 2 || count != 1) continue;
            // Reserve both complete layers for every member before any per-point culling.
            if (points + count > 16 || out.size() + count * 2 > MAX_QUADS) continue;
            boolean valid = true;
            for (var light : pass.lights()) {
                if (light.previous() == null || light.position() == null
                        || !light.previous().isFinite() || !light.position().isFinite()
                        || !Float.isFinite(light.alpha()) || light.alpha() < 0 || light.alpha() > 1
                        || !ctx.rangePolicy.allowsSpan(light.previous(), light.position(), .32, ctx.camera)) {
                    valid = false; break;
                }
            }
            if (!valid) continue;
            points += count;
            if (pass.train()) trains++; else singles++;
            for (var light : pass.lights()) satelliteLight(out, light, ctx);
        }
    }

    private static void satelliteLight(List<Quad> out, SceneSnapshot.SatelliteLight light, Context ctx) {
        if (light.alpha() <= .002 || !ctx.visible(light.previous(), light.position(), .32)) return;
        Vec3d position = light.previous().lerp(light.position(), ctx.partial);
        Vec3d normal = position.subtract(ctx.camera).normalized();
        if (normal.lengthSquared() < 1e-10) return;
        Vec3d right = cross(normal, new Vec3d(0, 1, 0)).normalized();
        if (right.lengthSquared() < 1e-10) right = new Vec3d(1, 0, 0);
        Vec3d up = cross(right, normal).normalized();
        // Fixed world-space radii, steady pale light; no screen-space size/range substitution.
        satelliteDisc(out, position, right, up, .22, alpha(0xffe4edff, light.alpha() * .25f), ctx);
        satelliteDisc(out, position, right, up, .075, alpha(0xfffff7e9, light.alpha()), ctx);
    }

    private static void satelliteDisc(List<Quad> out, Vec3d center, Vec3d right, Vec3d up,
                                      double radius, int color, Context ctx) {
        Vec3d x = right.multiply(radius), y = up.multiply(radius);
        addQuad(out, center.subtract(x).subtract(y), center.add(x).subtract(y),
                center.add(x).add(y), center.subtract(x).add(y), color, color, color, color,
                ctx, AmbientQuad.Material.GLOW);
    }

    private static void ribbon(List<Quad> out, Vec3d a, Vec3d b, double widthA, double widthB,
                               int ca, int cb, Context ctx) {
        Vec3d delta = b.subtract(a);
        Vec3d side = cross(delta, a.lerp(b, .5).subtract(ctx.camera)).normalized();
        if (side.lengthSquared() < 1e-10) side = new Vec3d(-delta.z(), 0, delta.x()).normalized();
        if (side.lengthSquared() < 1e-10) return;
        // Three cross-width bands feather the silhouette without textures or shader-pack requirements.
        double[] fractions = {-1, -.55, .55, 1};
        for (int band = 0; band < 3; band++) {
            Vec3d al = a.add(side.multiply(widthA * fractions[band]));
            Vec3d ar = a.add(side.multiply(widthA * fractions[band + 1]));
            Vec3d bl = b.add(side.multiply(widthB * fractions[band]));
            Vec3d br = b.add(side.multiply(widthB * fractions[band + 1]));
            addQuad(out, al, bl, br, ar, band == 0 ? ca & 0xffffff : ca,
                    band == 0 ? cb & 0xffffff : cb, band == 2 ? cb & 0xffffff : cb,
                    band == 2 ? ca & 0xffffff : ca, ctx);
        }
    }

    private static void rainbow(List<Quad> out, SceneSnapshot.Rainbow rainbow, Context ctx) {
        final int arcs = 64, bands = 21;
        double width = rainbow.radius() * .065;
        double sx = -Math.sin(rainbow.yaw()), sz = Math.cos(rainbow.yaw());
        for (int band = 0; band < bands; band++) {
            double t0 = (double) band / bands, t1 = (double) (band + 1) / bands;
            double r0 = rainbow.radius() + width * (.5 - t0);
            double r1 = rainbow.radius() + width * (.5 - t1);
            int c0 = alpha(spectrum(t0), rainbow.alpha() * (float) Math.pow(Math.sin(Math.PI * t0), .5));
            int c1 = alpha(spectrum(t1), rainbow.alpha() * (float) Math.pow(Math.sin(Math.PI * t1), .5));
            for (int arc = 0; arc < arcs; arc++) {
                double a0 = Math.PI * arc / arcs, a1 = Math.PI * (arc + 1) / arcs;
                Vec3d p0 = arc(rainbow.center(), r0, a0, sx, sz);
                Vec3d p1 = arc(rainbow.center(), r0, a1, sx, sz);
                Vec3d p2 = arc(rainbow.center(), r1, a1, sx, sz);
                Vec3d p3 = arc(rainbow.center(), r1, a0, sx, sz);
                // Horizon ends dissolve; broad bands stay translucent, never opaque neon.
                float end0 = (float) Math.min(1, Math.sin(a0) * 5);
                float end1 = (float) Math.min(1, Math.sin(a1) * 5);
                addQuad(out, p0, p1, p2, p3, multiplyAlpha(c0, end0), multiplyAlpha(c0, end1),
                        multiplyAlpha(c1, end1), multiplyAlpha(c1, end0), ctx);
            }
        }
    }

    private static Vec3d arc(Vec3d center, double radius, double angle, double sx, double sz) {
        double side = Math.cos(angle) * radius;
        return center.add(sx * side, Math.sin(angle) * radius, sz * side);
    }

    private static void aurora(List<Quad> out, SceneSnapshot.Aurora aurora, Context ctx) {
        final int columns = 64, rows = 8;
        for (int row = 0; row < rows; row++) {
            double v0 = (double) row / rows, v1 = (double) (row + 1) / rows;
            for (int column = 0; column < columns; column++) {
                double u0 = (double) column / columns, u1 = (double) (column + 1) / columns;
                Vec3d a = auroraPoint(aurora, u0, v0), b = auroraPoint(aurora, u1, v0);
                Vec3d c = auroraPoint(aurora, u1, v1), d = auroraPoint(aurora, u0, v1);
                addQuad(out, a, b, c, d, auroraColor(aurora, u0, v0), auroraColor(aurora, u1, v0),
                        auroraColor(aurora, u1, v1), auroraColor(aurora, u0, v1), ctx);
            }
        }
    }

    private static Vec3d auroraPoint(SceneSnapshot.Aurora aurora, double u, double v) {
        double angle = (u - .5) * 2.5;
        double sway = Math.sin(u * 17 + aurora.phase() * .25) * .07
                + Math.sin(u * 31 - aurora.phase() * .12) * .025;
        double side = (u - .5) * aurora.radius() * 2;
        double forward = (Math.cos(angle) - .7 + sway) * aurora.radius() * .35;
        double height = (v * (.30 + .05 * Math.sin(u * 11 + aurora.phase() * .15))
                + .035 * Math.sin(u * 19 + aurora.phase() * .2)) * aurora.radius();
        double sin = Math.sin(aurora.yaw()), cos = Math.cos(aurora.yaw());
        return aurora.center().add(cos * forward - sin * side, height, sin * forward + cos * side);
    }

    private static int auroraColor(SceneSnapshot.Aurora aurora, double u, double v) {
        double purple = Math.pow(v, 1.6);
        int rgb = rgb((float) (.19 + purple * .43), (float) (.94 - purple * .60),
                (float) (.55 + purple * .38));
        float ray = (float) (.61 + .39 * Math.pow(Math.sin(u * 119 + aurora.phase() * .15), 2));
        float edges = (float) (Math.pow(Math.sin(Math.PI * u), .65) * Math.sin(Math.PI * v));
        return alpha(rgb, aurora.alpha() * ray * edges);
    }

    private static void addQuad(List<Quad> out, Vec3d a, Vec3d b, Vec3d c, Vec3d d,
                                int ca, int cb, int cc, int cd, Context ctx) {
        addQuad(out, a, b, c, d, ca, cb, cc, cd, ctx, AmbientQuad.Material.PLAIN);
    }
    private static void addQuad(List<Quad> out, Vec3d a, Vec3d b, Vec3d c, Vec3d d,
                                int ca, int cb, int cc, int cd, Context ctx, AmbientQuad.Material material) {
        addQuad(out, a, b, c, d, ca, cb, cc, cd, ctx, material, 0);
    }
    private static void addQuad(List<Quad> out, Vec3d a, Vec3d b, Vec3d c, Vec3d d,
                                int ca, int cb, int cc, int cd, Context ctx, AmbientQuad.Material material, int frame) {
        addQuad(out, a, b, c, d, ca, cb, cc, cd, ctx, material, frame, false);
    }
    private static void addQuad(List<Quad> out, Vec3d a, Vec3d b, Vec3d c, Vec3d d,
                                int ca, int cb, int cc, int cd, Context ctx, AmbientQuad.Material material, int frame,
                                boolean rangeValidated) {
        addQuad(out, a, b, c, d, ca, cb, cc, cd, ctx, material, frame, rangeValidated, null);
    }
    private static void addQuad(List<Quad> out, Vec3d a, Vec3d b, Vec3d c, Vec3d d,
                                int ca, int cb, int cc, int cd, Context ctx, AmbientQuad.Material material, int frame,
                                boolean rangeValidated, AmbientQuad.UvRect uvRect) {
        if (out.size() >= MAX_QUADS || (ca | cb | cc | cd) >>> 24 == 0 || !finite(a, b, c, d)) return;
        if ((!rangeValidated && !ctx.rangePolicy.allowsQuad(a, b, c, d, ctx.camera)) || !ctx.visible(a, b, c, d)) return;
        double x = (a.x() + b.x() + c.x() + d.x()) * .25 - ctx.camera.x();
        double y = (a.y() + b.y() + c.y() + d.y()) * .25 - ctx.camera.y();
        double z = (a.z() + b.z() + c.z() + d.z()) * .25 - ctx.camera.z();
        double distanceSquared = x * x + y * y + z * z;
        // Cloud bodies occupy the sky range even when terrain render distance is low.
        // Fading them at the terrain cutoff reveals all far-side surfaces like stacked glass.
        double far = material == AmbientQuad.Material.CLOUD ? Math.max(512, ctx.far) : ctx.far;
        float fade = (float) Math.clamp((far - Math.sqrt(distanceSquared)) / (far * .22), 0, 1);
        if (fade < .002) return;
        out.add(new Quad(a, b, c, d, multiplyAlpha(ca, fade), multiplyAlpha(cb, fade),
                multiplyAlpha(cc, fade), multiplyAlpha(cd, fade), distanceSquared, material, frame, uvRect));
    }

    private static boolean finite(Vec3d a, Vec3d b, Vec3d c) {
        return a != null && a.isFinite() && b != null && b.isFinite() && c != null && c.isFinite();
    }

    private static boolean finite(Vec3d a, Vec3d b, Vec3d c, Vec3d d) {
        return finite(a, b, c) && d != null && d.isFinite();
    }

    private static boolean finite(double x, double y, double z) {
        return Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(z);
    }

    private static Vec3d cross(Vec3d a, Vec3d b) {
        return new Vec3d(a.y() * b.z() - a.z() * b.y(), a.z() * b.x() - a.x() * b.z(),
                a.x() * b.y() - a.y() * b.x());
    }

    private static int spectrum(double t) {
        // Smooth original seven-color spectrum, with restrained saturation for vanilla skies.
        double hue = t * .77 * 6;
        int sector = (int) hue;
        float f = (float) (hue - sector), low = .35f, q = 1 - .65f * f, p = low + .65f * f;
        return switch (sector) {
            case 0 -> rgb(1, p, low); case 1 -> rgb(q, 1, low); case 2 -> rgb(low, 1, p);
            case 3 -> rgb(low, q, 1); case 4 -> rgb(p, low, 1); default -> rgb(1, low, q);
        };
    }

    private static int rgb(float r, float g, float b) {
        return 0xff000000 | Math.clamp((int) (r * 255), 0, 255) << 16
                | Math.clamp((int) (g * 255), 0, 255) << 8 | Math.clamp((int) (b * 255), 0, 255);
    }
    private static int alpha(int color, float opacity) {
        return Math.clamp((int) (opacity * 255), 0, 255) << 24 | color & 0xffffff;
    }
    private static int multiplyAlpha(int color, float factor) { return alpha(color, (color >>> 24) / 255f * factor); }
    private static int shade(int color, float factor) {
        return color & 0xff000000 | (int) (((color >>> 16) & 255) * factor) << 16
                | (int) (((color >>> 8) & 255) * factor) << 8 | (int) ((color & 255) * factor);
    }

    private record Context(Vec3d camera, Frustum frustum, double far, double partial, float daylight, RenderRangePolicy rangePolicy) {
        float fade(Vec3d point) { return fadeDistance(point.distanceTo(camera)); }
        float fadeDistance(double distance) {
            return (float) Math.clamp((far - distance) / (far * .22), 0, 1);
        }
        boolean visible(Vec3d a, Vec3d b, double radius) {
            if (frustum == null) return true;
            return frustum.isVisible(new AABB(Math.min(a.x(), b.x()) - radius, Math.min(a.y(), b.y()) - radius,
                    Math.min(a.z(), b.z()) - radius, Math.max(a.x(), b.x()) + radius,
                    Math.max(a.y(), b.y()) + radius, Math.max(a.z(), b.z()) + radius));
        }
        boolean visible(Vec3d a, Vec3d b, Vec3d c, Vec3d d) {
            if (frustum == null) return true;
            return frustum.isVisible(new AABB(Math.min(Math.min(a.x(), b.x()), Math.min(c.x(), d.x())),
                    Math.min(Math.min(a.y(), b.y()), Math.min(c.y(), d.y())),
                    Math.min(Math.min(a.z(), b.z()), Math.min(c.z(), d.z())),
                    Math.max(Math.max(a.x(), b.x()), Math.max(c.x(), d.x())),
                    Math.max(Math.max(a.y(), b.y()), Math.max(c.y(), d.y())),
                    Math.max(Math.max(a.z(), b.z()), Math.max(c.z(), d.z()))));
        }
        boolean visible(double ax, double ay, double az, double bx, double by, double bz,
                        double cx, double cy, double cz, double dx, double dy, double dz) {
            if (frustum == null) return true;
            return frustum.isVisible(new AABB(Math.min(Math.min(ax, bx), Math.min(cx, dx)),
                    Math.min(Math.min(ay, by), Math.min(cy, dy)), Math.min(Math.min(az, bz), Math.min(cz, dz)),
                    Math.max(Math.max(ax, bx), Math.max(cx, dx)), Math.max(Math.max(ay, by), Math.max(cy, dy)),
                    Math.max(Math.max(az, bz), Math.max(cz, dz))));
        }
    }
    private record Quad(Vec3d a, Vec3d b, Vec3d c, Vec3d d, int ca, int cb, int cc, int cd,
                        double distanceSquared, AmbientQuad.Material material, int frame, AmbientQuad.UvRect uvRect) { }

    private static QueueScratch acquireQueues() {
        QueueScratch cached = QUEUES.get();
        if (cached == null) {
            cached = new QueueScratch(true);
            QUEUES.set(cached);
        }
        // A source-list/frustum callback may recursively extract on this same thread.
        // Nested storage is scoped to that call and never grows the retained pool.
        QueueScratch selected = cached.leased ? new QueueScratch(false) : cached;
        selected.acquire(); return selected;
    }

    /** Invalidate capacity reuse without ever clearing another extraction's active inputs. */
    static void invalidateExtractionScratch() {
        long epoch = QUEUE_EPOCH.incrementAndGet();
        QueueScratch cached = QUEUES.get(); // Lifecycle-only threads create no queue storage.
        if (cached != null) cached.invalidate(epoch);
    }

    /** One retained pair per extraction thread. Idle storage has only null references and primitive values. */
    private static final class QueueScratch {
        final AmbientQueue transparent = new AmbientQueue(), surfaces = new AmbientQueue();
        final long owner = Thread.currentThread().threadId();
        final boolean cached;
        long epoch = QUEUE_EPOCH.get();
        boolean leased, discardOnReturn;
        QueueScratch(boolean cached) { this.cached = cached; }
        private void owner() {
            if (Thread.currentThread().threadId() != owner) throw new IllegalStateException("Extraction scratch moved between threads");
        }
        void acquire() {
            owner();
            if (leased) throw new IllegalStateException("Extraction scratch is already leased");
            long current = QUEUE_EPOCH.get();
            if (epoch != current) discard(current);
            leased = true;
        }
        void invalidate(long current) {
            owner();
            if (leased) discardOnReturn = true;
            else discard(current);
        }
        void release(boolean completed) {
            owner();
            if (!leased) throw new IllegalStateException("Extraction scratch is not leased");
            transparent.clearUsed(); surfaces.clearUsed(); leased = false;
            long current = QUEUE_EPOCH.get();
            // Failed growth/sort/packing may have only partially updated queue capacity.
            // Keep no such storage for the next extraction, including an exceptional exit.
            if (!completed || !cached || discardOnReturn || epoch != current) discard(current);
        }
        private void discard(long current) {
            transparent.discard(); surfaces.discard(); epoch = current; discardOnReturn = false;
        }
    }

    /** Leased extraction-local references and primitive keys; none of this storage reaches submitted state. */
    private static final class AmbientQueue {
        Object[] faces;
        byte[] compactFaces;
        double[] distances;
        int[] order;
        byte[] shaderRoles;
        private int[] sortIndices, sortScratch;
        int size;

        // The historical no-argument constructor deliberately remains a cold, standalone queue.
        private AmbientQueue() { }

        private void clearUsed() {
            if (faces != null) Arrays.fill(faces, 0, Math.min(size, faces.length), null);
            size = 0; order = null;
        }
        private void discard() {
            clearUsed(); faces = null; distances = null; compactFaces = null; shaderRoles = null;
            sortIndices = null; sortScratch = null;
        }

        void add(AmbientQuad q, int generatedSize, Context context) {
            add(q,generatedSize,context,(byte)0);
        }
        void add(AmbientQuad q,int generatedSize,Context context,byte shaderRole) {
            Vec3d a = q.a(), b = q.b(), c = q.c(), d = q.d();
            AmbientQuad.Previous previous = q.previous();
            if (previous == null && !finite(a, b, c, d)) return;
            double t = Math.clamp(context.partial, 0, 1);
            double ax = previous == null ? a.x() : previous.a().x() + (a.x() - previous.a().x()) * t;
            double ay = previous == null ? a.y() : previous.a().y() + (a.y() - previous.a().y()) * t;
            double az = previous == null ? a.z() : previous.a().z() + (a.z() - previous.a().z()) * t;
            double bx = previous == null ? b.x() : previous.b().x() + (b.x() - previous.b().x()) * t;
            double by = previous == null ? b.y() : previous.b().y() + (b.y() - previous.b().y()) * t;
            double bz = previous == null ? b.z() : previous.b().z() + (b.z() - previous.b().z()) * t;
            double cx = previous == null ? c.x() : previous.c().x() + (c.x() - previous.c().x()) * t;
            double cy = previous == null ? c.y() : previous.c().y() + (c.y() - previous.c().y()) * t;
            double cz = previous == null ? c.z() : previous.c().z() + (c.z() - previous.c().z()) * t;
            double dx = previous == null ? d.x() : previous.d().x() + (d.x() - previous.d().x()) * t;
            double dy = previous == null ? d.y() : previous.d().y() + (d.y() - previous.d().y()) * t;
            double dz = previous == null ? d.z() : previous.d().z() + (d.z() - previous.d().z()) * t;
            if (!finite(ax, ay, az) || !finite(bx, by, bz) || !finite(cx, cy, cz) || !finite(dx, dy, dz)) return;
            int ca = q.argb(), cb = q.colorB(), cc = q.colorC(), cd = q.colorD();
            if (!q.emissive()) {
                ca = shade(ca, context.daylight); cb = shade(cb, context.daylight);
                cc = shade(cc, context.daylight); cd = shade(cd, context.daylight);
            }
            if (generatedSize + size >= MAX_QUADS || (ca | cb | cc | cd) >>> 24 == 0) return;
            if (!context.visible(ax, ay, az, bx, by, bz, cx, cy, cz, dx, dy, dz)) return;
            double x = (ax + bx + cx + dx) * .25 - context.camera.x();
            double y = (ay + by + cy + dy) * .25 - context.camera.y();
            double z = (az + bz + cz + dz) * .25 - context.camera.z();
            double distanceSquared = x * x + y * y + z * z;
            double far = q.material() == AmbientQuad.Material.CLOUD ? Math.max(512, context.far) : context.far;
            float fade = (float) Math.clamp((far - Math.sqrt(distanceSquared)) / (far * .22), 0, 1);
            if (fade < .002) return;
            append(q,-1,distanceSquared,shaderRole);
        }

        void add(PlanktonColumn column,int face,int generatedSize,Context context,byte shaderRole) {
            double ax=column.coordinate(face,0,0),ay=column.coordinate(face,0,1),az=column.coordinate(face,0,2);
            double bx=column.coordinate(face,1,0),by=column.coordinate(face,1,1),bz=column.coordinate(face,1,2);
            double cx=column.coordinate(face,2,0),cy=column.coordinate(face,2,1),cz=column.coordinate(face,2,2);
            double dx=column.coordinate(face,3,0),dy=column.coordinate(face,3,1),dz=column.coordinate(face,3,2);
            if(!finite(ax,ay,az) || !finite(bx,by,bz) || !finite(cx,cy,cz) || !finite(dx,dy,dz))return;
            int color=column.color(face);
            if(generatedSize+size>=MAX_QUADS || color>>>24==0)return;
            if(!context.visible(ax,ay,az,bx,by,bz,cx,cy,cz,dx,dy,dz))return;
            // Keep the corner-sum order rather than substituting the procedural center.
            double x=(ax+bx+cx+dx)*.25-context.camera.x();
            double y=(ay+by+cy+dy)*.25-context.camera.y();
            double z=(az+bz+cz+dz)*.25-context.camera.z();
            double distanceSquared=x*x+y*y+z*z;
            float fade=(float)Math.clamp((context.far-Math.sqrt(distanceSquared))/(context.far*.22),0,1);
            if(fade<.002)return;
            append(column,face,distanceSquared,shaderRole);
        }

        private void append(Object source,int face,double distanceSquared,byte shaderRole) {
            if (faces == null || size == faces.length) {
                int capacity = Math.min(MAX_QUADS, faces == null ? 16 : faces.length * 2);
                faces = faces == null ? new Object[capacity] : Arrays.copyOf(faces, capacity);
                distances = distances == null ? new double[capacity] : Arrays.copyOf(distances, capacity);
                if(compactFaces!=null)compactFaces=Arrays.copyOf(compactFaces,capacity);
                if(shaderRoles!=null)shaderRoles=Arrays.copyOf(shaderRoles,capacity);
            }
            if(face>=0 && compactFaces==null)compactFaces=new byte[faces.length];
            if(compactFaces!=null)compactFaces[size]=(byte)face;
            if(shaderRoles==null && shaderRole!=0)shaderRoles=new byte[faces.length];
            if(shaderRoles!=null)shaderRoles[size]=shaderRole;
            faces[size] = source; distances[size++] = distanceSquared;
        }

        int slot(int index) { return order == null ? index : order[index]; }
        double distance(int index) { return distances[slot(index)]; }

        /** Stable descending Double.compare order, including equal keys, NaNs and signed zero. */
        void sort() {
            if (size < 2) { order = null; return; }
            if (sortIndices == null || sortScratch == null || sortIndices.length < size || sortScratch.length < size) {
                int capacity = Math.min(MAX_QUADS, Math.max(size, sortIndices == null ? 16 : sortIndices.length * 2));
                int[] nextIndices = new int[capacity], nextScratch = new int[capacity];
                sortIndices = nextIndices; sortScratch = nextScratch;
            }
            int[] sorted = sortIndices, scratch = sortScratch;
            for (int i = 0; i < size; i++) sorted[i] = i;
            for (int width = 1; width < size; width *= 2) {
                for (int start = 0; start < size; start += width * 2) {
                    int mid = Math.min(start + width, size), end = Math.min(start + width * 2, size);
                    int left = start, right = mid;
                    for (int target = start; target < end; target++) {
                        if (right == end || left < mid
                                && Double.compare(distances[sorted[left]], distances[sorted[right]]) >= 0)
                            scratch[target] = sorted[left++];
                        else scratch[target] = sorted[right++];
                    }
                }
                int[] swap = sorted; sorted = scratch; scratch = swap;
            }
            order = sorted;
        }
    }

    private static final class Transform {
        final Vec3d origin;
        final double cy, sy, cp, sp, cb, sb, scale;
        Transform(Vec3d origin, double yaw, double pitch, double bank, double scale) {
            this.origin = origin; this.scale = scale;
            cy = Math.cos(yaw); sy = Math.sin(yaw); cp = Math.cos(pitch); sp = Math.sin(pitch);
            cb = Math.cos(bank); sb = Math.sin(bank);
        }
        Vec3d point(double[] vertex) { return point(vertex[0], vertex[1], vertex[2]); }
        Vec3d point(double x, double y, double z) {
            double by = y * cb - z * sb, bz = y * sb + z * cb;
            double px = x * cp - by * sp, py = x * sp + by * cp;
            return origin.add((px * cy - bz * sy) * scale, py * scale, (px * sy + bz * cy) * scale);
        }
    }

    static final class Packed {
        private final float[] positions;
        private final int[] colors;
        private final float[] uv;
        /** Null preserves legacy fullbright input. A byte packs block/sky nibbles for one triangle. */
        private final byte[] shaderLight;
        /** Optional producer roles, one per complete triangle. Null retains legacy metadata. */
        private final byte[] shaderRoles;
        Packed(float[] positions, int[] colors) {
            this(positions, colors, defaultUv(colors.length));
        }
        Packed(float[] positions, int[] colors, float[] uv) { this(positions, colors, uv, null); }
        Packed(float[] positions, int[] colors, float[] uv, byte[] shaderLight) {
            this(positions,colors,uv,shaderLight,null);
        }
        Packed(float[] positions,int[] colors,float[] uv,byte[] shaderLight,byte[] shaderRoles) {
            if (shaderLight != null && shaderLight.length != (colors.length + 2) / 3)
                throw new IllegalArgumentException("Shader light must have one entry per triangle");
            if(shaderRoles!=null) {
                if(shaderRoles.length!=(colors.length+2)/3)throw new IllegalArgumentException("Shader roles must have one entry per triangle");
                for(byte role:shaderRoles)if(!ShaderMaterialRoles.validCode(role))throw new IllegalArgumentException("Unknown shader role");
            }
            this.positions = positions; this.colors = colors; this.uv = uv; this.shaderLight = shaderLight;
            this.shaderRoles=shaderRoles;
        }
        private static float[] defaultUv(int count) {
            float[] uv = new float[count * 2];
            for (int i = 0; i < count; i++) {
                uv[i * 2] = MaterialAtlas.u(AmbientQuad.Material.PLAIN, i % 3 == 1 ? 1 : 0);
                uv[i * 2 + 1] = MaterialAtlas.v(AmbientQuad.Material.PLAIN, i % 3 == 2 ? 1 : 0);
            }
            return uv;
        }
        int vertexCount() { return colors.length; }
        boolean hasShaderRoles() { return shaderRoles!=null; }
        ShaderMaterialRoles.Role roleAtTriangle(int triangle) {
            if(triangle<0 || triangle>=(colors.length+2)/3)throw new IndexOutOfBoundsException(triangle);
            return shaderRoles==null ? ShaderMaterialRoles.Role.LEGACY : ShaderMaterialRoles.fromCode(shaderRoles[triangle]);
        }
        int vertexCountForRole(ShaderMaterialRoles.Role role) {
            java.util.Objects.requireNonNull(role,"role");
            if(shaderRoles==null)return role==ShaderMaterialRoles.Role.LEGACY ? colors.length : 0;
            int count=0;
            for(int i=0;i<shaderRoles.length;i++)if(ShaderMaterialRoles.fromCode(shaderRoles[i])==role)count+=Math.min(3,colors.length-i*3);
            return count;
        }
        void emit(VertexConsumer buffer) {
            for (int i = 0; i < colors.length; i++) {
                buffer.addVertex(positions[i * 3], positions[i * 3 + 1], positions[i * 3 + 2])
                        .setColor(colors[i]).setUv(uv[i * 2], uv[i * 2 + 1]);
            }
        }
        void emitLod(VertexConsumer buffer, org.joml.Matrix4fc projection) {
            for (int i = 0; i < colors.length; i++) {
                float x = positions[i * 3], y = positions[i * 3 + 1], z = positions[i * 3 + 2];
                float clipZ = projection.m02() * x + projection.m12() * y + projection.m22() * z + projection.m32();
                float clipW = projection.m03() * x + projection.m13() * y + projection.m23() * z + projection.m33();
                buffer.addVertex(x, y, z).setColor(colors[i]).setUv(uv[i * 2], uv[i * 2 + 1]).setUv3(clipZ, clipW);
            }
        }
        void emitIrisParticle(VertexConsumer buffer) {
            for (int i = 0; i < colors.length; i++) {
                int light = shaderLight == null ? 0xff : Byte.toUnsignedInt(shaderLight[i / 3]);
                buffer.addVertex(positions[i * 3], positions[i * 3 + 1], positions[i * 3 + 2])
                        .setColor(colors[i]).setUv(uv[i * 2], uv[i * 2 + 1]).setUv2((light & 15) << 4, light & 0xf0);
            }
        }
        void emitIrisEntity(VertexConsumer buffer) {
            for (int triangle = 0; triangle + 2 < colors.length; triangle += 3) {
                int offset = triangle * 3;
                double ax = positions[offset + 3] - positions[offset];
                double ay = positions[offset + 4] - positions[offset + 1];
                double az = positions[offset + 5] - positions[offset + 2];
                double bx = positions[offset + 6] - positions[offset];
                double by = positions[offset + 7] - positions[offset + 1];
                double bz = positions[offset + 8] - positions[offset + 2];
                double nx = ay * bz - az * by, ny = az * bx - ax * bz, nz = ax * by - ay * bx;
                double length = Math.sqrt(nx * nx + ny * ny + nz * nz);
                if (length > 1e-12 && Double.isFinite(length)) { nx /= length; ny /= length; nz /= length; }
                else { nx = 0; ny = 1; nz = 0; }
                int light = shaderLight == null ? 0xff : Byte.toUnsignedInt(shaderLight[triangle / 3]);
                for (int corner = 0; corner < 3; corner++) {
                    int vertex = triangle + corner;
                    // The same atlas UVs are used on vanilla and Iris, with finite PBR tangents.
                    buffer.addVertex(positions[vertex * 3], positions[vertex * 3 + 1], positions[vertex * 3 + 2])
                            .setColor(colors[vertex]).setUv(uv[vertex * 2], uv[vertex * 2 + 1])
                            .setOverlay(OverlayTexture.NO_OVERLAY).setUv2((light & 15) << 4, light & 0xf0)
                            .setNormal((float) nx, (float) ny, (float) nz);
                }
            }
        }

        /** Complete-triangle selection runs after the original admission, sort and packed storage. */
        int selectedVertexCount(int roleMask) {
            checkRoleMask(roleMask);
            int count = 0;
            for (int triangle = 0; triangle + 2 < colors.length; triangle += 3)
                if (selectedTriangle(triangle / 3, roleMask)) count += 3;
            return count;
        }
        private static void checkRoleMask(int roleMask) {
            if ((roleMask & ~FrameMaterialPolicy.ALL_ROLES) != 0)
                throw new IllegalArgumentException("Unknown material role mask");
        }
        private boolean selectedTriangle(int triangle, int roleMask) {
            int role = shaderRoles == null ? 0 : Byte.toUnsignedInt(shaderRoles[triangle]);
            return (roleMask & (1 << role)) != 0;
        }
        int emitNativeSelected(VertexConsumer buffer, int roleMask) {
            checkRoleMask(roleMask);
            int forwarded = 0;
            for (int triangle = 0; triangle + 2 < colors.length; triangle += 3) {
                if (!selectedTriangle(triangle / 3, roleMask)) continue;
                for (int i = triangle; i < triangle + 3; i++) {
                    buffer.addVertex(positions[i * 3], positions[i * 3 + 1], positions[i * 3 + 2])
                            .setColor(colors[i]).setUv(uv[i * 2], uv[i * 2 + 1]);
                    forwarded++;
                }
            }
            return forwarded;
        }
        int emitLodSelected(VertexConsumer buffer, org.joml.Matrix4fc projection, int roleMask) {
            checkRoleMask(roleMask);
            int forwarded = 0;
            for (int triangle = 0; triangle + 2 < colors.length; triangle += 3) {
                if (!selectedTriangle(triangle / 3, roleMask)) continue;
                for (int i = triangle; i < triangle + 3; i++) {
                    float x = positions[i * 3], y = positions[i * 3 + 1], z = positions[i * 3 + 2];
                    float clipZ = projection.m02() * x + projection.m12() * y + projection.m22() * z + projection.m32();
                    float clipW = projection.m03() * x + projection.m13() * y + projection.m23() * z + projection.m33();
                    buffer.addVertex(x, y, z).setColor(colors[i]).setUv(uv[i * 2], uv[i * 2 + 1]).setUv3(clipZ, clipW);
                    forwarded++;
                }
            }
            return forwarded;
        }
        int emitIrisParticleSelected(VertexConsumer buffer, int roleMask) {
            checkRoleMask(roleMask);
            int forwarded = 0;
            for (int triangle = 0; triangle + 2 < colors.length; triangle += 3) {
                if (!selectedTriangle(triangle / 3, roleMask)) continue;
                int light = shaderLight == null ? 0xff : Byte.toUnsignedInt(shaderLight[triangle / 3]);
                for (int i = triangle; i < triangle + 3; i++) {
                    buffer.addVertex(positions[i * 3], positions[i * 3 + 1], positions[i * 3 + 2])
                            .setColor(colors[i]).setUv(uv[i * 2], uv[i * 2 + 1]).setUv2((light & 15) << 4, light & 0xf0);
                    forwarded++;
                }
            }
            return forwarded;
        }
        int emitIrisEntitySelected(VertexConsumer buffer, int roleMask) {
            checkRoleMask(roleMask);
            int forwarded = 0;
            for (int triangle = 0; triangle + 2 < colors.length; triangle += 3) {
                if (!selectedTriangle(triangle / 3, roleMask)) continue;
                int offset = triangle * 3;
                double ax = positions[offset + 3] - positions[offset];
                double ay = positions[offset + 4] - positions[offset + 1];
                double az = positions[offset + 5] - positions[offset + 2];
                double bx = positions[offset + 6] - positions[offset];
                double by = positions[offset + 7] - positions[offset + 1];
                double bz = positions[offset + 8] - positions[offset + 2];
                double nx = ay * bz - az * by, ny = az * bx - ax * bz, nz = ax * by - ay * bx;
                double length = Math.sqrt(nx * nx + ny * ny + nz * nz);
                if (length > 1e-12 && Double.isFinite(length)) { nx /= length; ny /= length; nz /= length; }
                else { nx = 0; ny = 1; nz = 0; }
                int light = shaderLight == null ? 0xff : Byte.toUnsignedInt(shaderLight[triangle / 3]);
                for (int corner = 0; corner < 3; corner++) {
                    int vertex = triangle + corner;
                    buffer.addVertex(positions[vertex * 3], positions[vertex * 3 + 1], positions[vertex * 3 + 2])
                            .setColor(colors[vertex]).setUv(uv[vertex * 2], uv[vertex * 2 + 1])
                            .setOverlay(OverlayTexture.NO_OVERLAY).setUv2((light & 15) << 4, light & 0xf0)
                            .setNormal((float) nx, (float) ny, (float) nz);
                    forwarded++;
                }
            }
            return forwarded;
        }
        /** Direct entity-format presentation after unchanged admission; only explicit BODY block light may rise. */
        int emitIrisEntitySelectedBodyLit(VertexConsumer buffer, int roleMask, int bodyBlockLightFloor) {
            checkRoleMask(roleMask);
            if (bodyBlockLightFloor < 0 || bodyBlockLightFloor > 240 || (bodyBlockLightFloor & 15) != 0)
                throw new IllegalArgumentException("Unknown body block-light minimum");
            int forwarded = 0;
            for (int triangle = 0; triangle + 2 < colors.length; triangle += 3) {
                if (!selectedTriangle(triangle / 3, roleMask)) continue;
                int offset = triangle * 3;
                double ax = positions[offset + 3] - positions[offset];
                double ay = positions[offset + 4] - positions[offset + 1];
                double az = positions[offset + 5] - positions[offset + 2];
                double bx = positions[offset + 6] - positions[offset];
                double by = positions[offset + 7] - positions[offset + 1];
                double bz = positions[offset + 8] - positions[offset + 2];
                double nx = ay * bz - az * by, ny = az * bx - ax * bz, nz = ax * by - ay * bx;
                double length = Math.sqrt(nx * nx + ny * ny + nz * nz);
                if (length > 1e-12 && Double.isFinite(length)) { nx /= length; ny /= length; nz /= length; }
                else { nx = 0; ny = 1; nz = 0; }
                int light = shaderLight == null ? 0xff : Byte.toUnsignedInt(shaderLight[triangle / 3]);
                int block = (light & 15) << 4;
                if (shaderRoles != null && Byte.toUnsignedInt(shaderRoles[triangle / 3]) == ShaderMaterialRoles.Role.LIT_BODY.ordinal())
                    block = Math.max(block, bodyBlockLightFloor);
                for (int corner = 0; corner < 3; corner++) {
                    int vertex = triangle + corner;
                    buffer.addVertex(positions[vertex * 3], positions[vertex * 3 + 1], positions[vertex * 3 + 2])
                            .setColor(colors[vertex]).setUv(uv[vertex * 2], uv[vertex * 2 + 1])
                            .setOverlay(OverlayTexture.NO_OVERLAY).setUv2(block, light & 0xf0)
                            .setNormal((float) nx, (float) ny, (float) nz);
                    forwarded++;
                }
            }
            return forwarded;
        }
    }

    private static final class Builder {
        private static final float[] EMPTY_FLOATS = new float[0];
        private static final int[] EMPTY_INTS = new int[0];
        final int maximum;
        final int firstCapacity;
        float[] positions;
        float[] uv;
        int[] colors;
        byte[] shaderLight;
        byte[] shaderRoles;
        byte currentShaderRole;
        AmbientQuad.Material material = AmbientQuad.Material.PLAIN;
        int size;
        Builder(int maximum) { this(maximum, 256); }
        Builder(int maximum, int initialVertices) {
            this(maximum, initialVertices, false);
        }
        static Builder opaque(int maximum) { return new Builder(maximum, 256, true); }
        private Builder(int maximum, int initialVertices, boolean deferred) {
            this.maximum = maximum;
            int capacity = Math.min(maximum, initialVertices);
            firstCapacity = deferred ? capacity : 0;
            // Only zero-length arrays are shared; submitted nonempty storage remains owned.
            positions = deferred ? EMPTY_FLOATS : new float[capacity * 3];
            uv = deferred ? EMPTY_FLOATS : new float[capacity * 2];
            colors = deferred ? EMPTY_INTS : new int[capacity];
        }
        void triangle(Vec3d a, Vec3d b, Vec3d c, int color, Vec3d camera) {
            triangle(a, b, c, color, color, color, camera);
        }
        void triangle(Vec3d a, Vec3d b, Vec3d c, int ca, int cb, int cc, Vec3d camera) {
            triangle(a, b, c, ca, cb, cc, camera, material, 0, 0, 0, 1, 0, 0, 1);
        }
        void quad(Quad q, Vec3d camera) {
            AmbientQuad.UvRect rect = q.uvRect;
            float u0 = rect == null ? 0 : rect.u0(), v0 = rect == null ? 0 : rect.v0();
            float u1 = rect == null ? 1 : rect.u1(), v1 = rect == null ? 1 : rect.v1();
            triangle(q.a, q.b, q.c, q.ca, q.cb, q.cc, camera, q.material, q.frame, u0, v0, u1, v0, u1, v1);
            triangle(q.a, q.c, q.d, q.ca, q.cc, q.cd, camera, q.material, q.frame, u0, v0, u1, v1, u0, v1);
        }
        void quad(AmbientQuad q, double distanceSquared, Context context) {
            // The immutable source is still this extraction's source; replay the same arithmetic
            // instead of retaining four interpolated vector objects for every accepted face.
            Vec3d a = q.a(), b = q.b(), c = q.c(), d = q.d();
            AmbientQuad.Previous previous = q.previous();
            double t = Math.clamp(context.partial, 0, 1);
            double ax = previous == null ? a.x() : previous.a().x() + (a.x() - previous.a().x()) * t;
            double ay = previous == null ? a.y() : previous.a().y() + (a.y() - previous.a().y()) * t;
            double az = previous == null ? a.z() : previous.a().z() + (a.z() - previous.a().z()) * t;
            double bx = previous == null ? b.x() : previous.b().x() + (b.x() - previous.b().x()) * t;
            double by = previous == null ? b.y() : previous.b().y() + (b.y() - previous.b().y()) * t;
            double bz = previous == null ? b.z() : previous.b().z() + (b.z() - previous.b().z()) * t;
            double cx = previous == null ? c.x() : previous.c().x() + (c.x() - previous.c().x()) * t;
            double cy = previous == null ? c.y() : previous.c().y() + (c.y() - previous.c().y()) * t;
            double cz = previous == null ? c.z() : previous.c().z() + (c.z() - previous.c().z()) * t;
            double dx = previous == null ? d.x() : previous.d().x() + (d.x() - previous.d().x()) * t;
            double dy = previous == null ? d.y() : previous.d().y() + (d.y() - previous.d().y()) * t;
            double dz = previous == null ? d.z() : previous.d().z() + (d.z() - previous.d().z()) * t;
            int ca = q.argb(), cb = q.colorB(), cc = q.colorC(), cd = q.colorD();
            if (!q.emissive()) {
                ca = shade(ca, context.daylight); cb = shade(cb, context.daylight);
                cc = shade(cc, context.daylight); cd = shade(cd, context.daylight);
            }
            double far = q.material() == AmbientQuad.Material.CLOUD ? Math.max(512, context.far) : context.far;
            float fade = (float) Math.clamp((far - Math.sqrt(distanceSquared)) / (far * .22), 0, 1);
            ca = multiplyAlpha(ca, fade); cb = multiplyAlpha(cb, fade);
            cc = multiplyAlpha(cc, fade); cd = multiplyAlpha(cd, fade);
            AmbientQuad.UvRect rect = q.uvRect();
            float u0 = rect == null ? 0 : rect.u0(), v0 = rect == null ? 0 : rect.v0();
            float u1 = rect == null ? 1 : rect.u1(), v1 = rect == null ? 1 : rect.v1();
            triangle(ax, ay, az, bx, by, bz, cx, cy, cz, ca, cb, cc, context.camera,
                    q.material(), q.frame(), u0, v0, u1, v0, u1, v1);
            triangle(ax, ay, az, cx, cy, cz, dx, dy, dz, ca, cc, cd, context.camera,
                    q.material(), q.frame(), u0, v0, u1, v1, u0, v1);
        }
        void quad(AmbientQuad q,double distanceSquared,Context context,byte shaderRole) {
            currentShaderRole=shaderRole;
            quad(q,distanceSquared,context);
            currentShaderRole=0;
        }
        void quad(PlanktonColumn column,int face,double distanceSquared,Context context,byte shaderRole) {
            currentShaderRole=shaderRole;
            double ax=column.coordinate(face,0,0),ay=column.coordinate(face,0,1),az=column.coordinate(face,0,2);
            double bx=column.coordinate(face,1,0),by=column.coordinate(face,1,1),bz=column.coordinate(face,1,2);
            double cx=column.coordinate(face,2,0),cy=column.coordinate(face,2,1),cz=column.coordinate(face,2,2);
            double dx=column.coordinate(face,3,0),dy=column.coordinate(face,3,1),dz=column.coordinate(face,3,2);
            int ca=column.color(face),cb=ca,cc=ca,cd=ca;
            float fade=(float)Math.clamp((context.far-Math.sqrt(distanceSquared))/(context.far*.22),0,1);
            ca=multiplyAlpha(ca,fade);cb=multiplyAlpha(cb,fade);cc=multiplyAlpha(cc,fade);cd=multiplyAlpha(cd,fade);
            AmbientQuad.Material material=PlanktonColumn.material(face);
            triangle(ax,ay,az,bx,by,bz,cx,cy,cz,ca,cb,cc,context.camera,material,0,0,0,1,0,1,1);
            triangle(ax,ay,az,cx,cy,cz,dx,dy,dz,ca,cc,cd,context.camera,material,0,0,0,1,1,0,1);
            currentShaderRole=0;
        }
        void triangle(Vec3d a, Vec3d b, Vec3d c, int ca, int cb, int cc, Vec3d camera,
                      AmbientQuad.Material material, int frame, float au, float av, float bu, float bv, float cu, float cv) {
            if (colors == null) throw new IllegalStateException("Geometry builder has already been finished");
            if (size + 3 > maximum || !finite(a, b, c)) return;
            ensure(size + 3);
            byte light = shaderLight(material);
            if (shaderLight == null && light != FULLBRIGHT_LIGHT) {
                shaderLight = new byte[(colors.length + 2) / 3];
                Arrays.fill(shaderLight, FULLBRIGHT_LIGHT);
            }
            if (shaderLight != null) shaderLight[size / 3] = light;
            recordShaderRole();
            vertex(a, ca, camera, material, frame, au, av); vertex(b, cb, camera, material, frame, bu, bv); vertex(c, cc, camera, material, frame, cu, cv);
        }
        private void triangle(double ax, double ay, double az, double bx, double by, double bz,
                              double cx, double cy, double cz, int ca, int cb, int cc, Vec3d camera,
                              AmbientQuad.Material material, int frame, float au, float av, float bu, float bv, float cu, float cv) {
            if (colors == null) throw new IllegalStateException("Geometry builder has already been finished");
            if (size + 3 > maximum || !finite(ax, ay, az) || !finite(bx, by, bz) || !finite(cx, cy, cz)) return;
            ensure(size + 3);
            byte light = shaderLight(material);
            if (shaderLight == null && light != FULLBRIGHT_LIGHT) {
                shaderLight = new byte[(colors.length + 2) / 3];
                Arrays.fill(shaderLight, FULLBRIGHT_LIGHT);
            }
            if (shaderLight != null) shaderLight[size / 3] = light;
            recordShaderRole();
            vertex(ax, ay, az, ca, camera, material, frame, au, av);
            vertex(bx, by, bz, cb, camera, material, frame, bu, bv);
            vertex(cx, cy, cz, cc, camera, material, frame, cu, cv);
        }
        private static byte shaderLight(AmbientQuad.Material material) {
            // First shader-lighting step: assume full sky exposure for known aquatic bodies,
            // without inventing cave, water-depth or lamp samples. Native colors stay unchanged.
            // Birds/aircraft and ambiguous prelit materials keep legacy input until their baked
            // daylight colors can be separated from raw shader albedo and checked with real packs.
            return switch (material) { case FISH, JELLY, FIN -> SKY_ONLY_LIGHT; default -> FULLBRIGHT_LIGHT; };
        }
        private void recordShaderRole() {
            if(shaderRoles==null && currentShaderRole!=0)shaderRoles=new byte[(colors.length+2)/3];
            if(shaderRoles!=null)shaderRoles[size/3]=currentShaderRole;
        }
        private void ensure(int needed) {
            if (needed <= colors.length) return;
            int capacity = Math.min(maximum, Math.max(needed, Math.max(firstCapacity, colors.length * 2)));
            colors = Arrays.copyOf(colors, capacity); positions = Arrays.copyOf(positions, capacity * 3);
            uv = Arrays.copyOf(uv, capacity * 2);
            if (shaderLight != null) shaderLight = Arrays.copyOf(shaderLight, (capacity + 2) / 3);
            if(shaderRoles!=null)shaderRoles=Arrays.copyOf(shaderRoles,(capacity+2)/3);
        }
        private void vertex(Vec3d p, int color, Vec3d camera, AmbientQuad.Material material, int frame, float u, float v) {
            positions[size * 3] = (float) (p.x() - camera.x());
            positions[size * 3 + 1] = (float) (p.y() - camera.y());
            positions[size * 3 + 2] = (float) (p.z() - camera.z());
            uv[size * 2] = MaterialAtlas.u(material, frame, u); uv[size * 2 + 1] = MaterialAtlas.v(material, frame, v);
            colors[size++] = color;
        }
        private void vertex(double x, double y, double z, int color, Vec3d camera,
                            AmbientQuad.Material material, int frame, float u, float v) {
            positions[size * 3] = (float) (x - camera.x());
            positions[size * 3 + 1] = (float) (y - camera.y());
            positions[size * 3 + 2] = (float) (z - camera.z());
            uv[size * 2] = MaterialAtlas.u(material, frame, u); uv[size * 2 + 1] = MaterialAtlas.v(material, frame, v);
            colors[size++] = color;
        }
        Packed finish() {
            if (colors == null) throw new IllegalStateException("Geometry builder has already been finished");
            Packed packed = size == colors.length ? new Packed(positions, colors, uv, shaderLight,shaderRoles)
                    : new Packed(Arrays.copyOf(positions, size * 3), Arrays.copyOf(colors, size), Arrays.copyOf(uv, size * 2),
                            shaderLight == null ? null : Arrays.copyOf(shaderLight, (size + 2) / 3),
                            shaderRoles==null ? null : Arrays.copyOf(shaderRoles,(size+2)/3));
            // Queued render state can outlive this extraction. Transfer ownership once; no pool
            // or retained mutable builder may write any array now owned by Packed.
            positions = null; colors = null; uv = null; shaderLight = null; shaderRoles=null;
            return packed;
        }
    }
}
