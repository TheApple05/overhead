package dev.overhead.environment;

import dev.overhead.render.AmbientQuad;
import dev.overhead.render.AmbientFaceList;
import dev.overhead.render.PlanktonColumn;
import dev.overhead.render.ShaderMaterialRoles;
import dev.overhead.scene.Observation;
import dev.overhead.scene.SceneSettings;
import dev.overhead.scene.Vec3d;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Loaded-world visual habitats, not scheduled spawn events. The same world-positioned cells
 * own wildlife, plankton, currents and surface light when revisited. No entities, seed access,
 * chunk requests, block changes or server state. Every emitted volume is checked this tick.
 */
public final class BioluminescentSwarm {
    public static final int MAX_BLOCK_READS = 768;
    public static final int MAX_QUADS = 2048;
    static final int SEARCH_READS = 24;
    private static final double TAU = Math.PI * 2;
    // Each bloom uses one shared texture field across its independently validated cells.
    // These immutable regions are reused; publishing a face does not allocate UV metadata.
    private static final AmbientQuad.UvRect[][] SURFACE_BLOOM_UV = uvGrid(5, new float[]{0, .2f, .4f, .6f, .8f, 1});
    private static final AmbientQuad.UvRect[][] SURFACE_CURRENT_UV = uvGrid(4, new float[]{0, .3f, .7f, 1});
    private static final AmbientQuad.UvRect[][][] SURFACE_CURRENT_RUN_UV = {
            uvGrid(1, new float[]{0, .3f, .7f, 1}), uvGrid(2, new float[]{0, .3f, .7f, 1}),
            uvGrid(3, new float[]{0, .3f, .7f, 1}), SURFACE_CURRENT_UV};
    private static final double MAX_DISTANCE = 144;
    static final ShaderMaterialRoles.Layout SURFACE_BLOOM_ROLES = ShaderMaterialRoles.uniform(1,ShaderMaterialRoles.Role.SOFT_HALO);
    static final ShaderMaterialRoles.Layout SURFACE_GLINT_ROLES = ShaderMaterialRoles.uniform(3,ShaderMaterialRoles.Role.SOFT_HALO);
    static final ShaderMaterialRoles.Layout CURRENT_ROLES = ShaderMaterialRoles.uniform(4,ShaderMaterialRoles.Role.SOFT_HALO);
    static final ShaderMaterialRoles.Layout CREST_ROLES = ShaderMaterialRoles.layout(4,
            new ShaderMaterialRoles.Span(0,3,ShaderMaterialRoles.Role.SOFT_HALO),new ShaderMaterialRoles.Span(3,1,ShaderMaterialRoles.Role.LEGACY));
    static final ShaderMaterialRoles.Layout PLANKTON_ROLES = ShaderMaterialRoles.layout(5,
            new ShaderMaterialRoles.Span(0,1,ShaderMaterialRoles.Role.SOFT_HALO),new ShaderMaterialRoles.Span(1,4,ShaderMaterialRoles.Role.ORGANISM_CORE));
    private final List<Animal> animals = new ArrayList<>();
    private final LinkedHashMap<OceanHabitatLayout.Cell, Habitat> habitats = new LinkedHashMap<>();
    private final Map<OceanHabitatLayout.Cell, Long> attempted = new HashMap<>();
    private final Map<BlockPos, BlockState> blocks = new HashMap<>();
    // Tick-only lookup key. It never enters the cache or reaches a world/chunk API.
    private final BlockPos.MutableBlockPos waterLookup = new BlockPos.MutableBlockPos();
    private final Map<Long, LevelChunk> chunks = new HashMap<>();
    private ClientLevel level;
    private Observation observation;
    private SceneSettings settings;
    private Vec3d previousCamera;
    private Vec3d wind = Vec3d.ZERO;
    private OceanDetailSelector.View detailView = OceanDetailSelector.unknownView();
    private List<AmbientQuad> snapshot = List.of();
    private List<VisibleAnimal> visibleAnimals = List.of();
    private List<VisibleEffect> visibleEffects = List.of();
    private long ticks;
    private int reads, readLimit, searchCursor;
    private int planktonQuads, currentQuads, surfaceQuads;
    private boolean previewMode;

    public record VisibleAnimal(long id, Vec3d center, double radius, boolean jelly, int firstQuad, int quadCount,
                                ShaderMaterialRoles.Layout shaderRoles) {
        public VisibleAnimal { shaderRoles=ShaderMaterialRoles.orLegacy(shaderRoles,quadCount); }
        public VisibleAnimal(long id,Vec3d center,double radius,boolean jelly,int firstQuad,int quadCount) {
            this(id,center,radius,jelly,firstQuad,quadCount,ShaderMaterialRoles.Layout.LEGACY);
        }
    }
    public record VisibleEffect(String kind, Vec3d center, double radius, int firstQuad, int quadCount,
                                ShaderMaterialRoles.Layout shaderRoles) {
        public VisibleEffect { shaderRoles=ShaderMaterialRoles.orLegacy(shaderRoles,quadCount); }
        public VisibleEffect(String kind,Vec3d center,double radius,int firstQuad,int quadCount) {
            this(kind,center,radius,firstQuad,quadCount,ShaderMaterialRoles.Layout.LEGACY);
        }
    }
    public record CoverageStats(int habitatCells, int visibleAnimals, int planktonQuads, int currentQuads,
                                int surfaceQuads, int blockReads, int readBudget, int quadBudget) { }
    private record Habitat(OceanHabitatLayout.Cell cell, Vec3d anchor, int surface, long born) { }
    private static final class School {
        final Vec3d anchor;
        final double phase;
        final long born, id;
        final int lifetime;
        final boolean preview;
        Vec3d motionOffset = Vec3d.ZERO;
        School(Vec3d anchor, double phase, long born, int lifetime, boolean preview, long id) {
            this.anchor = anchor; this.phase = phase; this.born = born; this.id = id;
            this.lifetime = lifetime; this.preview = preview;
        }
    }
    private static final class Animal {
        final School school;
        final Vec3d anchor;
        final long id;
        final double phase, offset, size;
        final boolean jelly;
        final int color;
        Vec3d position;
        double yaw;
        boolean detailPreferred;
        List<AmbientQuad> previousMesh = List.of();
        long emittedAt = -2;
        Animal(School school, int index, boolean jelly, double size) {
            this.school = school; this.id = OceanHabitatLayout.mix(school.id + index);
            NaturalSchoolFormation.Member formation = school.preview ? null : NaturalSchoolFormation.member(school.id, index);
            this.anchor = school.preview ? school.anchor : school.anchor.add(0,formation.depth(),0);
            this.phase = school.preview ? index * 2.399963229728653 : formation.phase();
            this.offset = school.preview ? (.15 + .35 * Math.sqrt((index % 24 + .5) / 24.0)) * 3.2 : formation.radialOffset();
            this.jelly = jelly; this.size = size;
            this.color = new int[]{0x48f5d5, 0x58d8ff, 0x8eb3ff, 0x79ffae, 0xe6a3ff, 0x4de8ed}[Math.floorMod(index + (int)school.id, 6)];
            this.position = positionAt(anchor, school.phase, phase, offset, 0, jelly, Vec3d.ZERO);
        }
    }
    public List<AmbientQuad> snapshot() { return snapshot; }
    public List<VisibleAnimal> visibleAnimals() { return visibleAnimals; }
    public List<VisibleEffect> visibleEffects() { return visibleEffects; }
    public CoverageStats coverageStats() {
        return new CoverageStats(habitats.size(), visibleAnimals.size(), planktonQuads, currentQuads,
                surfaceQuads, reads, readLimit, MAX_QUADS);
    }
    public int activeAnimals() { return animals.size(); }
    public int lastBlockReads() { return reads; }
    public void clear() {
        animals.clear(); habitats.clear(); attempted.clear(); blocks.clear(); chunks.clear();
        emptySnapshot(); level = null; previousCamera = null; observation = null; settings = null;
        ticks = 0; reads = 0; readLimit = 0; searchCursor = 0; wind = Vec3d.ZERO; previewMode = false;
        detailView = OceanDetailSelector.unknownView();
    }
    private void emptySnapshot() {
        snapshot = List.of(); visibleAnimals = List.of(); visibleEffects = List.of();
        planktonQuads = 0; currentQuads = 0; surfaceQuads = 0;
    }
    public void tick(Minecraft minecraft, Observation observed, SceneSettings requested,
                     boolean enabled, Vec3d sharedWind) {
        if (!enabled || !valid(minecraft, observed) || requested == null || requested.sanitized().activity() <= 0) { clear(); return; }
        if (level != minecraft.level || previousCamera != null && previousCamera.distanceTo(observed.camera()) > 192) clear();
        if (minecraft.isPaused()) { reads = 0; return; }
        begin(minecraft, observed, requested, sharedWind); ticks++;
        while (animals.size() > animalLimit(settings.performance())) animals.removeLast();
        animals.removeIf(animal -> ticks - animal.school.born >= animal.school.lifetime
                || animal.school.anchor.distanceTo(observed.camera()) > (animal.school.preview ? range() : 72));
        if (!previewMode && !naturalEligible(observed)) { emptySnapshot(); return; }
        if (!previewMode) updateHabitats();
        extractAndMove(true);
    }
    /** Water validation remains live while the custom animation clock is frozen. */
    public void refreshFrozen(Minecraft minecraft, Observation observed, SceneSettings requested,
                              boolean enabled, Vec3d sharedWind) {
        if (!enabled || !valid(minecraft, observed) || requested == null || requested.sanitized().activity() <= 0) { clear(); return; }
        if (level != minecraft.level || previousCamera != null && previousCamera.distanceTo(observed.camera()) > 192) clear();
        begin(minecraft, observed, requested, sharedWind);
        while (animals.size() > animalLimit(settings.performance())) animals.removeLast();
        animals.removeIf(animal -> animal.school.anchor.distanceTo(observed.camera()) > (animal.school.preview ? range() : 72));
        if (!previewMode && !naturalEligible(observed)) { emptySnapshot(); return; }
        extractAndMove(false);
    }
    /** Explicit development showcase; never used by natural habitat discovery or coverage QA. */
    public void preview(Minecraft minecraft, Observation observed, SceneSettings requested) {
        if (!valid(minecraft, observed) || requested == null || minecraft.isPaused()) return;
        clear(); begin(minecraft, observed, requested, Vec3d.ZERO); previewMode = true;
        double yaw = Math.toRadians(minecraft.player.getYRot());
        int aheadX = (int)Math.floor(observed.camera().x() - Math.sin(yaw) * 3);
        int aheadZ = (int)Math.floor(observed.camera().z() + Math.cos(yaw) * 3);
        for (int[] offset : new int[][]{{0,0},{2,0},{-2,0},{0,2},{0,-2},{3,3},{-3,-3}}) {
            if (reads >= 32) break;
            Vec3d anchor = findPreviewAnchor(aheadX + offset[0], aheadZ + offset[1]);
            if (anchor != null) { spawn(anchor, true, 0x70726576696577L); break; }
        }
        ticks = 40; extractAndMove(true);
    }
    private static boolean valid(Minecraft minecraft, Observation observed) {
        return minecraft != null && minecraft.level != null && minecraft.player != null && observed != null
                && observed.overworld() && observed.camera() != null && observed.camera().isFinite();
    }
    private void begin(Minecraft minecraft, Observation observed, SceneSettings requested, Vec3d sharedWind) {
        level = minecraft.level; observation = observed; settings = requested.sanitized(); previousCamera = observed.camera();
        wind = sharedWind != null && sharedWind.isFinite() ? sharedWind : Vec3d.ZERO;
        detailView = captureDetailView(minecraft, observed.camera());
        blocks.clear(); chunks.clear(); reads = 0; readLimit = readBudget(settings.performance());
    }
    /** Copy camera values once on the client tick; no game camera/window is retained by the selector. */
    private static OceanDetailSelector.View captureDetailView(Minecraft minecraft, Vec3d position) {
        if (minecraft.gameRenderer == null || minecraft.getWindow() == null) return OceanDetailSelector.unknownView();
        var camera = minecraft.gameRenderer.mainCamera();
        if (camera == null || !camera.isInitialized()) return OceanDetailSelector.unknownView();
        var forward = camera.forwardVector(); var up = camera.upVector();
        return OceanDetailSelector.view(position, new Vec3d(forward.x(), forward.y(), forward.z()),
                new Vec3d(up.x(), up.y(), up.z()), camera.getFov(),
                minecraft.getWindow().getWidth(), minecraft.getWindow().getHeight());
    }
    public static int readBudget(SceneSettings.Performance performance) { return 256 + performance.ordinal() * 256; }
    private double range() { return Math.min(80 + settings.performance().ordinal() * 32, Math.max(24, observation.renderDistance() - 8)); }
    private void updateHabitats() {
        List<OceanHabitatLayout.Cell> desired = OceanHabitatLayout.around(observation.camera(), range(), 16 + settings.performance().ordinal() * 16);
        Set<OceanHabitatLayout.Cell> selected = new HashSet<>(desired);
        habitats.keySet().removeIf(cell -> !selected.contains(cell));
        attempted.keySet().removeIf(cell -> !selected.contains(cell));
        int start = reads;
        // Amortized discovery never prevents the existing scene from being checked this tick.
        for (int scanned = 0; scanned < desired.size() && reads - start < SEARCH_READS; scanned++) {
            OceanHabitatLayout.Cell cell = desired.get(Math.floorMod(searchCursor++, desired.size()));
            if (habitats.containsKey(cell) || ticks - attempted.getOrDefault(cell, -1000L) < 80) continue;
            attempted.put(cell, ticks);
            Habitat habitat = findHabitat(cell, start + SEARCH_READS);
            if (habitat != null) habitats.put(cell, habitat);
        }
        // Wildlife is the near/detail layer of the same habitat. Existing schools receive
        // a twelve-block retention bias, preventing cell-edge churn while letting new
        // schools ahead replace invisible populations behind an exploring player.
        Set<Long> existing = new HashSet<>();
        for (Animal animal : animals) existing.add(animal.school.id);
        List<Habitat> nearby = habitats.values().stream().filter(h -> h.anchor.distanceTo(observation.camera()) <= 64)
                .sorted(Comparator.comparingDouble(h -> h.anchor.distanceTo(observation.camera()) - (existing.contains(h.cell.id()) ? 12 : 0))).toList();
        int perSchool = 4 + settings.performance().ordinal() * 3;
        int slots = (animalLimit(settings.performance()) + perSchool - 1) / perSchool;
        Set<Long> active = new HashSet<>();
        // Admit world-space schools around the whole compass. Merely taking the nearest
        // eight can put every readable silhouette behind or beside a moving player's view.
        // This is spatial coverage, independent of camera yaw or the direction of travel.
        for (int sector=0; sector<slots; sector++) {
            double direction=sector*TAU/slots;
            Habitat best=null;double score=Double.POSITIVE_INFINITY;
            for (Habitat habitat : nearby) {
                if (active.contains(habitat.cell.id())) continue;
                Vec3d delta=habitat.anchor.subtract(observation.camera());
                double angle=Math.atan2(delta.z(),delta.x());
                double difference=Math.abs(Math.atan2(Math.sin(angle-direction),Math.cos(angle-direction)));
                if (difference>Math.PI/slots) continue;
                double candidateScore=delta.length()*.4+difference*20-(existing.contains(habitat.cell.id())?6:0);
                if(candidateScore<score){score=candidateScore;best=habitat;}
            }
            if(best!=null)active.add(best.cell.id());
        }
        for (Habitat habitat : nearby) { if (active.size() >= slots) break; active.add(habitat.cell.id()); }
        animals.removeIf(a -> !a.school.preview && !active.contains(a.school.id));
        for (Habitat habitat : nearby) {
            if (!active.contains(habitat.cell.id()) || animals.size() >= animalLimit(settings.performance())) continue;
            if (animals.stream().noneMatch(a -> a.school.id == habitat.cell.id())) spawn(habitat.anchor, false, habitat.cell.id());
        }
    }
    private Habitat findHabitat(OceanHabitatLayout.Cell cell, int budget) {
        Vec3d column = cell.column(); int x = (int)Math.floor(column.x()), z = (int)Math.floor(column.z());
        if (reads >= budget) return null;
        reads++; LevelChunk chunk = loaded(x,z); if (chunk == null) return null;
        int height = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING, x & 15, z & 15);
        if (Math.abs(height - observation.camera().y()) > 48) return null;
        int top = Integer.MIN_VALUE;
        for (int y = height + 1; y >= height - 2 && reads < budget; y--) {
            if (water(x,y,z)) { top = y; break; }
        }
        if (top == Integer.MIN_VALUE || reads + 3 > budget) return null;
        int depth = cell.depth();
        Vec3d anchor = deepAnchor(x, top - depth, z);
        if (anchor == null && reads + 3 <= budget) anchor = deepAnchor(x, top - 2, z);
        return anchor == null ? null : new Habitat(cell, anchor, top + 1, ticks);
    }
    private Vec3d findPreviewAnchor(int x, int z) {
        int y = (int)Math.floor(observation.camera().y());
        for (int offset : new int[]{0,-1,-2}) {
            Vec3d anchor = deepAnchor(x,y+offset,z); if(anchor != null) return anchor;
        }
        if (reads >= readLimit) return null;
        reads++; LevelChunk chunk = loaded(x,z); if(chunk == null) return null;
        int surface = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING,x & 15,z & 15);
        if(Math.abs(surface-y)>24) return null;
        for(int offset : new int[]{-1,-2,0}) { Vec3d anchor=deepAnchor(x,surface+offset,z); if(anchor!=null)return anchor; }
        return null;
    }
    private Vec3d deepAnchor(int x,int y,int z) {
        if(!water(x,y,z) || !water(x,y+1,z) || !water(x,y-1,z)) return null;
        return new Vec3d(x+.5,y+.5,z+.5);
    }
    private void spawn(Vec3d anchor,boolean preview,long id) {
        double phase = OceanHabitatLayout.unit(OceanHabitatLayout.mix(id))*TAU;
        School school = new School(anchor,phase,ticks,preview?2400:Integer.MAX_VALUE,preview,id);
        int room = animalLimit(settings.performance())-animals.size();
        int desired = preview?room:Math.min(room,4+settings.performance().ordinal()*3);
        for(int index=0;index<desired;index++) {
            double size=(preview?1.05:1.25)+OceanHabitatLayout.unit(OceanHabitatLayout.mix(id+index+19))*.3;
            animals.add(new Animal(school,index,index%5==0,size));
        }
    }
    static boolean naturalEligible(Observation observed) {
        return observed != null && observed.overworld()
                && (observed.openSky() || observed.camera().y() >= observed.terrainHeight()-36)
                && nightVisibility(observed.dayFraction()) >= .2 && observed.thunder()<.3;
    }
    /** Retained for callers comparing the prior scheduler. Natural production now discovers spatial cells every tick. */
    static int opportunityDelay(double activity, boolean populated) { return (int)Math.ceil((populated?90:24)/Math.clamp(activity,.25,2)); }
    private void extractAndMove(boolean advance) {
        ArrayList<AmbientQuad> extracted = new ArrayList<>();
        ArrayList<PlanktonColumn> compactColumns = new ArrayList<>();
        ArrayList<VisibleAnimal> creatures = new ArrayList<>();
        ArrayList<VisibleEffect> effects = new ArrayList<>();
        planktonQuads=0;currentQuads=0;surfaceQuads=0;
        if(!previewMode) extractHabitats(extracted,effects,compactColumns);
        // Stable round-robin across schools gives each region readable silhouettes before
        // any one school gets all its detail faces. Limit close mesh detail explicitly.
        LinkedHashMap<Long,List<Animal>> grouped=new LinkedHashMap<>();
        animals.stream().sorted(Comparator.comparingDouble(a->a.position.distanceTo(observation.camera())))
                .forEach(a->grouped.computeIfAbsent(a.school.id,key->new ArrayList<>()).add(a));
        if (advance) for (List<Animal> group : grouped.values()) {
            School school = group.getFirst().school;
            if (!school.preview) school.motionOffset = OceanFlowField.schoolOffset(school.anchor, school.id,
                    ticks - school.born, ticks, wind);
        }
        ArrayList<Animal> admission=new ArrayList<>();
        int largest=grouped.values().stream().mapToInt(List::size).max().orElse(0);
        for(int member=0;member<largest;member++)for(List<Animal> group:grouped.values())if(member<group.size())admission.add(group.get(member));
        // Detail allocation may prefer the current view, but whole animals keep the original
        // school round-robin admission and water-read order. Development previews retain their old selector.
        ArrayList<AnimalPose> poses = null;
        OceanDetailSelector.Selection detailSelection = null;
        if (detailView.known() && !previewMode) {
            poses = new ArrayList<>(admission.size());
            ArrayList<OceanDetailSelector.Candidate> candidates = new ArrayList<>(admission.size());
            for (Animal animal : admission) {
                AnimalPose pose = pose(animal, advance); poses.add(pose);
                candidates.add(new OceanDetailSelector.Candidate(pose.position, .5 * animal.size, animal.detailPreferred, pose.alpha > 0));
            }
            detailSelection = OceanDetailSelector.select(detailView, candidates);
        }
        int animalGeometryLimit=MAX_QUADS,detailedCount=0;
        for(int index=0; index<admission.size(); index++) {
            Animal animal=admission.get(index);
            AnimalPose pose = poses == null ? pose(animal, advance) : poses.get(index);
            Vec3d candidate=pose.position; double yaw=pose.yaw, distance=pose.distance;
            int age=pose.age, alpha=pose.alpha;
            if(alpha<=0)continue;
            animal.detailPreferred = detailSelection == null ? detailedAtDistance(distance, animal.detailPreferred)
                    : detailSelection.preferred(index);
            boolean detailed=(detailSelection == null ? animal.detailPreferred : detailSelection.selected(index))
                    && detailedCount<OceanDetailSelector.MAX_DETAILED_ANIMALS && extracted.size()<MAX_QUADS-128;
            List<AmbientQuad> previous = animal.emittedAt == ticks - 1 ? animal.previousMesh : null;
            List<AmbientQuad> mesh=OceanWildlifeGeometry.mesh(candidate,yaw,animal.size,age*.15+animal.phase,animal.jelly,animal.color,alpha,detailed,previous);
            if(extracted.size()+mesh.size()>animalGeometryLimit)continue;
            if(!verified(mesh,animal.position,candidate)) {
                mesh=OceanWildlifeGeometry.mesh(animal.position,animal.yaw,animal.size,age*.15+animal.phase,animal.jelly,animal.color,alpha,detailed,previous);
                if(!verified(mesh,animal.position,animal.position))continue;
            } else { animal.position=candidate;animal.yaw=yaw; }
            if (animal.emittedAt == ticks - 1 && animal.previousMesh.size() == mesh.size()) {
                // Validate the swept volume before allowing render interpolation through it.
                // A newly placed solid block disables interpolation as well as hiding invalid meshes.
                if (!verified(mesh, animal.previousMesh, animal.position, animal.position))
                    mesh = OceanWildlifeGeometry.withoutPrevious(mesh);
            }
            // Next tick reads only current a/b/c/d. Previous holds coordinate references,
            // so sharing this immutable list cannot retain a chain of old meshes.
            animal.previousMesh = mesh;
            animal.emittedAt = ticks;
            int first=extracted.size();extracted.addAll(mesh);
            creatures.add(new VisibleAnimal(animal.id,animal.position,.5*animal.size,animal.jelly,first,mesh.size(),
                    OceanWildlifeGeometry.shaderRoleLayout(animal.jelly,detailed,mesh)));
            if(detailed)detailedCount++;
        }
        snapshot=AmbientFaceList.compact(extracted,compactColumns);visibleAnimals=List.copyOf(creatures);visibleEffects=List.copyOf(effects);
    }
    private record AnimalPose(Vec3d position, double yaw, double distance, int age, int alpha) { }
    private AnimalPose pose(Animal animal, boolean advance) {
        int age=(int)Math.min(Integer.MAX_VALUE,ticks-animal.school.born);
        Vec3d candidate=advance?positionAt(animal.anchor,animal.school.phase,animal.phase,animal.offset,age,animal.jelly,wind)
                .add(animal.school.motionOffset):animal.position;
        Vec3d delta=candidate.subtract(animal.position);
        if(delta.lengthSquared()>.0025)candidate=animal.position.add(delta.normalized().multiply(.05));
        Vec3d movement=candidate.subtract(animal.position);
        double yaw=movement.x()*movement.x()+movement.z()*movement.z()>1e-9?Math.atan2(movement.z(),movement.x()):animal.yaw;
        double distance=candidate.distanceTo(observation.camera());
        double fade=Math.min(schoolFadeIn(age,animal.school.preview),Math.clamp((animal.school.lifetime-age)/80.0,0,1));
        fade*=Math.clamp((Math.min(72,range())-distance)/16,0,1);
        fade*=animal.school.preview?.8:nightVisibility(observation.dayFraction());
        int alpha=(int)Math.round(230*fade*(.88+.12*Math.sin(age*.035+animal.phase)));
        return new AnimalPose(candidate,yaw,distance,age,alpha);
    }
    private void extractHabitats(ArrayList<AmbientQuad> out,ArrayList<VisibleEffect> effects,List<PlanktonColumn> compactColumns) {
        PlanktonColumn.Scratch plankton = null;
        PlanktonMotionScratch motion = null;
        double night=nightVisibility(observation.dayFraction());
        List<Habitat> ordered=habitats.values().stream().sorted(Comparator.comparingDouble(h -> h.anchor.distanceTo(observation.camera()))).toList();
        int ambientReadEnd=Math.min(readLimit,reads+(int)Math.floor(readLimit*.65));
        // Broad living-water blooms are the near field, not a glow attached to an animal.
        // A patch covers five by five real water cells. Each tile has its own live source
        // test and soft radial/noise alpha; an obstruction removes only the affected tile.
        int broadPatches=settings.performance()==SceneSettings.Performance.LOW?3:6;
        int builtPatches=0;
        for(Habitat habitat:ordered) {
            if(builtPatches>=broadPatches || reads+25>=ambientReadEnd)break;
            double distance=habitat.anchor.distanceTo(observation.camera());if(distance>80)continue;
            double fade=habitatFade(habitat,distance,night);if(fade<=0)continue;
            double phase=habitat.cell.phase();
            int bx=(int)Math.floor(habitat.anchor.x()),bz=(int)Math.floor(habitat.anchor.z());
            for(int x=-2;x<=2;x++)for(int z=-2;z<=2;z++) {
                Vec3d center=new Vec3d(bx+x+.5,habitat.surface-.032,bz+z+.5);
                AmbientQuad face=surfaceBloomTile(center,x,z,phase,ticks,fade);
                if(Math.max(Math.max(face.argb()>>>24,face.colorB()>>>24),Math.max(face.colorC()>>>24,face.colorD()>>>24))<2)continue;
                List<AmbientQuad> tile=List.of(face);
                if(emit(out,effects,"surface",center,.72,tile,SURFACE_BLOOM_ROLES))surfaceQuads+=tile.size();
            }
            builtPatches++;
        }
        // Every habitat owns several separate water columns and depth bands: six near,
        // three far. Billboard orientation follows the eye; sampled column positions,
        // bloom centers and organism paths remain independent of the camera.
        for(Habitat habitat:ordered) {
            double distance=habitat.anchor.distanceTo(observation.camera());
            double fade=habitatFade(habitat,distance,night);if(fade<=0)continue;
            long hash=habitat.cell.hash();double phase=habitat.cell.phase();
            int columns=distance<72?6:3;
            boolean motionPrepared=false;
            for(int band=0;band<columns && reads<ambientReadEnd;band++) {
                Vec3d center=OceanHabitatLayout.planktonColumn(habitat.cell,band,habitat.surface);
                if(!water(center))continue;
                int hue=mix(0x39ffe5,0x6d98ff,OceanHabitatLayout.unit(OceanHabitatLayout.mix(hash+band))*.65);
                // Four organisms share the existing validated column; no new source cell is queried.
                if(plankton==null)plankton=new PlanktonColumn.Scratch();
                if(!motionPrepared) {
                    if(motion==null)motion=new PlanktonMotionScratch();
                    motion.prepare(hash,phase,ticks);motionPrepared=true;
                }
                planktonPreparedColumnInto(plankton,center,observation.camera(),motion,hue,fade);
                if(out.size()+PlanktonColumn.FACES<=Math.min(MAX_QUADS,ambientQuadBudget()) && verified(plankton,center,center)) {
                    int first=out.size();
                    compactColumns.add(plankton.freeze(first));
                    for(int face=0;face<PlanktonColumn.FACES;face++)out.add(null);
                    effects.add(new VisibleEffect("plankton",center,.7,first,PlanktonColumn.FACES,PLANKTON_ROLES));
                    planktonQuads+=PlanktonColumn.FACES;
                }
            }
            if(reads>=ambientReadEnd)continue;
            Vec3d surface=new Vec3d(Math.floor(habitat.anchor.x())+.5,habitat.surface-.025,Math.floor(habitat.anchor.z())+.5);
            List<AmbientQuad> patch=surfaceGlint(surface,OceanFlowField.sample(surface,ticks,wind).direction(),phase,ticks,fade);
            if(emit(out,effects,"surface",surface,.7,patch,SURFACE_GLINT_ROLES))surfaceQuads+=patch.size();
        }
        // Twelve-block moving wave fronts now have irregular broad light and foam, rather
        // than uniformly thin lines. Each three-block section clips independently at water
        // boundaries. Its submerged flow and surface share the same freshly verified cells.
        for(Habitat habitat:ordered) {
            if(reads+5>=ambientReadEnd || out.size()>=ambientQuadBudget())break;
            double distance=habitat.anchor.distanceTo(observation.camera());if(distance>80)continue;
            double fade=habitatFade(habitat,distance,night);if(fade<=0)continue;
            double baseX=Math.floor(habitat.anchor.x())+.5,baseZ=Math.floor(habitat.anchor.z())+.5;
            double phase=habitat.cell.phase();
            OceanFlowField.Flow current=OceanFlowField.sample(habitat.anchor,ticks,wind);
            Vec3d flow=current.direction();
            Vec3d across=new Vec3d(-flow.z(),0,flow.x());
            double speed=current.speed();
            CurrentKnot[] knots=new CurrentKnot[5];
            Vec3d basePoint=new Vec3d(baseX,habitat.surface-.48,baseZ);
            for(int knot=0;knot<knots.length;knot++)knots[knot]=currentKnot(basePoint,flow,knot,phase,ticks,speed,0x65ffe3,(int)(150*fade));
            int crest0=-1,crest1=-1,crest2=-1,crest3=-1;
            for(int segment=0;segment<4 && reads<ambientReadEnd;segment++) {
                CurrentKnot a=knots[segment],b=knots[segment+1];
                CurrentKnot underA=new CurrentKnot(a.position,a.width,scaleAlpha(a.argb,.75));
                CurrentKnot underB=new CurrentKnot(b.position,b.width,scaleAlpha(b.argb,.75));
                ArrayList<AmbientQuad> ribbon=new ArrayList<>(featheredCurrent(underA,underB,across,.8,false));
                // A soft vertical side is tapered at the same shared longitudinal knots.
                int verticalA=scaleAlpha(a.argb,.28),verticalB=scaleAlpha(b.argb,.28);
                ribbon.add(new AmbientQuad(a.position.add(0,-.19,0),b.position.add(0,-.19,0),
                        b.position.add(0,.19,0),a.position.add(0,.19,0),verticalA,true,false,
                        AmbientQuad.Material.GLOW,null,new AmbientQuad.VertexColors(verticalB,verticalB,verticalA)));
                if(emit(out,effects,"current",a.position.lerp(b.position,.5),1.7,ribbon,CURRENT_ROLES))currentQuads+=ribbon.size();
                // The smooth halo already has a bright core; retain the organism-scale
                // alpha instead of the old textured ribbon's extra surface gain.
                CurrentKnot sa=surfaceCurrentKnot(a),sb=surfaceCurrentKnot(b);
                ArrayList<AmbientQuad> crest=new ArrayList<>(featheredCurrent(sa,sb,across,1,true,segment));
                // A low-opacity porous center accent shares the same admitted path.
                int foamA=tint(0xc0fff0,(a.argb>>>24)/5),foamB=tint(0xc0fff0,(b.argb>>>24)/5);
                Vec3d ac=sa.position.add(0,.002,0),bc=sb.position.add(0,.002,0);
                crest.add(new AmbientQuad(ac.subtract(across.multiply(sa.width*.24)),bc.subtract(across.multiply(sb.width*.24)),
                        bc.add(across.multiply(sb.width*.24)),ac.add(across.multiply(sa.width*.24)),foamA,true,true,
                        AmbientQuad.Material.FOAM,null,new AmbientQuad.VertexColors(foamB,foamB,foamA)));
                int first=out.size();
                if(emit(out,effects,"surface",sa.position.lerp(sb.position,.5),1.7,crest,CREST_ROLES)) {
                    surfaceQuads+=crest.size();
                    switch(segment) { case 0->crest0=first;case 1->crest1=first;case 2->crest2=first;default->crest3=first; }
                }
            }
            finishSurfaceCurrent(out,crest0,crest1,crest2,crest3);
        }
    }
    /** Caller still verifies every face. All four motes remain inside one sampled source cell. */
    static List<AmbientQuad> planktonColumnMesh(Vec3d center,Vec3d camera,long hash,double phase,double time,int hue,double fade) {
        ArrayList<AmbientQuad> bloom=new ArrayList<>(5);
        bloom.add(billboard(center,camera,.33,tint(hue,(int)(145*fade)),AmbientQuad.Material.AAA_HALO));
        for(int mote=0;mote<4;mote++) {
            double p=phase+mote*2.3999632297;
            double radial=.12+.12*OceanHabitatLayout.unit(OceanHabitatLayout.mix(hash+mote+73));
            Vec3d point=center.add(Math.cos(p+time*.004)*radial,
                    Math.sin(p*1.7+time*.013)*.23,Math.sin(p+time*.004)*radial);
            double size=.085+.025*(.5+.5*Math.sin(time*.06+p));
            int rgb=mix(hue,0xc8fff5,OceanHabitatLayout.unit(OceanHabitatLayout.mix(hash+mote+81))*.65);
            int color=tint(rgb,(int)(245*fade*(.72+.28*Math.sin(time*.045+p))));
            bloom.add(billboard(point,camera,size,color,AmbientQuad.Material.PLANKTON));
        }
        return bloom;
    }
    /** Same procedural positions and billboard arithmetic as the historical object helper. */
    static void planktonColumnInto(PlanktonColumn.Scratch out,Vec3d center,Vec3d camera,long hash,
                                   double phase,double time,int hue,double fade) {
        billboardInto(out,0,center.x(),center.y(),center.z(),camera,.33,tint(hue,(int)(145*fade)));
        for(int mote=0;mote<4;mote++) {
            double p=phase+mote*2.3999632297;
            double radial=.12+.12*OceanHabitatLayout.unit(OceanHabitatLayout.mix(hash+mote+73));
            double x=center.x()+Math.cos(p+time*.004)*radial;
            double y=center.y()+Math.sin(p*1.7+time*.013)*.23;
            double z=center.z()+Math.sin(p+time*.004)*radial;
            double size=.085+.025*(.5+.5*Math.sin(time*.06+p));
            int rgb=mix(hue,0xc8fff5,OceanHabitatLayout.unit(OceanHabitatLayout.mix(hash+mote+81))*.65);
            int color=tint(rgb,(int)(245*fade*(.72+.28*Math.sin(time*.045+p))));
            billboardInto(out,mote+1,x,y,z,camera,size,color);
        }
    }
    /** One extraction-local workspace; no world, camera, source-column or snapshot references. */
    static final class PlanktonMotionScratch {
        private static final int STRIDE=6;
        private final double[] values=new double[4*STRIDE];
        private boolean prepared;

        void prepare(long hash,double phase,double time) {
            for(int mote=0;mote<4;mote++) {
                int first=mote*STRIDE;
                double p=phase+mote*2.3999632297;
                double radial=.12+.12*OceanHabitatLayout.unit(OceanHabitatLayout.mix(hash+mote+73));
                values[first]=Math.cos(p+time*.004)*radial;
                values[first+1]=Math.sin(p*1.7+time*.013)*.23;
                values[first+2]=Math.sin(p+time*.004)*radial;
                values[first+3]=.085+.025*(.5+.5*Math.sin(time*.06+p));
                values[first+4]=OceanHabitatLayout.unit(OceanHabitatLayout.mix(hash+mote+81))*.65;
                values[first+5]=.72+.28*Math.sin(time*.045+p);
            }
            prepared=true;
        }
    }
    /** Band-specific hue/fade, fresh eye-facing corners and immutable publication remain column-local. */
    static void planktonPreparedColumnInto(PlanktonColumn.Scratch out,Vec3d center,Vec3d camera,
                                           PlanktonMotionScratch motion,int hue,double fade) {
        if(!motion.prepared)throw new IllegalStateException("Prepare extraction-local plankton motion before use");
        billboardInto(out,0,center.x(),center.y(),center.z(),camera,.33,tint(hue,(int)(145*fade)));
        for(int mote=0;mote<4;mote++) {
            int first=mote*PlanktonMotionScratch.STRIDE;
            double x=center.x()+motion.values[first];
            double y=center.y()+motion.values[first+1];
            double z=center.z()+motion.values[first+2];
            double size=motion.values[first+3];
            int rgb=mix(hue,0xc8fff5,motion.values[first+4]);
            int color=tint(rgb,(int)(245*fade*motion.values[first+5]));
            billboardInto(out,mote+1,x,y,z,camera,size,color);
        }
    }
    private static void billboardInto(PlanktonColumn.Scratch out,int face,double x,double y,double z,
                                      Vec3d camera,double radius,int argb) {
        double nx=camera.x()-x,ny=camera.y()-y,nz=camera.z()-z;
        double length=Math.sqrt(nx*nx+ny*ny+nz*nz);
        if(length<1e-10) { nx=0;ny=0;nz=0; }
        else { double inverse=1/length;nx*=inverse;ny*=inverse;nz*=inverse; }
        if(nx*nx+ny*ny+nz*nz<1e-10) {nx=0;ny=0;nz=1;}
        double rx=nz,ry=0,rz=-nx;
        length=Math.sqrt(rx*rx+ry*ry+rz*rz);
        if(length<1e-10) {rx=0;ry=0;rz=0;}
        else {double inverse=1/length;rx*=inverse;ry*=inverse;rz*=inverse;}
        if(rx*rx+ry*ry+rz*rz<1e-10) {rx=1;ry=0;rz=0;}
        double ux=ny*rz,uy=nz*rx-nx*rz,uz=-ny*rx;
        length=Math.sqrt(ux*ux+uy*uy+uz*uz);
        if(length<1e-10) {ux=0;uy=0;uz=0;}
        else {double inverse=1/length;ux*=inverse;uy*=inverse;uz*=inverse;}
        rx*=radius;ry*=radius;rz*=radius;ux*=radius;uy*=radius;uz*=radius;
        out.vertex(face,0,(x-rx)-ux,(y-ry)-uy,(z-rz)-uz);
        out.vertex(face,1,(x+rx)-ux,(y+ry)-uy,(z+rz)-uz);
        out.vertex(face,2,(x+rx)+ux,(y+ry)+uy,(z+rz)+uz);
        out.vertex(face,3,(x-rx)+ux,(y-ry)+uy,(z-rz)+uz);
        out.color(face,argb);
    }
    /** A rounded, flow-aligned accent; none of its faces has a hard full-cell texture edge. */
    static List<AmbientQuad> surfaceGlint(Vec3d center,Vec3d direction,double phase,double time,double fade) {
        Vec3d flow=new Vec3d(direction.x(),0,direction.z()).normalized();
        if(flow.lengthSquared()<1e-10)flow=new Vec3d(1,0,0);
        Vec3d side=new Vec3d(-flow.z(),0,flow.x());
        double pulse=.86+.14*Math.sin(time*.035+phase);
        double sway=Math.sin(time*.012+phase)*.035;
        return List.of(
                flowGlint(center,flow,side,.39,.23,tint(0x48ffe0,(int)(155*fade*pulse))),
                flowGlint(center.add(flow.multiply(.10)).add(side.multiply(sway)).add(0,.002,0),
                        flow,side,.26,.105,tint(0x96fff0,(int)(235*fade*pulse))),
                flowGlint(center.subtract(flow.multiply(.12)).subtract(side.multiply(sway)).add(0,.004,0),
                        flow,side,.22,.10,tint(0xcffff6,(int)(170*fade*pulse))));
    }
    private static AmbientQuad flowGlint(Vec3d center,Vec3d flow,Vec3d side,double length,double width,int argb) {
        Vec3d along=flow.multiply(length),across=side.multiply(width);
        return new AmbientQuad(center.subtract(along).subtract(across),center.add(along).subtract(across),
                center.add(along).add(across),center.subtract(along).add(across),argb,true,true,AmbientQuad.Material.GLOW);
    }
    /** Entry and exit differ so small camera motions cannot repeatedly switch the two meshes. */
    static boolean detailedAtDistance(double distance,boolean wasDetailed) {
        return Double.isFinite(distance) && distance>=0 && distance<(wasDetailed?26:20);
    }
    record CurrentKnot(Vec3d position,double width,int argb) { }
    static CurrentKnot surfaceCurrentKnot(CurrentKnot knot) {
        return new CurrentKnot(knot.position.add(0,.455,0),knot.width,knot.argb);
    }
    /**
     * Reuse the verified geometry after admission. A shore or exhausted budget can remove
     * a section from either end or the middle; each remaining run needs transparent ends
     * of its own instead of exposing the bright middle of a four-section texture.
     */
    static void finishSurfaceCurrent(List<AmbientQuad> out,int first0,int first1,int first2,int first3) {
        int accepted=(first0>=0?1:0)|(first1>=0?2:0)|(first2>=0?4:0)|(first3>=0?8:0);
        if(accepted==0 || accepted==15)return;
        for(int start=0;start<4;start++) {
            if((accepted&(1<<start))==0)continue;
            int end=start+1;
            while(end<4 && (accepted&(1<<end))!=0)end++;
            AmbientQuad.UvRect[][] uv=SURFACE_CURRENT_RUN_UV[end-start-1];
            for(int segment=start;segment<end;segment++) {
                int first=switch(segment) {case 0->first0;case 1->first1;case 2->first2;default->first3;};
                for(int band=0;band<3;band++) {
                    AmbientQuad face=out.get(first+band);
                    out.set(first+band,face.withUvRect(uv[segment-start][band]));
                }
                // Texture alpha feathers the halo. The separately textured foam must
                // also reach zero at a newly exposed end without adding end-cap faces.
                boolean brokenStart=segment==start && start>0;
                boolean brokenEnd=segment==end-1 && end<4;
                if(brokenStart || brokenEnd) {
                    AmbientQuad foam=out.get(first+3);
                    out.set(first+3,foam.withVertexColors(brokenStart?tint(foam.argb(),0):foam.argb(),
                            brokenEnd?tint(foam.colorB(),0):foam.colorB(),
                            brokenEnd?tint(foam.colorC(),0):foam.colorC(),
                            brokenStart?tint(foam.colorD(),0):foam.colorD()));
                }
            }
            start=end-1;
        }
    }
    static CurrentKnot currentKnot(Vec3d base,Vec3d direction,int knot,double phase,double time,
                                    double speed,int rgb,int maximumAlpha) {
        if(knot<0 || knot>4)throw new IllegalArgumentException("Current knot must be 0..4");
        Vec3d flow=new Vec3d(direction.x(),0,direction.z()).normalized();
        if(flow.lengthSquared()<1e-10)flow=new Vec3d(1,0,0);
        Vec3d side=new Vec3d(-flow.z(),0,flow.x());
        double along=(knot-2)*3;
        double wave=(base.x()+along)*.38+base.z()*.09-time*speed+phase;
        Vec3d point=base.add(flow.multiply(along)).add(side.multiply(Math.sin(wave)*.95));
        double width=.28+.14*(.5+.5*Math.sin(wave*1.7));
        double taper=knot==0 || knot==4?0:Math.sin(Math.PI*knot/4);
        int alpha=(int)(Math.clamp(maximumAlpha,0,255)*taper*(.75+.25*Math.sin(time*.035+phase+knot*.4)));
        return new CurrentKnot(point,width,tint(rgb,alpha));
    }
    static List<AmbientQuad> featheredCurrent(CurrentKnot a,CurrentKnot b,Vec3d across,double widthScale,boolean surface) {
        return featheredCurrent(a,b,across,widthScale,surface,-1);
    }
    /** The surface path shares one UV field across four longitudinal segments and three feather bands. */
    static List<AmbientQuad> featheredCurrent(CurrentKnot a,CurrentKnot b,Vec3d across,double widthScale,boolean surface,int segment) {
        if(segment < -1 || segment >= 4)throw new IllegalArgumentException("Current segment must be 0..3 or the legacy unmapped path");
        Vec3d side=across.normalized();
        double[] edge={-1,-.4,.4,1};
        double[] strength={0,1,1,0};
        ArrayList<AmbientQuad> bands=new ArrayList<>(3);
        for(int band=0;band<3;band++) {
            Vec3d pa=a.position.add(side.multiply(a.width*widthScale*edge[band]));
            Vec3d pb=b.position.add(side.multiply(b.width*widthScale*edge[band]));
            Vec3d pc=b.position.add(side.multiply(b.width*widthScale*edge[band+1]));
            Vec3d pd=a.position.add(side.multiply(a.width*widthScale*edge[band+1]));
            int ca=scaleAlpha(a.argb,strength[band]),cb=scaleAlpha(b.argb,strength[band]);
            int cc=scaleAlpha(b.argb,strength[band+1]),cd=scaleAlpha(a.argb,strength[band+1]);
            // Share the existing smooth finite sprite across surface bands; submerged ribbons
            // retain their established material, geometry and alpha.
            bands.add(new AmbientQuad(pa,pb,pc,pd,ca,true,surface,
                    surface ? AmbientQuad.Material.AAA_HALO : AmbientQuad.Material.BLOOM,
                    null,new AmbientQuad.VertexColors(cb,cc,cd),0,
                    surface && segment >= 0 ? SURFACE_CURRENT_UV[segment][band] : null));
        }
        return List.copyOf(bands);
    }
    private static AmbientQuad.UvRect[][] uvGrid(int segments,float[] edges) {
        AmbientQuad.UvRect[][] grid=new AmbientQuad.UvRect[segments][edges.length-1];
        for(int segment=0;segment<segments;segment++)for(int band=0;band<edges.length-1;band++)
            grid[segment][band]=new AmbientQuad.UvRect(segment/(float)segments,edges[band],
                    (segment+1)/(float)segments,edges[band+1]);
        return grid;
    }
    private static int scaleAlpha(int argb,double amount) { return tint(argb,(int)((argb>>>24)*Math.clamp(amount,0,1))); }
    private int ambientQuadBudget() { return settings.performance()==SceneSettings.Performance.LOW ? 768 : 1280; }
    static AmbientQuad surfaceBloomTile(Vec3d center,int x,int z,double phase,double time,double fade) {
        // Adjacent tiles use exactly the same hue/alpha at shared mathematical corners.
        // Internal edges meet exactly. The already transparent outside rim stays
        // inset so its bounds never consume cells beyond this five-by-five patch.
        int ca=surfaceBloomColor(x-.5,z-.5,phase,time,fade);
        int cb=surfaceBloomColor(x+.5,z-.5,phase,time,fade);
        int cc=surfaceBloomColor(x+.5,z+.5,phase,time,fade);
        int cd=surfaceBloomColor(x-.5,z+.5,phase,time,fade);
        AmbientQuad.UvRect uv=x>=-2 && x<=2 && z>=-2 && z<=2 ? SURFACE_BLOOM_UV[x+2][z+2] : null;
        double left=x==-2?.4999:.5,right=x==2?.4999:.5;
        double north=z==-2?.4999:.5,south=z==2?.4999:.5;
        return new AmbientQuad(center.add(-left,0,-north),center.add(right,0,-north),
                center.add(right,0,south),center.add(-left,0,south),ca,true,true,AmbientQuad.Material.AAA_HALO,
                null,new AmbientQuad.VertexColors(cb,cc,cd),0,uv);
    }
    static int surfaceBloomColor(double x,double z,double phase,double time,double fade) {
        double density=surfaceBloomDensity(x,z,phase,time);
        double tide=.86+.14*Math.sin(time*.028+phase+x*.24+z*.31);
        // Lift porous midtones while retaining zero-density edges and the full
        // habitat fade. Geometry, source-cell validation and population caps stay bounded.
        double core=density*(1.75-.75*density);
        int alpha=(int)(245*Math.clamp(fade,0,1)*core*tide);
        int hue=mix(0x38ffdd,0xa6fff0,.5+.5*Math.sin(phase+x*.37+z*.29));
        return tint(hue,alpha);
    }
    static double surfaceBloomDensity(double x,double z,double phase,double time) {
        double radius=Math.hypot(x,z),angle=Math.atan2(z,x);
        double boundary=2.65+.35*Math.sin(angle*3+phase)+.20*Math.sin(angle*5-phase);
        double edge=Math.clamp((boundary-radius)/1.20,0,1);
        double noise=.5+.25*Math.sin(x*.9+phase+time*.006)+.25*Math.cos(z*1.2-phase*.7-time*.005);
        double porous=noise*noise*(3-2*noise);
        // The validated patch ends at +/-2.5 cells. Its irregular density must
        // reach zero before that finite footprint can cut a bright straight edge.
        // Smoothstep keeps both the value and slope continuous at either end.
        double support=Math.clamp((2.5-radius)/.25,0,1);
        support=support*support*(3-2*support);
        return edge*edge*(.25+.75*porous)*support;
    }
    static AmbientQuad billboard(Vec3d center,Vec3d camera,double radius,int argb,AmbientQuad.Material material) {
        Vec3d normal=camera.subtract(center).normalized();
        if(normal.lengthSquared()<1e-10)normal=new Vec3d(0,0,1);
        Vec3d right=new Vec3d(normal.z(),0,-normal.x()).normalized();
        if(right.lengthSquared()<1e-10)right=new Vec3d(1,0,0);
        Vec3d up=new Vec3d(normal.y()*right.z(),normal.z()*right.x()-normal.x()*right.z(),-normal.y()*right.x()).normalized();
        right=right.multiply(radius);up=up.multiply(radius);
        // Keep both rounding steps per coordinate while allocating only the final four corners.
        return new AmbientQuad(new Vec3d((center.x()-right.x())-up.x(),(center.y()-right.y())-up.y(),(center.z()-right.z())-up.z()),
                new Vec3d((center.x()+right.x())-up.x(),(center.y()+right.y())-up.y(),(center.z()+right.z())-up.z()),
                new Vec3d((center.x()+right.x())+up.x(),(center.y()+right.y())+up.y(),(center.z()+right.z())+up.z()),
                new Vec3d((center.x()-right.x())+up.x(),(center.y()-right.y())+up.y(),(center.z()-right.z())+up.z()),argb,true,false,material);
    }
    private static AmbientQuad horizontal(Vec3d center,double rx,double rz,int argb,AmbientQuad.Material material,boolean afterTerrain) {
        return new AmbientQuad(center.add(-rx,0,-rz),center.add(rx,0,-rz),center.add(rx,0,rz),center.add(-rx,0,rz),argb,true,afterTerrain,material);
    }
    private double habitatFade(Habitat habitat,double distance,double night) {
        return Math.clamp((range()-distance)/24,0,1)*Math.clamp((ticks-habitat.born)/40.0,0,1)*night;
    }
    private boolean emit(ArrayList<AmbientQuad> out,ArrayList<VisibleEffect> effects,String kind,Vec3d center,double radius,List<AmbientQuad> mesh) {
        return emit(out,effects,kind,center,radius,mesh,ShaderMaterialRoles.Layout.LEGACY);
    }
    private boolean emit(ArrayList<AmbientQuad> out,ArrayList<VisibleEffect> effects,String kind,Vec3d center,double radius,
                         List<AmbientQuad> mesh,ShaderMaterialRoles.Layout shaderRoles) {
        if(out.size()+mesh.size()>Math.min(MAX_QUADS,ambientQuadBudget()) || !verified(mesh,center,center))return false;
        int first=out.size();out.addAll(mesh);effects.add(new VisibleEffect(kind,center,radius,first,mesh.size(),shaderRoles));return true;
    }
    private boolean verified(List<AmbientQuad> mesh,Vec3d from,Vec3d to) {
        return verified(mesh,null,from,to);
    }
    private boolean verified(PlanktonColumn.Scratch mesh,Vec3d from,Vec3d to) {
        if(!water(from) || !water(from.lerp(to,.5)) || !water(to))return false;
        double minX=to.x(),minY=to.y(),minZ=to.z(),maxX=minX,maxY=minY,maxZ=minZ;
        for(int face=0;face<PlanktonColumn.FACES;face++)for(int corner=0;corner<4;corner++) {
            double x=mesh.coordinate(face,corner,0),y=mesh.coordinate(face,corner,1),z=mesh.coordinate(face,corner,2);
            if(!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z))return false;
            minX=Math.min(minX,x);minY=Math.min(minY,y);minZ=Math.min(minZ,z);
            maxX=Math.max(maxX,x);maxY=Math.max(maxY,y);maxZ=Math.max(maxZ,z);
        }
        for(int x=(int)Math.floor(minX);x<=(int)Math.floor(maxX);x++)
            for(int y=(int)Math.floor(minY);y<=(int)Math.floor(maxY);y++)
                for(int z=(int)Math.floor(minZ);z<=(int)Math.floor(maxZ);z++)if(!water(x,y,z))return false;
        return true;
    }
    private boolean verified(List<AmbientQuad> mesh,List<AmbientQuad> previous,Vec3d from,Vec3d to) {
        if(!water(from) || !water(from.lerp(to,.5)) || !water(to))return false;
        double minX=to.x(),minY=to.y(),minZ=to.z(),maxX=minX,maxY=minY,maxZ=minZ;
        // Keep the original current-then-previous endpoint order without copying both meshes.
        for(int part=0;part<(previous==null?1:2);part++) {
            List<AmbientQuad> faces=part==0?mesh:previous;
            for(AmbientQuad quad:faces) for(int corner=0;corner<4;corner++) {
                Vec3d p=switch(corner){case 0->quad.a();case 1->quad.b();case 2->quad.c();default->quad.d();};
                if(!p.isFinite())return false;
                minX=Math.min(minX,p.x());minY=Math.min(minY,p.y());minZ=Math.min(minZ,p.z());
                maxX=Math.max(maxX,p.x());maxY=Math.max(maxY,p.y());maxZ=Math.max(maxZ,p.z());
            }
        }
        for(int x=(int)Math.floor(minX);x<=(int)Math.floor(maxX);x++)
            for(int y=(int)Math.floor(minY);y<=(int)Math.floor(maxY);y++)
                for(int z=(int)Math.floor(minZ);z<=(int)Math.floor(maxZ);z++)if(!water(x,y,z))return false;
        return true;
    }
    private boolean water(Vec3d position) {
        // Match BlockPos.containing exactly, including negative and extreme coordinates.
        return water(Mth.floor(position.x()),Mth.floor(position.y()),Mth.floor(position.z()));
    }
    private boolean water(int x,int y,int z) {
        BlockState state=read(x,y,z);return state!=null && state.is(Blocks.WATER) && state.getFluidState().isSource();
    }
    private boolean water(BlockPos position) {
        BlockState state=read(position);return state!=null && state.is(Blocks.WATER) && state.getFluidState().isSource();
    }
    private BlockState read(int x,int y,int z) {
        waterLookup.set(x,y,z);
        // containsKey must precede get: a cached null is a known unavailable cell.
        if(blocks.containsKey(waterLookup))return blocks.get(waterLookup);
        return readUncached(waterLookup.immutable());
    }
    private BlockState read(BlockPos position) {
        if(blocks.containsKey(position))return blocks.get(position);
        return readUncached(position);
    }
    private BlockState readUncached(BlockPos position) {
        if(reads>=readLimit || level.isOutsideBuildHeight(position))return null;
        reads++;LevelChunk chunk=loaded(position.getX(),position.getZ());
        BlockState state=chunk==null?null:chunk.getBlockState(position);blocks.put(position.immutable(),state);return state;
    }
    private LevelChunk loaded(int x,int z) {
        long key=((long)(x>>4)<<32)^((z>>4)&0xffffffffL);
        if(chunks.containsKey(key))return chunks.get(key);
        LevelChunk chunk=level.getChunkSource().getChunk(x>>4,z>>4,ChunkStatus.FULL,false);chunks.put(key,chunk);return chunk;
    }
    private static BlockPos block(Vec3d position) { return BlockPos.containing(position.x(),position.y(),position.z()); }
    static int animalLimit(SceneSettings.Performance performance) { return switch(performance){case LOW->24;case BALANCED->56;case HIGH->96;}; }
    static double nightVisibility(double time) {
        if(!Double.isFinite(time))return 0;double day=time-Math.floor(time);return Math.clamp(Math.min((day-.5)/.07,(1-day)/.05),0,1);
    }
    static Vec3d positionAt(Vec3d anchor,double schoolPhase,double phase,double offset,double age,boolean jelly,Vec3d wind) {
        double orbit=schoolPhase+age*(jelly?.0035:.011);
        double driftX=Math.clamp(wind.x(),-1,1)*.05*Math.sin(age*.004),driftZ=Math.clamp(wind.z(),-1,1)*.05*Math.sin(age*.004);
        double radius=jelly?.27:.52;
        return anchor.add(Math.cos(orbit)*radius+Math.cos(phase)*offset+driftX,
                Math.sin(age*(jelly?.026:.019)+phase)*.11+Math.sin(phase*2.7)*.12,
                Math.sin(orbit)*radius+Math.sin(phase)*offset+driftZ);
    }
    /** Original detailed wildlife helper; production selects LOD from camera distance. */
    static List<AmbientQuad> mesh(Vec3d center,double yaw,double size,double phase,boolean jelly,int rgb,int alpha) {
        return OceanWildlifeGeometry.mesh(center,yaw,size,phase,jelly,rgb,alpha);
    }

    private static int tint(int rgb, int alpha) { return (Math.clamp(alpha, 0, 255) << 24) | (rgb & 0xffffff); }
    private static int mix(int a, int b, double amount) {
        int r = (int) (((a >> 16) & 255) * (1 - amount) + ((b >> 16) & 255) * amount);
        int g = (int) (((a >> 8) & 255) * (1 - amount) + ((b >> 8) & 255) * amount);
        int bl = (int) ((a & 255) * (1 - amount) + (b & 255) * amount);
        return (r << 16) | (g << 8) | bl;
    }
    /** Natural schools reach full arrival alpha sooner; the explicit showcase retains its original ramp. */
    static double schoolFadeIn(int age,boolean preview) {
        return Math.clamp(age/(preview?60.0:12.0),0,1);
    }
}
