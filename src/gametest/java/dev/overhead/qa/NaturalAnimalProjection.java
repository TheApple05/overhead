package dev.overhead.qa;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/** Pure, bounded geometry receipts. These bounds do not establish pixels, occlusion or texture survival. */
public final class NaturalAnimalProjection {
    public static final int MAX_VERTICES = 8_192 * 6;
    private static final int MAX_POLYGON_VERTICES = 12;

    public enum ClipDepth { NEGATIVE_ONE_TO_ONE, ZERO_TO_ONE, UNKNOWN }

    /** Matrices use JOML column-major storage. Positions supplied to summarize are already camera-relative. */
    public record Camera(double x, double y, double z, float[] viewRotation, float[] projection,
                         int width, int height, double depthFar, boolean reverseDepth, ClipDepth clipDepth) {
        public Camera {
            require(Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(z), "Nonfinite camera position");
            require(width > 0 && height > 0 && width <= 32_768 && height <= 32_768,
                    "Invalid bounded framebuffer dimensions");
            require(Double.isFinite(depthFar) && depthFar > 0, "Invalid reported depthFar");
            viewRotation = matrix(viewRotation);
            projection = matrix(projection);
            Objects.requireNonNull(clipDepth, "clipDepth");
        }
        @Override public float[] viewRotation() { return viewRotation.clone(); }
        @Override public float[] projection() { return projection.clone(); }
    }

    private NaturalAnimalProjection() { }

    /** Reads borrowed arrays only during this call and returns scalar, deeply immutable results. */
    public static Map<String, Object> summarize(float[] cameraRelativePositions, int[] argb,
                                                int firstVertex, int vertexCount, Camera camera) {
        Objects.requireNonNull(cameraRelativePositions, "cameraRelativePositions");
        Objects.requireNonNull(argb, "argb");
        Objects.requireNonNull(camera, "camera");
        require(argb.length <= MAX_VERTICES && argb.length % 3 == 0
                && cameraRelativePositions.length == argb.length * 3, "Invalid bounded complete-triangle arrays");
        require(firstVertex >= 0 && firstVertex % 3 == 0 && vertexCount >= 0 && vertexCount % 3 == 0
                && (long) firstVertex + vertexCount <= argb.length, "Invalid complete-triangle span");

        long[] alpha = new long[256];
        long[] outsideVertices = new long[6], crossingTriangles = new long[6], outsideTriangles = new long[6];
        Bounds input = new Bounds(), clipped = new Bounds();
        double[] triangle = new double[12];
        double[] first = new double[MAX_POLYGON_VERTICES * 4], second = new double[first.length];
        double[] transformed = new double[4];
        int positiveW = 0, zeroW = 0, negativeW = 0, nonfiniteInputPixels = 0;
        int trianglesWithBehindVertices = 0, allBehindTriangles = 0, clippedTriangles = 0;
        int clippedZeroWVertices = 0, nonfiniteClippedPixels = 0;
        int beyondReportedDepthFar = 0;
        double minDistance = Double.POSITIVE_INFINITY, maxDistance = Double.NEGATIVE_INFINITY;
        int planes = camera.clipDepth == ClipDepth.UNKNOWN ? 4 : 6;

        for (int vertex = firstVertex; vertex < firstVertex + vertexCount; vertex += 3) {
            int behindInTriangle = 0;
            for (int corner = 0; corner < 3; corner++) {
                int index = vertex + corner, p = index * 3;
                double x = cameraRelativePositions[p], y = cameraRelativePositions[p + 1], z = cameraRelativePositions[p + 2];
                require(Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(z), "Nonfinite source/output position");
                alpha[argb[index] >>> 24]++;
                double distance = Math.sqrt(x * x + y * y + z * z);
                minDistance = Math.min(minDistance, distance); maxDistance = Math.max(maxDistance, distance);
                if (distance > camera.depthFar) beyondReportedDepthFar++;
                multiply(camera.viewRotation, x, y, z, 1, transformed);
                multiply(camera.projection, transformed[0], transformed[1], transformed[2], transformed[3], triangle, corner * 4);
                int offset = corner * 4;
                double w = triangle[offset + 3];
                if (w > 0) {
                    positiveW++;
                    if (!includePixel(input, triangle, offset, camera)) nonfiniteInputPixels++;
                } else {
                    behindInTriangle++;
                    if (w == 0) zeroW++; else negativeW++;
                }
            }
            if (behindInTriangle > 0) trianglesWithBehindVertices++;
            if (behindInTriangle == 3) allBehindTriangles++;
            for (int plane = 0; plane < planes; plane++) {
                int outside = 0;
                for (int corner = 0; corner < 3; corner++)
                    if (planeDistance(triangle, corner * 4, plane, camera.clipDepth) < 0) outside++;
                outsideVertices[plane] += outside;
                if (outside > 0 && outside < 3) crossingTriangles[plane]++;
                if (outside == 3) outsideTriangles[plane]++;
            }
            System.arraycopy(triangle, 0, first, 0, triangle.length);
            double[] source = first, destination = second;
            int count = 3;
            for (int plane = 0; plane < planes && count > 0; plane++) {
                count = clip(source, count, destination, plane, camera.clipDepth);
                double[] swap = source; source = destination; destination = swap;
            }
            if (count >= 3) clippedTriangles++;
            for (int point = 0; point < count; point++) {
                int offset = point * 4;
                if (source[offset + 3] <= 0) { clippedZeroWVertices++; continue; }
                if (!includePixel(clipped, source, offset, camera)) nonfiniteClippedPixels++;
            }
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("vertices", vertexCount); result.put("triangles", vertexCount / 3);
        result.put("clipDepthConvention", camera.clipDepth.name()); result.put("reverseDepth", camera.reverseDepth);
        result.put("clippingScope", camera.clipDepth == ClipDepth.UNKNOWN
                ? "viewport-planes-only-depth-planes-unavailable" : "viewport-and-explicit-homogeneous-depth-planes");
        result.put("alphaHistogram", alphaHistogram(alpha));
        result.put("positiveWVertices", positiveW); result.put("zeroWVertices", zeroW); result.put("negativeWVertices", negativeW);
        result.put("trianglesWithNonpositiveWVertices", trianglesWithBehindVertices);
        result.put("trianglesWithAllNonpositiveWVertices", allBehindTriangles);
        Map<String,Object> inputBounds=new LinkedHashMap<>(input.result(nonfiniteInputPixels != 0,
                nonfiniteInputPixels == 0 ? "no-positive-w-input-vertices" : "nonfinite-positive-w-input-projection"));
        inputBounds.put("partialPositiveWSubset",positiveW>0&&positiveW<vertexCount);
        inputBounds.put("coversAllInputVertices",positiveW==vertexCount&&vertexCount>0&&nonfiniteInputPixels==0);
        result.put("positiveWInputPixelBounds",immutable(inputBounds));
        result.put("positiveWInputBoundsCoverAllVertices", positiveW == vertexCount && vertexCount > 0 && nonfiniteInputPixels == 0);
        result.put("nonfinitePositiveWInputProjections", nonfiniteInputPixels);
        result.put("clippedPixelBounds", clipped.result(clippedZeroWVertices != 0 || nonfiniteClippedPixels != 0,
                clippedZeroWVertices != 0 ? "nonprojectable-w-boundary-after-clipping"
                        : nonfiniteClippedPixels != 0 ? "nonfinite-clipped-projection" : "no-vertices-survive-geometric-clipping"));
        result.put("nonEmptyClippedTriangles", clippedTriangles);
        result.put("nonprojectableWBoundaryVerticesAfterClipping", clippedZeroWVertices);
        result.put("nonfiniteClippedProjections", nonfiniteClippedPixels);
        Map<String, Object> planeResults = new LinkedHashMap<>();
        String[] names = {"left", "right", "bottom", "top"};
        for (int plane = 0; plane < 4; plane++) planeResults.put(names[plane], planeResult(plane, outsideVertices, crossingTriangles, outsideTriangles));
        if (camera.clipDepth == ClipDepth.UNKNOWN) {
            planeResults.put("near", Map.of("available", false)); planeResults.put("far", Map.of("available", false));
        } else {
            planeResults.put("near", planeResult(camera.reverseDepth ? 5 : 4, outsideVertices, crossingTriangles, outsideTriangles));
            planeResults.put("far", planeResult(camera.reverseDepth ? 4 : 5, outsideVertices, crossingTriangles, outsideTriangles));
        }
        result.put("planes", immutable(planeResults));
        Map<String, Object> distances = new LinkedHashMap<>();
        distances.put("available", vertexCount > 0); distances.put("reportedDepthFar", camera.depthFar);
        if (vertexCount > 0) { distances.put("minimum", minDistance); distances.put("maximum", maxDistance); }
        distances.put("verticesBeyondReportedDepthFar", beyondReportedDepthFar);
        distances.put("scope", "camera-relative-vertex-euclidean-distance-not-a-shader-clip-plane");
        result.put("vertexDistances", immutable(distances));
        result.put("gpuCompletionClaimed", false); result.put("pixelVisibilityClaimed", false);
        return immutable(result);
    }

    private static Map<String, Object> planeResult(int plane, long[] outsideVertices, long[] crossingTriangles, long[] outsideTriangles) {
        return Map.of("available", true, "outsideVertices", outsideVertices[plane],
                "crossingTriangles", crossingTriangles[plane], "entirelyOutsideTriangles", outsideTriangles[plane]);
    }

    private static Map<String, Long> alphaHistogram(long[] alpha) {
        Map<String, Long> histogram = new LinkedHashMap<>();
        for (int value = 0; value < alpha.length; value++) if (alpha[value] != 0) histogram.put(Integer.toString(value), alpha[value]);
        return Collections.unmodifiableMap(histogram);
    }

    /** Six linear homogeneous half-spaces; reverse depth affects plane labels, not membership. */
    private static double planeDistance(double[] point, int offset, int plane, ClipDepth depth) {
        double x = point[offset], y = point[offset + 1], z = point[offset + 2], w = point[offset + 3];
        return switch (plane) {
            case 0 -> w + x; case 1 -> w - x; case 2 -> w + y; case 3 -> w - y;
            case 4 -> depth == ClipDepth.ZERO_TO_ONE ? z : w + z;
            case 5 -> w - z;
            default -> throw new IllegalStateException("Unknown clip plane");
        };
    }

    private static int clip(double[] input, int count, double[] output, int plane, ClipDepth depth) {
        int written = 0, previous = (count - 1) * 4;
        double previousDistance = planeDistance(input, previous, plane, depth);
        for (int point = 0; point < count; point++) {
            int current = point * 4;
            double currentDistance = planeDistance(input, current, plane, depth);
            if ((previousDistance >= 0) != (currentDistance >= 0)) {
                require(written < MAX_POLYGON_VERTICES, "Bounded clipping polygon overflow");
                double t = previousDistance / (previousDistance - currentDistance);
                require(Double.isFinite(t) && t >= 0 && t <= 1, "Nonfinite clipping intersection");
                for (int component = 0; component < 4; component++)
                    output[written * 4 + component] = input[previous + component]
                            + (input[current + component] - input[previous + component]) * t;
                written++;
            }
            if (currentDistance >= 0) {
                require(written < MAX_POLYGON_VERTICES, "Bounded clipping polygon overflow");
                System.arraycopy(input, current, output, written * 4, 4); written++;
            }
            previous = current; previousDistance = currentDistance;
        }
        return written;
    }

    private static boolean includePixel(Bounds bounds, double[] point, int offset, Camera camera) {
        double pixelX = (point[offset] / point[offset + 3] * .5 + .5) * camera.width;
        double pixelY = (.5 - point[offset + 1] / point[offset + 3] * .5) * camera.height;
        if (!Double.isFinite(pixelX) || !Double.isFinite(pixelY)) return false;
        bounds.include(pixelX, pixelY); return true;
    }

    private static void multiply(float[] matrix, double x, double y, double z, double w, double[] out) {
        multiply(matrix, x, y, z, w, out, 0);
    }
    private static void multiply(float[] matrix, double x, double y, double z, double w, double[] out, int offset) {
        for (int row = 0; row < 4; row++) {
            double value = matrix[row] * x + matrix[4 + row] * y + matrix[8 + row] * z + matrix[12 + row] * w;
            require(Double.isFinite(value), "Nonfinite homogeneous coordinate"); out[offset + row] = value;
        }
    }

    private static float[] matrix(float[] input) {
        require(input != null && input.length == 16, "A complete copied matrix is required");
        for (float value : input) require(Float.isFinite(value), "Nonfinite copied matrix");
        return input.clone();
    }

    private static <V> Map<String, V> immutable(Map<String, V> source) {
        return Collections.unmodifiableMap(new LinkedHashMap<>(source));
    }
    private static void require(boolean valid, String message) { if (!valid) throw new IllegalStateException(message); }

    private static final class Bounds {
        double minX = Double.POSITIVE_INFINITY, minY = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY, maxY = Double.NEGATIVE_INFINITY;
        long points;
        void include(double x, double y) {
            minX = Math.min(minX, x); minY = Math.min(minY, y);
            maxX = Math.max(maxX, x); maxY = Math.max(maxY, y); points++;
        }
        Map<String, Object> result(boolean unavailable, String reason) {
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("available", !unavailable && points > 0); result.put("projectedPoints", points);
            if (unavailable || points == 0) result.put("unavailableReason", reason);
            else {
                result.put("minimumX", minX); result.put("minimumY", minY);
                result.put("maximumX", maxX); result.put("maximumY", maxY);
                result.put("widthPixels", maxX - minX); result.put("heightPixels", maxY - minY);
            }
            return immutable(result);
        }
    }
}
