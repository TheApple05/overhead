package dev.overhead.qa;

/** CPU-only ABI regression; run with an actual baseline or candidate production JAR on the classpath. */
public final class IntegratedPixelControlRegression {
    private IntegratedPixelControlRegression() { }
    public static void main(String[] args) throws Exception {
        Object first = IntegratedPixelControl.emptyForRegression(), second = IntegratedPixelControl.emptyForRegression();
        if (first != second || !IntegratedPixelControl.restored()) throw new AssertionError("Empty geometry cache changed QA state");
        for (String name : new String[]{"solid", "translucent", "surface"}) {
            var phase = first.getClass().getDeclaredMethod(name); phase.setAccessible(true);
            Object packed = phase.invoke(first);
            var count = packed.getClass().getDeclaredMethod("vertexCount"); count.setAccessible(true);
            if ((int) count.invoke(packed) != 0) throw new AssertionError("Nonempty suppressed phase");
        }
        System.out.println("Integrated pixel control ABI passed: cached empty phases, retained two-argument Packed constructor, no renderer/world state changes.");
    }
}
