package dev.overhead.qa;

import com.google.gson.GsonBuilder;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.LongSupplier;

/** Opt-in QA observations only. No simulation, scene getter, face iterator or world access. */
public final class OceanStageProbe {
    public static final String PROPERTY = "overhead.qa.oceanStageProbe";
    public static final String POLICY = "p22-coarse-ocean-wall-thread-cpu-allocation-v1";
    public static final String PRODUCTION = "e2888c44b0916f0d771e9eadc7ab1ae4c2f221e4adcda04bed0d1f7722ec0db2";
    public static final int ROUTE_TICKS = 640;
    static final int MAX_ROWS = 4096, METRICS = 3;
    public enum Stage {
        CLIENT_ENVELOPE, OCEAN_CORE, HABITAT_SELECTION, MOVE_AND_EXTRACT,
        HABITAT_EFFECTS, PLANKTON_GLINT_PASS, CLOUD_PUBLICATION
    }
    private static Collector collector;
    private static Map<String,Object> capabilities;
    private static Map<String,Object> targetAbi;
    private OceanStageProbe() { }

    public static boolean requested() { return Boolean.getBoolean(PROPERTY); }
    public static void validateRequestedMode() {
        if (!requested()) return;
        require(Boolean.getBoolean("overhead.qa.earlyOceanAllocationOnly")
                && Boolean.getBoolean("overhead.qa.logicalPrefixObservation")
                && Boolean.getBoolean("overhead.qa.sceneResetV4")
                && !Boolean.getBoolean("overhead.qa.earlyOceanTimingOnly")
                && !Boolean.getBoolean("overhead.qa.earlyOceanDetailProbe")
                && !Boolean.getBoolean("overhead.qa.cloudPublicationStages")
                && !Boolean.getBoolean("overhead.qa.surfaceMaterialProbe")
                && !Boolean.getBoolean("overhead.qa.shaderMaterialDiagnostic")
                && !Boolean.getBoolean("overhead.qa.satellites")
                && !Boolean.getBoolean("overhead.qa.shaderCompatibility"), "Explicit allocation/logical-prefix/v4-only mode required");
    }
    public static void prepare() {
        if (!requested()) return;
        validateRequestedMode();
        targetAbi=OceanStageProbeAbi.verify();
        ThreadMXBean cpu = ManagementFactory.getThreadMXBean();
        boolean cpuAvailable = false, cpuEnabled = false, allocationAvailable = false, allocationEnabled = false;
        String cpuReason = "unsupported", allocationReason = "unsupported";
        try {
            if (cpu.isCurrentThreadCpuTimeSupported()) {
                if (!cpu.isThreadCpuTimeEnabled()) { cpu.setThreadCpuTimeEnabled(true); cpuEnabled = true; }
                cpuAvailable = cpu.isThreadCpuTimeEnabled() && cpu.getCurrentThreadCpuTime() >= 0;
                cpuReason = cpuAvailable ? "" : "disabled_or_negative_counter";
            }
        } catch (RuntimeException failure) { cpuReason = failure.getClass().getSimpleName(); }
        com.sun.management.ThreadMXBean allocated = cpu instanceof com.sun.management.ThreadMXBean bean ? bean : null;
        long owner = Thread.currentThread().threadId();
        try {
            if (allocated != null && allocated.isThreadAllocatedMemorySupported()) {
                if (!allocated.isThreadAllocatedMemoryEnabled()) { allocated.setThreadAllocatedMemoryEnabled(true); allocationEnabled = true; }
                allocationAvailable = allocated.isThreadAllocatedMemoryEnabled() && allocated.getThreadAllocatedBytes(owner) >= 0;
                allocationReason = allocationAvailable ? "" : "disabled_or_negative_counter";
            }
        } catch (RuntimeException failure) { allocationReason = failure.getClass().getSimpleName(); }
        final boolean hasCpu = cpuAvailable, hasAllocation = allocationAvailable;
        collector = new Collector(System::nanoTime, () -> hasCpu ? cpu.getCurrentThreadCpuTime() : -1,
                () -> hasAllocation ? allocated.getThreadAllocatedBytes(owner) : -1,
                () -> Thread.currentThread().threadId(), owner, hasCpu, hasAllocation, ROUTE_TICKS);
        capabilities = Map.of("wall", Map.of("available",true,"counter","System.nanoTime elapsed"),
                "threadCpu", Map.of("available",hasCpu,"counter","ThreadMXBean.getCurrentThreadCpuTime",
                        "reason",cpuReason,"enabledByProbe",cpuEnabled),
                "allocatedBytes", Map.of("available",hasAllocation,"counter","ThreadMXBean.getThreadAllocatedBytes(owner)",
                        "reason",allocationReason,"enabledByProbe",allocationEnabled));
        // Prime all counters before warmup; collector storage was allocated above, outside measured spans.
        collector.read(0); collector.read(1); collector.read(2);
    }
    public static void start() {
        if (!requested()) return;
        validateRequestedMode(); require(collector != null,"Probe must be prepared before warmup"); collector.start();
    }
    public static void stop() { if (collector != null) collector.stop(); }
    public static boolean recording() { return collector != null && collector.active; }
    public static void enter(Stage stage) { if (collector != null && collector.active) collector.enter(stage); }
    public static void exit(Stage stage) { if (collector != null && collector.active) collector.exit(stage); }
    public static void column(long hash,double time) { if (collector != null && collector.active) collector.column(hash,time); }
    /** Gson's default omits null map values. Only the opt-in report changes that serialization policy. */
    public static String json(Map<String,Object> report) { return new GsonBuilder().setPrettyPrinting().serializeNulls().create().toJson(report); }
    public static Map<String,Object> report() {
        require(requested() && collector != null,"No opt-in probe observations");
        var result = new LinkedHashMap<String,Object>(collector.report());
        result.put("schemaVersion",1); result.put("policy",POLICY); result.put("productionJarSha256",PRODUCTION);
        result.put("capabilities",capabilities);
        result.put("targetAbi",targetAbi);
        result.put("clockScope","Wall elapsed and actual current-client-thread CPU are separate counters. CPU/allocations unavailable or negative are null, never measured zeros.");
        result.put("observerScope","Client envelope includes the complete original production tick/publication, concurrent QA hooks and in-span probe work, including MixinExtras argument arrays/boxing. Boundary prologues, counter reads and ledger storage also have portions outside their own measured interval. No overhead is subtracted or calibrated away; this is a hotspot diagnostic, not an acceptance benchmark. No world queries, scene/face iteration or work relocation. Columns count only; no per-face/per-column timers.");
        result.put("loopScope","PLANKTON_GLINT_PASS includes all columns, billboards, source/swept validation, immutable publication and surface glints; it is not a pure trig timing.");
        result.put("performanceAcceptance",false); result.put("gpuCompletionClaimed",false);
        return result;
    }
    static void require(boolean valid,String message) { if (!valid) throw new IllegalStateException("Ocean stage probe: "+message); }

    /** Pure bounded ledger. Each stage has wall/CPU/allocation inclusive and exclusive values per real client tick. */
    static final class Collector {
        final LongSupplier wall,cpu,bytes,thread;
        final long owner;
        final boolean[] available;
        final int capacity;
        final Stage[] stack = new Stage[16];
        final long[][] starts = new long[16][METRICS], children = new long[16][METRICS];
        final long[][] inclusive = new long[Stage.values().length][METRICS], exclusive = new long[Stage.values().length][METRICS];
        final int[] calls = new int[Stage.values().length];
        final long[] rows;
        final int[] callRows;
        final long[] columns,groups,duplicateColumns;
        int depth,count;
        long columnCount,groupCount,duplicateCount,lastHash,lastTimeBits;
        boolean active,started;
        Collector(LongSupplier wall,LongSupplier cpu,LongSupplier bytes,LongSupplier thread,
                  long owner,boolean cpuAvailable,boolean allocationAvailable,int capacity) {
            require(capacity>0 && capacity<=MAX_ROWS,"Unbounded sample storage");
            this.wall=wall;this.cpu=cpu;this.bytes=bytes;this.thread=thread;this.owner=owner;
            this.available=new boolean[]{true,cpuAvailable,allocationAvailable};this.capacity=capacity;
            rows=new long[capacity*inclusive.length*METRICS*2];callRows=new int[capacity*inclusive.length];
            columns=new long[capacity];groups=new long[capacity];duplicateColumns=new long[capacity];
        }
        long read(int metric) { return !available[metric]?-1:switch(metric){case 0->wall.getAsLong();case 1->cpu.getAsLong();default->bytes.getAsLong();}; }
        void owned() { require(thread.getAsLong()==owner,"Cross-thread or stale owner"); }
        void start() { owned();require(!started && !active && depth==0,"Probe cannot restart or inherit open spans");started=active=true; }
        void stop() { owned();require(depth==0,"Capture stopped with unfinished spans");active=false; }
        void enter(Stage stage) {
            owned();require(active && depth<stack.length,"Inactive or unbounded stage nesting");
            Stage parent=depth==0?null:stack[depth-1];
            Stage expected=stage==Stage.CLIENT_ENVELOPE?null:
                    stage==Stage.OCEAN_CORE || stage==Stage.CLOUD_PUBLICATION?Stage.CLIENT_ENVELOPE:
                    stage==Stage.HABITAT_SELECTION || stage==Stage.MOVE_AND_EXTRACT?Stage.OCEAN_CORE:
                    stage==Stage.HABITAT_EFFECTS?Stage.MOVE_AND_EXTRACT:Stage.HABITAT_EFFECTS;
            require(parent==expected,"Unknown stage parent/order");
            if(stage==Stage.CLIENT_ENVELOPE) {
                require(count<capacity,"Bounded sample storage exhausted");
                Arrays.fill(calls,0);columnCount=groupCount=duplicateCount=0;
                for(int s=0;s<inclusive.length;s++)for(int m=0;m<METRICS;m++)inclusive[s][m]=exclusive[s][m]=available[m]?0:-1;
            }
            require(calls[stage.ordinal()]++==0,"Stage repeated within a client tick");
            stack[depth]=stage;
            for(int m=0;m<METRICS;m++){starts[depth][m]=read(m);children[depth][m]=available[m]?0:-1;}
            depth++;
        }
        void exit(Stage stage) {
            owned();require(active && depth>0 && stack[depth-1]==stage,"Unbalanced stage return");
            int frame=--depth,id=stage.ordinal();
            for(int m=0;m<METRICS;m++) {
                long end=read(m),begin=starts[frame][m];
                // nanoTime has an arbitrary signed origin; only its duration is meaningful.
                long elapsed=m==0?end-begin:begin<0 || end<begin?-1:end-begin;
                if(m==0)require(elapsed>=0,"Wall clock reversed");
                long child=children[frame][m];
                require(elapsed<0 || child<0 || elapsed>=child,"Child metric exceeds inclusive parent");
                inclusive[id][m]=elapsed;exclusive[id][m]=elapsed<0 || child<0?-1:elapsed-child;
                if(depth>0)children[depth-1][m]=elapsed<0 || children[depth-1][m]<0?-1:children[depth-1][m]+elapsed;
            }
            stack[frame]=null;
            if(stage==Stage.CLIENT_ENVELOPE) {
                require(calls[Stage.OCEAN_CORE.ordinal()]==1,"Missing actual production ocean tick");
                require(calls[Stage.MOVE_AND_EXTRACT.ordinal()]==calls[Stage.HABITAT_EFFECTS.ordinal()]
                        && calls[Stage.HABITAT_EFFECTS.ordinal()]==calls[Stage.PLANKTON_GLINT_PASS.ordinal()],"Missing loop or extraction boundary");
                for(int s=0;s<inclusive.length;s++)for(int m=0;m<METRICS;m++){
                    rows[offset(count,s,m)]=inclusive[s][m];rows[offset(count,s,m+METRICS)]=exclusive[s][m];
                }
                System.arraycopy(calls,0,callRows,count*calls.length,calls.length);
                columns[count]=columnCount;groups[count]=groupCount;duplicateColumns[count]=duplicateCount;count++;
            }
        }
        void column(long hash,double time) {
            owned();require(active && depth>0 && stack[depth-1]==Stage.PLANKTON_GLINT_PASS && Double.isFinite(time),"Column counter escaped its coarse pass");
            long bits=Double.doubleToLongBits(time);
            if(columnCount==0 || hash!=lastHash || bits!=lastTimeBits)groupCount++;else duplicateCount++;
            lastHash=hash;lastTimeBits=bits;columnCount++;
        }
        Map<String,Object> report() {
            owned();require(!active && depth==0 && started,"Stop collection before reading results");
            List<Map<String,Object>> records=new ArrayList<>(count);
            for(int tick=0;tick<count;tick++) {
                var stages=new LinkedHashMap<String,Object>();
                for(Stage stage:Stage.values()) {
                    int id=stage.ordinal();var values=new LinkedHashMap<String,Object>();
                    values.put("calls",callRows[tick*calls.length+id]);
                    for(int m=0;m<METRICS;m++) {
                        String name=switch(m){case 0->"wallNanos";case 1->"threadCpuNanos";default->"allocatedBytes";};
                        values.put(name,nullable(rows[offset(tick,id,m)]));values.put("exclusive"+Character.toUpperCase(name.charAt(0))+name.substring(1),nullable(rows[offset(tick,id,m+METRICS)]));
                    }
                    stages.put(stage.name(),values);
                }
                records.add(Map.of("tick",tick+1,"stages",stages,"cloudPublished",callRows[tick*calls.length+Stage.CLOUD_PUBLICATION.ordinal()]==1,
                        "columnCalls",columns[tick],"habitatHashTimeGroups",groups[tick],"duplicateHashTimeColumns",duplicateColumns[tick]));
            }
            var completeness=new LinkedHashMap<String,Object>();
            for(int metric=0;metric<METRICS;metric++) {
                int missingInclusive=0,missingExclusive=0;
                for(int tick=0;tick<count;tick++)for(int stage=0;stage<Stage.values().length;stage++) {
                    if(rows[offset(tick,stage,metric)]<0)missingInclusive++;
                    if(rows[offset(tick,stage,metric+METRICS)]<0)missingExclusive++;
                }
                String name=switch(metric){case 0->"wallNanos";case 1->"threadCpuNanos";default->"allocatedBytes";};
                completeness.put(name,Map.of("counterAvailable",available[metric],"missingInclusiveValues",missingInclusive,
                        "missingExclusiveValues",missingExclusive,"complete",available[metric] && missingInclusive==0 && missingExclusive==0));
            }
            return Map.of("rows",records,"realClientTicks",count,"balancedNestedSpans",true,"metricCompleteness",completeness,
                    "additionalWorldQueries",0,"perFaceTimers",0,"perColumnTimers",0,
                    "allocationInHotCollectorCode","During active collection: no new collector objects; bounded arrays and primitive counters only. Report objects are built after stop; framework hook costs remain separately disclosed.");
        }
        private int offset(int tick,int stage,int metric) { return (tick*calls.length+stage)*METRICS*2+metric; }
        private static Long nullable(long value) { return value<0?null:value; }
    }
}
