package dev.overhead.render;

import java.util.List;
import java.util.Objects;

/** Producer intent only. These roles neither select a pipeline nor suppress any geometry. */
public final class ShaderMaterialRoles {
    private ShaderMaterialRoles() { }

    public enum Role { LEGACY, LIT_BODY, ORGANISM_CORE, SOFT_HALO }
    private static final Role[] ROLES = Role.values();

    public record Span(int firstQuad, int quadCount, Role role) { }

    /** Shared topology metadata; byte storage is built once, never exposed or mutated. */
    public static final class Layout {
        public static final Layout LEGACY = new Layout(new byte[0]);
        private final byte[] roles;
        private Layout(byte[] roles) { this.roles = roles; }
        public int quadCount() { return roles.length; }
        public boolean isLegacy() { return roles.length == 0; }
        public Layout forQuadCount(int count) { return roles.length == count ? this : LEGACY; }
        public Role roleAt(int quad) {
            return quad >= 0 && quad < roles.length ? fromCode(roles[quad]) : Role.LEGACY;
        }
    }

    /** Explicit complete spans avoid identifying a reused texture by its color, opacity or size. */
    public static Layout layout(int quadCount, Span... spans) {
        if (quadCount <= 0 || quadCount > AmbientSceneSnapshot.SOURCE_QUAD_LIMIT)
            throw new IllegalArgumentException("Role layouts must describe a bounded nonempty topology");
        Objects.requireNonNull(spans, "spans");
        byte[] roles = new byte[quadCount];
        int next = 0;
        for (Span span : spans) {
            if (span == null || span.role() == null || span.firstQuad() != next || span.quadCount() <= 0
                    || (long) next + span.quadCount() > quadCount)
                throw new IllegalArgumentException("Role spans must cover the topology exactly in order");
            java.util.Arrays.fill(roles, next, next + span.quadCount(), code(span.role()));
            next += span.quadCount();
        }
        if (next != quadCount) throw new IllegalArgumentException("Role spans do not cover the topology");
        return new Layout(roles);
    }

    public static Layout uniform(int quadCount, Role role) {
        return layout(quadCount, new Span(0, quadCount, role));
    }

    public static Layout orLegacy(Layout layout, int quadCount) {
        return layout == null ? Layout.LEGACY : layout.forQuadCount(quadCount);
    }

    /** Runtime topology validation guards producer/layout drift without changing the faces. */
    public static boolean matchesMaterials(List<AmbientQuad> faces, AmbientQuad.Material[] expected) {
        if (faces == null || expected == null || faces.size() != expected.length) return false;
        for (int i = 0; i < expected.length; i++)
            if (faces.get(i) == null || faces.get(i).material() != expected[i]) return false;
        return true;
    }

    static byte code(Role role) { return (byte) Objects.requireNonNull(role, "role").ordinal(); }
    static boolean validCode(byte code) { return code >= 0 && code < ROLES.length; }
    static Role fromCode(byte code) { return validCode(code) ? ROLES[code] : Role.LEGACY; }
}
