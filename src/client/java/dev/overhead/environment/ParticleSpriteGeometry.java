package dev.overhead.environment;

import dev.overhead.render.AmbientQuad;
import dev.overhead.scene.Vec3d;

/** Original quad placement for the attributed particle art. No world or render-thread queries. */
public final class ParticleSpriteGeometry {
    private ParticleSpriteGeometry() { }

    public static AmbientQuad horizontal(Vec3d center, double radius, double angle, int argb,
                                          AmbientQuad.Material material, int frame) {
        Vec3d right = new Vec3d(Math.cos(angle), 0, Math.sin(angle)).multiply(radius);
        Vec3d forward = new Vec3d(-Math.sin(angle), 0, Math.cos(angle)).multiply(radius);
        return face(center, right, forward, argb, material, frame, true);
    }

    public static AmbientQuad billboard(Vec3d center, Vec3d camera, double radiusX, double radiusY,
                                         int argb, AmbientQuad.Material material, int frame) {
        Vec3d facing = camera.subtract(center).normalized();
        Vec3d right = cross(facing, new Vec3d(0, 1, 0)).normalized();
        if (right.lengthSquared() < 1e-8) right = new Vec3d(1, 0, 0);
        Vec3d up = cross(right, facing).normalized();
        if (up.lengthSquared() < 1e-8) up = new Vec3d(0, 1, 0);
        return face(center, right.multiply(radiusX), up.multiply(radiusY), argb, material, frame, false);
    }

    /** The sprite tumbles in world space instead of turning to follow the camera. */
    public static AmbientQuad leaf(Vec3d center, double radius, double phase, double age, int argb,
                                    AmbientQuad.Material material, int variant) {
        double yaw = phase + age * .035;
        double tilt = .55 + Math.sin(phase + age * .11) * .65;
        Vec3d right = new Vec3d(Math.cos(yaw), 0, Math.sin(yaw)).multiply(radius);
        Vec3d forward = new Vec3d(-Math.sin(yaw) * Math.cos(tilt), Math.sin(tilt),
                Math.cos(yaw) * Math.cos(tilt)).multiply(radius);
        return face(center, right, forward, argb, material, variant, false);
    }

    private static AmbientQuad face(Vec3d center, Vec3d right, Vec3d up, int argb,
                                     AmbientQuad.Material material, int frame, boolean surface) {
        return new AmbientQuad(center.subtract(right).subtract(up), center.add(right).subtract(up),
                center.add(right).add(up), center.subtract(right).add(up), argb, true, surface)
                .withMaterial(material).withFrame(frame);
    }

    private static Vec3d cross(Vec3d a, Vec3d b) {
        return new Vec3d(a.y() * b.z() - a.z() * b.y(), a.z() * b.x() - a.x() * b.z(),
                a.x() * b.y() - a.y() * b.x());
    }
}
