package dev.overhead.qa;

import java.util.Arrays;
import java.util.Map;

/** Pure analytic projection fixtures; deliberately runnable without Minecraft, Iris or a preview archive. */
public final class NaturalAnimalProjectionRegression {
    private static final int[] COLORS = {0x00010203, 0x80040506, 0xff070809};
    public static void main(String[] args) {
        require(args.length == 0, "Unknown pure projection argument");
        analyticAndImmutable(); clippingAndDepthConventions(); unknownAndBehind(); guards();
        System.out.println("NaturalAnimalProjectionRegression passed; copied matrices, exact geometric clip bounds, alpha and unavailable depth guards; no pixel claim");
    }

    private static void analyticAndImmutable() {
        float[] identity = identity();
        var camera = camera(identity, NaturalAnimalProjection.ClipDepth.NEGATIVE_ONE_TO_ONE, false);
        float[] positions = {-.5f,-.5f,0, .5f,-.5f,0, 0,.5f,0};
        float[] originalPositions = positions.clone(); int[] originalColors = COLORS.clone();
        Map<String,Object> summary = NaturalAnimalProjection.summarize(positions, COLORS, 0, 3, camera);
        bounds(summary, "positiveWInputPixelBounds", 25,25,75,75);
        bounds(summary, "clippedPixelBounds", 25,25,75,75);
        require(summary.get("alphaHistogram").equals(Map.of("0",1L,"128",1L,"255",1L)), "Original alpha distribution changed");
        require(summary.get("positiveWVertices").equals(3) && summary.get("nonEmptyClippedTriangles").equals(1), "Analytic triangle count changed");
        require(Arrays.equals(positions,originalPositions) && Arrays.equals(COLORS,originalColors), "Borrowed arrays were modified");
        identity[0] = 100; camera.projection()[0] = 200; camera.viewRotation()[0] = 300;
        require(NaturalAnimalProjection.summarize(positions,COLORS,0,3,camera).equals(summary), "Camera retained mutable borrowed matrices");
        try { summary.put("vertices",4); throw new AssertionError("Mutable result"); }
        catch (UnsupportedOperationException expected) { }
        try { map(summary,"alphaHistogram").put("0",99L); throw new AssertionError("Mutable nested result"); }
        catch (UnsupportedOperationException expected) { }
        // Column-major rotation must be used exactly once, with no camera-position subtraction.
        float[] rotation = identity(); rotation[0]=0;rotation[1]=1;rotation[4]=-1;rotation[5]=0;
        var rotated = new NaturalAnimalProjection.Camera(12,34,56,rotation,identity(),100,100,10,false,NaturalAnimalProjection.ClipDepth.NEGATIVE_ONE_TO_ONE);
        bounds(NaturalAnimalProjection.summarize(new float[]{0,0,0, .5f,0,0, 0,.25f,0},COLORS,0,3,rotated),
                "positiveWInputPixelBounds",37.5,25,50,50);
        float[] range = {9,9,9,9,9,9,9,9,9, -.5f,-.5f,0,.5f,-.5f,0,0,.5f,0};
        require(NaturalAnimalProjection.summarize(range,new int[6],3,3,camera).get("vertices").equals(3), "Triangle span ignored firstVertex");
    }

    private static void clippingAndDepthConventions() {
        var ordinary = camera(identity(),NaturalAnimalProjection.ClipDepth.NEGATIVE_ONE_TO_ONE,false);
        var viewport = NaturalAnimalProjection.summarize(new float[]{-2,0,0,0,-.5f,0,0,.5f,0},COLORS,0,3,ordinary);
        bounds(viewport,"positiveWInputPixelBounds",-50,25,50,75);
        bounds(viewport,"clippedPixelBounds",0,25,50,75);
        require(plane(viewport,"left").get("crossingTriangles").equals(1L),"Viewport crossing not recorded");
        var near = NaturalAnimalProjection.summarize(new float[]{0,.5f,-2,-.5f,-.5f,0,.5f,-.5f,0},COLORS,0,3,ordinary);
        require(plane(near,"near").get("outsideVertices").equals(1L) && plane(near,"near").get("crossingTriangles").equals(1L), "Known near crossing absent");
        bounds(near,"clippedPixelBounds",25,50,75,75);
        var reverse = camera(identity(),NaturalAnimalProjection.ClipDepth.NEGATIVE_ONE_TO_ONE,true);
        require(plane(NaturalAnimalProjection.summarize(new float[]{0,.5f,-2,-.5f,-.5f,0,.5f,-.5f,0},COLORS,0,3,reverse),"far")
                .get("crossingTriangles").equals(1L),"Reverse depth did not swap explicit plane labels");
        var negativeDepth = NaturalAnimalProjection.summarize(new float[]{0,.5f,-.5f,-.5f,-.5f,-.5f,.5f,-.5f,-.5f},COLORS,0,3,ordinary);
        require(negativeDepth.get("nonEmptyClippedTriangles").equals(1),"OpenGL negative depth interval was rejected");
        var zeroToOne = NaturalAnimalProjection.summarize(new float[]{0,.5f,-.5f,-.5f,-.5f,-.5f,.5f,-.5f,-.5f},COLORS,0,3,
                camera(identity(),NaturalAnimalProjection.ClipDepth.ZERO_TO_ONE,false));
        require(zeroToOne.get("nonEmptyClippedTriangles").equals(0) && plane(zeroToOne,"near").get("entirelyOutsideTriangles").equals(1L),
                "Explicit zero-to-one near convention was ignored");
        var allFar = NaturalAnimalProjection.summarize(new float[]{0,.5f,2,-.5f,-.5f,2,.5f,-.5f,2},COLORS,0,3,ordinary);
        require(allFar.get("nonEmptyClippedTriangles").equals(0) && !map(allFar,"clippedPixelBounds").get("available").equals(true),"Fully far-clipped geometry acquired bounds");
    }

    private static void unknownAndBehind() {
        var unknown = camera(identity(),NaturalAnimalProjection.ClipDepth.UNKNOWN,false);
        var result = NaturalAnimalProjection.summarize(new float[]{0,.5f,20,-.5f,-.5f,20,.5f,-.5f,20},COLORS,0,3,unknown);
        require(plane(result,"near").equals(Map.of("available",false)) && plane(result,"far").equals(Map.of("available",false)),
                "Unknown shader depth fabricated near/far observations");
        require(result.get("nonEmptyClippedTriangles").equals(1) && map(result,"vertexDistances").get("verticesBeyondReportedDepthFar").equals(3),
                "Reported radial depthFar was confused with an unknown shader clip plane");
        float[] perspective = new float[16]; perspective[0]=1;perspective[5]=1;perspective[10]=-1;perspective[11]=-1;
        var behind = NaturalAnimalProjection.summarize(new float[]{-.1f,-.1f,1,.1f,-.1f,1,0,.1f,1},COLORS,0,3,
                camera(perspective,NaturalAnimalProjection.ClipDepth.UNKNOWN,false));
        require(behind.get("negativeWVertices").equals(3) && behind.get("trianglesWithAllNonpositiveWVertices").equals(1)
                && behind.get("nonEmptyClippedTriangles").equals(0),"Behind-camera triangle was projected as surviving geometry");
        require(!map(behind,"positiveWInputPixelBounds").get("available").equals(true),"Behind-camera points acquired finite input bounds");
        var crossingEye = NaturalAnimalProjection.summarize(new float[]{-.1f,-.1f,-1,.1f,-.1f,-1,0,.1f,1},COLORS,0,3,
                camera(perspective,NaturalAnimalProjection.ClipDepth.UNKNOWN,false));
        require(crossingEye.get("trianglesWithNonpositiveWVertices").equals(1)
                && crossingEye.get("positiveWInputBoundsCoverAllVertices").equals(false)
                && map(crossingEye,"positiveWInputPixelBounds").get("partialPositiveWSubset").equals(true)
                && map(crossingEye,"positiveWInputPixelBounds").get("coversAllInputVertices").equals(false),"Eye-plane crossing was silently treated as complete input bounds");
        var empty = NaturalAnimalProjection.summarize(new float[0],new int[0],0,0,unknown);
        require(empty.get("alphaHistogram").equals(Map.of()) && !map(empty,"clippedPixelBounds").get("available").equals(true)
                && map(empty,"vertexDistances").get("available").equals(false),"Empty geometry fabricated bounds or alpha");
        float[] wZero = identity(); wZero[15]=0;
        var singular = NaturalAnimalProjection.summarize(new float[]{0,0,0,0,0,0,0,0,0},COLORS,0,3,camera(wZero,NaturalAnimalProjection.ClipDepth.UNKNOWN,false));
        require(singular.get("zeroWVertices").equals(3) && !map(singular,"clippedPixelBounds").get("available").equals(true),
                "Nonprojectable W=0 boundary acquired trusted bounds");
    }

    private static void guards() {
        var camera = camera(identity(),NaturalAnimalProjection.ClipDepth.UNKNOWN,false);
        expect(()->NaturalAnimalProjection.summarize(new float[8],COLORS,0,3,camera));
        expect(()->NaturalAnimalProjection.summarize(new float[9],COLORS,1,2,camera));
        expect(()->NaturalAnimalProjection.summarize(new float[9],COLORS,0,6,camera));
        expect(()->NaturalAnimalProjection.summarize(new float[]{Float.NaN,0,0,0,0,0,0,0,0},COLORS,0,3,camera));
        expect(()->NaturalAnimalProjection.summarize(new float[]{Float.POSITIVE_INFINITY,0,0,0,0,0,0,0,0},COLORS,0,3,camera));
        float[] nonfinite = identity();nonfinite[5]=Float.NaN;expect(()->camera(nonfinite,NaturalAnimalProjection.ClipDepth.UNKNOWN,false));
        expect(()->new NaturalAnimalProjection.Camera(0,0,0,identity(),identity(),0,100,10,false,NaturalAnimalProjection.ClipDepth.UNKNOWN));
        expect(()->new NaturalAnimalProjection.Camera(0,0,0,identity(),identity(),100,100,Double.NaN,false,NaturalAnimalProjection.ClipDepth.UNKNOWN));
        expect(()->NaturalAnimalProjection.summarize(new float[(NaturalAnimalProjection.MAX_VERTICES+3)*3],new int[NaturalAnimalProjection.MAX_VERTICES+3],0,0,camera));
    }

    private static NaturalAnimalProjection.Camera camera(float[] projection,NaturalAnimalProjection.ClipDepth depth,boolean reverse) {
        return new NaturalAnimalProjection.Camera(0,0,0,identity(),projection,100,100,10,reverse,depth);
    }
    private static float[] identity() { float[] m=new float[16];m[0]=m[5]=m[10]=m[15]=1;return m; }
    @SuppressWarnings("unchecked") private static Map<String,Object> map(Map<String,Object> value,String key) { return (Map<String,Object>)value.get(key); }
    @SuppressWarnings("unchecked") private static Map<String,Object> plane(Map<String,Object> value,String key) { return (Map<String,Object>)map(value,"planes").get(key); }
    private static void bounds(Map<String,Object> result,String key,double minX,double minY,double maxX,double maxY) {
        Map<String,Object> b=map(result,key);require(Boolean.TRUE.equals(b.get("available")),"Expected available analytic bounds");
        close(b.get("minimumX"),minX);close(b.get("minimumY"),minY);close(b.get("maximumX"),maxX);close(b.get("maximumY"),maxY);
    }
    private static void close(Object observed,double expected) { require(observed instanceof Number && Math.abs(((Number)observed).doubleValue()-expected)<1e-7,"Analytic projected bounds differ"); }
    private static void expect(Runnable action) { try {action.run();throw new AssertionError("Expected geometric receipt rejection");}catch(IllegalStateException expected){ } }
    private static void require(boolean valid,String reason) { if(!valid)throw new AssertionError(reason); }
}
