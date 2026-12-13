package com.lowdragmc.minebox3d.physics;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.minebox3d.natives.NativeLibrary;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * <b>Body tags</b> ({@link Body#setTag}, {@link Body#setIgnoredTag}, {@link Body#ignoreTag}): a body never meets the
 * bodies tagged with what it ignores — no contact, and a box swept as one of them passes through it — and meets
 * everything else as before. Without Minecraft.
 */
class BodyTagsTest {

    private static final long FLOOR = 7;
    private static final Quaternionf NO_TURN = new Quaternionf();

    @BeforeAll
    static void load() {
        NativeLibrary.load();
    }

    private static PhysicsWorld world() {
        return PhysicsWorld.create(new WorldDef().gravity(0, -10, 0));
    }

    /** A static floor tagged {@link #FLOOR}, its top at y = 0. */
    private static Body floor(PhysicsWorld world) {
        Body floor = world.createBody(new BodyDef().position(0, -0.5, 0));
        floor.createShape(new ShapeDef(), Geometry.Box.of(5, 0.5f, 5));
        floor.setTag(FLOOR);
        return floor;
    }

    /** A dynamic crate whose shape asks the custom filter, its middle at y. */
    private static Body crate(PhysicsWorld world, double x, double y) {
        Body crate = world.createBody(new BodyDef().type(BodyType.DYNAMIC).position(x, y, 0));
        ShapeDef def = new ShapeDef();
        def.enableCustomFiltering = true;
        crate.createShape(def, Geometry.Box.of(0.25f, 0.25f, 0.25f));
        return crate;
    }

    private static void steps(PhysicsWorld world, int count) {
        for (int i = 0; i < count; i++) {
            world.beginInterpolationFrame();
            world.step(1 / 60f, 4);
        }
    }

    private static double y(Body body) {
        return body.position(new Vector3d()).y;
    }

    @Test
    void aCrateFallsThroughTheTagItIgnoresAndLandsOnEverythingElse() {
        try (PhysicsWorld world = world()) {
            Body floor = floor(world);
            Body ignoring = crate(world, -1, 1);
            ignoring.setIgnoredTag(FLOOR);
            Body other = crate(world, 1, 1);
            other.setIgnoredTag(FLOOR + 1);
            steps(world, 90);
            assertTrue(y(ignoring) < -1, "through the floor it ignores: y = " + y(ignoring));
            assertEquals(0.25, y(other), 0.02, "one ignoring another tag lands");
            assertEquals(FLOOR, floor.tag());
            assertEquals(FLOOR, ignoring.ignoredTag());
        }
    }

    @Test
    void ignoringWhatItRestsOnLetsGoAndIgnoringNothingCatchesAgain() {
        try (PhysicsWorld world = world()) {
            floor(world);
            Body crate = crate(world, 0, 1);
            steps(world, 60);
            assertEquals(0.25, y(crate), 0.02, "resting on the floor");
            crate.setIgnoredTag(FLOOR);
            steps(world, 15);
            double sinking = y(crate);
            assertTrue(sinking < 0.1, "let go where it rests: y = " + sinking);
            // above the floor again before it is caught: a body caught deep inside it is pushed out wherever
            crate.setTransform(0, 1, 0, NO_TURN);
            crate.setLinearVelocity(0, 0, 0);
            crate.setIgnoredTag(0);
            steps(world, 60);
            assertEquals(0.25, y(crate), 0.02, "ignoring nothing, it lands again");
        }
    }

    @Test
    void eitherOfThePairMayBeTheOneIgnoring() {
        try (PhysicsWorld world = world()) {
            Body floor = floor(world);
            // the floor's shape does not ask the filter; the crate's does, and the floor ignores the crate
            Body crate = crate(world, 0, 1);
            crate.setTag(3);
            floor.setIgnoredTag(3);
            steps(world, 90);
            assertTrue(y(crate) < -1, "the floor ignores it: through it, y = " + y(crate));
        }
    }

    @Test
    void aBoxSweptAsTheTagPassesThroughWhatIgnoresIt() {
        try (PhysicsWorld world = world()) {
            Body wall = world.createBody(new BodyDef().position(2.25, 1, 0));
            wall.createShape(new ShapeDef(), Geometry.Box.of(0.25f, 1, 1)); // its face at x = 2
            wall.setIgnoredTag(FLOOR);
            BoxSweep sweep = new BoxSweep();
            assertTrue(
                    world.sweepBox(
                            0, 1, 0, NO_TURN, 0.25f, 0.25f, 0.25f, 4, 0, 0, QueryFilter.ALL, false, null, 0L, sweep),
                    "a box that is nothing meets it");
            assertTrue(
                    world.sweepBox(
                            0,
                            1,
                            0,
                            NO_TURN,
                            0.25f,
                            0.25f,
                            0.25f,
                            4,
                            0,
                            0,
                            QueryFilter.ALL,
                            false,
                            null,
                            FLOOR + 1,
                            sweep),
                    "and one tagged otherwise");
            assertFalse(
                    world.sweepBox(
                            0, 1, 0, NO_TURN, 0.25f, 0.25f, 0.25f, 4, 0, 0, QueryFilter.ALL, false, null, FLOOR, sweep),
                    "one tagged what it ignores goes through");
            wall.setIgnoredTag(0);
            assertTrue(
                    world.sweepBox(
                            0, 1, 0, NO_TURN, 0.25f, 0.25f, 0.25f, 4, 0, 0, QueryFilter.ALL, false, null, FLOOR, sweep),
                    "until it ignores nothing");
        }
    }

    @Test
    void aBodyIgnoresMoreTagsBesidesItsOwnAndTakesThemBack() {
        try (PhysicsWorld world = world()) {
            // two floors, one under the other; the crate ignores both, and a third tag as its own
            Body upper = floor(world);
            Body lower = world.createBody(new BodyDef().position(0, -3.5, 0));
            lower.createShape(new ShapeDef(), Geometry.Box.of(5, 0.5f, 5)); // its top at y = -3
            lower.setTag(FLOOR + 1);
            Body crate = crate(world, 0, 1);
            crate.setIgnoredTag(FLOOR + 2);
            crate.ignoreTag(FLOOR, true);
            crate.ignoreTag(FLOOR + 1, true);
            crate.ignoreTag(FLOOR, true); // twice is once
            assertArrayEquals(new long[] {FLOOR, FLOOR + 1}, crate.moreIgnoredTags());
            assertTrue(crate.ignores(FLOOR) && crate.ignores(FLOOR + 1) && crate.ignores(FLOOR + 2));
            assertFalse(crate.ignores(FLOOR + 3) || crate.ignores(0), "nor what it does not, nor nothing");
            steps(world, 90);
            assertTrue(y(crate) < -4, "through both floors: y = " + y(crate));
            // the lower one taken back, above it again: it lands there, still through the upper
            crate.ignoreTag(FLOOR + 1, false);
            assertArrayEquals(new long[] {FLOOR}, crate.moreIgnoredTags());
            assertTrue(crate.ignores(FLOOR + 2), "its own stays");
            crate.setTransform(0, -2, 0, NO_TURN);
            crate.setLinearVelocity(0, 0, 0);
            steps(world, 60);
            assertEquals(-2.75, y(crate), 0.02, "on the lower floor");
            // the other way round: the upper floor ignores the crate's tag among more of its own
            Body second = crate(world, 2, 1);
            second.setTag(9);
            upper.setMoreIgnoredTags(0, 8, 9, 9);
            assertArrayEquals(new long[] {8, 9}, upper.moreIgnoredTags(), "0s and repeats left out");
            steps(world, 60);
            assertTrue(y(second) < -1, "the floor ignores it among others: y = " + y(second));
            upper.setMoreIgnoredTags();
            assertFalse(upper.ignores(9));
        }
    }

    @Test
    void oneMoreTagChangedWhileTouchingLetsGoAndCatchesAgain() {
        try (PhysicsWorld world = world()) {
            // the floor ignores the crate, among more: the pair already touching is let go
            Body floor = floor(world);
            floor.ignoreTag(FLOOR + 5, true);
            Body crate = crate(world, 0, 1);
            crate.setTag(3);
            steps(world, 60);
            assertEquals(0.25, y(crate), 0.02, "resting on the floor");
            floor.ignoreTag(3, true);
            steps(world, 15);
            double sinking = y(crate);
            assertTrue(sinking < 0.1, "let go where it rests: y = " + sinking);
            // taken back while the crate is still inside the floor: caught and pushed out, not left falling
            floor.ignoreTag(3, false);
            steps(world, 60);
            assertTrue(y(crate) > 0, "met again from inside, pushed out: y = " + y(crate));
            assertArrayEquals(new long[] {FLOOR + 5}, floor.moreIgnoredTags(), "the other one stays");
        }
    }

    @Test
    void aBoxSweptAsOneOfTheMoreTagsPassesThrough() {
        try (PhysicsWorld world = world()) {
            Body wall = world.createBody(new BodyDef().position(2.25, 1, 0));
            wall.createShape(new ShapeDef(), Geometry.Box.of(0.25f, 1, 1));
            wall.setIgnoredTag(FLOOR);
            wall.ignoreTag(FLOOR + 1, true);
            BoxSweep sweep = new BoxSweep();
            assertFalse(
                    world.sweepBox(
                            0,
                            1,
                            0,
                            NO_TURN,
                            0.25f,
                            0.25f,
                            0.25f,
                            4,
                            0,
                            0,
                            QueryFilter.ALL,
                            false,
                            null,
                            FLOOR + 1,
                            sweep),
                    "one tagged one of the more goes through");
            assertFalse(
                    world.sweepBox(
                            0, 1, 0, NO_TURN, 0.25f, 0.25f, 0.25f, 4, 0, 0, QueryFilter.ALL, false, null, FLOOR, sweep),
                    "and its own still");
            wall.ignoreTag(FLOOR + 1, false);
            assertTrue(
                    world.sweepBox(
                            0,
                            1,
                            0,
                            NO_TURN,
                            0.25f,
                            0.25f,
                            0.25f,
                            4,
                            0,
                            0,
                            QueryFilter.ALL,
                            false,
                            null,
                            FLOOR + 1,
                            sweep),
                    "until taken back");
        }
    }

    @Test
    void aDestroyedBodysTagsDoNotStayWithItsPlace() {
        try (PhysicsWorld world = world()) {
            floor(world);
            Body ignoring = crate(world, 0, 1);
            ignoring.setIgnoredTag(FLOOR);
            ignoring.ignoreTag(FLOOR + 1, true);
            ignoring.destroy();
            // most likely in the place the destroyed one left: none of its tags
            Body next = crate(world, 0, 1);
            assertEquals(0, next.ignoredTag());
            // tagged in that place: the destroyed one's list is let go there, none of it the next one's
            next.setTag(FLOOR + 9);
            steps(world, 60);
            assertEquals(0.25, y(next), 0.02, "the next body lands on the floor");
        }
    }

    /** A copy elsewhere is made again for a new tag of its own (a client claims its body by it), told the rest as is. */
    @Test
    void aNewOwnTagIsANewCopyAndTheIgnoredOnesAreNot() {
        try (PhysicsWorld world = world()) {
            Body crate = crate(world, 0, 1);
            int shapes = crate.shapesRevision(), tags = crate.tagsRevision();
            crate.setIgnoredTag(FLOOR);
            crate.ignoreTag(FLOOR + 1, true);
            assertEquals(shapes, crate.shapesRevision(), "the ignored ones keep the copy");
            assertEquals(tags + 2, crate.tagsRevision());
            crate.setTag(7);
            assertEquals(shapes + 1, crate.shapesRevision(), "a tag of its own makes it again");
            crate.setTags(7, FLOOR, FLOOR + 1);
            assertEquals(shapes + 1, crate.shapesRevision(), "nothing changed, nothing told");
            assertEquals(tags + 2, crate.tagsRevision());
        }
    }
}
