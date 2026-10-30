package dev.overhead.environment;

import dev.overhead.config.ExpandedSettings;
import dev.overhead.render.AmbientQuad;
import dev.overhead.render.AmbientFaceList;
import dev.overhead.scene.Observation;
import dev.overhead.scene.SceneSettings;
import dev.overhead.scene.Vec3d;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ParticleStatus;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.boat.AbstractBoat;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.MoonPhase;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static dev.overhead.environment.EnvironmentMath.*;

/**
 * Bounded, client-local nearby scenery. No entity registration, chunk requests,
 * block changes, networking, world saves, or access to the world's seed.
 * World access is confined to tick/preview; snapshot contains immutable geometry only.
 */
public final class EnvironmentEffects {
    public static final int MAX_QUADS = 3072;
    public static int maxBlockReads(SceneSettings.Performance performance) { return 384 + performance.ordinal() * 384; }
    private static final Direction[] CARDINALS = {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};
    private static final double TAU = Math.PI * 2;
    private final Random random = new Random(0x4f76657268656164L);
    private final LinkedHashMap<SiteKey, Site> sites = new LinkedHashMap<>();
    private final List<Mark> marks = new ArrayList<>();
    private final List<Wave> waves = new ArrayList<>();
    private final LinkedHashMap<WaveBodyKey, WaveBody> waveBodies = new LinkedHashMap<>();
    private final List<Flutter> flutters = new ArrayList<>();
    private final List<Glow> glows = new ArrayList<>();
    private final List<Bubble> bubbles = new ArrayList<>();
    private final List<Gust> gusts = new ArrayList<>();
    private final List<Shaft> shafts = new ArrayList<>();
    private final List<Leaf> leaves = new ArrayList<>();
    private final List<OwnedParticle> particles = new ArrayList<>();
    private final List<OwnedWaterMote> waterMotes = new ArrayList<>();
    private final BioluminescentSwarm swarm = new BioluminescentSwarm();
    private final Map<BlockPos, BlockState> blockCache = new HashMap<>();
    private final Map<Integer, Vec3d> entityPositions = new HashMap<>();
    private final LoadedView view = new LoadedView();
    private final OwnedWaterMote.WaterCells waterMoteCells = this::fullWaterCell;
    private final boolean externalWakes = FabricLoader.getInstance().isModLoaded("wakes");
    private final boolean externalTidal = FabricLoader.getInstance().isModLoaded("tidal");
    private final boolean externalCritters = FabricLoader.getInstance().isModLoaded("cosycritters");
    private ClientLevel level;
    private Minecraft minecraft;
    private Observation observation;
    private ExpandedSettings settings = ExpandedSettings.defaults();
    private SceneSettings base = SceneSettings.defaults();
    private Vec3d wind = Vec3d.ZERO;
    private Vec3d previousPlayer;
    private Vec3d previousCamera;
    private List<AmbientQuad> snapshot = List.of();
    private long ticks;
    private int scanCursor, reads, readLimit, emitted, particleLimit, markLimit, flutterLimit;
    private boolean leftFoot, fullMoon;
    private double footDistance;

    private enum SiteKind { WATER, GROUND, LEAVES, FLOWER, LAMP, CAMPFIRE, SOUL_CAMPFIRE }
    private enum MarkKind { RIPPLE, WAKE, PUDDLE, FOOTPRINT, POP }
    private enum ParticleKind { LEAF, MOTE, WEATHER, SMOKE, SOUL_SMOKE, FIREFLY }
    private record SiteKey(BlockPos position, SiteKind kind) { }
    private static final class Site {
        final BlockPos position;
        final SiteKind kind;
        long seen, next;
        Site(BlockPos position, SiteKind kind, long seen) { this.position = position; this.kind = kind; this.seen = seen; }
    }
    private static final class Mark {
        final MarkKind kind;
        final Vec3d position;
        final double angle, size;
        final int rgb, lifetime;
        BlockPos support;
        BlockState supportState;
        int age;
        Mark(MarkKind kind, Vec3d position, double angle, double size, int rgb, int lifetime) {
            this.kind = kind; this.position = position; this.angle = angle; this.size = size; this.rgb = rgb; this.lifetime = lifetime;
        }
    }
    private static final class Wave {
        final Vec3d origin;
        final Vec3d direction;
        final WaveBodyKey body;
        final WaveSection[] sections = new WaveSection[16];
        int age;
        Wave(Vec3d position, Vec3d direction, WaveBodyKey body, double phase) {
            this.origin = position; this.direction = direction; this.body = body;
            Vec3d side = new Vec3d(-direction.z(), 0, direction.x());
            for (int i = 0; i < sections.length; i++) {
                double along = (i - 7.5) * .4;
                sections[i] = new WaveSection(position.add(side.multiply(along))
                        .add(direction.multiply(Math.sin(i * .65 + phase) * .18)));
            }
        }
    }
    private static final class WaveSection {
        Vec3d position;
        Vec3d[] vertices;
        int breakingAge = -1;
        long validated = Long.MIN_VALUE;
        WaveSection(Vec3d position) { this.position = position; }
    }
    private record WaveBodyKey(BlockPos water, Direction shore) { }
    private static final class WaveBody {
        final boolean eligible;
        final long checked;
        int witness;
        WaveBody(boolean eligible, long checked) { this.eligible = eligible; this.checked = checked; }
    }
    private record WaveSurface(int status, double height) { }
    private static final class Flutter {
        Vec3d position, velocity;
        final Vec3d anchor;
        final boolean moth;
        final int rgb;
        final double phase;
        int age;
        Flutter(Vec3d anchor, boolean moth, int rgb, double phase) {
            this.anchor = anchor; this.position = anchor.add(.65, .2, 0); this.velocity = new Vec3d(0, .02, .04);
            this.moth = moth; this.rgb = rgb; this.phase = phase;
        }
    }
    private static final class Bubble {
        Vec3d position;
        int age;
        Bubble(Vec3d position) { this.position = position; }
    }
    private static final class Leaf {
        Vec3d position;
        final AmbientQuad.Material material;
        final int rgb, variant;
        final double phase;
        int age;
        Leaf(Vec3d position, AmbientQuad.Material material, int rgb, int variant, double phase) {
            this.position = position; this.material = material; this.rgb = rgb;
            this.variant = variant; this.phase = phase;
        }
    }
    private static final class Glow {
        final Vec3d anchor;
        final double phase;
        final int rgb;
        Vec3d position;
        int age;
        Glow(Vec3d anchor, double phase, int rgb) { this.anchor = anchor; this.position = anchor; this.phase = phase; this.rgb = rgb; }
    }
    private static final class Gust {
        final Vec3d origin, direction;
        final double phase;
        int age;
        Gust(Vec3d origin, Vec3d direction, double phase) { this.origin = origin; this.direction = direction; this.phase = phase; }
    }
    private static final class Shaft {
        final Vec3d start, end;
        int age;
        Shaft(Vec3d start, Vec3d end) { this.start = start; this.end = end; }
    }
    private record OwnedParticle(Particle particle, ParticleKind kind, long born) { }

    public List<AmbientQuad> snapshot() { return snapshot; }
    public int lastBlockReads() { return reads + swarm.lastBlockReads(); }
    public int activeGlowingAnimals() { return swarm.activeAnimals(); }
    public BioluminescentSwarm ocean() { return swarm; }
    public int activeParticles() { return particles.size() + leaves.size() + waterMotes.size(); }
    public int activeWaves() { return waves.size(); }
    public int breakingWaveSections() {
        int count = 0;
        for (Wave wave : waves) for (WaveSection section : wave.sections)
            if (section.breakingAge >= 0 && section.breakingAge <= 36) count++;
        return count;
    }

    public void clear() {
        clearOwnedParticles();
        leaves.clear(); sites.clear(); marks.clear(); waves.clear(); flutters.clear(); glows.clear(); bubbles.clear(); gusts.clear(); shafts.clear();
        blockCache.clear(); waveBodies.clear(); entityPositions.clear(); snapshot = List.of(); previousPlayer = null; previousCamera = null;
        footDistance = 0; scanCursor = 0; reads = 0; emitted = 0; level = null;
        swarm.clear();
    }

    public void tick(Minecraft mc, Observation obs, SceneSettings base, ExpandedSettings settings, Vec3d sharedWind) {
        if (mc.level == null || mc.player == null || obs == null || !obs.camera().isFinite()) { clear(); return; }
        if (mc.isPaused()) return;
        if (level != mc.level || (previousCamera != null && previousCamera.distanceTo(obs.camera()) > 128)) clear();
        setup(mc, obs, base, settings, sharedWind);
        previousCamera = obs.camera();
        ticks++;
        if (base.activity() <= 0) { clear(); return; }
        swarm.tick(mc, obs, base, settings.bioluminescence(), wind);
        readLimit = Math.max(0, readLimit - swarm.lastBlockReads());
        updateParticles();
        enforceSettings();
        updateLeaves();
        updateWaterMotes();
        updateWaves();
        updateFlutters();
        updateGlows();
        updateBubbles();
        updateMarks();
        gusts.removeIf(g -> ++g.age > 90 || g.origin.distanceTo(obs.camera()) > 64);
        shafts.removeIf(s -> ++s.age > 100 || s.start.distanceTo(obs.camera()) > 48);
        // Spend at most one quarter of the read budget discovering new anchors.
        scanLoadedArea();
        spawnAtSites();
        trackMovingEntities();
        weatherAndMotes();
        extract();
    }

    /** Frozen geometry still yields to toggles and live block removal, within the usual read cap. */
    public void refreshFrozen(Minecraft mc, Observation obs, SceneSettings base, ExpandedSettings settings, Vec3d sharedWind) {
        if (mc.level == null || mc.player == null || obs == null || !obs.camera().isFinite()) { clear(); return; }
        if (level != mc.level || (previousCamera != null && previousCamera.distanceTo(obs.camera()) > 128)) clear();
        setup(mc, obs, base, settings, sharedWind);
        previousCamera = obs.camera();
        if (this.base.activity() <= 0) { clear(); return; }
        swarm.refreshFrozen(mc, obs, this.base, settings.bioluminescence(), wind);
        readLimit = Math.max(0, readLimit - swarm.lastBlockReads());
        // Native particle clocks run independently. Clear their owned soft-mote replacements
        // too, keeping this whole incidental path absent until ordinary ticking resumes.
        clearOwnedParticles();
        enforceSettings();
        for (Wave wave : waves) for (WaveSection section : wave.sections) refreshFrozenWave(section);
        flutters.removeIf(flutter -> !open(flutter.position));
        glows.removeIf(glow -> !open(glow.position));
        bubbles.removeIf(bubble -> {
            BlockState state = read(block(bubble.position));
            return state == null || !state.getFluidState().is(FluidTags.WATER);
        });
        leaves.removeIf(leaf -> !open(leaf.position));
        marks.removeIf(mark -> mark.support != null && read(mark.support) != mark.supportState);
        extract();
    }

    private void refreshFrozenWave(WaveSection section) {
        if (section.vertices == null) return;
        double minX = Double.POSITIVE_INFINITY, minZ = minX, maxX = Double.NEGATIVE_INFINITY, maxZ = maxX;
        double height = section.vertices[0].y();
        for (Vec3d vertex : section.vertices) {
            minX = Math.min(minX, vertex.x()); minZ = Math.min(minZ, vertex.z());
            maxX = Math.max(maxX, vertex.x()); maxZ = Math.max(maxZ, vertex.z());
        }
        for (int x = (int) Math.floor(minX); x <= (int) Math.floor(maxX); x++)
            for (int z = (int) Math.floor(minZ); z <= (int) Math.floor(maxZ); z++) {
                WaveSurface surface = waveSurface(new BlockPos(x, (int) Math.floor(height - .04), z), height);
                if (surface.status <= 0 || Math.abs(surface.height - height) > .001) {
                    section.vertices = null; return;
                }
            }
        section.validated = ticks;
    }

    private void setup(Minecraft mc, Observation obs, SceneSettings requested, ExpandedSettings options, Vec3d sharedWind) {
        minecraft = mc; level = mc.level; observation = obs; base = requested.sanitized(); settings = options;
        wind = sharedWind != null && sharedWind.isFinite() ? sharedWind : Vec3d.ZERO;
        blockCache.clear(); reads = 0; emitted = 0;
        int quality = base.performance().ordinal();
        readLimit = maxBlockReads(base.performance());
        particleLimit = 32 + quality * 48;
        markLimit = 24 + quality * 24;
        flutterLimit = 6 + quality * 6;
        fullMoon = observation.overworld() && night() && level.environmentAttributes().getValue(EnvironmentAttributes.MOON_PHASE, mc.player.position()) == MoonPhase.FULL_MOON;
    }

    private void enforceSettings() {
        marks.removeIf(m -> switch (m.kind) {
            case RIPPLE, WAKE -> !settings.waterRipples() || externalWakes;
            case POP -> !settings.bubblePop();
            case PUDDLE -> !settings.puddles();
            case FOOTPRINT -> !settings.footprints();
        });
        if (!settings.shoreFoam() || externalTidal) waves.clear();
        if (!settings.butterflies()) flutters.clear();
        if (!settings.fireflies()) glows.clear();
        if (!settings.bubblePop()) bubbles.clear();
        if (!settings.weather()) gusts.clear();
        if (!settings.lightShafts()) shafts.clear();
        if (!settings.fallingLeaves()) leaves.clear();
        if (!settings.biomeMotes()) waterMotes.clear();
        while (marks.size() > markLimit) marks.removeFirst();
        while (flutters.size() > flutterLimit) flutters.removeFirst();
        while (glows.size() > 12 + base.performance().ordinal() * 16) glows.removeFirst();
        while (waves.size() > waveLimit()) waves.removeFirst();
        while (bubbles.size() > 8 + base.performance().ordinal() * 4) bubbles.removeFirst();
        while (activeParticles() > particleLimit) {
            if (!waterMotes.isEmpty()) waterMotes.removeFirst();
            else if (!leaves.isEmpty()) leaves.removeFirst();
            else particles.removeFirst().particle.remove();
        }
    }

    private void scanLoadedArea() {
        int startReads = reads;
        int steps = 20 + base.performance().ordinal() * 12;
        BlockPos camera = block(observation.camera());
        for (int i = 0; i < steps && reads - startReads < readLimit / 4; i++) {
            int index = scanCursor++ % (25 * 13 * 25);
            BlockPos position = camera.offset(index % 25 - 12, (index / 25) % 13 - 4, index / (25 * 13) - 12);
            discover(position, read(position));
        }
        for (int i = 0; i < 3 && reads - startReads < readLimit / 3; i++) {
            int x = camera.getX() + random.nextInt(41) - 20;
            int z = camera.getZ() + random.nextInt(41) - 20;
            int y = top(x, z);
            if (y == Integer.MIN_VALUE || Math.abs(y - camera.getY()) > 24) continue;
            BlockPos position = new BlockPos(x, y, z);
            BlockState state = read(position);
            if (state == null) continue;
            discover(position, state);
            if (waterHeight(x + .5, y + .5, z + .5) != null) remember(position, SiteKind.WATER);
            else if (state.isCollisionShapeFullBlock(view, position) && !state.is(BlockTags.LEAVES)) remember(position, SiteKind.GROUND);
            discover(position.above(), read(position.above()));
        }
        sites.values().removeIf(site -> ticks - site.seen > 900 || center(site.position).distanceTo(observation.camera()) > 40);
        while (sites.size() > 144) sites.remove(sites.keySet().iterator().next());
    }

    private void discover(BlockPos position, BlockState state) {
        if (state == null) return;
        if (state.is(BlockTags.LEAVES)) remember(position, SiteKind.LEAVES);
        else if (state.is(BlockTags.FLOWERS)) remember(position, SiteKind.FLOWER);
        else if (state.is(Blocks.CAMPFIRE) && state.getValueOrElse(BlockStateProperties.LIT, false)) remember(position, SiteKind.CAMPFIRE);
        else if (state.is(Blocks.SOUL_CAMPFIRE) && state.getValueOrElse(BlockStateProperties.LIT, false)) remember(position, SiteKind.SOUL_CAMPFIRE);
        else if (state.getLightEmission() > 9 && !state.is(Blocks.LAVA) && !state.is(Blocks.FIRE)) remember(position, SiteKind.LAMP);
    }

    private void remember(BlockPos pos, SiteKind kind) {
        SiteKey key = new SiteKey(pos.immutable(), kind);
        Site site = sites.get(key);
        if (site == null) sites.put(key, new Site(pos.immutable(), kind, ticks));
        else site.seen = ticks;
    }

    private void spawnAtSites() {
        int visited = 0;
        Iterator<Site> candidates = sites.values().iterator();
        while (candidates.hasNext()) {
            Site site = candidates.next();
            if (site.next > ticks) continue;
            site.next = ticks + (int) ((18 + random.nextInt(42)) / Math.max(.25, base.activity()));
            if (++visited > 12) break;
            if (random.nextDouble() > Math.min(1, base.activity())) continue;
            BlockState state = read(site.position);
            if (state == null) continue;
            boolean valid = switch (site.kind) {
                case WATER -> state.is(Blocks.WATER) && state.getFluidState().is(FluidTags.WATER);
                case GROUND -> state.isCollisionShapeFullBlock(view, site.position) && !state.is(BlockTags.LEAVES);
                case LEAVES -> state.is(BlockTags.LEAVES);
                case FLOWER -> state.is(BlockTags.FLOWERS);
                case LAMP -> state.getLightEmission() > 9 && !state.is(Blocks.LAVA) && !state.is(Blocks.FIRE);
                case CAMPFIRE -> state.is(Blocks.CAMPFIRE) && state.getValueOrElse(BlockStateProperties.LIT, false);
                case SOUL_CAMPFIRE -> state.is(Blocks.SOUL_CAMPFIRE) && state.getValueOrElse(BlockStateProperties.LIT, false);
            };
            if (!valid) { candidates.remove(); continue; }
            Vec3d at = center(site.position);
            switch (site.kind) {
                case WATER -> {
                    Double y = waterHeight(at.x(), at.y(), at.z());
                    if (y == null) break;
                    if (settings.shoreFoam() && !externalTidal && waves.size() < waveLimit() && sky(site.position.above())) spawnWave(site.position, y);
                    if (settings.waterRipples() && !externalWakes && rainingAt(site.position.above())) addMark(new Mark(MarkKind.RIPPLE, new Vec3d(at.x(), y, at.z()), 0, .7, 0xB6D1D9, 28));
                    if (settings.fireflies() && night() && observation.rain() < .2) spawnGlow(new Vec3d(at.x(), y + .5, at.z()));
                }
                case GROUND -> {
                    if (settings.puddles() && rainingAt(site.position.above()) && !state.is(BlockTags.SAND) && !state.is(BlockTags.SNOW)
                            && state.isCollisionShapeFullBlock(view, site.position) && !puddleNear(at)) {
                        addMark(new Mark(MarkKind.PUDDLE, new Vec3d(at.x(), site.position.getY() + 1.009, at.z()), random.nextDouble() * TAU, .27 + random.nextDouble() * .18, 0x57747F, 1600));
                    }
                }
                case LEAVES -> {
                    if (!state.is(BlockTags.LEAVES)) break;
                    Vec3d below = new Vec3d(at.x(), site.position.getY() - .08, at.z());
                    if (settings.fallingLeaves() && open(below)) {
                        int tint = level.getClientLeafTintColor(site.position);
                        spawnLeaf(below, state, tint);
                    }
                    if (settings.fireflies() && night() && observation.rain() < .2 && open(below))
                        spawnGlow(below.add(random.nextDouble() - .5, -.3, random.nextDouble() - .5));
                    if (settings.lightShafts() && !night() && observation.rain() < .15 && shafts.size() < 3) spawnShaft(site.position);
                }
                case FLOWER -> {
                    if (settings.butterflies() && state.is(BlockTags.FLOWERS) && !night() && observation.rain() < .1) spawnFlutter(at.add(0, .5, 0), false);
                    if (settings.fireflies() && night() && observation.rain() < .2) spawnGlow(at.add(0, .4, 0));
                }
                case LAMP -> {
                    if (settings.butterflies() && !externalCritters && night() && state.getLightEmission() > 9) spawnFlutter(at, true);
                }
                case CAMPFIRE, SOUL_CAMPFIRE -> {
                    if (!settings.windSmoke() || !state.getValueOrElse(BlockStateProperties.LIT, false)) break;
                    if (!(state.is(Blocks.CAMPFIRE) || state.is(Blocks.SOUL_CAMPFIRE))) break;
                    site.next = ticks + 7 + random.nextInt(9);
                    long cluster = sites.values().stream().filter(other -> (other.kind == SiteKind.CAMPFIRE || other.kind == SiteKind.SOUL_CAMPFIRE)
                            && center(other.position).distanceTo(at) < 4).limit(5).count();
                    emit(ParticleTypes.CAMPFIRE_COSY_SMOKE, at.add(random.nextDouble() * .3 - .15, .15, random.nextDouble() * .3 - .15),
                            wind.multiply(.025).add(0, .045, 0), site.kind == SiteKind.SOUL_CAMPFIRE ? ParticleKind.SOUL_SMOKE : ParticleKind.SMOKE,
                            140, (float) (.75 + .1 * cluster));
                }
            }
        }
    }

    private void spawnWave(BlockPos water, double y) {
        for (Direction direction : CARDINALS) {
            if (waves.size() >= waveLimit()) return;
            for (int distance = 1; distance <= 5; distance++) {
                BlockPos coast = water.relative(direction, distance);
                BlockState candidate = read(coast);
                if (candidate == null) break;
                if (candidate.getFluidState().is(FluidTags.WATER)) continue;
                if (candidate.isCollisionShapeFullBlock(view, coast) && open(new Vec3d(coast.getX() + .5, coast.getY() + 1.1, coast.getZ() + .5))) {
                    WaveBodyKey key = new WaveBodyKey(water.immutable(), direction);
                    if (!largeWaterBody(key)) break;
                    Vec3d coastward = waveDirection(new Vec3d(direction.getStepX(), 0, direction.getStepZ()), wind);
                    // A small set of separated crests reads as surf rather than a single flat stripe.
                    for (int crest = 0; crest < 3 && waves.size() < waveLimit(); crest++) {
                        Vec3d start = new Vec3d(water.getX() + .5, y, water.getZ() + .5)
                                .subtract(coastward.multiply(crest * 2.2));
                        if (waves.stream().noneMatch(wave -> wave.origin.distanceTo(start) < 1.5))
                            waves.add(new Wave(start, coastward, key, random.nextDouble() * TAU));
                    }
                }
                break;
            }
        }
    }

    private void updateWaves() {
        // Cached broad-water probes are invalidated by a rotating live witness. Re-probing on
        // spawn after forty ticks also handles terrain changes beyond that witness point.
        for (var entry : waveBodies.entrySet()) {
            WaveBody body = entry.getValue();
            if (!body.eligible || waves.stream().noneMatch(w -> w.body.equals(entry.getKey()))) continue;
            Vec3d offset = waveBodySample(body.witness++ % WAVE_BODY_SAMPLES);
            if (waveBodySurface(entry.getKey(), (int) offset.x(), (int) offset.z()) == 0)
                body.witness = -WAVE_BODY_SAMPLES; // Invalidated below, outside map iteration.
        }
        waveBodies.entrySet().removeIf(entry -> entry.getValue().witness < 0
                || (ticks - entry.getValue().checked > 120 && waves.stream().noneMatch(w -> w.body.equals(entry.getKey()))));
        Iterator<Wave> iterator = waves.iterator();
        while (iterator.hasNext()) {
            Wave wave = iterator.next();
            if (++wave.age > 300 || wave.origin.distanceTo(observation.camera()) > 48) { iterator.remove(); continue; }
            WaveBody body = waveBodies.get(wave.body);
            boolean bodyValid = body != null && body.eligible;
            boolean alive = false;
            for (WaveSection section : wave.sections) {
                section.vertices = null;
                if (section.breakingAge > 36) continue;
                alive = true;
                if (!bodyValid && section.breakingAge < 0) section.breakingAge = 0;
                if (section.breakingAge >= 0) {
                    section.breakingAge++;
                    double spread = section.breakingAge / 36.0;
                    Vec3d foam = section.position.subtract(wave.direction.multiply(.05 + spread * .14));
                    validateWaveSection(section, wave, foam, .26 + spread * .22);
                    continue;
                }
                Vec3d next = section.position.add(wave.direction.multiply(.06));
                int result = validateWaveSection(section, wave, next, .26);
                if (result > 0) section.position = next;
                else if (result == 0) {
                    // This section alone breaks. It never advances through a wall or reforms on
                    // the far side; neighboring sections continue until they meet their own coast.
                    section.breakingAge = 0;
                    validateWaveSection(section, wave, section.position.subtract(wave.direction.multiply(.05)), .26);
                }
            }
            if (!alive) iterator.remove();
        }
    }

    private int waveLimit() { return 4 + base.performance().ordinal() * 4; }

    private boolean largeWaterBody(WaveBodyKey key) {
        WaveBody cached = waveBodies.get(key);
        if (cached != null && ticks - cached.checked < 40) return cached.eligible;
        int eligible = probeWaveBody((offshore, lateral) -> waveBodySurface(key, offshore, lateral));
        if (eligible < 0) return false;
        waveBodies.put(key, new WaveBody(eligible > 0, ticks));
        while (waveBodies.size() > 48) waveBodies.remove(waveBodies.keySet().iterator().next());
        return eligible > 0;
    }

    private int waveBodySurface(WaveBodyKey key, int offshore, int lateral) {
        int dx = key.shore.getStepX(), dz = key.shore.getStepZ();
        BlockPos sample = key.water.offset(-dx * offshore - dz * lateral, 0, -dz * offshore + dx * lateral);
        return waveSurface(sample, key.water.getY() + .9).status;
    }

    private WaveSurface waveSurface(BlockPos position, double referenceY) {
        BlockState state = read(position);
        if (state == null) return new WaveSurface(-1, 0);
        if (!state.is(Blocks.WATER) || !state.getFluidState().isSource()) return new WaveSurface(0, 0);
        BlockState above = read(position.above());
        if (above == null) return new WaveSurface(-1, 0);
        if (!above.getFluidState().isEmpty() || !above.getCollisionShape(view, position.above()).isEmpty()) return new WaveSurface(0, 0);
        double height = position.getY() + state.getFluidState().getOwnHeight() + .020;
        return new WaveSurface(Math.abs(height - referenceY) <= .15 ? 1 : 0, height);
    }

    /** Conservative cell coverage prevents a short diagonal crest from clipping a block corner. */
    private int validateWaveSection(WaveSection section, Wave wave, Vec3d center, double width) {
        Vec3d side = new Vec3d(-wave.direction.z(), 0, wave.direction.x()).multiply(.205);
        Vec3d forward = wave.direction.multiply(width);
        Vec3d[] vertices = {center.add(side).add(forward), center.subtract(side).add(forward),
                center.subtract(side).subtract(forward), center.add(side).subtract(forward)};
        double minX = Double.POSITIVE_INFINITY, minZ = minX, maxX = Double.NEGATIVE_INFINITY, maxZ = maxX;
        for (Vec3d vertex : vertices) {
            minX = Math.min(minX, vertex.x()); minZ = Math.min(minZ, vertex.z());
            maxX = Math.max(maxX, vertex.x()); maxZ = Math.max(maxZ, vertex.z());
        }
        double height = center.y();
        for (int x = (int) Math.floor(minX); x <= (int) Math.floor(maxX); x++)
            for (int z = (int) Math.floor(minZ); z <= (int) Math.floor(maxZ); z++) {
                WaveSurface surface = waveSurface(new BlockPos(x, (int) Math.floor(center.y() - .04), z), center.y());
                if (surface.status <= 0) return surface.status;
                height = surface.height;
            }
        for (int i = 0; i < vertices.length; i++) vertices[i] = new Vec3d(vertices[i].x(), height, vertices[i].z());
        section.vertices = vertices; section.validated = ticks;
        return 1;
    }

    private void spawnFlutter(Vec3d anchor, boolean moth) {
        if (flutters.size() >= flutterLimit || flutters.stream().filter(f -> f.anchor.distanceTo(anchor) < 1.3).count() >= 3) return;
        Flutter flutter = new Flutter(anchor, moth, moth ? 0xE5CFA2 : new int[]{0xFFA632, 0x39CBFA, 0xEC5587, 0xC1E84D, 0xA77AF5, 0xF07442}[random.nextInt(6)], random.nextDouble() * TAU);
        if (open(flutter.position)) flutters.add(flutter);
    }

    private void updateFlutters() {
        Iterator<Flutter> iterator = flutters.iterator();
        while (iterator.hasNext()) {
            Flutter flutter = iterator.next();
            if (++flutter.age > 650 || flutter.position.distanceTo(observation.camera()) > 40 || observation.thunder() > .2) { iterator.remove(); continue; }
            flutter.velocity = flutterVelocity(flutter.position, flutter.anchor, flutter.velocity,
                    new Vec3d(random.nextDouble() - .5, random.nextDouble() - .5, random.nextDouble() - .5));
            Vec3d next = flutter.position.add(flutter.velocity);
            if (open(next)) flutter.position = next;
            else flutter.velocity = flutter.velocity.multiply(-.8);
        }
    }

    private void spawnGlow(Vec3d at) {
        if (glows.size() >= 12 + base.performance().ordinal() * 16 || !open(at)
                || glows.stream().anyMatch(glow -> glow.position.distanceTo(at) < .35)) return;
        glows.add(new Glow(at, random.nextDouble() * TAU, random.nextInt(4) == 0 ? 0x70f5c9 : 0xe9ff72));
    }

    private void updateGlows() {
        Iterator<Glow> iterator = glows.iterator();
        while (iterator.hasNext()) {
            Glow glow = iterator.next();
            if (++glow.age >= 320 || !night() || observation.thunder() > .3 || glow.anchor.distanceTo(observation.camera()) > 40) {
                iterator.remove(); continue;
            }
            Vec3d desired = glowPosition(glow.anchor, glow.phase, glow.age);
            if (open(desired)) glow.position = desired;
            else if (!open(glow.position)) iterator.remove();
        }
    }

    private void trackMovingEntities() {
        if (minecraft.player == null) return;
        Entity player = minecraft.player;
        Vec3d position = from(player.position());
        if (settings.footprints() && previousPlayer != null && player.onGround() && !player.isInWater()
                && !minecraft.player.getAbilities().flying) {
            Vec3d movement = position.subtract(previousPlayer);
            double moved = Math.hypot(movement.x(), movement.z());
            if (moved < 2) footDistance += moved;
            if (footDistance >= .62) { footDistance = 0; footprint(player); }
        }
        previousPlayer = position;
        if (ticks % 4 != 0) return;
        movingWater(player);
        Entity ridden = player.getVehicle();
        if (ridden instanceof AbstractBoat) movingWater(ridden);
        int scanned = 0;
        for (Entity entity : level.entitiesForRendering()) {
            if (++scanned > 64) break;
            if (entity == player || entity == ridden || !(entity instanceof AbstractBoat || entity instanceof Player)) continue;
            if (from(entity.position()).distanceTo(observation.camera()) < 28) movingWater(entity);
        }
        if (entityPositions.size() > 64) entityPositions.clear();
    }

    private void movingWater(Entity entity) {
        Vec3d position = from(entity.position());
        Vec3d previous = entityPositions.put(entity.getId(), position);
        if (previous == null) return;
        Vec3d movement = position.subtract(previous);
        double speed = Math.sqrt(movement.x() * movement.x() + movement.z() * movement.z());
        if (speed < .025 || speed > 5) return;
        Double surface = waterHeight(position.x(), position.y(), position.z());
        if (surface == null) surface = waterHeight(position.x(), position.y() - 1, position.z());
        if (surface != null && settings.waterRipples() && !externalWakes && Math.abs(surface - position.y()) < 1.2) {
            double angle = Math.atan2(movement.z(), movement.x());
            addMark(new Mark(entity instanceof AbstractBoat ? MarkKind.WAKE : MarkKind.RIPPLE,
                    new Vec3d(position.x(), surface, position.z()), angle, entity instanceof AbstractBoat ? 1.2 : .7, 0xC2DDE1, 45));
        }
        if (settings.bubblePop() && entity.isUnderWater() && bubbles.size() < 8 + base.performance().ordinal() * 4)
            bubbles.add(new Bubble(position.add(0, .8, 0)));
    }

    private void footprint(Entity player) {
        Vec3d position = from(player.position());
        BlockPos support = BlockPos.containing(position.x(), position.y() - .06, position.z());
        BlockState state = read(support);
        if (state == null || !(state.is(BlockTags.SAND) || state.is(BlockTags.SNOW) || state.is(Blocks.SNOW_BLOCK))) return;
        var shape = state.getShape(view, support);
        if (shape.isEmpty()) return;
        double angle = Math.toRadians(player.getYRot());
        double side = (leftFoot = !leftFoot) ? .14 : -.14;
        Vec3d location = new Vec3d(position.x() + Math.cos(angle) * side, support.getY() + shape.max(Direction.Axis.Y) + .007, position.z() + Math.sin(angle) * side);
        addMark(new Mark(MarkKind.FOOTPRINT, location, angle, .14, state.is(BlockTags.SAND) ? 0x897956 : 0x8498A5, 1000));
    }

    private void updateBubbles() {
        Iterator<Bubble> iterator = bubbles.iterator();
        while (iterator.hasNext()) {
            Bubble bubble = iterator.next();
            if (++bubble.age > 160 || bubble.position.distanceTo(observation.camera()) > 32) { iterator.remove(); continue; }
            Vec3d next = bubble.position.add(Math.sin(bubble.age * .28) * .004, .055, Math.cos(bubble.age * .24) * .004);
            Double surface = waterHeight(next.x(), next.y(), next.z());
            if (surface != null && next.y() >= surface - .04) {
                addMark(new Mark(MarkKind.POP, new Vec3d(next.x(), surface, next.z()), 0, .22, 0xC8EBF3, 18));
                iterator.remove();
                continue;
            }
            BlockState state = read(block(next));
            if (state == null && reads >= readLimit) continue;
            if (state == null || !state.getFluidState().is(FluidTags.WATER)) { iterator.remove(); continue; }
            bubble.position = next;
        }
    }

    private void updateMarks() {
        Iterator<Mark> iterator = marks.iterator();
        while (iterator.hasNext()) {
            Mark mark = iterator.next();
            mark.age++;
            if (mark.support != null) {
                BlockState current = read(mark.support);
                // Null means unavailable within this tick's bounded loaded-world view; defer.
                if (current != null && current != mark.supportState) { iterator.remove(); continue; }
            }
            if (mark.kind == MarkKind.PUDDLE && observation.rain() > .2) mark.age = Math.min(mark.age, 100);
            if (mark.age >= mark.lifetime || mark.position.distanceTo(observation.camera()) > 48) iterator.remove();
        }
    }

    private void spawnLeaf(Vec3d at, BlockState source, int tint) {
        if (!settings.fallingLeaves() || emitted >= 2 + base.performance().ordinal() * 2
                || activeParticles() >= particleLimit || at.distanceTo(observation.camera()) > 32) return;
        ParticleStatus density = minecraft.options.particles().get();
        if (density == ParticleStatus.MINIMAL || (density == ParticleStatus.DECREASED && random.nextBoolean())) return;
        AmbientQuad.Material material = source.is(Blocks.BIRCH_LEAVES) ? AmbientQuad.Material.BIRCH_LEAF
                : source.is(Blocks.SPRUCE_LEAVES) ? AmbientQuad.Material.SPRUCE_LEAF
                : source.is(Blocks.MANGROVE_LEAVES) ? AmbientQuad.Material.MANGROVE_LEAF : AmbientQuad.Material.OAK_LEAF;
        leaves.add(new Leaf(at, material, tint, random.nextInt(material.frames()), random.nextDouble() * TAU));
        emitted++;
    }

    private void updateLeaves() {
        Iterator<Leaf> iterator = leaves.iterator();
        while (iterator.hasNext()) {
            Leaf leaf = iterator.next();
            if (++leaf.age >= 140 || leaf.position.distanceTo(observation.camera()) > 32) { iterator.remove(); continue; }
            double flutter = leaf.phase + leaf.age * .085;
            Vec3d next = leaf.position.add(wind.x() * .018 + Math.cos(flutter) * .009,
                    -.018 - Math.min(.027, leaf.age * .0003), wind.z() * .018 + Math.sin(flutter) * .009);
            BlockState state = read(block(next));
            if (state == null) continue; // A missing/budgeted sample never advances into unknown terrain.
            if (!state.getFluidState().isEmpty() || !state.getCollisionShape(view, block(next)).isEmpty()) {
                iterator.remove(); continue;
            }
            leaf.position = next;
        }
    }

    private void weatherAndMotes() {
        if (ticks % 5 != 0) return;
        Vec3d at = observation.camera().add(random.nextDouble() * 16 - 8, random.nextDouble() * 5 - 1, random.nextDouble() * 16 - 8);
        BlockPos position = block(at);
        BlockState local = read(position);
        if (local == null || !local.getCollisionShape(view, position).isEmpty()) return;
        boolean underwater = local.getFluidState().is(FluidTags.WATER);
        if (!underwater && !local.getFluidState().isEmpty()) return;
        if (!underwater && settings.fireflies() && night() && observation.rain() < .2
                && observation.overworld() && observation.openSky()
                && (observation.biome() == dev.overhead.scene.BiomeKind.FOREST || observation.biome() == dev.overhead.scene.BiomeKind.PLAINS
                || observation.biome() == dev.overhead.scene.BiomeKind.COAST)) spawnGlow(at);
        if (settings.biomeMotes() && random.nextDouble() < .6 * base.activity()) {
            ParticleOptions mote = null;
            // Only Overhead's extra water motes use the soft owned mesh. Vanilla's
            // UNDERWATER provider and naturally emitted particles remain unchanged.
            if (underwater) spawnWaterMote(at, wind.multiply(.012));
            else if (level.dimension() == Level.NETHER) {
                String biome = level.getBiome(position).unwrapKey().map(key -> key.identifier().getPath()).orElse("");
                mote = biome.contains("warped") ? ParticleTypes.WARPED_SPORE : biome.contains("crimson") ? ParticleTypes.CRIMSON_SPORE : ParticleTypes.ASH;
            } else if (level.dimension() == Level.END) mote = ParticleTypes.REVERSE_PORTAL;
            else {
                String biome = level.getBiome(position).unwrapKey().map(key -> key.identifier().getPath()).orElse("");
                if (biome.contains("lush") || biome.contains("swamp") || biome.contains("forest")) mote = ParticleTypes.SPORE_BLOSSOM_AIR;
                else if (biome.contains("desert") || biome.contains("badlands")) mote = new DustParticleOptions(0xC5AB72, .45f);
                else if (biome.contains("mushroom")) mote = ParticleTypes.MYCELIUM;
            }
            if (mote != null) emit(mote, at, wind.multiply(.012), ParticleKind.MOTE, 100, .65f);
        }
        if (!underwater && settings.weather() && observation.rain() > .1 && sky(position)) {
            Biome.Precipitation precipitation = level.precipitationAt(position);
            ParticleOptions particle = precipitation == Biome.Precipitation.SNOW ? ParticleTypes.SNOWFLAKE
                    : precipitation == Biome.Precipitation.RAIN ? ParticleTypes.RAIN : new DustParticleOptions(0xC5AB72, .6f);
            emit(particle, at.add(0, 4, 0), wind.multiply(.04).add(0, precipitation == Biome.Precipitation.RAIN ? -.12 : -.025, 0), ParticleKind.WEATHER, 65, .85f);
        }
        if (!underwater && settings.weather() && observation.openSky() && gusts.size() < 2 && ticks % 140 == 0 && wind.length() > .3)
            gusts.add(new Gust(at, wind.normalized(), random.nextDouble() * TAU));
    }

    private void spawnShaft(BlockPos leaves) {
        double angle = observation.dayFraction() * TAU;
        Vec3d sun = new Vec3d(-Math.cos(angle), .8, Math.sin(angle) * .3).normalized();
        Vec3d start = center(leaves).add(random.nextBoolean() ? 1.1 : -1.1, .7, 0);
        if (!open(start) || !sky(block(start))) return;
        Vec3d end = start.subtract(sun.multiply(7));
        var hit = view.clip(new ClipContext(to(start), to(end), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, CollisionContext.empty()));
        if (hit.getType() == HitResult.Type.BLOCK) end = from(hit.getLocation()).add(sun.multiply(.03));
        if (start.distanceTo(end) > 1.2) shafts.add(new Shaft(start, end));
    }

    private void emit(ParticleOptions type, Vec3d position, Vec3d velocity, ParticleKind kind, int lifetime, float scale) {
        if (emitted >= 2 + base.performance().ordinal() * 2 || activeParticles() >= particleLimit) return;
        ParticleStatus density = minecraft.options.particles().get();
        if (density == ParticleStatus.MINIMAL || (density == ParticleStatus.DECREASED && random.nextBoolean())) return;
        if (position.distanceTo(observation.camera()) > 32) return;
        if (!open(position)) {
            BlockState local = read(block(position));
            if (type != ParticleTypes.UNDERWATER || local == null || !local.getFluidState().is(FluidTags.WATER)) return;
        }
        Particle particle = minecraft.particleEngine.createParticle(type, position.x(), position.y(), position.z(), velocity.x(), velocity.y(), velocity.z());
        if (particle != null) {
            particle.setLifetime(lifetime); particle.scale(scale); particle.setParticleSpeed(velocity.x(), velocity.y(), velocity.z());
            particles.add(new OwnedParticle(particle, kind, ticks)); emitted++;
        }
    }

    private void spawnWaterMote(Vec3d at, Vec3d velocity) {
        if (emitted >= 2 + base.performance().ordinal() * 2 || activeParticles() >= particleLimit) return;
        ParticleStatus density = minecraft.options.particles().get();
        if (density == ParticleStatus.MINIMAL || (density == ParticleStatus.DECREASED && random.nextBoolean())) return;
        if (at.distanceTo(observation.camera()) > 32) return;
        OwnedWaterMote mote = new OwnedWaterMote(at, velocity);
        if (!mote.validateInitial(ticks, waterMoteCells)) return;
        waterMotes.add(mote);
        emitted++;
    }

    private void updateWaterMotes() {
        waterMotes.removeIf(mote -> !mote.advance(observation.camera(), ticks, waterMoteCells));
    }

    /** Native particles and replacement mesh motes share explicit world/freeze ownership clearing. */
    private void clearOwnedParticles() {
        for (OwnedParticle owned : particles) owned.particle.remove();
        particles.clear();
        waterMotes.clear();
    }

    private boolean fullWaterCell(int x, int y, int z) {
        BlockPos position = new BlockPos(x, y, z);
        BlockState state = read(position);
        return state != null && state.is(Blocks.WATER) && state.getFluidState().isSource()
                && state.getCollisionShape(view, position).isEmpty();
    }

    private void updateParticles() {
        Iterator<OwnedParticle> iterator = particles.iterator();
        while (iterator.hasNext()) {
            OwnedParticle owned = iterator.next();
            boolean enabled = switch (owned.kind) {
                case LEAF -> settings.fallingLeaves(); case MOTE -> settings.biomeMotes(); case WEATHER -> settings.weather();
                case SMOKE, SOUL_SMOKE -> settings.windSmoke(); case FIREFLY -> settings.fireflies();
            };
            long age = ticks - owned.born;
            // ParticleEngine may drop a particle on reload/at its own cap without remove().
            // An owner clock prevents those unticked objects from occupying slots forever.
            if (!enabled || !owned.particle.isAlive() || age >= owned.particle.getLifetime()) {
                owned.particle.remove(); iterator.remove(); continue;
            }
            if (owned.kind == ParticleKind.SMOKE || owned.kind == ParticleKind.SOUL_SMOKE) {
                double influence = .02 + Math.min(1, age / 60.0) * .045;
                owned.particle.setParticleSpeed(wind.x() * influence, .035, wind.z() * influence);
                if (owned.kind == ParticleKind.SOUL_SMOKE && owned.particle instanceof SingleQuadParticle quad) {
                    float blue = (float) Math.min(1, age / 75.0);
                    quad.setColor(.30f - blue * .05f, .32f + blue * .06f, .35f + blue * .18f);
                }
            }
        }
    }

    private void extract() {
        List<AmbientQuad> ocean=swarm.snapshot();
        ArrayList<AmbientQuad> quads = new ArrayList<>(Math.max(512,ocean.size()));
        // Reserve the complete ocean allocation before nearby incidental effects. Cutting
        // an animal's mesh mid-body when foam gets busy breaks both its silhouette and glow.
        for(int face=0;face<ocean.size();face++)quads.add(null);
        for (Mark mark : marks) drawMark(quads, mark);
        for (Wave wave : waves) drawWave(quads, wave);
        for (Flutter flutter : flutters) drawFlutter(quads, flutter);
        for (Glow glow : glows) drawGlow(quads, glow);
        for (Bubble bubble : bubbles) drawBubble(quads, bubble);
        for (Gust gust : gusts) drawGust(quads, gust);
        for (Shaft shaft : shafts) drawShaft(quads, shaft);
        for (Leaf leaf : leaves) drawLeaf(quads, leaf);
        for (OwnedWaterMote mote : waterMotes) drawWaterMote(quads, mote);
        snapshot = AmbientFaceList.reservedPrefix(ocean,quads);
    }

    private void drawMark(List<AmbientQuad> out, Mark mark) {
        double age = mark.age / (double) mark.lifetime;
        if (mark.kind == MarkKind.FOOTPRINT) {
            double alpha = .24 * Math.pow(1 - age, .7);
            Vec3d right = new Vec3d(Math.cos(mark.angle), 0, Math.sin(mark.angle));
            Vec3d forward = new Vec3d(-right.z(), 0, right.x());
            flatChecked(out, mark.position, right.multiply(.075), forward.multiply(.13), color(mark.rgb, alpha, mark.position, false), false, false);
        } else if (mark.kind == MarkKind.PUDDLE) {
            if (!sameGround(mark.position)) return;
            double opacity = .17 * envelope(mark.age, mark.lifetime, 90);
            for (int ring = 3; ring >= 1; ring--) {
                double size = mark.size * (1 + ring * .08);
                for (int i = 0; i < 10; i++) {
                    Vec3d a = mark.position.add(Math.cos(i * TAU / 10 + mark.angle) * size, 0, Math.sin(i * TAU / 10 + mark.angle) * size * .75);
                    Vec3d b = mark.position.add(Math.cos((i + 1) * TAU / 10 + mark.angle) * size, 0, Math.sin((i + 1) * TAU / 10 + mark.angle) * size * .75);
                    if (sameGround(a) && sameGround(b)) quad(out, mark.position, a, b, b, color(mark.rgb, opacity / 3, mark.position, false), false, AmbientQuad.Material.WATER);
                }
            }
        } else if (mark.kind == MarkKind.WAKE) {
            boolean glow = oceanGlow() > .05;
            Vec3d heading = new Vec3d(Math.cos(mark.angle), 0, Math.sin(mark.angle));
            Vec3d side = new Vec3d(-heading.z(), 0, heading.x());
            Vec3d tail = mark.position.subtract(heading.multiply(mark.size + age * 1.4));
            for (int sign : new int[]{-1, 1}) {
                Vec3d end = tail.add(side.multiply(sign * (.45 + age * .8)));
                waterLine(out, mark.position, end, .025 + age * .025,
                        color(glow ? 0x62FBE3 : mark.rgb, (glow ? .72 : .27) * (1 - age), mark.position, glow), glow);
            }
        } else if (mark.kind == MarkKind.RIPPLE || mark.kind == MarkKind.POP) {
            boolean glow = oceanGlow() > .05;
            boolean pop = mark.kind == MarkKind.POP;
            double radius = pop ? mark.size : Math.max(.12, mark.size);
            int argb = color(glow ? 0x86FFE8 : mark.rgb,
                    (glow ? .72 : pop ? .55 : .35) * Math.sin(Math.PI * age), mark.position, glow);
            AmbientQuad ripple = ParticleSpriteGeometry.horizontal(mark.position, radius, mark.angle, argb,
                    AmbientQuad.Material.WATER_RIPPLE, AmbientQuad.Material.WATER_RIPPLE.frame(mark.age, mark.lifetime));
            if (surfaceSprite(out, ripple, mark.position.y()) && pop) {
                // A small raised splash reads as a bursting bubble. It remains a bounded local
                // accent; long waves retain their periodic strip material and shared joints.
                AmbientQuad splash = ParticleSpriteGeometry.billboard(mark.position.add(0, .16, 0), observation.camera(),
                        .14, .14, color(glow ? 0x88FFE9 : 0xBEDFE7, (glow ? .8 : .65) * (1 - age), mark.position, glow),
                        AmbientQuad.Material.WATER_SPLASH, AmbientQuad.Material.WATER_SPLASH.frame(mark.age, mark.lifetime));
                AmbientQuad foam = ParticleSpriteGeometry.billboard(mark.position.add(0, .162, 0), observation.camera(),
                        .14, .14, color(0xEDFFFF, .4 * (1 - age), mark.position, glow),
                        AmbientQuad.Material.SPLASH_FOAM, AmbientQuad.Material.SPLASH_FOAM.frame(mark.age, mark.lifetime));
                if (out.size() + 2 <= MAX_QUADS && openSprite(splash, true) && openSprite(foam, true)) { out.add(splash); out.add(foam); }
            }
        }
    }

    private void drawWave(List<AmbientQuad> out, Wave wave) {
        boolean glow = fullMoon || oceanGlow() > .05;
        double opacity = .94 * envelope(wave.age, 300, 20);
        for (WaveSection section : wave.sections) {
            // A budget-exhausted or unloaded section is hidden rather than drawing stale foam
            // through a block that may have appeared since its previous validation.
            if (section.validated != ticks || section.vertices == null || section.breakingAge > 36) continue;
            double breaking = section.breakingAge < 0 ? 1 : Math.max(0, 1 - section.breakingAge / 36.0);
            int argb = color(glow ? 0x79DCE7 : 0xEDF1E9, opacity * breaking, section.position, glow);
            Vec3d[] vertices = section.vertices;
            if (out.size() < MAX_QUADS) out.add(new AmbientQuad(vertices[0], vertices[1], vertices[2], vertices[3], argb, true, true, AmbientQuad.Material.FOAM));
        }
    }

    private double oceanGlow() {
        return settings.bioluminescence() && observation.overworld()
                ? BioluminescentSwarm.nightVisibility(observation.dayFraction()) * (1 - observation.thunder()) : 0;
    }

    private void drawFlutter(List<AmbientQuad> out, Flutter flutter) {
        Vec3d forward = new Vec3d(flutter.velocity.x(), 0, flutter.velocity.z()).normalized();
        if (forward.lengthSquared() < .01) forward = new Vec3d(0, 0, 1);
        Vec3d side = new Vec3d(-forward.z(), 0, forward.x());
        double flap = Math.sin(flutter.age * (flutter.moth ? 1.8 : .9) + flutter.phase);
        double span = flutter.moth ? .16 : .23;
        double opacity = .97 * envelope(flutter.age, 650, 24);
        int argb = color(flutter.rgb, opacity, flutter.position, false);
        int dark = color(flutter.moth ? 0x7A624D : 0x343350, opacity, flutter.position, false);
        int eye = color(flutter.moth ? 0xF7E5B5 : 0xFFF2A9, opacity, flutter.position, false);
        for (int sign : new int[]{-1, 1}) {
            Vec3d tip = flutter.position.add(side.multiply(sign * span * (.5 + .5 * Math.abs(flap)))).add(0, flap * span, 0);
            Vec3d front = flutter.position.add(forward.multiply(.065));
            Vec3d back = flutter.position.subtract(forward.multiply(.075));
            if (out.size() + 4 < MAX_QUADS) {
                out.add(new AmbientQuad(front, tip.add(forward.multiply(.12)), tip.add(forward.multiply(.005)), flutter.position,
                        argb, true).withMaterial(AmbientQuad.Material.WING));
                out.add(new AmbientQuad(flutter.position, tip.add(forward.multiply(-.005)), tip.subtract(forward.multiply(.095)), back,
                        argb, true).withMaterial(AmbientQuad.Material.WING));
                // Raised contrasting eye spots make both faces readable without changing the
                // creature's world-space route or relying on a shader-pack bloom setting.
                Vec3d marking = flutter.position.lerp(tip, .67).add(0, .002, 0);
                Vec3d spotSide = side.multiply(.026), spotFore = forward.multiply(.035);
                out.add(new AmbientQuad(marking.add(spotSide), marking.add(spotFore), marking.subtract(spotSide), marking.subtract(spotFore),
                        dark, true).withMaterial(AmbientQuad.Material.GLOW));
                spotSide = spotSide.multiply(.5); spotFore = spotFore.multiply(.5); marking = marking.add(0, .001, 0);
                out.add(new AmbientQuad(marking.add(spotSide), marking.add(spotFore), marking.subtract(spotSide), marking.subtract(spotFore),
                        eye, true).withMaterial(AmbientQuad.Material.GLOW));
            }
        }
        line(out, flutter.position.add(forward.multiply(.10)), flutter.position.subtract(forward.multiply(.10)), .014, dark, false);
    }

    private void drawGlow(List<AmbientQuad> out, Glow glow) {
        double pulse = .67 + .33 * Math.sin(glow.age * .13 + glow.phase);
        double opacity = envelope(glow.age, 320, 18) * pulse;
        Vec3d facing = observation.camera().subtract(glow.position).normalized();
        Vec3d right = cross(facing, new Vec3d(0, 1, 0)).normalized();
        if (right.lengthSquared() < 1e-8) right = new Vec3d(1, 0, 0);
        Vec3d up = cross(right, facing).normalized();
        double radius = .13 + .035 * pulse;
        if (out.size() + 3 >= MAX_QUADS) return;
        Vec3d x = right.multiply(radius), y = up.multiply(radius);
        out.add(new AmbientQuad(glow.position.subtract(x).add(y), glow.position.add(x).add(y),
                glow.position.add(x).subtract(y), glow.position.subtract(x).subtract(y), color(glow.rgb, opacity * .28, glow.position, true), true)
                .withMaterial(AmbientQuad.Material.AAA_HALO));
        x = right.multiply(.065); y = up.multiply(.065);
        out.add(new AmbientQuad(glow.position.subtract(x).add(y), glow.position.add(x).add(y),
                glow.position.add(x).subtract(y), glow.position.subtract(x).subtract(y), color(0xf8ffcf, opacity, glow.position, true), true)
                .withMaterial(AmbientQuad.Material.FIREFLY));
        // A short, faint scintillation complements the Particular organism core;
        // the imported AAA star never replaces the persistent soft halo.
        if (pulse > .92) {
            double glint = (pulse - .92) / .08;
            out.add(ParticleSpriteGeometry.billboard(glow.position, observation.camera(), .085, .085,
                    color(0xFFFFD6, opacity * glint * .32, glow.position, true), AmbientQuad.Material.AAA_SPARK, 0));
        }
    }

    private void drawLeaf(List<AmbientQuad> out, Leaf leaf) {
        if (out.size() >= MAX_QUADS) return;
        int argb = color(leaf.rgb, .92 * envelope(leaf.age, 140, 12), leaf.position, false);
        AmbientQuad face = ParticleSpriteGeometry.leaf(leaf.position, .14, leaf.phase, leaf.age,
                argb, leaf.material, leaf.variant);
        if ((argb >>> 24) > 0 && openSprite(face)) out.add(face);
    }

    private void drawWaterMote(List<AmbientQuad> out, OwnedWaterMote mote) {
        if (out.size() >= MAX_QUADS || mote.validatedTick != ticks) return;
        int argb = color(0x6BBEC7, .3 * envelope(mote.age, OwnedWaterMote.LIFETIME, 12), mote.position, true);
        if ((argb >>> 24) == 0) return;
        AmbientQuad face = ParticleSpriteGeometry.billboard(mote.position, observation.camera(),
                OwnedWaterMote.RADIUS, OwnedWaterMote.RADIUS, argb, AmbientQuad.Material.AAA_HALO, 0);
        AmbientQuad previous = ParticleSpriteGeometry.billboard(mote.previous, observation.camera(),
                OwnedWaterMote.RADIUS, OwnedWaterMote.RADIUS, argb, AmbientQuad.Material.AAA_HALO, 0);
        out.add(face.withPrevious(previous));
    }

    private void drawBubble(List<AmbientQuad> out, Bubble bubble) {
        int argb = color(0xC2E6EF, .3 * envelope(bubble.age, 160, 8), bubble.position, false);
        double radius = .035 + Math.min(.04, bubble.age * .0005);
        Vec3d facing = observation.camera().subtract(bubble.position).normalized();
        Vec3d right = cross(facing, new Vec3d(0, 1, 0)).normalized();
        if (right.lengthSquared() < 1e-8) right = new Vec3d(1, 0, 0);
        Vec3d up = cross(right, facing).normalized();
        if (up.lengthSquared() < 1e-8) up = new Vec3d(0, 1, 0);
        for (int i = 0; i < 8; i++) {
            Vec3d a = bubble.position.add(right.multiply(Math.cos(i * TAU / 8) * radius)).add(up.multiply(Math.sin(i * TAU / 8) * radius));
            Vec3d b = bubble.position.add(right.multiply(Math.cos((i + 1) * TAU / 8) * radius)).add(up.multiply(Math.sin((i + 1) * TAU / 8) * radius));
            line(out, a, b, .004, argb, false);
        }
    }

    private void drawGust(List<AmbientQuad> out, Gust gust) {
        Vec3d side = new Vec3d(-gust.direction.z(), 0, gust.direction.x());
        Vec3d moving = gust.origin.add(gust.direction.multiply(gust.age * .065));
        for (int i = 0; i < 12; i++) {
            Vec3d a = moving.add(gust.direction.multiply(i * .25)).add(side.multiply(Math.sin(i * .45 + gust.phase) * .22)).add(0, Math.sin(i * .3) * .12, 0);
            Vec3d b = moving.add(gust.direction.multiply((i + 1) * .25)).add(side.multiply(Math.sin((i + 1) * .45 + gust.phase) * .22)).add(0, Math.sin((i + 1) * .3) * .12, 0);
            if (open(a) && open(b)) line(out, a, b, .007, color(0xDCE5DB, .07 * Math.sin((i + 1) * Math.PI / 13) * envelope(gust.age, 90, 22), a, false), false);
        }
    }

    private void drawShaft(List<AmbientQuad> out, Shaft shaft) {
        // Re-clip every extraction tick so newly placed roofs stop the ray immediately.
        var hit = view.clip(new ClipContext(to(shaft.start), to(shaft.end), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, CollisionContext.empty()));
        Vec3d end = hit.getType() == HitResult.Type.BLOCK ? from(hit.getLocation()) : shaft.end;
        Vec3d direction = end.subtract(shaft.start);
        double opacity = .035 * envelope(shaft.age, 100, 25) * (1 - observation.rain());
        for (int i = 0; i < 6; i++) {
            Vec3d a = shaft.start.add(direction.multiply(i / 6.0));
            Vec3d b = shaft.start.add(direction.multiply((i + 1) / 6.0));
            line(out, a, b, .05 + i * .018, color(0xF0DDA7, opacity * (1 - i / 7.0), a, true), true);
        }
    }

    private void waterLine(List<AmbientQuad> out, Vec3d a, Vec3d b, double width, int argb, boolean emissive) {
        Vec3d delta = b.subtract(a).normalized();
        Vec3d side = new Vec3d(-delta.z(), 0, delta.x()).multiply(width);
        Vec3d[] vertices = {a.add(side), b.add(side), b.subtract(side), a.subtract(side)};
        for (int i = 0; i < vertices.length; i++) {
            Double surface = waterHeight(vertices[i].x(), vertices[i].y(), vertices[i].z());
            if (surface == null || Math.abs(surface - a.y()) > .12) return;
            vertices[i] = new Vec3d(vertices[i].x(), surface, vertices[i].z());
        }
        surfaceQuad(out, vertices[0], vertices[1], vertices[2], vertices[3], argb, emissive);
    }

    /** Every occupied water cell is rechecked, including the interior of a large sprite. */
    private boolean surfaceSprite(List<AmbientQuad> out, AmbientQuad face, double height) {
        if (out.size() >= MAX_QUADS || (face.argb() >>> 24) == 0) return false;
        Vec3d[] corners = {face.a(), face.b(), face.c(), face.d()};
        double minX = Double.POSITIVE_INFINITY, minZ = minX, maxX = Double.NEGATIVE_INFINITY, maxZ = maxX;
        for (Vec3d corner : corners) {
            minX = Math.min(minX, corner.x()); minZ = Math.min(minZ, corner.z());
            maxX = Math.max(maxX, corner.x()); maxZ = Math.max(maxZ, corner.z());
        }
        for (int x = (int) Math.floor(minX); x <= (int) Math.floor(maxX); x++)
            for (int z = (int) Math.floor(minZ); z <= (int) Math.floor(maxZ); z++) {
                Double surface = waterHeight(x + .5, height, z + .5);
                if (surface == null || Math.abs(surface - height) > .035) return false;
            }
        out.add(face); return true;
    }

    private boolean openSprite(AmbientQuad face) {
        return openSprite(face, false);
    }

    private boolean openSprite(AmbientQuad face, boolean aboveWater) {
        double minX = Double.POSITIVE_INFINITY, minY = minX, minZ = minX;
        double maxX = Double.NEGATIVE_INFINITY, maxY = maxX, maxZ = maxX;
        for (Vec3d corner : new Vec3d[]{face.a(), face.b(), face.c(), face.d()}) {
            minX = Math.min(minX, corner.x()); minY = Math.min(minY, corner.y()); minZ = Math.min(minZ, corner.z());
            maxX = Math.max(maxX, corner.x()); maxY = Math.max(maxY, corner.y()); maxZ = Math.max(maxZ, corner.z());
        }
        for (int x = (int) Math.floor(minX); x <= (int) Math.floor(maxX); x++)
            for (int y = (int) Math.floor(minY); y <= (int) Math.floor(maxY); y++)
                for (int z = (int) Math.floor(minZ); z <= (int) Math.floor(maxZ); z++) {
                    BlockPos position = new BlockPos(x, y, z);
                    BlockState state = read(position);
                    if (state == null || !state.getCollisionShape(view, position).isEmpty()) return false;
                    var fluid = state.getFluidState();
                    if (!fluid.isEmpty() && !(aboveWater && state.is(Blocks.WATER) && fluid.isSource()
                            && minY >= y + fluid.getOwnHeight() + .005)) return false;
                }
        return true;
    }

    private void flatChecked(List<AmbientQuad> out, Vec3d center, Vec3d side, Vec3d forward, int color, boolean water, boolean emissive) {
        Vec3d a = center.add(side).add(forward), b = center.subtract(side).add(forward), c = center.subtract(side).subtract(forward), d = center.add(side).subtract(forward);
        if (!sameGround(a) || !sameGround(b) || !sameGround(c) || !sameGround(d)) return;
        quad(out, a, b, c, d, color, emissive, AmbientQuad.Material.BODY);
    }

    private boolean sameGround(Vec3d point) {
        Double height = groundHeight(point.x(), point.y(), point.z());
        return height != null && Math.abs(height - point.y()) < .035;
    }

    private void line(List<AmbientQuad> out, Vec3d a, Vec3d b, double width, int color, boolean emissive) {
        Vec3d side = cross(b.subtract(a), observation.camera().subtract(a)).normalized().multiply(width);
        if (side.lengthSquared() < 1e-12) side = new Vec3d(width, 0, 0);
        quad(out, a.add(side), b.add(side), b.subtract(side), a.subtract(side), color, emissive);
    }

    private void quad(List<AmbientQuad> out, Vec3d a, Vec3d b, Vec3d c, Vec3d d, int argb, boolean emissive) {
        quad(out, a, b, c, d, argb, emissive, AmbientQuad.Material.PLAIN);
    }

    private void quad(List<AmbientQuad> out, Vec3d a, Vec3d b, Vec3d c, Vec3d d, int argb,
                      boolean emissive, AmbientQuad.Material material) {
        // color() has already applied sampled sky/block lighting. Applying the renderer's
        // generic day multiplier again would turn lamp-lit moths and moonlit foam nearly black.
        if (out.size() < MAX_QUADS && (argb >>> 24) > 0) out.add(new AmbientQuad(a, b, c, d, argb, true).withMaterial(material));
    }

    private void surfaceQuad(List<AmbientQuad> out, Vec3d a, Vec3d b, Vec3d c, Vec3d d, int argb, boolean emissive) {
        if (out.size() < MAX_QUADS && (argb >>> 24) > 0) out.add(new AmbientQuad(a, b, c, d, argb, true, true, AmbientQuad.Material.WATER));
    }

    private int color(int rgb, double opacity, Vec3d at, boolean emissive) {
        double light = emissive ? 1 : lightAt(block(at));
        double distanceFade = Math.clamp((48 - at.distanceTo(observation.camera())) / 12, 0, 1);
        int alpha = (int) Math.clamp(opacity * distanceFade * 255, 0, 255);
        int red = (int) (((rgb >> 16) & 255) * light), green = (int) (((rgb >> 8) & 255) * light), blue = (int) ((rgb & 255) * light);
        return (alpha << 24) | (red << 16) | (green << 8) | blue;
    }

    private double lightAt(BlockPos pos) {
        if (loaded(pos.getX(), pos.getZ()) == null) return .15;
        int skylight = level.getBrightness(LightLayer.SKY, pos);
        int blocklight = level.getBrightness(LightLayer.BLOCK, pos);
        double day = night() ? .22 : .86 - observation.rain() * .28;
        return Math.clamp(.12 + Math.max(skylight / 15.0 * day, blocklight / 15.0 * .85), .12, 1);
    }

    private Double waterHeight(double x, double y, double z) {
        BlockPos position = BlockPos.containing(x, y - .04, z);
        BlockState state = read(position);
        if (state == null || !state.is(Blocks.WATER) || !state.getFluidState().isSource()) return null;
        BlockState above = read(position.above());
        if (above == null || !above.getFluidState().isEmpty() || !above.getCollisionShape(view, position.above()).isEmpty()) return null;
        return position.getY() + state.getFluidState().getOwnHeight() + .014;
    }

    private Double groundHeight(double x, double y, double z) {
        BlockPos position = BlockPos.containing(x, y - .04, z);
        BlockState state = read(position);
        if (state == null) return null;
        if (state.isAir()) {
            position = position.below(); state = read(position);
            if (state == null) return null;
        }
        if (!state.getFluidState().isEmpty() || state.is(BlockTags.LEAVES)) return null;
        // A single plane cannot faithfully follow fences, stairs, or uneven modded blocks.
        // Snow layers have a known flat visual top; all other supported ground is a full cube.
        if (!state.is(BlockTags.SNOW) && !state.isCollisionShapeFullBlock(view, position)) return null;
        var shape = state.getShape(view, position);
        if (shape.isEmpty()) return null;
        double height = position.getY() + shape.max(Direction.Axis.Y) + .008;
        BlockState above = read(BlockPos.containing(x, height + .01, z));
        if (above == null || (above != state && !above.getCollisionShape(view, BlockPos.containing(x, height + .01, z)).isEmpty())) return null;
        return height;
    }

    private boolean open(Vec3d point) {
        BlockPos position = block(point);
        BlockState state = read(position);
        return state != null && state.getFluidState().isEmpty() && state.getCollisionShape(view, position).isEmpty();
    }

    private boolean sky(BlockPos pos) {
        int top = top(pos.getX(), pos.getZ());
        return top != Integer.MIN_VALUE && pos.getY() > top;
    }

    private boolean rainingAt(BlockPos pos) {
        return observation.rain() > .15 && sky(pos) && level.precipitationAt(pos) == Biome.Precipitation.RAIN;
    }

    private int top(int x, int z) {
        if (reads >= readLimit) return Integer.MIN_VALUE;
        LevelChunk chunk = loaded(x, z);
        if (chunk == null) return Integer.MIN_VALUE;
        reads++;
        return chunk.getHeight(Heightmap.Types.MOTION_BLOCKING, x & 15, z & 15);
    }

    private LevelChunk loaded(int blockX, int blockZ) {
        // false is essential: absence remains absence; never synchronously create a chunk.
        return level.getChunkSource().getChunk(blockX >> 4, blockZ >> 4, ChunkStatus.FULL, false);
    }

    private BlockState read(BlockPos pos) {
        BlockState cached = blockCache.get(pos);
        if (cached != null) return cached;
        if (reads >= readLimit || level.isOutsideBuildHeight(pos)) return null;
        LevelChunk chunk = loaded(pos.getX(), pos.getZ());
        if (chunk == null) return null;
        reads++;
        BlockState state = chunk.getBlockState(pos);
        blockCache.put(pos.immutable(), state);
        return state;
    }

    /** Clipping and block shape neighbor reads use the same hard budget and loaded-only lookup. */
    private final class LoadedView implements BlockGetter {
        @Override public BlockEntity getBlockEntity(BlockPos pos) { return null; }
        @Override public BlockState getBlockState(BlockPos pos) { BlockState state = read(pos); return state == null ? Blocks.BARRIER.defaultBlockState() : state; }
        @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
        @Override public int getHeight() { return level.getHeight(); }
        @Override public int getMinY() { return level.getMinY(); }
    }

    private boolean night() { double day = observation.dayFraction() - Math.floor(observation.dayFraction()); return day > .54 && day < .96; }
    private boolean puddleNear(Vec3d at) { return marks.stream().anyMatch(mark -> mark.kind == MarkKind.PUDDLE && mark.position.distanceTo(at) < .9); }
    private void addMark(Mark mark) {
        if (mark.kind == MarkKind.PUDDLE || mark.kind == MarkKind.FOOTPRINT) {
            mark.support = BlockPos.containing(mark.position.x(), mark.position.y() - .02, mark.position.z());
            mark.supportState = read(mark.support);
            if (mark.supportState == null) return;
        }
        // Long-lived wet patches must leave room for responsive footsteps and water movement.
        if (mark.kind == MarkKind.PUDDLE && marks.stream().filter(existing -> existing.kind == MarkKind.PUDDLE).count() >= markLimit / 3) return;
        if (marks.size() >= markLimit) {
            if (mark.kind == MarkKind.PUDDLE) return;
            int replace = -1;
            for (int i = 0; i < marks.size(); i++) {
                if (marks.get(i).kind == mark.kind || marks.get(i).kind == MarkKind.POP) { replace = i; break; }
            }
            if (replace < 0) return;
            marks.remove(replace);
        }
        marks.add(mark);
    }
    private static BlockPos block(Vec3d point) { return BlockPos.containing(point.x(), point.y(), point.z()); }
    private static Vec3d center(BlockPos pos) { return new Vec3d(pos.getX() + .5, pos.getY() + .5, pos.getZ() + .5); }
    private static Vec3d from(Vec3 pos) { return new Vec3d(pos.x, pos.y, pos.z); }
    private static Vec3 to(Vec3d pos) { return new Vec3(pos.x(), pos.y(), pos.z()); }

    /** Repeatable previews still require real nearby surfaces and honor toggles/caps. */
    public void preview(String type, Minecraft mc, Observation obs, SceneSettings base, ExpandedSettings settings) {
        if (mc.level == null || mc.player == null || obs == null) return;
        if (level != mc.level) clear();
        setup(mc, obs, base, settings, wind);
        Vec3d ahead = from(mc.player.position()).add(-Math.sin(Math.toRadians(mc.player.getYRot())) * 3, .4, Math.cos(Math.toRadians(mc.player.getYRot())) * 3);
        switch (type) {
            case "bioluminescence", "glowfish" -> {
                if (settings.bioluminescence()) swarm.preview(mc, obs, base);
                readLimit = Math.max(0, readLimit - swarm.lastBlockReads());
            }
            case "butterflies", "moths" -> {
                if (settings.butterflies()) for (int i = 0; i < 3; i++)
                    spawnFlutter(ahead.add((i - 1) * .55, .6 + i * .2, 0), type.equals("moths"));
            }
            case "gusts" -> { if (settings.weather() && gusts.size() < 2) gusts.add(new Gust(ahead, new Vec3d(1, 0, .2).normalized(), 0)); }
            case "footprints" -> { if (settings.footprints()) footprint(mc.player); }
            case "water", "waves", "puddles", "environment" -> {
                for (int i = 0; i < 8 && reads < readLimit / 2; i++) scanLoadedArea();
                for (Site site : sites.values()) site.next = 0;
                spawnAtSites();
            }
            case "fireflies" -> {
                if (settings.fireflies()) for (int i = 0; i < 8; i++) {
                    double angle = i * 2.399963229728653;
                    spawnGlow(ahead.add(Math.cos(angle) * 1.6, .35 + (i % 3) * .3, Math.sin(angle) * 1.6));
                }
            }
            case "bubbles" -> { if (settings.bubblePop() && mc.player.isUnderWater() && bubbles.size() < 8 + base.performance().ordinal() * 4) bubbles.add(new Bubble(from(mc.player.position()).add(0, .7, 0))); }
            case "ripples", "pops" -> {
                boolean pop = type.equals("pops");
                if (pop ? settings.bubblePop() : settings.waterRipples() && !externalWakes) for (int i = -1; i <= 1; i++) {
                    Vec3d point = ahead.add(i * 1.1, 0, 0);
                    Double surface = waterHeight(point.x(), point.y(), point.z());
                    if (surface == null) surface = waterHeight(point.x(), point.y() - 1, point.z());
                    if (surface != null) addMark(new Mark(pop ? MarkKind.POP : MarkKind.RIPPLE,
                            new Vec3d(point.x(), surface, point.z()), 0, pop ? .22 : .7, 0xC2DDE1, pop ? 18 : 28));
                }
            }
            case "leaves" -> {
                if (settings.fallingLeaves()) {
                    // This development preview searches the real canopy in front of the player;
                    // it does not manufacture leaves at arbitrary air coordinates.
                    for (int y = 0; y < 8 && reads < readLimit / 2; y++)
                        for (int x = -2; x <= 2 && reads < readLimit / 2; x++)
                            for (int z = -2; z <= 2 && reads < readLimit / 2; z++) {
                                BlockPos sourcePos = block(ahead).offset(x, y, z);
                                BlockState source = read(sourcePos);
                                if (source == null || !source.is(BlockTags.LEAVES)) continue;
                                Vec3d point = center(sourcePos).add(0, -.7, 0);
                                if (open(point)) spawnLeaf(point, source, level.getClientLeafTintColor(sourcePos));
                            }
                    for (int i = 0; i < 8 && reads < readLimit / 2; i++) scanLoadedArea();
                    for (Site site : sites.values()) if (site.kind == SiteKind.LEAVES) {
                        BlockState source = read(site.position);
                        Vec3d point = center(site.position).add(0, -.7, 0);
                        if (source != null && source.is(BlockTags.LEAVES) && open(point))
                            spawnLeaf(point, source, level.getClientLeafTintColor(site.position));
                    }
                }
            }
            default -> { }
        }
        extract();
    }
}
