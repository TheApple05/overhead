package dev.overhead.qa;

import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/** Pure fake-saver/tick/state checks. No files, Minecraft, Iris, sleeps or configuration changes. */
public final class PhotonPoolConfigSaveRegression {
    private PhotonPoolConfigSaveRegression() { }
    public static void main(String[] args) throws Exception {
        var recovered = new PhotonPoolConfigSave.Guard(); AtomicInteger calls = new AtomicInteger();
        for (int index = 0; index < 4; index++) {
            int attempt = index;
            boolean done = recovered.attempt(index * 2L, () -> {
                calls.incrementAndGet(); if (attempt < 3) throw new AccessDeniedException("fixture");
            }, () -> true, () -> true);
            require(done == (index == 3), "Retry accepted a denied write or rejected recovery");
        }
        require(calls.get() == 4 && recovered.ledger.get("status").equals("saved_and_verified")
                && recovered.ledger.get("retryCount").equals(3), "Recovery bounded attempt/count diagnostics differ");
        for (int index = 0; index < 3; index++) require(recovered.attempts.get(index).get("exceptionClass").equals(AccessDeniedException.class.getName())
                && recovered.attempts.get(index).get("verificationPerformed").equals(false), "Denied attempt was lost or disk verification invented");
        var unrelated = new PhotonPoolConfigSave.Guard(); IOException same = new IOException("fixture");
        try { unrelated.attempt(0, () -> { throw same; }, () -> true, () -> true); throw new AssertionError("Unrelated I/O error retried"); }
        catch (IOException error) { require(error == same && unrelated.attempts.size() == 1, "Unrelated I/O exception was wrapped or repeated"); }
        var exhausted = new PhotonPoolConfigSave.Guard();
        for (int index = 0; index < 4; index++) {
            AccessDeniedException original = new AccessDeniedException("fixture");
            try {
                boolean done = exhausted.attempt(index * 2L, () -> { throw original; }, () -> true, () -> true);
                require(index < 3 && !done, "Exhaustion did not rethrow the final original exception");
            } catch (AccessDeniedException error) { require(index == 3 && error == original, "Exhaustion wrapped or substituted the original exception"); }
        }
        require(exhausted.ledger.get("status").equals("failed") && exhausted.attempts.size() == 4, "Exhaustion diagnostics missing");
        for (boolean memory : new boolean[]{false,true}) {
            var mismatch = new PhotonPoolConfigSave.Guard(); AtomicInteger saved = new AtomicInteger();
            reject(() -> mismatch.attempt(0, () -> { saved.incrementAndGet(); }, () -> memory, () -> !memory), "Memory/disk mismatch accepted");
            require(saved.get() == 1 && mismatch.ledger.get("status").equals("failed")
                    && mismatch.ledger.get("savedSettingsVerifiedInMemory").equals(false)
                    && mismatch.ledger.get("savedSettingsVerifiedOnDisk").equals(false), "Mismatch retried or promoted to full verification");
        }
        record State(int scene, int expanded) { }
        State requested = new State(7,11); State[] memory = {new State(0,0)}, disk = {new State(7,12)};
        AtomicInteger freshLoads = new AtomicInteger(); var exactDisk = new PhotonPoolConfigSave.Guard();
        reject(() -> exactDisk.attempt(0, () -> { memory[0] = requested; }, () -> memory[0].equals(requested), () -> {
            freshLoads.incrementAndGet(); State fresh = new State(disk[0].scene(), disk[0].expanded()); return fresh.equals(requested);
        }), "Matching memory/scene masked different fresh disk expanded settings");
        require(memory[0].equals(requested) && freshLoads.get() == 1 && exactDisk.ledger.get("status").equals("failed"),
                "Fresh disk state was replaced by the in-memory instance");
        for (int gap : new int[]{0,1}) {
            var tooSoon = new PhotonPoolConfigSave.Guard(); AtomicInteger saved = new AtomicInteger();
            tooSoon.attempt(10, () -> { throw new AccessDeniedException("fixture"); }, () -> true, () -> true);
            reject(() -> tooSoon.attempt(10+gap, () -> { saved.incrementAndGet(); }, () -> true, () -> true), "Retry lacked two distinct ticks");
            require(saved.get() == 0, "Saver ran before tick-separation guard");
        }
        Object client = new Object(); var ticks = new PhotonPoolConfigSave.TickCounter(client,7);
        require(ticks.read(7) == 0, "Tick counter advanced itself"); ticks.endTick(client,7); ticks.endTick(client,7);
        require(ticks.read(7) == 2, "Two real callback events were not counted distinctly");
        reject(() -> ticks.endTick(new Object(),7), "Foreign client supplied a real tick");
        reject(() -> ticks.read(8), "Wrong thread read real ticks");
        require(recovered.attempts.stream().allMatch(row -> row.keySet().equals(java.util.Set.of("index","clientTick","exceptionClass",
                "succeeded","memoryMatches","diskMatches","verificationPerformed"))), "Diagnostics contain unexpected messages or paths");
        System.out.println("Photon pool save regression passed: initial+3 bounded AccessDenied retries, distinct real-tick gaps, exact final original exception, unrelated-I/O failure, both state verifications and class-only diagnostics; no I/O or GPU.");
    }
    @FunctionalInterface interface Action { void run() throws IOException; }
    private static void reject(Action action, String message) throws IOException { try { action.run(); } catch (IllegalStateException expected) { return; } throw new AssertionError(message); }
    private static void require(boolean value, String message) { if (!value) throw new AssertionError(message); }
}
