package dev.overhead.qa;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import java.nio.file.Path;

/** Minimal separately packaged entry point, with no ordinary fixture initialization. */
public final class SatelliteGameTest implements FabricClientGameTest {
    @Override public void runTest(ClientGameTestContext context) {
        if (!Boolean.getBoolean("overhead.qa.satellites")) return;
        try { SatelliteVisualFixture.run(context, Path.of(System.getProperty("overhead.qa.output")).toAbsolutePath()); }
        catch (Exception error) { throw new IllegalStateException("Natural satellite capture failed", error); }
    }
}
