package dev.overhead.render;

import java.util.AbstractList;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.RandomAccess;
import java.util.concurrent.atomic.AtomicLong;

/** Immutable logical faces, with compact columns and a historical lazy object-list view. */
public final class AmbientFaceList extends AbstractList<AmbientQuad> implements RandomAccess {
    private final AmbientQuad[] raw;
    private final PlanktonColumn[] columns;
    private final List<List<AmbientQuad>> parts;
    private final int[] ends;
    private final int size;
    private AmbientQuad[] compatibilityCache;
    private static final AtomicLong MATERIALIZED_FACES = new AtomicLong();
    private static final AtomicLong CACHE_ARRAYS = new AtomicLong();
    private static final AtomicLong CACHE_REFERENCE_SLOTS = new AtomicLong();

    /** Counters include compatibility expansion wherever a legacy caller triggers it, including QA. */
    public record CompatibilityWork(long faces, long cornerVectors, long cacheArrays, long cacheReferenceSlots) { }
    public static CompatibilityWork compatibilityWork() {
        long faces = MATERIALIZED_FACES.get();
        return new CompatibilityWork(faces, faces * 4, CACHE_ARRAYS.get(), CACHE_REFERENCE_SLOTS.get());
    }

    private AmbientFaceList(AmbientQuad[] raw, PlanktonColumn[] columns) {
        this.raw = raw; this.columns = columns; size = raw.length; parts = null; ends = null;
    }
    private AmbientFaceList(List<List<AmbientQuad>> parts, int[] ends, int size) {
        this.parts = parts; this.ends = ends; this.size = size; raw = null; columns = null;
    }
    public static List<AmbientQuad> compact(List<AmbientQuad> source, List<PlanktonColumn> compact) {
        if (compact.isEmpty()) return immutable(source);
        AmbientQuad[] raw = source.toArray(AmbientQuad[]::new);
        PlanktonColumn[] columns = new PlanktonColumn[raw.length];
        int end = 0;
        for (PlanktonColumn column : compact) {
            if (column == null || column.firstQuad() < end || (long) column.firstQuad() + PlanktonColumn.FACES > raw.length)
                throw new IllegalArgumentException("Invalid compact plankton ranges");
            end = column.firstQuad() + PlanktonColumn.FACES;
            for (int index = column.firstQuad(); index < end; index++) {
                if (raw[index] != null) throw new IllegalArgumentException("Compact faces overlap object geometry");
                columns[index] = column;
            }
        }
        return new AmbientFaceList(raw, columns);
    }
    public static List<AmbientQuad> concatenate(List<? extends List<AmbientQuad>> sources) {
        List<List<AmbientQuad>> parts = new ArrayList<>(sources.size());
        int[] ends = new int[sources.size()];
        int total = 0;
        for (List<AmbientQuad> source : sources) {
            List<AmbientQuad> frozen = immutable(source);
            parts.add(frozen); total = Math.addExact(total, frozen.size()); ends[parts.size() - 1] = total;
        }
        return new AmbientFaceList(List.copyOf(parts), ends, total);
    }
    /** Replace only reserved null slots; incidental drawing still sees the original logical size. */
    public static List<AmbientQuad> reservedPrefix(List<AmbientQuad> prefix, List<AmbientQuad> drawn) {
        if (prefix.size() > drawn.size()) throw new IllegalArgumentException("Reserved prefix is missing");
        return concatenate(List.of(prefix, drawn.subList(prefix.size(), drawn.size())));
    }
    static List<AmbientQuad> immutable(List<AmbientQuad> source) {
        if (source == null) return List.of();
        if (source instanceof AmbientFaceList) return source;
        try { return List.copyOf(source); }
        catch (NullPointerException malformed) { return Collections.unmodifiableList(new ArrayList<>(source)); }
    }
    @Override public int size() { return size; }
    @Override public void clear() { throw new UnsupportedOperationException("Published faces are immutable"); }
    @Override public AmbientQuad get(int index) {
        if (index < 0 || index >= size) throw new IndexOutOfBoundsException(index);
        if (parts != null) {
            int part = partAt(index), first = part == 0 ? 0 : ends[part - 1];
            return parts.get(part).get(index - first);
        }
        PlanktonColumn column = columns[index];
        if (column == null) return raw[index];
        // Compatibility is deliberately separate from immutable scalar storage. The native
        // extractor never takes this lock or creates these cached quad/vector objects.
        synchronized (this) {
            if (compatibilityCache == null) {
                compatibilityCache = new AmbientQuad[size];
                CACHE_ARRAYS.incrementAndGet(); CACHE_REFERENCE_SLOTS.addAndGet(size);
            }
            AmbientQuad face = compatibilityCache[index];
            if (face == null) {
                face = column.materialize(index - column.firstQuad()); compatibilityCache[index] = face;
                MATERIALIZED_FACES.incrementAndGet();
            }
            return face;
        }
    }
    private int partAt(int index) {
        int lo = 0, hi = ends.length - 1;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (index < ends[mid]) hi = mid; else lo = mid + 1;
        }
        return lo;
    }
    public static Cursor cursor(List<AmbientQuad> source) { return new Cursor(source); }
    private void resolve(int index, Cursor cursor) {
        if (parts != null) {
            int part = partAt(index), first = part == 0 ? 0 : ends[part - 1];
            cursor.resolve(parts.get(part), index - first); return;
        }
        cursor.column = columns[index];
        cursor.sprite = cursor.column == null ? -1 : index - cursor.column.firstQuad();
        cursor.quad = cursor.column == null ? raw[index] : null;
    }
    /** Extraction-local selector; published lists and scalar arrays remain immutable. */
    public static final class Cursor {
        private final List<AmbientQuad> source;
        private AmbientQuad quad;
        private PlanktonColumn column;
        private int sprite = -1;
        private Cursor(List<AmbientQuad> source) { this.source = source; }
        public void select(int index) {
            if (index < 0 || index >= source.size()) throw new IndexOutOfBoundsException(index);
            resolve(source, index);
        }
        private void resolve(List<AmbientQuad> faces, int index) {
            if (faces instanceof AmbientFaceList compact) compact.resolve(index, this);
            else { quad = faces.get(index); column = null; sprite = -1; }
        }
        public AmbientQuad quad() { return quad; }
        public PlanktonColumn column() { return column; }
        public int sprite() { return sprite; }
    }
}
