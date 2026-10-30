package dev.overhead.render;

import dev.overhead.scene.Vec3d;

/** Five tick-oriented sprites. Published scalar storage never aliases its reusable tick scratch. */
public final class PlanktonColumn {
    public static final int FACES = 5;
    private final int firstQuad;
    private final double[] corners;
    private final int[] colors;

    private PlanktonColumn(int firstQuad, double[] corners, int[] colors) {
        this.firstQuad = firstQuad; this.corners = corners; this.colors = colors;
    }
    public int firstQuad() { return firstQuad; }
    public double coordinate(int face, int corner, int axis) {
        if (face < 0 || face >= FACES || corner < 0 || corner >= 4 || axis < 0 || axis >= 3)
            throw new IndexOutOfBoundsException();
        return corners[(face * 4 + corner) * 3 + axis];
    }
    public int color(int face) {
        if (face < 0 || face >= FACES) throw new IndexOutOfBoundsException(face);
        return colors[face];
    }
    public static AmbientQuad.Material material(int face) {
        if (face < 0 || face >= FACES) throw new IndexOutOfBoundsException(face);
        return face == 0 ? AmbientQuad.Material.AAA_HALO : AmbientQuad.Material.PLANKTON;
    }
    AmbientQuad materialize(int face) {
        return new AmbientQuad(point(face, 0), point(face, 1), point(face, 2), point(face, 3),
                color(face), true, false, material(face));
    }
    private Vec3d point(int face, int corner) {
        return new Vec3d(coordinate(face, corner, 0), coordinate(face, corner, 1), coordinate(face, corner, 2));
    }

    /** One bounded workspace per extraction; it is never reachable from a published column. */
    public static final class Scratch {
        private final double[] corners = new double[FACES * 4 * 3];
        private final int[] colors = new int[FACES];
        public void vertex(int face, int corner, double x, double y, double z) {
            if (face < 0 || face >= FACES || corner < 0 || corner >= 4) throw new IndexOutOfBoundsException();
            int index = (face * 4 + corner) * 3;
            corners[index] = x; corners[index + 1] = y; corners[index + 2] = z;
        }
        public void color(int face, int color) {
            if (face < 0 || face >= FACES) throw new IndexOutOfBoundsException(face);
            colors[face] = color;
        }
        public double coordinate(int face, int corner, int axis) {
            if (face < 0 || face >= FACES || corner < 0 || corner >= 4 || axis < 0 || axis >= 3)
                throw new IndexOutOfBoundsException();
            return corners[(face * 4 + corner) * 3 + axis];
        }
        public PlanktonColumn freeze(int firstQuad) {
            if (firstQuad < 0 || (long) firstQuad + FACES > Integer.MAX_VALUE)
                throw new IllegalArgumentException("Plankton source range is not bounded");
            return new PlanktonColumn(firstQuad, corners.clone(), colors.clone());
        }
    }
}
