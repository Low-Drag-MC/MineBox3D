package com.lowdragmc.minebox3d.physics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.minebox3d.internal.B3;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * <b>Box3D's tire joint</b>: a wheel that is not a body, fed the ground under it each step from a ray. Every property
 * reads back what was set, and four of them do what a car's wheels are for: hold it up with its weight on them, still
 * do when made anew each step with the old one's impulses carried over, and hold it on a slope when braked.
 */
class TireJointTest {

    private static final float GRAVITY = -10;
    private static final float RADIUS = 0.3f, TRAVEL = 0.3f;
    /** Just under the chassis's bottom, so the ray down from it never starts in the chassis. */
    private static final float[][] MOUNTS = {
        {0.8f, -0.25f, 0.5f}, {0.8f, -0.25f, -0.5f}, {-0.8f, -0.25f, 0.5f}, {-0.8f, -0.25f, -0.5f}
    };
    /** Frame B: the suspension (x) up, the axle (z) across the car. */
    private static final Quaternionf UPRIGHT = new Quaternionf().rotateZ((float) Math.PI / 2);

    private static PhysicsWorld world() {
        return PhysicsWorld.create(new WorldDef().gravity(0, GRAVITY, 0));
    }

    /** Top at y 0 through the origin, sloping down along +x by {@code slope}. */
    private static Body ground(PhysicsWorld world, float slope) {
        Body ground = world.createBody(new BodyDef().rotation(new Quaternionf().rotateZ((float) -Math.atan(slope))));
        ground.createShape(new ShapeDef(), Geometry.Box.of(50, 0.5f, 50, 0, -0.5f, 0));
        return ground;
    }

    private static Body chassis(PhysicsWorld world, float slope, double y) {
        Body car = world.createBody(new BodyDef()
                .type(BodyType.DYNAMIC)
                .position(0, y, 0)
                .rotation(new Quaternionf().rotateZ((float) -Math.atan(slope)))
                .enableSleep(false));
        car.createShape(new ShapeDef().density(200), Geometry.Box.of(1, 0.2f, 0.5f));
        return car;
    }

    private static CastHit groundUnder(PhysicsWorld world, Body car, float[] mount) {
        Vector3d from = car.toWorld(mount[0], mount[1], mount[2], new Vector3d());
        CastHit hit = world.castRayClosest(from.x, from.y, from.z, 0, -(TRAVEL + RADIUS + 0.5f), 0, QueryFilter.ALL);
        assertNotNull(hit, "the ground under the wheel at " + from);
        return hit;
    }

    private static TireJointDef tire(Body ground, Body car, float[] mount, CastHit hit) {
        Vector3f at = ground.toLocal(hit.x(), hit.y(), hit.z(), new Vector3f());
        return new TireJointDef()
                .bodies(ground, car)
                .collideConnected(true)
                .localFrameB(mount[0], mount[1], mount[2], UPRIGHT)
                .contact(at.x, at.y, at.z, hit.normalX(), hit.normalY(), hit.normalZ())
                .wheel(RADIUS, 0.1f)
                .suspension(TRAVEL, TRAVEL, 4, 0.7f)
                .friction(1, 1, 0.02f);
    }

    private static TireJoint[] tires(PhysicsWorld world, Body ground, Body car) {
        TireJoint[] tires = new TireJoint[MOUNTS.length];
        for (int i = 0; i < tires.length; i++) {
            tires[i] = world.createJoint(tire(ground, car, MOUNTS[i], groundUnder(world, car, MOUNTS[i])));
        }
        return tires;
    }

    /** Steps, each one feeding every tire the ground a ray down from its mount finds. */
    private static void drive(PhysicsWorld world, Body car, TireJoint[] tires, int steps) {
        for (int s = 0; s < steps; s++) {
            for (int i = 0; i < tires.length; i++) {
                CastHit hit = groundUnder(world, car, MOUNTS[i]);
                tires[i].setContactAt(hit.x(), hit.y(), hit.z(), hit.normalX(), hit.normalY(), hit.normalZ());
            }
            world.beginInterpolationFrame();
            world.step(1 / 60f, 4);
        }
    }

    private static float load(TireJoint[] tires) {
        float load = 0;
        for (TireJoint tire : tires) {
            load += tire.normalForce();
        }
        return load;
    }

    @Test
    void everyPropertyReadsBackWhatWasSet() {
        try (PhysicsWorld world = world()) {
            Body ground = ground(world, 0);
            Body car = chassis(world, 0, 0.8);
            TireJointDef def = tire(ground, car, MOUNTS[0], groundUnder(world, car, MOUNTS[0]));
            def.brakeForce = 50;
            TireJoint tire = world.createJoint(def);
            Vector3f v = new Vector3f();

            assertEquals(JointType.TIRE, tire.type());
            assertEquals(JointType.TIRE.ordinal(), B3.jointGetType(tire.id()));
            assertEquals(50, tire.brakeForce());
            tire.setBrakeForce(120);
            assertEquals(120, tire.brakeForce());
            assertEquals(new Vector3f(0, 1, 0), tire.normal(v));

            Vector3f tilted = new Vector3f(0.1f, 1, 0).normalize();
            tire.setContact(0.2f, 0.5f, 0, tilted.x, tilted.y, tilted.z);
            assertEquals(0, tire.normal(v).distance(tilted), 1e-6f);
            assertEquals(new Vector3f(0.2f, 0.5f, 0), tire.localPositionA(v));
            ground.setTransform(3, 1, 0, new Quaternionf());
            tire.setContactAt(4, 1, 2, 0, 1, 0);
            assertEquals(0, tire.localPositionA(v).distance(1, 0, 2), 1e-6f, "a world point, in the ground's space");

            assertTrue(
                    Float.isFinite(tire.suspensionLength())
                            && Float.isFinite(tire.normalForce())
                            && Float.isFinite(tire.lateralForce())
                            && Float.isFinite(tire.rollingForce()),
                    "the wheel's state reads");
            assertTrue(!tire.isSaturated(), "a new wheel has not slid");

            assertThrows(IllegalArgumentException.class, () -> tire.setBrakeForce(-1));
            assertThrows(IllegalArgumentException.class, () -> tire.setContact(0, 0, 0, 0, 2, 0));
            assertThrows(
                    IllegalArgumentException.class,
                    () -> world.createJoint(
                            new TireJointDef().bodies(ground, car).wheel(0.3f, 0.4f)),
                    "a tyre wider than its radius");
            assertThrows(
                    IllegalArgumentException.class,
                    () -> world.createJoint(
                            new TireJointDef().bodies(ground, car).normal(1, 1, 0)));
            MotorJoint motor = world.createJoint(new MotorJointDef().bodies(ground, car));
            assertThrows(
                    IllegalArgumentException.class,
                    () -> B3.tireJointSetContact(motor.id(), 0, 0, 0, 0, 1, 0),
                    "the bridge refuses another type's joint");
        }
    }

    @Test
    void newDefinitionsHoldBox3DsDefaults() {
        TireJointDef def = new TireJointDef();
        assertEquals(new Vector3f(0, 1, 0), new Vector3f(def.normalX, def.normalY, def.normalZ));
        assertEquals(0.5f, def.radius);
        assertEquals(0.1f, def.maxSuspensionLength);
        assertEquals(0.1f, def.restLength);
        assertEquals(2, def.suspensionHertz);
        assertEquals(Float.MAX_VALUE, def.maxSuspensionForce);
        assertEquals(0.8f, def.lateralFriction);
        assertEquals(0.02f, def.rollingResistance);
    }

    @Test
    void fourTiresHoldACarUpWithItsWeightOnThem() {
        try (PhysicsWorld world = world()) {
            Body ground = ground(world, 0);
            Body car = chassis(world, 0, 0.8);
            TireJoint[] tires = tires(world, ground, car);
            drive(world, car, tires, 120);

            float weight = car.mass() * -GRAVITY;
            assertEquals(weight, load(tires), weight * 0.05, "the wheels carry the car");
            Vector3d at = car.position(new Vector3d());
            assertTrue(at.y - 0.2 > 0.1, "the chassis rides above the ground: " + at);
            assertEquals(0, car.linearVelocity(new Vector3f()).length(), 0.01, "settled");
            for (TireJoint tire : tires) {
                float length = tire.suspensionLength();
                assertTrue(length > 0 && length < TRAVEL, "within its travel: " + length);
            }

            // Box3D's sample makes a wheel's joint anew when the ground under it is another body
            double height = at.y;
            for (int s = 0; s < 60; s++) {
                for (int i = 0; i < tires.length; i++) {
                    TireJointDef def = tire(ground, car, MOUNTS[i], groundUnder(world, car, MOUNTS[i]))
                            .carryOver(tires[i]);
                    assertEquals(tires[i].suspensionImpulse(), def.suspensionImpulse);
                    assertEquals(tires[i].rollingImpulse(), def.rollingImpulse);
                    tires[i].destroy(false);
                    tires[i] = world.createJoint(def);
                }
                world.beginInterpolationFrame();
                world.step(1 / 60f, 4);
            }
            assertEquals(height, car.position(at).y, 0.01, "made anew each step, the car does not drop");
            assertEquals(weight, load(tires), weight * 0.05);
        }
    }

    @Test
    void aBrakedCarStaysOnASlopeThatAFreeOneRollsDown() {
        float slope = 0.1f;
        for (boolean braked : new boolean[] {true, false}) {
            try (PhysicsWorld world = world()) {
                Body ground = ground(world, slope);
                Body car = chassis(world, slope, 0.8);
                TireJoint[] tires = tires(world, ground, car);
                for (TireJoint tire : tires) {
                    tire.setBrakeForce(braked ? car.mass() * -GRAVITY : 0);
                }
                drive(world, car, tires, 30);
                double start = car.position(new Vector3d()).x;
                drive(world, car, tires, 120);
                double rolled = car.position(new Vector3d()).x - start;
                if (braked) {
                    assertEquals(0, rolled, 0.05, "held by its brakes");
                } else {
                    assertTrue(rolled > 0.5, "rolled down the slope: " + rolled);
                }
            }
        }
    }
}
