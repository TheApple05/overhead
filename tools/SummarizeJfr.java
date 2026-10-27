/*
 * Local-only JDK 25 profiling helper; no external dependencies or production hooks.
 * Compile: javac -d <private-tool-directory> tools/SummarizeJfr.java
 * Run: java -cp <private-tool-directory> SummarizeJfr --input <local.jfr> --output <new-local.json>
 * Optional suffixes: --focus-method dev.overhead.cloud.CloudLayers.publish
 *                   --start-utc <inclusive-ISO-Instant> --end-utc <exclusive-ISO-Instant>
 * The output parent must already exist. Existing reports are never replaced.
 */
import jdk.jfr.consumer.RecordedClass;
import jdk.jfr.consumer.RecordedEvent;
import jdk.jfr.consumer.RecordedFrame;
import jdk.jfr.consumer.RecordedMethod;
import jdk.jfr.consumer.RecordedStackTrace;
import jdk.jfr.consumer.RecordingFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/** Streams one explicitly selected recording; report labels contain class/method names only. */
public final class SummarizeJfr {
    private static final int TOP = 40;
    private static final int AGGREGATE_CAPACITY = 4096;
    private static final int MAX_NAME = 512;
    private static final int MAX_FRAMES = 4096;
    private static final String PREFIX = "dev.overhead.";
    private static final java.util.regex.Pattern HIDDEN_SUFFIX = java.util.regex.Pattern.compile("[/.]0x[0-9a-fA-F]+");

    private SummarizeJfr() { }

    public static void main(String[] args) {
        try {
            if (args.length == 1 && args[0].equals("--self-test")) {
                selfTest();
                System.out.println("JFR summarizer self-test passed; no recording was read or Java client started.");
                return;
            }
            if (args.length < 4 || args.length > 10 || args.length % 2 != 0
                    || !args[0].equals("--input") || !args[2].equals("--output"))
                throw new Rejected("Use --input <local.jfr> --output <new-local.json> with optional focus and paired UTC bounds.");
            Map<String, String> options = new HashMap<>();
            for (int i = 4; i < args.length; i += 2) {
                if (!List.of("--focus-method", "--start-utc", "--end-utc").contains(args[i])
                        || options.putIfAbsent(args[i], args[i + 1]) != null)
                    throw new Rejected("Optional arguments must be recognized unique pairs.");
            }
            String focus = options.getOrDefault("--focus-method", "");
            if (options.containsKey("--focus-method")) {
                if (!focus.startsWith(PREFIX) || !focus.matches("[A-Za-z0-9_.$<>]+") || focus.length() > MAX_NAME)
                    throw new Rejected("Focus must be one explicit dev.overhead class.method name.");
            }
            Window window = Window.parse(options.get("--start-utc"), options.get("--end-utc"));
            Path input = checkedInput(Path.of(args[1]));
            Path output = checkedOutput(Path.of(args[3]));
            Summary summary = summarize(input, focus, window);
            writeNewReport(output, summary.json());
            System.out.println("Streaming JFR diagnostic summary written; sample weights are not benchmark acceptance.");
        } catch (Rejected error) {
            System.err.println("JFR summary rejected: " + error.getMessage());
            System.exit(1);
        } catch (IOException | RuntimeException error) {
            // Consumer and filesystem errors can embed recording paths or recorded data.
            System.err.println("JFR summary failed; recording paths, event payloads and environment details are not printed.");
            System.exit(1);
        }
    }

    private static Path checkedInput(Path requested) throws IOException {
        Path path = requested.toAbsolutePath().normalize();
        rejectLinks(path);
        if (!path.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".jfr")
                || !Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) || !path.equals(path.toRealPath()))
            throw new Rejected("Input must be an existing local JFR file without linked ancestors.");
        return path;
    }

    private static Path checkedOutput(Path requested) throws IOException {
        Path path = requested.toAbsolutePath().normalize();
        rejectLinks(path);
        Path parent = path.getParent();
        if (!path.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".json")
                || parent == null || !Files.isDirectory(parent, LinkOption.NOFOLLOW_LINKS)
                || !parent.equals(parent.toRealPath()))
            throw new Rejected("Output must be a JSON file inside an existing explicitly selected local directory.");
        if (Files.exists(path, LinkOption.NOFOLLOW_LINKS))
            throw new Rejected("Output already exists; select a new report to preserve earlier evidence.");
        return path;
    }

    private static void rejectLinks(Path path) throws IOException {
        for (Path current = path; current != null; current = current.getParent()) {
            if (Files.isSymbolicLink(current)) throw new Rejected("Linked inputs and output directories are not supported.");
            if (Files.exists(current, LinkOption.NOFOLLOW_LINKS) && !current.equals(current.toRealPath()))
                throw new Rejected("Redirected inputs and output directories are not supported.");
        }
    }

    private record Window(Instant start, Instant end) {
        static Window parse(String start, String end) {
            if (start == null && end == null) return new Window(null, null);
            if (start == null || end == null) throw new Rejected("UTC bounds must be supplied together.");
            try {
                Instant from = Instant.parse(start), to = Instant.parse(end);
                if (!from.isBefore(to)) throw new Rejected("UTC bounds must describe a positive half-open interval.");
                Duration.between(from, to).toNanos();
                return new Window(from, to);
            } catch (java.time.format.DateTimeParseException | ArithmeticException invalid) {
                throw new Rejected("UTC bounds must be ISO Instants with a representable duration.");
            }
        }
        boolean contains(Instant time) { return start == null || !time.isBefore(start) && time.isBefore(end); }
        long durationNanos() { return start == null ? 0 : Duration.between(start, end).toNanos(); }
    }

    private static Summary summarize(Path input, String focus, Window window) throws IOException {
        Summary summary = new Summary(focus, window);
        try (RecordingFile recording = new RecordingFile(input)) {
            while (recording.hasMoreEvents()) {
                RecordedEvent event = recording.readEvent();
                summary.totalEvents++;
                String type = event.getEventType().getName();
                boolean allocation = type.equals("jdk.ObjectAllocationSample");
                boolean execution = type.equals("jdk.ExecutionSample");
                boolean nativeSample = type.equals("jdk.NativeMethodSample");
                if (!allocation && !execution && !nativeSample) continue;
                if (!window.contains(event.getStartTime())) { summary.sampleEventsOutsideWindow++; continue; }
                long weight = allocation ? event.getLong("weight") : 1;
                if (weight < 0) throw new Rejected("A sampled allocation weight is invalid.");
                if (allocation) {
                    summary.allocationEvents++;
                    summary.allocationWeight = Math.addExact(summary.allocationWeight, weight);
                } else if (execution) summary.executionEvents++;
                else summary.nativeMethodEvents++;
                summary.time(event.getStartTime());
                RecordedStackTrace stack = event.getStackTrace();
                if (stack == null) { summary.eventsWithoutStacks++; continue; }
                if (stack.isTruncated()) summary.truncatedStacks++;
                List<RecordedFrame> frames = stack.getFrames();
                if (frames.size() > MAX_FRAMES) summary.analysisCappedStacks++;
                HashSet<String> inclusive = new HashSet<>();
                String lowest = null;
                for (int i = 0; i < Math.min(MAX_FRAMES, frames.size()); i++) {
                    RecordedMethod method = frames.get(i).getMethod();
                    if (method == null || method.getType() == null) continue;
                    String className = method.getType().getName();
                    if (!className.startsWith(PREFIX)) continue;
                    String name = safeName(className) + "." + safeName(method.getName());
                    if (lowest == null) lowest = name;
                    inclusive.add(name);
                }
                if (lowest == null) continue;
                if (!focus.isEmpty() && !inclusive.contains(focus)) continue;
                if (allocation) {
                    summary.overheadAllocationEvents++;
                    summary.overheadAllocationWeight = Math.addExact(summary.overheadAllocationWeight, weight);
                    RecordedClass objectClass = event.getValue("objectClass");
                    String objectName = objectClass == null ? "<unavailable>" : safeName(objectClass.getName());
                    summary.allocationLowest.add(new Site(lowest, objectName), weight);
                    for (String method : inclusive) summary.allocationInclusive.add(new Site(method, ""), weight);
                } else {
                    summary.overheadCpuEvents++;
                    summary.cpuLowest.add(new Site(lowest, ""), 1);
                    for (String method : inclusive) summary.cpuInclusive.add(new Site(method, ""), 1);
                }
            }
        }
        return summary;
    }

    private static String safeName(String name) {
        // Hidden lambda suffixes are VM addresses, add cardinality and are not useful method identities.
        String stable = HIDDEN_SUFFIX.matcher(name).replaceAll("/hidden");
        return stable.length() <= MAX_NAME ? stable : stable.substring(0, MAX_NAME) + "<truncated>";
    }

    private static void writeNewReport(Path output, String report) throws IOException {
        Path temporary = Files.createTempFile(output.getParent(), ".jfr-summary-", ".tmp");
        try {
            Files.writeString(temporary, report, StandardCharsets.UTF_8);
            if (Files.exists(output, LinkOption.NOFOLLOW_LINKS))
                throw new Rejected("Output was created during analysis; select a new report.");
            try { Files.move(temporary, output, StandardCopyOption.ATOMIC_MOVE); }
            catch (AtomicMoveNotSupportedException ignored) { Files.move(temporary, output); }
        } finally { Files.deleteIfExists(temporary); }
    }

    private record Site(String method, String objectClass) { }

    /** Weighted Space-Saving counters: bounded even for recordings with unbounded generated classes. */
    private static final class Top {
        private final int capacity;
        private final Map<Site, Counter> counters = new HashMap<>();
        private final TreeSet<Counter> ranked = new TreeSet<>(Comparator.comparingLong((Counter x) -> x.weight)
                .thenComparingLong(x -> x.sequence));
        private long sequence, evictions, admissions;
        Top(int capacity) { this.capacity = capacity; }
        void add(Site site, long weight) {
            Counter current = counters.get(site);
            if (current != null) {
                ranked.remove(current);
                current.weight = Math.addExact(current.weight, weight);
                current.observedEvents = Math.addExact(current.observedEvents, 1);
            } else {
                long error = 0;
                if (counters.size() == capacity) {
                    Counter smallest = ranked.pollFirst();
                    counters.remove(smallest.site);
                    error = smallest.weight;
                    evictions++;
                }
                current = new Counter(site, Math.addExact(error, weight), error, ++sequence);
                counters.put(site, current);
                admissions++;
            }
            ranked.add(current);
        }
        List<Counter> top() {
            ArrayList<Counter> result = new ArrayList<>(counters.values());
            result.sort(Comparator.comparingLong((Counter x) -> x.weight).reversed()
                    .thenComparing(x -> x.site.method).thenComparing(x -> x.site.objectClass));
            return result.subList(0, Math.min(TOP, result.size()));
        }
        void json(StringBuilder out, boolean bytes, boolean objectTypes) {
            out.append("{\"aggregationExact\":").append(evictions == 0)
                    .append(",\"aggregateCapacity\":").append(capacity)
                    .append(",\"keysAdmittedIncludingReentries\":").append(admissions)
                    .append(",\"evictions\":").append(evictions).append(",\"top40\":[");
            boolean first = true;
            for (Counter item : top()) {
                if (!first) out.append(','); first = false;
                out.append("{\"method\":"); string(out, item.site.method);
                if (objectTypes) { out.append(",\"objectClass\":"); string(out, item.site.objectClass); }
                out.append(bytes ? ",\"weightedAllocationSampleBytesUpperBound\":" : ",\"cpuSamplesUpperBound\":")
                        .append(item.weight).append(",\"aggregationErrorUpperBound\":").append(item.error)
                        .append(",\"observedEventsSinceAdmission\":").append(item.observedEvents).append('}');
            }
            out.append("]}");
        }
    }

    private static final class Counter {
        final Site site;
        final long error, sequence;
        long weight, observedEvents = 1;
        Counter(Site site, long weight, long error, long sequence) {
            this.site = site; this.weight = weight; this.error = error; this.sequence = sequence;
        }
    }

    private static final class Summary {
        final String focus;
        final Window window;
        long totalEvents, allocationEvents, executionEvents, nativeMethodEvents;
        long sampleEventsOutsideWindow;
        long allocationWeight, overheadAllocationEvents, overheadAllocationWeight, overheadCpuEvents;
        long eventsWithoutStacks, truncatedStacks, analysisCappedStacks;
        Instant first, last;
        final Top allocationLowest = new Top(AGGREGATE_CAPACITY), allocationInclusive = new Top(AGGREGATE_CAPACITY);
        final Top cpuLowest = new Top(AGGREGATE_CAPACITY), cpuInclusive = new Top(AGGREGATE_CAPACITY);
        Summary(String focus, Window window) { this.focus = focus; this.window = window; }
        void time(Instant value) {
            if (first == null || value.isBefore(first)) first = value;
            if (last == null || value.isAfter(last)) last = value;
        }
        String json() {
            StringBuilder out = new StringBuilder(32768);
            out.append("{\"schemaVersion\":2,\"status\":\"local_streaming_jfr_diagnostic_not_benchmark\",")
                    .append("\"focusMethod\":"); string(out, focus);
            out.append(",\"analysisWindow\":{\"bounded\":").append(window.start != null)
                    .append(",\"durationNanos\":").append(window.durationNanos())
                    .append(",\"sampleEventsExcluded\":").append(sampleEventsOutsideWindow)
                    .append(",\"semantics\":\"sample start times in [start,end); absolute bounds remain private\"}");
            out.append(",\"topLimit\":").append(TOP).append(",\"maximumAnalyzedFramesPerEvent\":").append(MAX_FRAMES)
                    .append(",\"maximumClassOrMethodNameCharacters\":").append(MAX_NAME)
                    .append(",\"sampledEventSpanNanos\":").append(first == null ? 0 : Duration.between(first, last).toNanos())
                    .append(",\"totalEventsRead\":").append(totalEvents)
                    .append(",\"allocationSampleEvents\":").append(allocationEvents)
                    .append(",\"executionSampleEvents\":").append(executionEvents)
                    .append(",\"nativeMethodSampleEvents\":").append(nativeMethodEvents)
                    .append(",\"allAllocationSampleWeightsBytes\":").append(allocationWeight)
                    .append(",\"selectedOverheadAllocationSampleEvents\":").append(overheadAllocationEvents)
                    .append(",\"selectedOverheadAllocationSampleWeightsBytes\":").append(overheadAllocationWeight)
                    .append(",\"selectedOverheadCpuSampleEvents\":").append(overheadCpuEvents)
                    .append(",\"sampledEventsWithoutStacks\":").append(eventsWithoutStacks)
                    .append(",\"sampledStacksTruncatedInRecording\":").append(truncatedStacks)
                    .append(",\"sampledStacksCappedByAnalyzer\":").append(analysisCappedStacks)
                    .append(",\"allocationLowestOverheadFrameAndType\":"); allocationLowest.json(out, true, true);
            out.append(",\"allocationInclusiveOverheadMethods\":"); allocationInclusive.json(out, true, false);
            out.append(",\"cpuLowestOverheadFrame\":"); cpuLowest.json(out, false, false);
            out.append(",\"cpuInclusiveOverheadMethods\":"); cpuInclusive.json(out, false, false);
            out.append(",\"limits\":[");
            String[] limits = {
                    "ObjectAllocationSample weights estimate sampled allocated bytes; they are not exact allocation counts, byte rates, per-frame deltas or acceptance measurements.",
                    "CPU counts combine jdk.ExecutionSample and jdk.NativeMethodSample events; they do not measure p95 latency or exact CPU time.",
                    "Lowest means the first observed dev.overhead frame from stack top; it is not an exclusive wall-time attribution.",
                    "Inclusive method aggregates overlap and must not be added together. Repeated same-name frames count once per event; overload descriptors are intentionally merged.",
                    "Only sampled stacks containing dev.overhead frames enter Overhead aggregates; truncated or unavailable stacks may omit real callers.",
                    "Paired UTC bounds filter all sample aggregates to the half-open interval. totalEventsRead still counts every event in the file; allocation weights are sampled estimates even in a bounded window.",
                    "When focusMethod is nonempty, only stacks containing that exact observed method enter the selected Overhead aggregates; interval-scoped input sample counters remain unfiltered by method.",
                    "Each table retains at most4096 weighted Space-Saving counters. Without evictions aggregates are exact sums of observed sample weights; after evictions the interval from upper bound minus error to upper bound encloses the tracked sampled weight.",
                    "Observed events since admission are lower-bound counts after an eviction; inspect aggregationExact and evictions before interpretation.",
                    "Top40 tables are partial rankings, not a complete call graph. Hidden VM suffixes are normalized and names over512 characters truncated.",
                    "Only class and method labels and aggregate diagnostics are emitted; recording paths, source origins, absolute timestamps, thread names, user identity and environment fields are never exported."
            };
            for (int i = 0; i < limits.length; i++) { if (i != 0) out.append(','); string(out, limits[i]); }
            return out.append("]}\n").toString();
        }
    }

    private static void string(StringBuilder out, String value) {
        out.append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (c < 32) out.append(String.format(java.util.Locale.ROOT, "\\u%04x", (int) c));
                    else out.append(c);
                }
            }
        }
        out.append('"');
    }

    private static void selfTest() {
        Window unrestricted = Window.parse(null, null);
        Instant start = Instant.parse("2020-01-01T00:00:00Z"), end = start.plusNanos(32);
        Window boundedWindow = Window.parse(start.toString(), end.toString());
        if (!unrestricted.contains(Instant.MIN) || !unrestricted.contains(Instant.MAX)
                || boundedWindow.contains(start.minusNanos(1)) || !boundedWindow.contains(start)
                || !boundedWindow.contains(end.minusNanos(1)) || boundedWindow.contains(end)
                || boundedWindow.durationNanos() != 32) throw new IllegalStateException("Analysis-window boundaries failed");
        for (String[] invalid : new String[][]{{start.toString(), null}, {null, end.toString()},
                {start.toString(), start.toString()}, {end.toString(), start.toString()}, {"invalid", end.toString()},
                {Instant.MIN.toString(), Instant.MAX.toString()}}) {
            try { Window.parse(invalid[0], invalid[1]); throw new IllegalStateException("Invalid analysis-window accepted"); }
            catch (Rejected expected) { }
        }
        Top exact = new Top(4);
        Site a = new Site("dev.overhead.A.one", "float[]"), b = new Site("dev.overhead.B.two", "int[]");
        exact.add(a, 20); exact.add(b, 7); exact.add(a, 5);
        if (exact.evictions != 0 || exact.top().getFirst().weight != 25 || exact.top().getFirst().observedEvents != 2)
            throw new IllegalStateException("Exact aggregation failed");
        Top bounded = new Top(1); bounded.add(a, 10); bounded.add(b, 20);
        Counter result = bounded.top().getFirst();
        if (bounded.evictions != 1 || result.weight != 30 || result.error != 10 || result.observedEvents != 1)
            throw new IllegalStateException("Bounded aggregation failed");
        StringBuilder escaped = new StringBuilder(); string(escaped, "A\"\\\nB");
        if (!escaped.toString().equals("\"A\\\"\\\\\\nB\"")) throw new IllegalStateException("JSON escaping failed");
        if (!safeName("dev.overhead.C$$Lambda/0x1234").equals("dev.overhead.C$$Lambda/hidden"))
            throw new IllegalStateException("Hidden class normalization failed");
    }

    private static final class Rejected extends RuntimeException {
        Rejected(String reason) { super(reason); }
    }
}
