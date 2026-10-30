package dev.overhead.qa;

import dev.overhead.config.ExpandedSettings;
import dev.overhead.scene.SceneSettings;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

/** Only the witnessed disposable pool-transition write retries; ordinary configuration code is unchanged. */
public final class PhotonPoolConfigSave {
    public static final String POLICY = "disposable-pool-save-access-denied-real-client-ticks-v1";
    private PhotonPoolConfigSave() { }
    public static void run(ClientGameTestContext context, SceneSettings scene, ExpandedSettings expanded,
                           Map<String, Object> report) throws IOException {
        if (!PhotonPresentationEvidence.requested()) return;
        Active.run(context, scene, expanded, report);
    }
    @FunctionalInterface interface Saver { void save() throws IOException; }
    record Outcome(boolean complete, IOException error) { }

    /** Pure bounded decision/diagnostic state. Nothing in this class can advance a client tick. */
    static final class Guard {
        final Map<String, Object> ledger = new LinkedHashMap<>();
        final List<Map<String, Object>> attempts = new ArrayList<>(4);
        long previousTick = -1;
        boolean finished;
        Guard() {
            ledger.put("policy", POLICY); ledger.put("maxRetries", 3); ledger.put("minimumClientTickGap", 2);
            ledger.put("attempts", List.of()); ledger.put("retryCount", 0); ledger.put("status", "running");
            ledger.put("tickCounterDetached", false); ledger.put("savedSettingsVerifiedInMemory", false);
            ledger.put("savedSettingsVerifiedOnDisk", false); ledger.put("failureClass", "");
        }
        boolean attempt(long tick, Saver saver, BooleanSupplier memoryMatches, BooleanSupplier diskMatches) throws IOException {
            require(!finished && attempts.size() < 4, "Pool save exceeded its bounded attempt lifecycle");
            if (tick < 0 || previousTick >= 0 && tick - previousTick < 2) {
                ledger.put("status", "failed"); ledger.put("failureClass", IllegalStateException.class.getName());
                finished = true;
                throw new IllegalStateException("Pool save retry lacks two distinct observed client ticks");
            }
            previousTick = tick;
            var row = new LinkedHashMap<String, Object>(); row.put("index", attempts.size()); row.put("clientTick", tick);
            row.put("exceptionClass", ""); row.put("succeeded", false); row.put("memoryMatches", false); row.put("diskMatches", false);
            row.put("verificationPerformed", false);
            attempts.add(row); ledger.put("retryCount", attempts.size() - 1); publish();
            try { saver.save(); }
            catch (IOException error) {
                row.put("exceptionClass", error.getClass().getName()); publish();
                if (error instanceof AccessDeniedException && attempts.size() < 4) return false;
                ledger.put("status", "failed"); ledger.put("failureClass", error.getClass().getName()); finished = true;
                throw error;
            }
            catch (RuntimeException error) {
                row.put("exceptionClass", error.getClass().getName()); publish();
                ledger.put("status", "failed"); ledger.put("failureClass", error.getClass().getName()); finished = true; throw error;
            }
            try {
                row.put("verificationPerformed", true); publish();
                boolean memory = memoryMatches.getAsBoolean(); row.put("memoryMatches", memory); publish();
                boolean disk = diskMatches.getAsBoolean(); row.put("diskMatches", disk); publish();
                require(memory && disk, "Saved pool-transition settings differ in memory or fresh disk state");
                row.put("succeeded", true); publish(); finished = true;
                ledger.put("savedSettingsVerifiedInMemory", true); ledger.put("savedSettingsVerifiedOnDisk", true);
                ledger.put("status", "saved_and_verified"); return true;
            } catch (RuntimeException error) {
                ledger.put("status", "failed"); ledger.put("failureClass", error.getClass().getName()); finished = true; throw error;
            }
        }
        private void publish() {
            ledger.put("attempts", attempts.stream().map(Map::copyOf).toList());
        }
    }
    static final class TickCounter {
        final Object client; final long thread; long ticks;
        TickCounter(Object client, long thread) { this.client = client; this.thread = thread; }
        void endTick(Object actualClient, long actualThread) {
            require(actualClient == client && actualThread == thread, "Pool retry tick owner changed");
            require(ticks < 4096, "Pool retry client tick bound exceeded"); ticks++;
        }
        long read(long actualThread) { require(actualThread == thread, "Pool retry read thread changed"); return ticks; }
    }
    private static final class Active {
        private static TickCounter current;
        private static boolean registered;
        static void run(ClientGameTestContext context, SceneSettings scene, ExpandedSettings expanded,
                        Map<String, Object> report) throws IOException {
            var guard = new Guard(); report.put("poolTransitionConfigSave", guard.ledger);
            TickCounter counter = context.computeOnClient(client -> {
                var loader = net.fabricmc.loader.api.FabricLoader.getInstance();
                var output = java.nio.file.Path.of(System.getProperty("overhead.qa.output", "")).toAbsolutePath().normalize();
                var game = loader.getGameDir().toAbsolutePath().normalize();
                require(output.getFileName().toString().equals("evidence") && game.equals(output.getParent().resolve("game"))
                        && loader.getConfigDir().toAbsolutePath().normalize().equals(game.resolve("config")), "Pool save is not in the explicit disposable profile");
                require(current == null, "Nested pool save retry session");
                if (!registered) {
                    net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(value -> {
                        if (current != null) current.endTick(value, Thread.currentThread().threadId());
                    });
                    registered = true;
                }
                return current = new TickCounter(client, Thread.currentThread().threadId());
            });
            IOException pendingIo = null;
            try {
                for (int attempt = 0; attempt < 4; attempt++) {
                    Outcome outcome = context.computeOnClient(client -> {
                        var config = dev.overhead.OverheadClient.config();
                        try {
                            boolean complete = guard.attempt(counter.read(Thread.currentThread().threadId()), () -> config.save(scene, expanded),
                                    () -> config.get().equals(scene.sanitized()) && config.expanded().equals(expanded), () -> {
                                        var file = net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir().resolve("overhead.json");
                                        if (!java.nio.file.Files.isRegularFile(file)) return false;
                                        var fresh = new dev.overhead.config.ConfigStore(file); fresh.load();
                                        return fresh.lastError() == null && fresh.get().equals(scene.sanitized()) && fresh.expanded().equals(expanded);
                                    });
                            return new Outcome(complete, null);
                        } catch (IOException error) { return new Outcome(false, error); }
                    });
                    if (outcome.error() != null) throw outcome.error();
                    if (outcome.complete()) return;
                    long target = guard.previousTick + 2;
                    context.waitTicks(2);
                    context.waitFor(client -> counter.read(Thread.currentThread().threadId()) >= target, 40);
                }
                throw new IllegalStateException("Pool retry loop escaped without its final original exception");
            } catch (IOException error) { pendingIo = error; throw error;
            } catch (RuntimeException | Error error) {
                guard.ledger.put("status", "failed"); guard.ledger.put("failureClass", error.getClass().getName()); throw error;
            } finally {
                try {
                    context.runOnClient(client -> {
                        require(current == counter, "Pool retry counter ownership changed during cleanup");
                        current = null; guard.ledger.put("tickCounterDetached", true);
                    });
                } catch (RuntimeException | Error cleanup) {
                    guard.ledger.put("status", "failed"); guard.ledger.put("cleanupFailureClass", cleanup.getClass().getName());
                    if (pendingIo == null) throw cleanup;
                    // Preserve the final original I/O object even if diagnostic detachment failed.
                }
            }
        }
    }
    private static void require(boolean valid, String message) { if (!valid) throw new IllegalStateException(message); }
}
