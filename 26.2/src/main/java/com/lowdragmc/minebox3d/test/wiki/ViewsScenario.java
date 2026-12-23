package com.lowdragmc.minebox3d.test.wiki;

import static com.lowdragmc.minebox3d.test.wiki.WikiStage.Y;

import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.minebox3d.client.PhysicsDebugRenderer;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;
import javax.imageio.ImageIO;
import org.jetbrains.annotations.Nullable;

/**
 * What is drawn of bodies, to be looked at: {@code /minebox3d debug}'s wires over the videos' solid bodies, and the
 * solid bodies alone with the videos' readout.
 *
 * <p>{@code ./gradlew runClient -PldTest=mb3_views -PldTestHeadless}; the pictures are in
 * {@code build/ldlib2-uitest/screenshots/mb3_views}.
 */
@LDLRegisterClient(
        name = "mb3_views",
        group = "minebox3d",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class ViewsScenario implements UIScenario {

    @Override
    public void configure(ScenarioOptions options) {
        WikiScenes.configure(options);
    }

    @Override
    public void define(ScenarioBuilder s) {
        WikiScenes.open(s, WikiView.orbit(0.5, Y + 1.5, 0.5, 13, 6, -40, -40), HeroRecording::build);
        s.server("bodies raining", sc -> WikiStage.rain(sc.level(), 0.5, 0.5, 6, 6, 90, 6))
                .step("the readout", ctx -> WikiView.showStats(true))
                .serverTicks(45)
                .frames(5)
                .screenshot("solid")
                .step("the debug view, and bodies of the client's own, which have terrain round them", ctx -> {
                    WikiView.showStats(false);
                    ctx.requirePlayer().connection.sendCommand("minebox3d spawn box 6");
                    if (!PhysicsDebugRenderer.isEnabled()) {
                        ctx.requirePlayer().connection.sendCommand("minebox3d debug");
                    }
                })
                .ticks(10)
                .screenshot("wires")
                .waitUntil("the pictures are written", ctx -> picture(ctx, "wires") != null)
                .step("each colour is in the picture with the debug view, and not without", ctx -> {
                    int[] colours = {0x40e040, 0x40d0e0, 0xb09040};
                    String[] what = {"an awake body's wires", "a server's body's wires", "the terrain's edges"};
                    for (int i = 0; i < colours.length; i++) {
                        int with = pixels(picture(ctx, "wires"), colours[i]);
                        int without = pixels(picture(ctx, "solid"), colours[i]);
                        ctx.check(what[i], with > 200 && without < with / 10, "over 200 pixels", with + ", " + without);
                    }
                })
                .teardown("the debug view off", ctx -> {
                    ctx.requirePlayer().connection.sendCommand("minebox3d clear");
                    if (PhysicsDebugRenderer.isEnabled()) {
                        PhysicsDebugRenderer.toggle();
                    }
                });
        WikiScenes.close(s);
    }

    /** The scenario's picture of that name, {@code null} while it is not all written. */
    @Nullable
    private static BufferedImage picture(TestContext ctx, String label) {
        Path folder = ctx.outDir().resolve("screenshots").resolve(ctx.scenarioName());
        try (Stream<Path> files = Files.list(folder)) {
            Path file = files.filter(path -> path.toString().endsWith("_" + label + ".png"))
                    .findFirst()
                    .orElse(null);
            return file == null ? null : ImageIO.read(file.toFile());
        } catch (IOException e) {
            return null;
        }
    }

    private static int pixels(BufferedImage image, int colour) {
        int count = 0;
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                int rgb = image.getRGB(x, y);
                if (Math.abs((rgb >> 16 & 255) - (colour >> 16 & 255)) < 12
                        && Math.abs((rgb >> 8 & 255) - (colour >> 8 & 255)) < 12
                        && Math.abs((rgb & 255) - (colour & 255)) < 12) {
                    count++;
                }
            }
        }
        return count;
    }
}
