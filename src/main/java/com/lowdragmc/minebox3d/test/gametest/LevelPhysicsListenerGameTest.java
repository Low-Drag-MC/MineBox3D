package com.lowdragmc.minebox3d.test.gametest;

import com.lowdragmc.minebox3d.MineBox3D;
import com.lowdragmc.minebox3d.mc.LevelBodies;
import com.lowdragmc.minebox3d.mc.LevelPhysics;
import com.lowdragmc.minebox3d.physics.Body;
import com.lowdragmc.minebox3d.physics.BodyDef;
import com.lowdragmc.minebox3d.physics.BodyType;
import com.lowdragmc.minebox3d.physics.Geometry;
import com.lowdragmc.minebox3d.physics.ShapeDef;
import com.lowdragmc.minebox3d.physics.WorldDef;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3d;

/**
 * <b>A mod's own part of each physics tick</b>: a tick listener is told before the steps and after them, once a tick
 * (a falling body has not moved in the first and has in the second), and one that throws is taken off while the
 * physics, and the other listeners, go on; and on either side of each step, where a force acts for the whole tick.
 */
@GameTestHolder(MineBox3D.MOD_ID)
public final class LevelPhysicsListenerGameTest {

    /**
     * Told before and after each step, in order, between the tick's two: a force against gravity given before each
     * step holds a body up for the whole tick, while the same force given once before the steps — gone after the first
     * — lets one fall.
     */
    @GameTest(template = "empty", batch = "minebox3d_tick_listeners", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aForceGivenBeforeEachStepActsForTheWholeTick(GameTestHelper helper) {
        LevelPhysics physics =
                LevelPhysics.create(helper.getLevel(), new WorldDef().gravity(0, LevelPhysics.GRAVITY, 0));
        if (physics == null) {
            helper.fail("Box3D is not available: physics could not start");
            return;
        }
        try (physics) {
            Vec3 at = helper.absoluteVec(new Vec3(0.5, 80, 0.5));
            Body eachStep = ball(physics, at.x, at.y, at.z);
            Body onceATick = ball(physics, at.x + 2, at.y, at.z);
            List<String> heard = new ArrayList<>();
            physics.addTickListener(new LevelPhysics.TickListener() {
                @Override
                public void beforeSteps(LevelPhysics p) {
                    heard.add("before");
                    onceATick.applyForceToCenter(0, -LevelPhysics.GRAVITY * onceATick.mass(), 0);
                }

                @Override
                public void beforeStep(LevelPhysics p, int step, float timeStep) {
                    heard.add("step " + step + " " + timeStep);
                    eachStep.applyForceToCenter(0, -LevelPhysics.GRAVITY * eachStep.mass(), 0);
                }

                @Override
                public void afterStep(LevelPhysics p, int step, float timeStep) {
                    heard.add("stepped " + step);
                }

                @Override
                public void afterSteps(LevelPhysics p) {
                    heard.add("after");
                }
            });
            for (int i = 0; i < 10; i++) {
                physics.tick();
            }
            helper.assertFalse(physics.isStopped(), "the physics ran");
            int steps = physics.settings().stepsPerTick();
            float timeStep = 1f / (20f * steps);
            List<String> aTick = new ArrayList<>();
            aTick.add("before");
            for (int step = 0; step < steps; step++) {
                aTick.add("step " + step + " " + timeStep);
                aTick.add("stepped " + step);
            }
            aTick.add("after");
            helper.assertTrue(
                    heard.size() == 10 * aTick.size()
                            && heard.subList(0, aTick.size()).equals(aTick),
                    "each step told, in order, between the tick's two: " + heard.subList(0, aTick.size()));
            double held = at.y - eachStep.position(new Vector3d()).y;
            double fell = at.y - onceATick.position(new Vector3d()).y;
            helper.assertTrue(Math.abs(held) < 1e-3, "held up for the whole tick: moved " + held);
            helper.assertTrue(fell > 0.5, "the force given once a tick holds it up for one step only: fell " + fell);
        }
        helper.succeed();
    }

    private static Body ball(LevelPhysics physics, double x, double y, double z) {
        Body ball = physics.createBody(new BodyDef().type(BodyType.DYNAMIC).position(x, y, z));
        ball.createShape(new ShapeDef(), new Geometry.Sphere(0, 0, 0, 0.25f));
        LevelBodies.setNeedsTerrain(ball, false);
        return ball;
    }

    @GameTest(template = "empty", batch = "minebox3d_tick_listeners", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aListenerIsToldOnEitherSideOfTheStepsAndOneThatThrowsIsTakenOff(GameTestHelper helper) {
        LevelPhysics physics = LevelPhysics.of(helper.getLevel());
        if (physics == null) {
            helper.fail("Box3D is not available: physics could not start");
            return;
        }
        // high over the test, so nothing is under it while the test runs
        Vec3 at = helper.absoluteVec(new Vec3(0.5, 80, 0.5));
        Body ball = physics.createBody(new BodyDef().type(BodyType.DYNAMIC).position(at.x, at.y, at.z));
        ball.createShape(new ShapeDef(), new Geometry.Sphere(0, 0, 0, 0.25f));
        LevelBodies.setNeedsTerrain(ball, false);
        List<String> heard = new ArrayList<>();
        double[] before = new double[1];
        boolean[] movedBetween = {true};
        int[] brokenCalls = new int[1];
        LevelPhysics.TickListener told = new LevelPhysics.TickListener() {
            @Override
            public void beforeSteps(LevelPhysics p) {
                heard.add("before");
                before[0] = ball.position(new Vector3d()).y;
            }

            @Override
            public void afterSteps(LevelPhysics p) {
                heard.add("after");
                movedBetween[0] &= ball.position(new Vector3d()).y < before[0];
            }
        };
        LevelPhysics.TickListener broken = new LevelPhysics.TickListener() {
            @Override
            public void beforeSteps(LevelPhysics p) {
                brokenCalls[0]++;
                throw new IllegalStateException("thrown on purpose by a test");
            }
        };
        physics.addTickListener(broken);
        physics.addTickListener(told);
        helper.runAfterDelay(10, () -> {
            try {
                helper.assertTrue(heard.size() >= 10, "told every tick: " + heard);
                for (int i = 0; i < heard.size(); i++) {
                    helper.assertTrue(
                            heard.get(i).equals(i % 2 == 0 ? "before" : "after"), "before, then after: " + heard);
                }
                helper.assertTrue(movedBetween[0], "the falling body moved between the two, not before the first");
                helper.assertTrue(
                        brokenCalls[0] == 1, "the one that threw was taken off after it threw: " + brokenCalls[0]);
                helper.assertFalse(physics.isStopped(), "and the physics went on");
            } finally {
                physics.removeTickListener(told);
                physics.removeTickListener(broken);
                ball.destroy();
            }
            helper.succeed();
        });
    }
}
