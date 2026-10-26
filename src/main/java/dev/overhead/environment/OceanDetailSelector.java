package dev.overhead.environment;

import dev.overhead.scene.Vec3d;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Camera math for detail allocation only. It never selects habitats, spawns animals or queries terrain. */
public final class OceanDetailSelector {
    public static final int MAX_DETAILED_ANIMALS = 6;
    public static final double DETAIL_ENTRY_PIXELS = 18;
    public static final double DETAIL_EXIT_PIXELS = DETAIL_ENTRY_PIXELS * .8;
    private static final double VIEW_MARGIN = 1.12;
    private OceanDetailSelector() { }

    public record Candidate(Vec3d center, double bodyRadius, boolean detailedBefore, boolean emitting) { }

    /** Owns only copied immutable camera values, never a borrowed game camera/window. */
    public static final class View {
        private static final View UNKNOWN = new View(null, null, null, null, 0, 0, 0);
        private final Vec3d camera, forward, right, up;
        private final double verticalTangent, horizontalTangent, verticalRadiusScale, horizontalRadiusScale, focalPixels;
        private View(Vec3d camera, Vec3d forward, Vec3d right, Vec3d up,
                     double verticalTangent, double horizontalTangent, double focalPixels) {
            this.camera = camera; this.forward = forward; this.right = right; this.up = up;
            this.verticalTangent = verticalTangent * VIEW_MARGIN; this.horizontalTangent = horizontalTangent * VIEW_MARGIN;
            verticalRadiusScale = Math.sqrt(1 + this.verticalTangent * this.verticalTangent);
            horizontalRadiusScale = Math.sqrt(1 + this.horizontalTangent * this.horizontalTangent);
            this.focalPixels = focalPixels;
        }
        public boolean known() { return camera != null; }

        /** Zero means outside the conservative view or invalid; NaN means camera state is unavailable. */
        public double projectedDiameter(Vec3d center, double radius) {
            if (!known()) return Double.NaN;
            if (center == null || !center.isFinite() || !Double.isFinite(radius) || radius <= 0) return 0;
            double x = center.x() - camera.x(), y = center.y() - camera.y(), z = center.z() - camera.z();
            double depth = x * forward.x() + y * forward.y() + z * forward.z();
            double horizontal = x * right.x() + y * right.y() + z * right.z();
            double vertical = x * up.x() + y * up.y() + z * up.z();
            if (!Double.isFinite(depth) || !Double.isFinite(horizontal) || !Double.isFinite(vertical)) return 0;
            // Include a body crossing the viewport/near plane and a small tick-to-render margin.
            double paddedRadius = radius + .10;
            if (depth + paddedRadius <= 0) return 0;
            double front = Math.max(0, depth);
            if (Math.abs(horizontal) > front * horizontalTangent + paddedRadius * horizontalRadiusScale
                    || Math.abs(vertical) > front * verticalTangent + paddedRadius * verticalRadiusScale) return 0;
            double pixels = focalPixels * (2 * radius) / Math.max(.01, depth);
            return Double.isFinite(pixels) ? pixels : Double.MAX_VALUE;
        }
    }

    public static View unknownView() { return View.UNKNOWN; }

    public static View view(Vec3d camera, Vec3d forward, Vec3d cameraUp,
                            double verticalFovDegrees, int pixelWidth, int pixelHeight) {
        if (camera == null || forward == null || cameraUp == null || !camera.isFinite()
                || !forward.isFinite() || !cameraUp.isFinite() || !Double.isFinite(verticalFovDegrees)
                || verticalFovDegrees <= 1 || verticalFovDegrees >= 179 || pixelWidth <= 0 || pixelHeight <= 0)
            return unknownView();
        double forwardLength = forward.length();
        if (!Double.isFinite(forwardLength) || forwardLength < 1e-9) return unknownView();
        Vec3d f = forward.multiply(1 / forwardLength);
        double parallel = cameraUp.x() * f.x() + cameraUp.y() * f.y() + cameraUp.z() * f.z();
        Vec3d orthogonalUp = cameraUp.subtract(f.multiply(parallel));
        double upLength = orthogonalUp.length();
        if (!Double.isFinite(upLength) || upLength < 1e-9) return unknownView();
        Vec3d up = orthogonalUp.multiply(1 / upLength);
        Vec3d right = new Vec3d(f.y() * up.z() - f.z() * up.y(),
                f.z() * up.x() - f.x() * up.z(), f.x() * up.y() - f.y() * up.x());
        double tangent = Math.tan(Math.toRadians(verticalFovDegrees) * .5);
        return new View(camera, f, right, up, tangent, tangent * pixelWidth / pixelHeight, pixelHeight / (2 * tangent));
    }

    public static boolean wantsDetail(double projectedPixels, boolean detailedBefore) {
        return Double.isFinite(projectedPixels) && projectedPixels >= (detailedBefore ? DETAIL_EXIT_PIXELS : DETAIL_ENTRY_PIXELS);
    }

    /** Immutable per-refresh result; selecting detail cannot reorder whole-organism admission. */
    public static final class Selection {
        private final boolean known;
        private final boolean[] preferred, selected;
        private Selection(boolean known, boolean[] preferred, boolean[] selected) {
            this.known = known; this.preferred = preferred; this.selected = selected;
        }
        public boolean known() { return known; }
        public int size() { return selected.length; }
        public boolean preferred(int index) { return preferred[index]; }
        public boolean selected(int index) { return selected[index]; }
    }

    private record Ranked(int index, double pixels) { }

    /** Larger visible bodies receive the same six detailed slots; equal sizes keep prior admission order. */
    public static Selection select(View view, List<Candidate> candidates) {
        boolean known = view != null && view.known();
        boolean[] preferred = new boolean[candidates.size()], selected = new boolean[candidates.size()];
        if (!known) return new Selection(false, preferred, selected);
        ArrayList<Ranked> eligible = new ArrayList<>();
        for (int i = 0; i < candidates.size(); i++) {
            Candidate candidate = candidates.get(i);
            if (candidate == null || !candidate.emitting()) continue;
            double pixels = view.projectedDiameter(candidate.center(), candidate.bodyRadius());
            if (preferred[i] = wantsDetail(pixels, candidate.detailedBefore())) eligible.add(new Ranked(i, pixels));
        }
        eligible.sort(Comparator.comparingDouble(Ranked::pixels).reversed().thenComparingInt(Ranked::index));
        for (int i = 0; i < Math.min(MAX_DETAILED_ANIMALS, eligible.size()); i++) selected[eligible.get(i).index()] = true;
        return new Selection(true, preferred, selected);
    }
}
