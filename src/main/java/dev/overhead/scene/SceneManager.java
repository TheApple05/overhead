package dev.overhead.scene;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Random;

import static dev.overhead.scene.SceneSnapshot.*;

/** Client-independent 20 Hz scenery simulation. Rendering must never advance this clock. */
public final class SceneManager {
    public static final double TICK_SECONDS = .05;
    private static final double TAU = Math.PI * 2;
    private static final double TRAIL_LIFETIME = 180;
    private final Random random;
    // Modern sky traffic never consumes the original scenery RNG or its ID sequence.
    private final Random satelliteRandom;
    private final List<SatellitePass> satellitePasses = new ArrayList<>(3);
    private long nextSatelliteId = Long.MIN_VALUE;
    private double satellitesDue = 10, satelliteTrainsDue = 24;
    private boolean satellitesEnabled, satelliteTrainsEnabled;
    private final List<Group> groups = new ArrayList<>();
    private final List<Pass> passes = new ArrayList<>();
    private final List<Streak> streaks = new ArrayList<>();
    private final List<Arc> arcs = new ArrayList<>();
    private final List<Curtain> curtains = new ArrayList<>();
    private final EnumMap<BiomeKind, Double> weights = new EnumMap<>(BiomeKind.class);
    private final EnumMap<BiomeKind, Double> transitionStart = new EnumMap<>(BiomeKind.class);
    private BiomeKind targetBiome;
    private int blendTicks;
    private long nextId;
    private double time;
    private double birdsDue = 2, contrailsDue = 14, rareDue = 12, soundDue = 8;
    private double showerRemaining, showerDue;
    private boolean frozen, rainbowsEnabled = true, showersEnabled = true, aurorasEnabled = true;
    private boolean previouslyEligible, previousDaylight;
    private int ineligibleTicks = 60;
    private float previousRain;
    private Observation showerAnchor;
    private Vec3d previousCamera;
    private Vec3d wind = new Vec3d(.45, 0, .18);
    private SceneSnapshot snapshot = SceneSnapshot.empty(0);

    public SceneManager(long seed) {
        random = new Random(seed);
        satelliteRandom = new Random(seed ^ 0x536174656c6c6974L);
        for (BiomeKind biome : BiomeKind.values()) weights.put(biome, 0.0);
    }

    public SceneSnapshot snapshot() { return snapshot; }
    public boolean isFrozen() { return frozen; }
    public void setFrozen(boolean frozen) { this.frozen = frozen; }
    public Vec3d sharedWind() { return wind; }
    /** Legacy SceneManager callers retain their original sky until explicitly enabled. */
    public void setSatellites(boolean satellites, boolean trains) {
        if (satellitesEnabled == satellites && satelliteTrainsEnabled == trains) return;
        satellitesEnabled = satellites; satelliteTrainsEnabled = trains;
        satellitePasses.removeIf(pass -> pass.train ? !trains : !satellites);
        if (!satellites) satellitesDue = 10;
        if (!trains) satelliteTrainsDue = 24;
    }
    public void setAtmosphere(boolean rainbows, boolean meteorShowers) {
        setAtmosphere(rainbows, meteorShowers, aurorasEnabled);
    }
    public void setAtmosphere(boolean rainbows, boolean meteorShowers, boolean auroras) {
        rainbowsEnabled = rainbows; showersEnabled = meteorShowers;
        aurorasEnabled = auroras;
        if (!rainbows) arcs.clear();
        if (!meteorShowers) showerRemaining = 0;
        if (!auroras) curtains.clear();
    }

    /** Call on disconnect or dimension change. Clock and random generator intentionally remain monotonic. */
    public void clear() {
        groups.clear(); passes.clear(); streaks.clear(); arcs.clear(); curtains.clear();
        satellitePasses.clear(); satellitesDue = 10; satelliteTrainsDue = 24;
        showerRemaining = 0; showerDue = 0; showerAnchor = null;
        previousCamera = null; targetBiome = null; previousRain = 0;
        birdsDue = 2; contrailsDue = 14; rareDue = 12; soundDue = 8;
        previouslyEligible = false; previousDaylight = false;
        ineligibleTicks = 60;
        snapshot = SceneSnapshot.empty(time);
    }

    public void tick(Observation observation, SceneSettings requested) {
        if (!valid(observation) || !observation.overworld()) { clear(); return; }
        if (previousCamera != null && previousCamera.distanceTo(observation.camera()) > 256) clear();
        previousCamera = observation.camera();
        SceneSettings settings = requested.sanitized();
        if (frozen) { enforceSettings(settings); extract(observation, settings, List.of()); return; }
        time += TICK_SECONDS;
        blendBiome(observation.biome() == null ? BiomeKind.OTHER : observation.biome());
        double weather = Math.clamp(observation.rain(), 0, 1);
        wind = new Vec3d(Math.cos(time / 180) * (.45 + weather * .65), 0,
                Math.sin(time / 180) * .25 + .18 + weather * .2);
        enforceSettings(settings);
        List<SoundCue> sounds = new ArrayList<>();
        updateBirds(observation, settings, sounds);
        updatePasses(settings);
        updateMeteors();
        for (Arc arc : arcs) arc.age += TICK_SECONDS;
        arcs.removeIf(arc -> arc.age >= 90);
        for (Curtain curtain : curtains) curtain.age += TICK_SECONDS;
        curtains.removeIf(curtain -> curtain.age >= 120);
        if (rainbowsEnabled && settings.activity() > 0 && settings.rareFrequency() > 0
                && previousRain >= .15 && observation.rain() < .15 && canSpawn(observation)
                && daylight(observation) && arcs.isEmpty()) spawnRainbow(observation);
        previousRain = observation.rain();
        schedule(observation, settings);
        updateSatellites(observation, settings);
        extract(observation, settings, sounds);
    }

    /** Deterministic development preview; honors toggles, rare-event exclusion, and all allocation caps. */
    public void preview(PreviewType type, Observation observation, SceneSettings requested) {
        if (!valid(observation) || !observation.overworld()) return;
        SceneSettings settings = requested.sanitized();
        enforceSettings(settings);
        switch (type) {
            case FLOCK -> spawnGroup(BirdType.SMALL, observation, settings);
            case GULLS -> spawnGroup(BirdType.GULL, observation, settings);
            case RAPTOR -> spawnGroup(BirdType.RAPTOR, observation, settings);
            case MIGRATION -> { if (!rareActive()) spawnGroup(BirdType.MIGRATING, observation, settings); }
            case CONTRAIL -> { if (!rareActive()) spawnPass(observation, settings); }
            case METEOR -> { if (settings.meteors() && !rareActive()) spawnMeteor(observation); }
            case METEOR_SHOWER -> {
                if (settings.meteors() && showersEnabled && !rareActive()) startShower(observation);
            }
            case RAINBOW -> { if (rainbowsEnabled && arcs.isEmpty()) spawnRainbow(observation); }
            case AURORA -> { if (aurorasEnabled && curtains.isEmpty()) spawnAurora(observation); }
        }
        previousCamera = observation.camera();
        extract(observation, settings, List.of());
    }

    private static boolean valid(Observation observation) {
        return observation != null && observation.camera() != null && observation.camera().isFinite()
                && Double.isFinite(observation.terrainHeight()) && Double.isFinite(observation.renderDistance())
                && Double.isFinite(observation.dayFraction()) && Float.isFinite(observation.rain())
                && Float.isFinite(observation.thunder());
    }

    private void blendBiome(BiomeKind biome) {
        if (targetBiome == null) {
            for (BiomeKind kind : BiomeKind.values()) weights.put(kind, kind == biome ? 1.0 : 0.0);
            targetBiome = biome; blendTicks = 600;
        } else if (targetBiome != biome) {
            transitionStart.clear(); transitionStart.putAll(weights);
            targetBiome = biome; blendTicks = 0;
        }
        if (blendTicks < 600) {
            double fraction = ++blendTicks / 600.0;
            for (BiomeKind kind : BiomeKind.values()) {
                double start = transitionStart.get(kind);
                weights.put(kind, start + ((kind == targetBiome ? 1 : 0) - start) * fraction);
            }
        }
    }

    double biomeWeight(BiomeKind biome) { return weights.get(biome); }

    private void enforceSettings(SceneSettings settings) {
        if (settings.activity() <= 0 || settings.rareFrequency() <= 0) satellitePasses.clear();
        if (!settings.birds()) groups.clear();
        if (!settings.contrails()) passes.clear();
        if (!settings.meteors()) { streaks.clear(); showerRemaining = 0; }
        while (groups.size() > settings.performance().maxGroups() || birdCount() > settings.performance().maxBirds()) {
            groups.removeFirst();
        }
        while (passes.size() > settings.performance().maxTrails()) passes.removeFirst();
        for (Pass pass : passes) {
            while (pass.segments.size() > settings.performance().maxSegments()) pass.segments.removeFirst();
        }
    }

    private void schedule(Observation observation, SceneSettings settings) {
        boolean eligible = canSpawn(observation) && settings.activity() > 0;
        boolean daytime = daylight(observation);
        if (!eligible) {
            // Tree canopies and eaves briefly interrupt open sky. Pause their countdowns
            // instead of repeatedly restarting arrivals or spending an event under a roof.
            ineligibleTicks = Math.min(60, ineligibleTicks + 1);
            previouslyEligible = false;
            showerRemaining = 0;
            return;
        }
        if (!previouslyEligible && ineligibleTicks >= 60) {
            // Entering a world or emerging from cover should reveal a living sky promptly.
            // These are fresh staggered delays, never a backlog of missed cave/storm events.
            birdsDue = 1.5 + random.nextDouble() * 1.5;
            contrailsDue = 12 + random.nextDouble() * 6;
            rareDue = daytime ? 30 + random.nextDouble() * 20 : 8 + random.nextDouble() * 8;
        } else if (daytime != previousDaylight) {
            if (daytime) birdsDue = Math.min(birdsDue, 1.5 + random.nextDouble() * 1.5);
            else rareDue = Math.min(rareDue, 8 + random.nextDouble() * 8);
        }
        ineligibleTicks = 0;
        previouslyEligible = true;
        previousDaylight = daytime;
        birdsDue -= TICK_SECONDS; contrailsDue -= TICK_SECONDS; rareDue -= TICK_SECONDS;
        if (birdsDue <= 0) {
            birdsDue = interval(6, 12, settings.activity() * settings.birdDensity());
            if (eligible && settings.birds() && settings.birdDensity() > 0 && daytime) {
                boolean migrationSoon = settings.rareFrequency() > 0 && observation.rain() < .1
                        && !rareActive() && rareDue <= 8;
                if (migrationSoon) {
                    // Leave the next naturally vacated group slot for the V formation.
                    // Otherwise regular flocks can refill every slot and starve migration forever.
                    birdsDue = 2 + random.nextDouble() * 2;
                } else {
                    double choice = random.nextDouble();
                    double coast = .08 + .62 * weights.get(BiomeKind.COAST);
                    double mountain = .04 + .36 * weights.get(BiomeKind.MOUNTAIN);
                    spawnGroup(choice < coast ? BirdType.GULL : choice < coast + mountain ? BirdType.RAPTOR : BirdType.SMALL,
                            observation, settings);
                    // Morning flock activity is concentrated, but retains a randomized quiet interval.
                    if (day(observation) < .16) birdsDue *= .7;
                }
            }
        }
        if (contrailsDue <= 0) {
            contrailsDue = interval(44, 78, settings.activity() * settings.contrailFrequency());
            if (eligible && daytime && observation.rain() < .1) {
                if (!rareActive()) spawnPass(observation, settings);
                else contrailsDue = 8 + random.nextDouble() * 6;
            }
        }
        if (rareDue <= 0) {
            rareDue = interval(daytime ? 45 : 24, daytime ? 85 : 46,
                    settings.activity() * settings.rareFrequency());
            if (eligible && settings.rareFrequency() > 0 && !rareActive() && observation.rain() < .1) {
                if (!daytime && aurorasEnabled && weights.get(BiomeKind.COLD) > .55
                        && curtains.isEmpty() && random.nextDouble() < .65) spawnAurora(observation);
                else if (!daytime && settings.meteors()) {
                    if (showersEnabled && random.nextDouble() < .28) startShower(observation);
                    else spawnMeteor(observation);
                } else if (daytime) {
                    int before = groups.size();
                    spawnGroup(BirdType.MIGRATING, observation, settings);
                    if (groups.size() == before && settings.birds() && settings.birdDensity() > 0)
                        rareDue = 4 + random.nextDouble() * 4;
                }
            } else if (eligible && settings.rareFrequency() > 0 && rareActive()) {
                // A busy special-event slot postpones a fresh randomized attempt, not an
                // entire multi-minute cycle and not an immediate overdue burst.
                rareDue = 12 + random.nextDouble() * 8;
            }
        }
        if (showerRemaining > 0) {
            showerRemaining -= TICK_SECONDS;
            showerDue -= TICK_SECONDS;
            if (!eligible || daylight(observation) || observation.rain() >= .1) showerRemaining = 0;
            else if (showerDue <= 0) {
                if (streaks.size() < 6) spawnMeteor(showerAnchor);
                showerDue = .28 + random.nextDouble() * .6;
            }
        }
    }

    private double interval(double minimum, double maximum, double rate) {
        // Disabled event types still consume eligible cooldowns. Covered countdowns pause and
        // sustained ineligibility receives fresh arrival delays, so no missed events accumulate.
        return (minimum + random.nextDouble() * (maximum - minimum)) / Math.max(.2, rate);
    }
    private static double day(Observation o) { return o.dayFraction() - Math.floor(o.dayFraction()); }
    private static boolean daylight(Observation o) { return day(o) < .5; }
    private static double daylightVisibility(Observation o) { return smoothstep(-.12, .15, Math.sin(day(o) * TAU)); }
    private static double nightVisibility(Observation o) { return 1 - smoothstep(-.18, .03, Math.sin(day(o) * TAU)); }
    private static double smoothstep(double low, double high, double value) {
        double fraction = Math.clamp((value - low) / (high - low), 0, 1);
        return fraction * fraction * (3 - 2 * fraction);
    }
    private static boolean canSpawn(Observation o) { return o.openSky() && o.thunder() < .1 && o.renderDistance() >= 64; }
    private int birdCount() { return groups.stream().mapToInt(group -> group.count).sum(); }
    private boolean rareActive() {
        return showerRemaining > 0 || !streaks.isEmpty() || passes.stream().anyMatch(pass -> pass.age < pass.duration)
                || groups.stream().anyMatch(group -> group.type == BirdType.MIGRATING);
    }

    private void spawnGroup(BirdType type, Observation observation, SceneSettings settings) {
        if (!settings.birds() || settings.birdDensity() <= 0 || groups.size() >= settings.performance().maxGroups()) return;
        int wanted = switch (type) { case RAPTOR -> 1; case GULL -> 3 + random.nextInt(4); case SMALL -> 5 + random.nextInt(6); case MIGRATING -> 10 + random.nextInt(6); };
        int count = Math.min(wanted, settings.performance().maxBirds() - birdCount());
        if (count < 1) return;
        double altitude = Math.max(26, observation.terrainHeight() - observation.camera().y() + 30)
                + (type == BirdType.MIGRATING ? 25 : 0);
        double margin = type == BirdType.RAPTOR ? 18 : type == BirdType.MIGRATING ? 28 : 12;
        double maximumRange = horizontalRange(observation, altitude, .9) - margin;
        double minimumRange = Math.sqrt(Math.max(0, 48 * 48 - altitude * altitude)) + margin;
        if (maximumRange < minimumRange) return;
        double angle = random.nextDouble() * TAU;
        double range = Math.clamp(Math.min(type == BirdType.MIGRATING ? 125 : 90,
                observation.renderDistance() * .48), minimumRange, maximumRange);
        Vec3d origin = observation.camera().add(Math.cos(angle) * range,
                altitude, Math.sin(angle) * range);
        double heading = angle + Math.PI + (random.nextDouble() - .5) * 1.4;
        Group group = new Group(nextId++, type, count, origin, heading,
                type == BirdType.MIGRATING ? 5.8 : 2.6 + random.nextDouble() * 1.8,
                48 + random.nextDouble() * 24, random.nextDouble() * TAU);
        for (int i = 0; i < count; i++) group.previous[i] = group.positions[i] = birdPosition(group, i, 0);
        groups.add(group);
    }

    private Vec3d birdPosition(Group group, int member, double age) {
        double phase = group.phase + member * 2.399963;
        double forward, lateral, altitude;
        if (group.type == BirdType.RAPTOR) {
            double circle = phase + age * .13;
            return group.origin.add(Math.cos(circle) * 17, Math.sin(age * .19) * 2, Math.sin(circle) * 17);
        }
        if (group.type == BirdType.MIGRATING) {
            int rank = (member + 1) / 2;
            forward = age * group.speed - rank * 2.6;
            lateral = (member % 2 == 0 ? 1 : -1) * rank * 3.2;
            altitude = Math.sin(age * .45 + phase) * .25;
        } else {
            forward = age * group.speed - (member / 3) * 3.1 + Math.sin(age * .27 + phase) * 1.4;
            lateral = Math.sin(phase) * (group.type == BirdType.GULL ? 7 : 5) + Math.sin(age * .22 + phase) * 1.3;
            altitude = Math.sin(phase * 1.7) * 2.2 + Math.sin(age * .8 + phase) * .45;
        }
        return group.origin.add(Math.cos(group.heading) * forward - Math.sin(group.heading) * lateral,
                altitude, Math.sin(group.heading) * forward + Math.cos(group.heading) * lateral);
    }

    private void updateBirds(Observation observation, SceneSettings settings, List<SoundCue> sounds) {
        soundDue -= TICK_SECONDS;
        for (Group group : groups) {
            group.age += TICK_SECONDS;
            for (int i = 0; i < group.count; i++) {
                group.previous[i] = group.positions[i];
                group.positions[i] = birdPosition(group, i, group.age);
            }
            if (soundDue <= 0 && settings.soundVolume() > 0 && group.age > 4 && group.type != BirdType.MIGRATING
                    && observation.openSky() && observation.rain() < .5) {
                double distance = group.positions[0].distanceTo(observation.camera());
                if (distance < 90) {
                    sounds.add(new SoundCue(group.type, group.positions[0], (float) (settings.soundVolume() * (1 - distance / 110))));
                    soundDue = 28 + random.nextDouble() * 30;
                }
            }
        }
        groups.removeIf(group -> group.age >= group.duration);
    }

    private void spawnPass(Observation observation, SceneSettings settings) {
        if (!settings.contrails() || settings.contrailFrequency() <= 0 || passes.size() >= settings.performance().maxTrails()) return;
        double altitude = Math.max(65, observation.terrainHeight() - observation.camera().y() + 90);
        double maximumRange = horizontalRange(observation, altitude, .85);
        if (maximumRange < 40) return;
        double heading = random.nextDouble() * TAU;
        double radius = Math.min(maximumRange, Math.min(180, observation.renderDistance() * .7));
        Vec3d start = observation.camera().add(-Math.cos(heading) * radius,
                altitude, -Math.sin(heading) * radius);
        Pass pass = new Pass(nextId++, start, heading, 5 + random.nextDouble() * 2, 48);
        pass.segments.add(new TrailPoint(start));
        passes.add(pass);
    }

    private void updatePasses(SceneSettings settings) {
        for (Pass pass : passes) {
            pass.previous = pass.position;
            pass.age += TICK_SECONDS;
            for (TrailPoint segment : pass.segments) {
                segment.previous = segment.position;
                segment.position = segment.position.add(wind.multiply(TICK_SECONDS));
                segment.age += TICK_SECONDS;
            }
            pass.segments.removeIf(segment -> segment.age >= TRAIL_LIFETIME);
            if (pass.age < pass.duration) {
                pass.position = pass.start.add(Math.cos(pass.heading) * pass.age * pass.speed, 0,
                        Math.sin(pass.heading) * pass.age * pass.speed);
                pass.emitDue -= TICK_SECONDS;
                if (pass.emitDue <= 0) {
                    pass.segments.add(new TrailPoint(pass.position));
                    // Keep the complete pass within the segment budget instead of chopping a still-visible oldest tip.
                    pass.emitDue = Math.max(.75, pass.duration / (settings.performance().maxSegments() - 1));
                    if (pass.segments.size() > settings.performance().maxSegments()) pass.segments.removeFirst();
                }
            }
        }
        passes.removeIf(pass -> pass.age >= pass.duration && pass.segments.isEmpty());
    }

    private void spawnMeteor(Observation observation) {
        if (streaks.size() >= 6 || observation.renderDistance() < 128) return;
        double azimuth = random.nextDouble() * TAU;
        double range = Math.max(80, Math.min(210, observation.renderDistance() * .7));
        Vec3d start = observation.camera().add(Math.cos(azimuth) * range, range * .65, Math.sin(azimuth) * range);
        Vec3d velocity = new Vec3d(45 + random.nextDouble() * 30, -20 - random.nextDouble() * 20, -12);
        streaks.add(new Streak(nextId++, start, velocity, .8 + random.nextDouble() * .6));
    }
    private void startShower(Observation observation) {
        if (observation.renderDistance() < 128) return;
        showerAnchor = observation; showerRemaining = 18; showerDue = .4; spawnMeteor(observation);
    }
    private void updateMeteors() {
        for (Streak streak : streaks) {
            streak.previous = streak.position;
            streak.age += TICK_SECONDS;
            streak.position = streak.start.add(streak.velocity.multiply(streak.age));
        }
        streaks.removeIf(streak -> streak.age >= streak.duration);
    }

    private static double satelliteVisibility(Observation observation) {
        return 1 - smoothstep(-.08, .18, Math.sin(day(observation) * TAU));
    }

    private static boolean satelliteSky(Observation observation) {
        return observation.openSky() && observation.rain() < .05 && observation.thunder() < .05
                && observation.renderDistance() >= 96 && satelliteVisibility(observation) > .02;
    }

    private void updateSatellites(Observation observation, SceneSettings settings) {
        if (!satellitesEnabled && !satelliteTrainsEnabled && satellitePasses.isEmpty()) return;
        for (SatellitePass pass : satellitePasses) {
            pass.previous = pass.position;
            pass.age += TICK_SECONDS;
            pass.position = pass.start.add(pass.velocity.multiply(pass.age));
            pass.alpha = (float) (smoothstep(0, 4, pass.age)
                    * (1 - smoothstep(pass.duration - 7, pass.duration, pass.age))
                    * satelliteVisibility(observation) * .86);
        }
        satellitePasses.removeIf(pass -> pass.age >= pass.duration);
        // Ineligible time does not spend cooldowns or accumulate missed arrivals.
        if (!satelliteSky(observation) || settings.activity() <= 0 || settings.rareFrequency() <= 0) return;
        double rate = settings.activity() * settings.rareFrequency();
        if (satellitesEnabled) {
            satellitesDue -= TICK_SECONDS * rate;
            if (satellitesDue <= 0) {
                if (satellitePasses.stream().filter(pass -> !pass.train).count() < 2) spawnSatellite(observation, false);
                satellitesDue = 28 + satelliteRandom.nextDouble() * 27;
            }
        }
        if (satelliteTrainsEnabled) {
            satelliteTrainsDue -= TICK_SECONDS * rate;
            if (satelliteTrainsDue <= 0) {
                if (satellitePasses.stream().noneMatch(pass -> pass.train)) spawnSatellite(observation, true);
                satelliteTrainsDue = 70 + satelliteRandom.nextDouble() * 45;
            }
        }
    }

    private void spawnSatellite(Observation observation, boolean train) {
        int count = train ? 8 + satelliteRandom.nextInt(5) : 1;
        double spacing = train ? 1.8 + satelliteRandom.nextDouble() * .4 : 0;
        double halfLength = (count - 1) * spacing * .5;
        double altitude = Math.max(48, observation.terrainHeight() - observation.camera().y() + 36);
        // Select an actual local route at birth. Existing/far points are never pulled toward a camera.
        double routeRadius = Math.min(180, observation.renderDistance() * .75);
        if (altitude >= routeRadius) return;
        double horizontal = Math.sqrt(routeRadius * routeRadius - altitude * altitude);
        double halfTravel = Math.min(44, horizontal * .5) - halfLength;
        if (halfTravel < 10) return;
        double heading = satelliteRandom.nextDouble() * TAU;
        Vec3d direction = new Vec3d(Math.cos(heading), 0, Math.sin(heading));
        Vec3d center = observation.camera().add(-direction.z() * horizontal * .28,
                altitude, direction.x() * horizontal * .28);
        double duration = (train ? 60 : 48) + satelliteRandom.nextDouble() * 18;
        satellitePasses.add(new SatellitePass(nextSatelliteId++, train, count, spacing, direction,
                center.subtract(direction.multiply(halfTravel)), direction.multiply(2 * halfTravel / duration), duration));
    }
    private void spawnRainbow(Observation observation) {
        double angle = day(observation) * TAU;
        // The sun crosses east to west. The bow stays opposite its horizontal direction.
        double direction = Math.cos(angle) >= 0 ? Math.PI : 0;
        double radius = Math.min(110, Math.max(42, observation.renderDistance() * .36));
        Vec3d center = observation.camera().add(Math.cos(direction) * radius * 1.5,
                observation.terrainHeight() - observation.camera().y() + 3, Math.sin(direction) * radius * 1.5);
        if (center.distanceTo(observation.camera()) < observation.renderDistance() * .9) arcs.add(new Arc(center, radius, direction));
    }
    private void spawnAurora(Observation observation) {
        double direction = random.nextDouble() * TAU;
        double radius = Math.min(170, Math.max(65, observation.renderDistance() * .55));
        Vec3d center = observation.camera().add(Math.cos(direction) * radius * .8,
                Math.max(90, observation.terrainHeight() - observation.camera().y() + 110), Math.sin(direction) * radius * .8);
        if (center.distanceTo(observation.camera()) < observation.renderDistance() * .9)
            curtains.add(new Curtain(center, radius, direction, random.nextDouble() * TAU));
    }

    private void extract(Observation observation, SceneSettings settings, List<SoundCue> sounds) {
        List<Bird> birds = new ArrayList<>();
        List<Trail> trails = new ArrayList<>();
        List<Aircraft> aircraft = new ArrayList<>();
        List<Meteor> meteors = new ArrayList<>();
        List<Rainbow> rainbows = new ArrayList<>();
        List<Aurora> auroras = new ArrayList<>();
        List<Satellite> satellites = List.of();
        float visibility = (float) ((1 - Math.clamp(observation.rain(), 0, 1) * .7) * (1 - Math.clamp(observation.thunder(), 0, 1) * .8));
        double daylight = daylightVisibility(observation);
        double night = nightVisibility(observation);
        double clearSky = Math.pow(1 - Math.clamp(observation.rain(), 0, 1), 2)
                * Math.pow(1 - Math.clamp(observation.thunder(), 0, 1), 2);
        for (Group group : groups) for (int i = 0; i < group.count; i++) {
            Vec3d direction = group.positions[i].subtract(group.previous[i]);
            double phase = group.phase + i * 2.399963;
            double frequency = group.type == BirdType.SMALL ? 8.5 : group.type == BirdType.MIGRATING ? 3.5 : 2.4;
            boolean gliding = group.type == BirdType.RAPTOR || Math.sin(group.age * .42 + phase) > .5;
            float wing = (float) (gliding ? .08 + Math.sin(group.age + phase) * .035 : Math.sin(group.age * frequency + phase) * .65);
            float scale = switch (group.type) { case SMALL -> .72f; case GULL -> 1.25f; case RAPTOR -> 1.8f; case MIGRATING -> 1.35f; };
            birds.add(new Bird(group.id * 64 + i, group.type, frozen ? group.positions[i] : group.previous[i], group.positions[i],
                    (float) (direction.lengthSquared() > 0 ? Math.atan2(direction.z(), direction.x()) : group.heading),
                    (float) Math.atan2(direction.y(), Math.sqrt(direction.x() * direction.x() + direction.z() * direction.z()) + .0001),
                    (float) (group.type == BirdType.RAPTOR ? .2 : Math.sin(group.age * .3 + phase) * .075), wing, scale,
                    (float) (fade(group.age, group.duration, 3, 7) * distanceFade(group.positions[i], observation) * visibility * daylight)));
        }
        double daylightPhase = day(observation);
        float warmth = (float) (Math.max(0, 1 - Math.min(Math.min(daylightPhase, 1 - daylightPhase), Math.abs(daylightPhase - .5)) / .09) * daylight);
        for (Pass pass : passes) {
            List<Segment> segments = new ArrayList<>();
            for (TrailPoint point : pass.segments) {
                double remaining = 1 - point.age / TRAIL_LIFETIME;
                double breakup = 1 - .45 * (1 - remaining) * (.5 + .5 * Math.sin(point.age * .19 + point.position.x() * .07));
                segments.add(new Segment(frozen ? point.position : point.previous, point.position, (float) (.32 + point.age * .022),
                        (float) (.6 * remaining * remaining * breakup * distanceFade(point.position, observation) * visibility * (.06 + .94 * daylight)), warmth));
            }
            if (!segments.isEmpty()) trails.add(new Trail(pass.id, segments));
            if (settings.aircraft() && pass.age < pass.duration) aircraft.add(new Aircraft(pass.id, frozen ? pass.position : pass.previous, pass.position,
                    (float) pass.heading, (float) (fade(pass.age, pass.duration, 3, 5) * distanceFade(pass.position, observation) * visibility * daylight)));
        }
        for (Streak streak : streaks) {
            Vec3d tail = streak.position.subtract(streak.velocity.multiply(Math.min(streak.age, .36)));
            meteors.add(new Meteor(streak.id, frozen ? streak.position : streak.previous, streak.position, tail,
                    (float) (fade(streak.age, streak.duration, .08, .4) * clearSky * night * distanceFade(streak.position, observation))));
        }
        for (Arc arc : arcs) rainbows.add(new Rainbow(arc.center, (float) arc.radius, (float) arc.direction,
                (float) (fade(arc.age, 90, 5, 20) * .48 * clearSky * daylight * distanceFade(arc.center, observation))));
        for (Curtain curtain : curtains) auroras.add(new Aurora(curtain.center, (float) curtain.radius, (float) curtain.direction,
                (float) (fade(curtain.age, 120, 7, 25) * .6 * clearSky * night * distanceFade(curtain.center, observation)),
                (float) (curtain.phase + curtain.age * .12)));
        if (!satellitePasses.isEmpty() && satelliteSky(observation) && settings.activity() > 0 && settings.rareFrequency() > 0) {
            satellites = new ArrayList<>(satellitePasses.size());
            for (SatellitePass pass : satellitePasses) {
                List<SatelliteLight> lights = new ArrayList<>(pass.count);
                for (int member = 0; member < pass.count; member++) {
                    Vec3d offset = pass.direction.multiply((member - (pass.count - 1) * .5) * pass.spacing);
                    Vec3d position = pass.position.add(offset);
                    lights.add(new SatelliteLight(frozen ? position : pass.previous.add(offset), position, pass.alpha));
                }
                satellites.add(new Satellite(pass.id, pass.train, lights));
            }
        }
        snapshot = new SceneSnapshot(time, birds, trails, aircraft, meteors, sounds, rainbows, auroras, satellites);
    }

    private static double fade(double age, double duration, double arrival, double departure) {
        return Math.clamp(Math.min(age / arrival, (duration - age) / departure), 0, 1);
    }
    private static double distanceFade(Vec3d position, Observation observation) {
        double maximum = Math.max(32, observation.renderDistance());
        return Math.clamp((maximum - position.distanceTo(observation.camera())) / (maximum * .24), 0, 1);
    }
    private static double horizontalRange(Observation observation, double altitude, double fraction) {
        double maximum = Math.max(0, observation.renderDistance() * fraction);
        return Math.sqrt(Math.max(0, maximum * maximum - altitude * altitude));
    }
    private static final class Group {
        final long id; final BirdType type; final int count; final Vec3d origin;
        final double heading, speed, duration, phase; final Vec3d[] previous, positions; double age;
        Group(long id, BirdType type, int count, Vec3d origin, double heading, double speed, double duration, double phase) {
            this.id = id; this.type = type; this.count = count; this.origin = origin; this.heading = heading;
            this.speed = speed; this.duration = duration; this.phase = phase;
            previous = new Vec3d[count]; positions = new Vec3d[count];
        }
    }
    private static final class Pass {
        final long id; final Vec3d start; final double heading, speed, duration;
        final List<TrailPoint> segments = new ArrayList<>(); Vec3d previous, position; double age, emitDue = .75;
        Pass(long id, Vec3d start, double heading, double speed, double duration) {
            this.id = id; this.start = start; this.heading = heading; this.speed = speed; this.duration = duration;
            this.previous = this.position = start;
        }
    }
    private static final class TrailPoint {
        Vec3d previous, position; double age;
        TrailPoint(Vec3d position) { this.previous = this.position = position; }
    }
    private static final class Streak {
        final long id; final Vec3d start, velocity; final double duration; Vec3d previous, position; double age;
        Streak(long id, Vec3d start, Vec3d velocity, double duration) {
            this.id = id; this.start = start; this.velocity = velocity; this.duration = duration;
            previous = position = start;
        }
    }
    private static final class SatellitePass {
        final long id; final boolean train; final int count;
        final double spacing, duration; final Vec3d direction, start, velocity;
        Vec3d previous, position; double age; float alpha;
        SatellitePass(long id, boolean train, int count, double spacing, Vec3d direction,
                      Vec3d start, Vec3d velocity, double duration) {
            this.id = id; this.train = train; this.count = count; this.spacing = spacing;
            this.direction = direction; this.start = start; this.velocity = velocity; this.duration = duration;
            previous = position = start;
        }
    }
    private static final class Arc {
        final Vec3d center; final double radius, direction; double age;
        Arc(Vec3d center, double radius, double direction) { this.center = center; this.radius = radius; this.direction = direction; }
    }
    private static final class Curtain {
        final Vec3d center; final double radius, direction, phase; double age;
        Curtain(Vec3d center, double radius, double direction, double phase) {
            this.center = center; this.radius = radius; this.direction = direction; this.phase = phase;
        }
    }
}
