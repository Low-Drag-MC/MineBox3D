package com.lowdragmc.minebox3d.test.gametest;

import com.lowdragmc.minebox3d.MineBox3D;
import com.lowdragmc.minebox3d.mc.LevelBodies;
import com.lowdragmc.minebox3d.mc.LevelPhysics;
import com.lowdragmc.minebox3d.mc.LevelRewind;
import com.lowdragmc.minebox3d.mc.entity.StepUpOn;
import com.lowdragmc.minebox3d.mc.sync.BodySyncPayload;
import com.lowdragmc.minebox3d.mc.sync.SyncedBodies;
import com.lowdragmc.minebox3d.mc.sync.SyncedBodyEvent;
import com.lowdragmc.minebox3d.physics.Body;
import com.lowdragmc.minebox3d.physics.BodyDef;
import com.lowdragmc.minebox3d.physics.BodyType;
import com.lowdragmc.minebox3d.physics.Geometry;
import com.lowdragmc.minebox3d.physics.RevoluteJointDef;
import com.lowdragmc.minebox3d.physics.ShapeDef;
import com.lowdragmc.minebox3d.physics.WorldDef;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * <b>A client predicting round its own body</b> (EntityStudio doc 61 §3.9), the client's half played on a private
 * physics of the test's own, the server's payloads handed to it by hand: round what predicts, a replica of a body the
 * server simulates is simulated here and one further off still follows the server's states; a server state off from
 * where it was run to by more than Unreal's 10 cm runs the ticks since again from it, one within does not; the
 * predictor's own body has no replica, and the server's word of it is held against the body here.
 */
@GameTestHolder(MineBox3D.MOD_ID)
public final class PredictedReplicaGameTest {

    private PredictedReplicaGameTest() {}

    private static final byte BOX = 2;
    private static final long OWN_TAG = 1L << 62 | 7;
    private static final long OTHER_TAG = 1L << 62 | 8;

    /**
     * A predictor at a fixed place, whose frames are the physics' own ticks; the body tagged {@link #OTHER_TAG}
     * another's.
     */
    private static final class Predicting implements SyncedBodies.Predictor {
        final Vec3 centre;

        @Nullable
        Body own;

        @Override
        public boolean simulates(long tag, @Nullable String name) {
            return tag != OTHER_TAG;
        }

        Predicting(Vec3 centre) {
            this.centre = centre;
        }

        @Override
        public Vec3 centre() {
            return centre;
        }

        @Override
        public long localTickOf(int frame) {
            return frame;
        }

        @Override
        public boolean isOwn(long tag, @Nullable String name) {
            return tag == OWN_TAG;
        }

        @Override
        public Body ownBody() {
            return own;
        }
    }

    private static final class Stage implements AutoCloseable {
        final LevelPhysics physics;
        final Vec3 centre;
        final Predicting predictor;

        Stage(GameTestHelper helper) {
            this(helper, new Vec3(4, 80, 4), true);
        }

        /** What predicts at {@code centre} in the test's frame; a floor of a body under it, or only the blocks. */
        Stage(GameTestHelper helper, Vec3 centre, boolean floor) {
            LevelPhysics created =
                    LevelPhysics.create(helper.getLevel(), new WorldDef().gravity(0, LevelPhysics.GRAVITY, 0));
            if (created == null) {
                throw new IllegalStateException("Box3D is not available");
            }
            physics = created;
            this.centre = helper.absoluteVec(centre);
            if (floor) {
                Body body =
                        physics.createBody(new BodyDef().position(this.centre.x, this.centre.y - 0.5, this.centre.z));
                body.createShape(new ShapeDef(), Geometry.Box.of(30, 0.5f, 30));
            }
            predictor = new Predicting(this.centre);
            physics.sync().setPredictor(predictor);
        }

        /**
         * One tick of the physics. On the server's level its prepare gives the replicas no part: a test that needs
         * that calls {@code sync().beforeSteps} itself.
         */
        void tick() {
            physics.tick();
        }

        void ticks(GameTestHelper helper, int n) {
            for (int i = 0; i < n; i++) {
                tick();
            }
            if (physics.isStopped()) {
                helper.fail("the physics stopped: see the log");
            }
        }

        /** The server's word: a crate of 40 kg at {@code (x, y, z)}, tagged {@code tag}. */
        void spawn(int id, double x, double y, double z, long tag) {
            spawn(
                    id,
                    state(id, x, y, z),
                    tag,
                    new BodySyncPayload.Dynamics(40, 0, 0, 0, new float[] {4, 0, 0, 0, 4, 0, 0, 0, 4}, true));
        }

        void spawn(int id, BodySyncPayload.State state, long tag, BodySyncPayload.Dynamics dynamics) {
            spawn(id, state, tag, dynamics, new long[0]);
        }

        /** ... letting through the entities tagged {@code more} as well. */
        void spawn(int id, BodySyncPayload.State state, long tag, BodySyncPayload.Dynamics dynamics, long[] more) {
            var shape = new BodySyncPayload.SyncedShape(
                    BOX,
                    new float[] {0.4f, 0.4f, 0.4f, 0, 0, 0, 0, 0, 0, 1},
                    -1L,
                    -1L,
                    0,
                    false,
                    0.6f,
                    0,
                    0,
                    StepUpOn.YES);
            physics.sync()
                    .apply(new BodySyncPayload(
                            List.of(new BodySyncPayload.Spawn(
                                    id, "crate", 0, tag, 0, more, List.of(shape), state, dynamics, new Vector3f())),
                            List.of(),
                            new int[0],
                            false,
                            physics.ticks(),
                            BodySyncPayload.NO_FRAME));
        }

        /** The server's word that a body's tags changed. */
        void retag(int id, long tag, long... more) {
            physics.sync()
                    .apply(new BodySyncPayload(
                            List.of(),
                            List.of(),
                            new int[0],
                            false,
                            physics.ticks(),
                            BodySyncPayload.NO_FRAME,
                            List.of(),
                            0,
                            List.of(),
                            List.of(new BodySyncPayload.Retag(id, tag, 0, more))));
        }

        void state(int id, double x, double y, double z, long tick) {
            physics.sync()
                    .apply(new BodySyncPayload(
                            List.of(), List.of(state(id, x, y, z)), new int[0], false, tick, (int) tick));
        }

        static BodySyncPayload.State state(int id, double x, double y, double z) {
            return new BodySyncPayload.State(id, x, y, z, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0);
        }

        @Override
        public void close() {
            physics.sync().setPredictor(null);
            physics.close();
        }
    }

    @GameTest(template = "empty", batch = "minebox3d_predicted", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void roundWhatPredictsAReplicaIsSimulatedHere(GameTestHelper helper) {
        try (Stage stage = new Stage(helper)) {
            Vec3 c = stage.centre;
            stage.spawn(1, c.x, c.y + 3, c.z, 0);
            stage.spawn(2, c.x + 20, c.y + 3, c.z, 0);
            Body near = stage.physics.sync().replica(1),
                    far = stage.physics.sync().replica(2);
            helper.assertTrue(near != null && far != null, "both made");
            // a client's tick: the replicas given their part before the steps (prepare does it only on a client)
            stage.physics.sync().beforeSteps(1 / 20f);
            stage.ticks(helper, 10);
            helper.assertTrue(
                    near.type() == BodyType.DYNAMIC && SyncedBodies.isSimulated(near), "the near one simulated");
            helper.assertTrue(
                    near.position(new Vector3d()).y < c.y + 1,
                    "falling here on its own: " + (near.position(new Vector3d()).y - c.y));
            helper.assertTrue(
                    far.type() == BodyType.KINEMATIC && !SyncedBodies.isSimulated(far), "the far one following");
            helper.assertTrue(far.position(new Vector3d()).y > c.y + 2.9, "where the server last said");
        }
        helper.succeed();
    }

    /**
     * What the server's bodies let through (doc 04 §27) is told on the replica as it is, and on the predictor's own body
     * — with its spawn, when it changes, and when a predictor claims it later — whose own tags stay its maker's.
     */
    @GameTest(template = "empty", batch = "minebox3d_predicted", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void whomABodyLetsThroughReachesItsReplicaAndThePredictorsOwn(GameTestHelper helper) {
        try (Stage stage = new Stage(helper)) {
            Vec3 c = stage.centre;
            // a replica of another body: retagged where it is, not made again
            stage.spawn(2, c.x + 3, c.y + 3, c.z, 0);
            Body replica = stage.physics.sync().replica(2);
            stage.retag(2, 0, 7);
            helper.assertTrue(stage.physics.sync().replica(2) == replica, "the same replica");
            helper.assertTrue(Arrays.equals(replica.moreIgnoredTags(), new long[] {7}), "letting 7 through");
            // the predictor's own body here, with its maker's tags
            Body own = ownBody(stage, c);
            stage.predictor.own = own;
            stage.spawn(1, Stage.state(1, c.x, c.y + 3, c.z), OWN_TAG, dynamics(), new long[] {5});
            helper.assertTrue(Arrays.equals(own.moreIgnoredTags(), new long[] {5}), "with its spawn");
            stage.retag(1, OWN_TAG, 5, 6);
            helper.assertTrue(Arrays.equals(own.moreIgnoredTags(), new long[] {5, 6}), "and when it changes");
            helper.assertTrue(own.tag() == OWN_TAG && own.ignoredTag() == 99, "its own tags its maker's");
            // let go, then claimed by another predictor: its body is told what the replica was
            stage.physics.sync().setPredictor(null);
            Body again = ownBody(stage, c);
            Predicting next = new Predicting(stage.centre);
            next.own = again;
            stage.physics.sync().setPredictor(next);
            helper.assertTrue(
                    Arrays.equals(again.moreIgnoredTags(), new long[] {5, 6}), "a body claiming it later too");
            Body remade = ownBody(stage, c);
            next.own = remade;
            stage.physics.sync().beforeSteps(1 / 20f);
            helper.assertTrue(Arrays.equals(remade.moreIgnoredTags(), new long[] {5, 6}), "its body made again too");
            Predicting third = new Predicting(stage.centre);
            third.own = ownBody(stage, c);
            stage.physics.sync().setPredictor(third);
            stage.physics.sync().beforeSteps(1 / 20f);
            helper.assertTrue(
                    Arrays.equals(third.own.moreIgnoredTags(), new long[] {5, 6}),
                    "and another predictor of it, straight after");
        }
        helper.succeed();
    }

    private static Body ownBody(Stage stage, Vec3 c) {
        Body own = stage.physics.createBody(new BodyDef().type(BodyType.DYNAMIC).position(c.x, c.y + 6, c.z));
        own.createShape(new ShapeDef(), Geometry.Box.of(0.4f, 0.4f, 0.4f));
        own.setTags(OWN_TAG, 99);
        return own;
    }

    private static BodySyncPayload.Dynamics dynamics() {
        return new BodySyncPayload.Dynamics(40, 0, 0, 0, new float[] {4, 0, 0, 0, 4, 0, 0, 0, 4}, true);
    }

    @GameTest(template = "empty", batch = "minebox3d_predicted", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aReplicaSimulatedHereStandsOnTheBlocks(GameTestHelper helper) {
        TestArea.clear(helper, 0, 0, 0, 8, 6, 8);
        for (int x = 0; x <= 8; x++) {
            for (int z = 0; z <= 8; z++) {
                helper.setBlock(new BlockPos(x, 0, z), Blocks.STONE);
            }
        }
        // nothing else here needs terrain: only the replica, once it is simulated, brings the stone in
        try (Stage stage = new Stage(helper, new Vec3(4, 3, 4), false)) {
            Vec3 at = helper.absoluteVec(new Vec3(6.5, 2, 4.5));
            stage.spawn(1, at.x, at.y, at.z, 0);
            Body replica = stage.physics.sync().replica(1);
            helper.assertTrue(replica != null, "made");
            helper.assertFalse(LevelBodies.needsTerrain(replica), "a followed replica brings no terrain");
            stage.physics.sync().beforeSteps(1 / 20f);
            helper.assertTrue(SyncedBodies.isSimulated(replica), "simulated round what predicts");
            helper.assertTrue(LevelBodies.needsTerrain(replica), "and brings the blocks round it");
            stage.ticks(helper, 20);
            // a 0.8 m box on a block's top at y = 1: its middle at 1.4, not through the stone
            double y = replica.position(new Vector3d()).y - helper.absoluteVec(Vec3.ZERO).y;
            helper.assertTrue(Math.abs(y - 1.4) < 0.05, "standing on the stone: " + y);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "minebox3d_predicted", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aServerStateOffFromTheRecordRunsTheTicksAgain(GameTestHelper helper) {
        try (Stage stage = new Stage(helper)) {
            Vec3 c = stage.centre;
            stage.spawn(1, c.x, c.y + 0.4, c.z, 0);
            Body crate = stage.physics.sync().replica(1);
            stage.physics.sync().beforeSteps(1 / 20f);
            stage.ticks(helper, 10);
            long then = stage.physics.ticks() - 3;
            Vector3d recorded = stage.physics.rewind().history().position(then, crate, new Vector3d());
            helper.assertTrue(recorded != null, "the crate recorded round what predicts");

            stage.state(1, recorded.x + 0.05, recorded.y, recorded.z, then);
            stage.tick();
            helper.assertTrue(
                    stage.physics.rewind().resimulations() == 0, "5 cm off: within Unreal's 10, not run again");

            stage.state(1, recorded.x + 0.5, recorded.y, recorded.z, then);
            Vector3d before = crate.position(new Vector3d());
            stage.tick();
            helper.assertTrue(stage.physics.rewind().resimulations() == 1, "half a block off: run again");
            double moved = crate.position(new Vector3d()).x - before.x;
            helper.assertTrue(Math.abs(moved - 0.5) < 0.05, "from where the server said: moved " + moved);
            helper.assertTrue(crate.renderError(new Vector3d()).length() > 0.4, "drawn from where it was, fading");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "minebox3d_predicted", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void itsOwnBodyHasNoReplicaAndIsHeldAgainstTheServers(GameTestHelper helper) {
        try (Stage stage = new Stage(helper)) {
            Vec3 c = stage.centre;
            Body own = stage.physics.createBody(
                    new BodyDef().type(BodyType.DYNAMIC).position(c.x + 1, c.y + 0.4, c.z));
            own.createShape(new ShapeDef().density(100), Geometry.Box.of(0.4f, 0.4f, 0.4f));
            LevelBodies.setNeedsTerrain(own, false);
            stage.predictor.own = own;
            stage.spawn(5, c.x + 1, c.y + 0.4, c.z, OWN_TAG);
            helper.assertTrue(stage.physics.sync().replica(5) == null, "no replica of its own");
            stage.ticks(helper, 10);
            long then = stage.physics.ticks() - 2;
            Vector3d recorded = stage.physics.rewind().history().position(then, own, new Vector3d());
            helper.assertTrue(recorded != null, "its own recorded");
            stage.state(5, recorded.x, recorded.y, recorded.z + 0.3, then);
            stage.tick();
            helper.assertTrue(stage.physics.rewind().resimulations() == 1, "the server's word of it off: run again");
            double moved = own.position(new Vector3d()).z - recorded.z;
            helper.assertTrue(Math.abs(moved - 0.3) < 0.05, "from where the server said: " + moved);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "minebox3d_predicted", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void anotherClientsBodyRoundItIsOnlyFollowed(GameTestHelper helper) {
        try (Stage stage = new Stage(helper)) {
            Vec3 c = stage.centre;
            stage.spawn(1, c.x, c.y + 3, c.z, OTHER_TAG);
            Body other = stage.physics.sync().replica(1);
            stage.physics.sync().beforeSteps(1 / 20f);
            stage.ticks(helper, 5);
            helper.assertTrue(other.type() == BodyType.KINEMATIC && !SyncedBodies.isSimulated(other), "followed");
            helper.assertTrue(other.position(new Vector3d()).y > c.y + 2.9, "where the server said");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "minebox3d_predicted", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void itsOwnBodyComeBeforeItsPredictorIsDroppedForItsOwn(GameTestHelper helper) {
        try (Stage stage = new Stage(helper)) {
            Vec3 c = stage.centre;
            stage.physics.sync().setPredictor(null);
            stage.spawn(5, c.x + 1, c.y + 0.4, c.z, OWN_TAG);
            helper.assertTrue(stage.physics.sync().replica(5) != null, "a replica while nothing predicts");
            Body own = stage.physics.createBody(
                    new BodyDef().type(BodyType.DYNAMIC).position(c.x + 1, c.y + 0.4, c.z));
            own.createShape(new ShapeDef().density(100), Geometry.Box.of(0.4f, 0.4f, 0.4f));
            LevelBodies.setNeedsTerrain(own, false);
            stage.predictor.own = own;
            stage.physics.sync().setPredictor(stage.predictor);
            helper.assertTrue(stage.physics.sync().replica(5) == null, "gone once its predictor comes");
            stage.ticks(helper, 10);
            long then = stage.physics.ticks() - 2;
            Vector3d recorded = stage.physics.rewind().history().position(then, own, new Vector3d());
            helper.assertTrue(recorded != null, "its own recorded");
            stage.state(5, recorded.x, recorded.y, recorded.z + 0.3, then);
            stage.tick();
            helper.assertTrue(
                    stage.physics.rewind().resimulations() == 1, "the server's word of it held against its own");
        }
        helper.succeed();
    }

    /**
     * Its own body let go — a car got out of — is a replica again, where the server last said, and said to have come:
     * the server sent it once, long before, and does not again.
     */
    @GameTest(template = "empty", batch = "minebox3d_predicted", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void itsOwnBodyLetGoIsAReplicaAgainWhereTheServerLastSaid(GameTestHelper helper) {
        List<Body> added = new ArrayList<>();
        Consumer<SyncedBodyEvent.Added> listener = event -> added.add(event.getReplica());
        NeoForge.EVENT_BUS.addListener(SyncedBodyEvent.Added.class, listener);
        try (Stage stage = new Stage(helper)) {
            Vec3 c = stage.centre;
            stage.physics.sync().setPredictor(null);
            stage.spawn(5, c.x + 1, c.y + 0.4, c.z, OWN_TAG);
            Body own = stage.physics.createBody(
                    new BodyDef().type(BodyType.DYNAMIC).position(c.x + 1, c.y + 0.4, c.z));
            own.createShape(new ShapeDef().density(100), Geometry.Box.of(0.4f, 0.4f, 0.4f));
            LevelBodies.setNeedsTerrain(own, false);
            stage.predictor.own = own;
            stage.physics.sync().setPredictor(stage.predictor);
            helper.assertTrue(stage.physics.sync().replica(5) == null, "none while its own");
            stage.ticks(helper, 5);
            stage.state(5, c.x + 4, c.y + 0.4, c.z, stage.physics.ticks() - 2);
            stage.ticks(helper, 2);
            stage.physics.sync().setPredictor(null);
            own.destroy();
            Body replica = stage.physics.sync().replica(5);
            helper.assertTrue(replica != null, "a replica again once let go");
            helper.assertTrue(added.contains(replica), "said to have come");
            helper.assertTrue(replica.type() == BodyType.KINEMATIC && replica.isEnabled(), "followed");
            double x = replica.position(new Vector3d()).x - c.x;
            helper.assertTrue(Math.abs(x - 4) < 0.01, "where the server last said: " + x);
            stage.physics.sync().beforeSteps(1 / 20f);
            stage.ticks(helper, 3);
            x = replica.position(new Vector3d()).x - c.x;
            helper.assertTrue(Math.abs(x - 4) < 0.01, "and held there: " + x);
        } finally {
            NeoForge.EVENT_BUS.unregister(listener);
        }
        helper.succeed();
    }

    /** Its own body sent while it was its own — come into its view in a car — is a replica once let go. */
    @GameTest(template = "empty", batch = "minebox3d_predicted", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void itsOwnBodySentWhileItsOwnIsAReplicaOnceLetGo(GameTestHelper helper) {
        try (Stage stage = new Stage(helper)) {
            Vec3 c = stage.centre;
            Body own = stage.physics.createBody(
                    new BodyDef().type(BodyType.DYNAMIC).position(c.x + 1, c.y + 0.4, c.z));
            own.createShape(new ShapeDef().density(100), Geometry.Box.of(0.4f, 0.4f, 0.4f));
            LevelBodies.setNeedsTerrain(own, false);
            stage.predictor.own = own;
            stage.spawn(5, c.x + 1, c.y + 0.4, c.z, OWN_TAG);
            stage.ticks(helper, 5);
            stage.state(5, c.x + 4, c.y + 0.4, c.z, stage.physics.ticks() - 2);
            Predicting again = new Predicting(c);
            again.own = own;
            stage.physics.sync().setPredictor(again);
            helper.assertTrue(stage.physics.sync().replica(5) == null, "still its own to the next that claims it");
            stage.physics.sync().setPredictor(null);
            own.destroy();
            Body replica = stage.physics.sync().replica(5);
            helper.assertTrue(replica != null, "a replica once let go");
            double x = replica.position(new Vector3d()).x - c.x;
            helper.assertTrue(Math.abs(x - 4) < 0.01, "where the server last said: " + x);
        }
        helper.succeed();
    }

    /**
     * A replica simulated here moves as the server's body does — weightless, damped, its rotation fixed — and one whose
     * state says it touches what this client lacks, or is held by joints it is not held by here, is only followed.
     */
    @GameTest(template = "empty", batch = "minebox3d_predicted", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aReplicaIsSimulatedHereOnlyAsTheServersMoves(GameTestHelper helper) {
        try (Stage stage = new Stage(helper)) {
            Vec3 c = stage.centre;
            float[] inertia = {4, 0, 0, 0, 4, 0, 0, 0, 4};
            stage.spawn(
                    1,
                    Stage.state(1, c.x, c.y + 3, c.z),
                    0,
                    new BodySyncPayload.Dynamics(40, 0, 0, 0, inertia, true, 0.5f, 0.25f, 0, true));
            stage.spawn(
                    2,
                    new BodySyncPayload.State(2, c.x + 2, c.y + 3, c.z, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0, false, 0),
                    0,
                    new BodySyncPayload.Dynamics(40, 0, 0, 0, inertia, true));
            stage.spawn(
                    3,
                    new BodySyncPayload.State(3, c.x - 2, c.y + 3, c.z, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0, true, 1),
                    0,
                    new BodySyncPayload.Dynamics(40, 0, 0, 0, inertia, true));
            Body weightless = stage.physics.sync().replica(1),
                    lacking = stage.physics.sync().replica(2),
                    held = stage.physics.sync().replica(3);
            stage.physics.sync().beforeSteps(1 / 20f);
            stage.ticks(helper, 10);
            helper.assertTrue(SyncedBodies.isSimulated(weightless), "simulated here");
            helper.assertTrue(
                    weightless.gravityScale() == 0
                            && weightless.linearDamping() == 0.5f
                            && weightless.angularDamping() == 0.25f
                            && weightless.isFixedRotation(),
                    "moving as the server's body: " + weightless.gravityScale() + " " + weightless.isFixedRotation());
            helper.assertTrue(weightless.position(new Vector3d()).y > c.y + 2.9, "weightless, it floats as there");
            helper.assertTrue(
                    !SyncedBodies.isSimulated(lacking) && lacking.type() == BodyType.KINEMATIC,
                    "touching what is not here: followed");
            helper.assertTrue(
                    !SyncedBodies.isSimulated(held) && held.type() == BodyType.KINEMATIC,
                    "held by a joint it is not held by here: followed");
        }
        helper.succeed();
    }

    /** A replica simulated with a fixed rotation turns as the server's body again once it is only followed. */
    @GameTest(template = "empty", batch = "minebox3d_predicted", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aFixedRotationReplicaFollowedAgainTurnsAsTheServers(GameTestHelper helper) {
        try (Stage stage = new Stage(helper)) {
            Vec3 c = stage.centre;
            float[] inertia = {4, 0, 0, 0, 4, 0, 0, 0, 4};
            stage.spawn(
                    1,
                    Stage.state(1, c.x, c.y + 3, c.z),
                    0,
                    new BodySyncPayload.Dynamics(40, 0, 0, 0, inertia, true, 0, 0, 0, true));
            Body replica = stage.physics.sync().replica(1);
            stage.physics.sync().beforeSteps(1 / 20f);
            helper.assertTrue(SyncedBodies.isSimulated(replica) && replica.isFixedRotation(), "simulated, not turning");

            // touching what this client has not got: followed from the next state on, turned a quarter about y
            Quaternionf quarter = new Quaternionf().rotationY((float) (Math.PI / 2));
            BodySyncPayload.State turned = new BodySyncPayload.State(
                    1, c.x, c.y + 3, c.z, quarter.x, quarter.y, quarter.z, quarter.w, 0, 0, 0, 0, 0, 0, false, 0);
            for (int i = 0; i < 5; i++) {
                stage.physics
                        .sync()
                        .apply(new BodySyncPayload(
                                List.of(), List.of(turned), new int[0], false, stage.physics.ticks(), (int)
                                        stage.physics.ticks()));
                stage.physics.sync().beforeSteps(1 / 20f);
                stage.ticks(helper, 1);
            }
            helper.assertTrue(!SyncedBodies.isSimulated(replica), "followed");
            float angle = replica.rotation(new Quaternionf()).angle();
            helper.assertTrue(Math.abs(angle - Math.PI / 2) < 0.05, "turned as the server's: " + angle);
        }
        helper.succeed();
    }

    /**
     * How a body moves changed on the server — its gravity, its damping — is put on its replica where it is, not the
     * replica made again; and the joints the predictor's own body holds a replica by (standing on it) are not what
     * keeps it from being simulated here — the server's count leaves them out too.
     */
    @GameTest(template = "empty", batch = "minebox3d_predicted", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aTuningIsPutOnTheReplicaAndItsOwnJointsDoNotCount(GameTestHelper helper) {
        try (Stage stage = new Stage(helper)) {
            Vec3 c = stage.centre;
            float[] inertia = {4, 0, 0, 0, 4, 0, 0, 0, 4};
            stage.spawn(
                    1, Stage.state(1, c.x, c.y + 3, c.z), 0, new BodySyncPayload.Dynamics(40, 0, 0, 0, inertia, true));
            Body crate = stage.physics.sync().replica(1);
            stage.physics.sync().beforeSteps(1 / 20f);
            helper.assertTrue(SyncedBodies.isSimulated(crate) && crate.gravityScale() == 1, "simulated, falling");
            stage.physics
                    .sync()
                    .apply(new BodySyncPayload(
                            List.of(),
                            List.of(),
                            new int[0],
                            false,
                            stage.physics.ticks(),
                            BodySyncPayload.NO_FRAME,
                            List.of(new BodySyncPayload.Tuning(
                                    1, new BodySyncPayload.Dynamics(40, 0, 0, 0, inertia, true, 0.5f, 0, 0, false)))));
            helper.assertTrue(stage.physics.sync().replica(1) == crate, "the same replica");
            helper.assertTrue(crate.gravityScale() == 0 && crate.linearDamping() == 0.5f, "moving as the server's now");

            // held on the server by a joint this client has not got, and here by its own body standing on it: that
            // joint is its own body's, not the one the server counts — followed
            stage.spawn(
                    2,
                    new BodySyncPayload.State(2, c.x + 3, c.y + 3, c.z, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0, true, 1),
                    0,
                    new BodySyncPayload.Dynamics(40, 0, 0, 0, inertia, true));
            Body held = stage.physics.sync().replica(2);
            Body own = stage.physics.createBody(
                    new BodyDef().type(BodyType.DYNAMIC).position(c.x + 3, c.y + 4, c.z));
            own.createShape(new ShapeDef().density(100), Geometry.Box.of(0.3f, 0.3f, 0.3f));
            LevelBodies.setNeedsTerrain(own, false);
            stage.predictor.own = own;
            stage.physics.world().createJoint(new RevoluteJointDef().bodies(held, own));
            stage.physics.sync().beforeSteps(1 / 20f);
            helper.assertTrue(
                    !SyncedBodies.isSimulated(held), "its own body's joint is not the one the server holds it by");
        }
        helper.succeed();
    }

    /**
     * A predictor that comes after another — its tree made again — finds its own body, sent while the first one was.
     */
    @GameTest(template = "empty", batch = "minebox3d_predicted", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aPredictorAfterAnotherFindsItsOwnBody(GameTestHelper helper) {
        try (Stage stage = new Stage(helper)) {
            Vec3 c = stage.centre;
            Body own = stage.physics.createBody(
                    new BodyDef().type(BodyType.DYNAMIC).position(c.x + 1, c.y + 0.4, c.z));
            own.createShape(new ShapeDef().density(100), Geometry.Box.of(0.4f, 0.4f, 0.4f));
            LevelBodies.setNeedsTerrain(own, false);
            stage.predictor.own = own;
            stage.spawn(5, c.x + 1, c.y + 0.4, c.z, OWN_TAG);
            Predicting again = new Predicting(c);
            again.own = own;
            stage.physics.sync().setPredictor(again);
            helper.assertTrue(stage.physics.sync().replica(5) == null, "still no replica of its own");
            stage.ticks(helper, 10);
            long then = stage.physics.ticks() - 2;
            Vector3d recorded = stage.physics.rewind().history().position(then, own, new Vector3d());
            helper.assertTrue(recorded != null, "its own recorded");
            stage.state(5, recorded.x, recorded.y, recorded.z + 0.3, then);
            stage.tick();
            helper.assertTrue(
                    stage.physics.rewind().resimulations() == 1, "the server's word of it held against its own");
        }
        helper.succeed();
    }

    /** A body of the client's own, a crate's size, where nothing else is. */
    private static Body standInBody(Stage stage, double x, double y, double z) {
        Body body =
                stage.physics.createBody(new BodyDef().type(BodyType.DYNAMIC).position(x, y, z));
        body.createShape(new ShapeDef().density(100), Geometry.Box.of(0.4f, 0.4f, 0.4f));
        LevelBodies.setNeedsTerrain(body, false);
        return body;
    }

    /**
     * A body standing in for another's (EntityStudio doc 61 §3.16): the replica out of the simulation and its record,
     * said to have gone; the server's word of the body held against the stand-in; let go, the replica back where the
     * server last said, said to have come.
     */
    @GameTest(template = "empty", batch = "minebox3d_predicted", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aStandInTakesTheReplicasPlaceUntilLetGo(GameTestHelper helper) {
        List<Body> added = new ArrayList<>(), removed = new ArrayList<>();
        Consumer<SyncedBodyEvent.Added> onAdded = event -> added.add(event.getReplica());
        Consumer<SyncedBodyEvent.Removed> onRemoved = event -> removed.add(event.getReplica());
        NeoForge.EVENT_BUS.addListener(SyncedBodyEvent.Added.class, onAdded);
        NeoForge.EVENT_BUS.addListener(SyncedBodyEvent.Removed.class, onRemoved);
        try (Stage stage = new Stage(helper)) {
            Vec3 c = stage.centre;
            stage.spawn(1, c.x + 1, c.y + 0.4, c.z, OTHER_TAG);
            Body replica = stage.physics.sync().replica(1);
            stage.physics.sync().beforeSteps(1 / 20f);
            stage.ticks(helper, 3);
            helper.assertTrue(
                    stage.physics.rewind().history().has(stage.physics.ticks(), replica), "the followed one recorded");

            Body standIn = standInBody(stage, c.x + 1, c.y + 0.4, c.z);
            stage.physics.sync().standIn(OTHER_TAG, "crate", standIn);
            helper.assertTrue(stage.physics.sync().replica(1) == null, "no replica while it stands in");
            helper.assertTrue(removed.contains(replica) && !replica.isEnabled(), "said to have gone, out of it");
            helper.assertTrue(SyncedBodies.isStandIn(standIn), "standing in");
            // what stands on it or is pushed into it is told to the server by its number, and placed on it
            helper.assertTrue(SyncedBodies.networkId(standIn) == 1, "the body it stands for named by it");
            helper.assertTrue(stage.physics.sync().bodyFor(1) == standIn, "the body here for that number");
            helper.assertTrue(
                    !stage.physics.rewind().history().bodies().contains(replica)
                            && stage.physics.rewind().history().has(stage.physics.ticks(), standIn),
                    "its record the stand-in's now");

            stage.ticks(helper, 5);
            long then = stage.physics.ticks() - 2;
            Vector3d recorded = stage.physics.rewind().history().position(then, standIn, new Vector3d());
            helper.assertTrue(recorded != null, "the stand-in recorded");
            stage.state(1, recorded.x, recorded.y, recorded.z + 0.3, then);
            stage.tick();
            helper.assertTrue(
                    stage.physics.rewind().resimulations() == 1, "the server's word held against the stand-in");
            double moved = standIn.position(new Vector3d()).z - recorded.z;
            helper.assertTrue(Math.abs(moved - 0.3) < 0.05, "run again from where the server said: " + moved);

            // run on ahead of the server's word, as a stand-in is: where it was run is not the replica's. Beside it a
            // body of the client's own, held, for a run to have something to run
            standInBody(stage, c.x - 3, c.y + 0.4, c.z - 3);
            standIn.setLinearVelocity(3, 0, 0);
            stage.ticks(helper, 3);
            stage.physics.sync().stopStandingIn(standIn);
            standIn.destroy();
            helper.assertTrue(stage.physics.sync().replica(1) == replica, "the replica back");
            helper.assertTrue(added.contains(replica) && replica.isEnabled(), "said to have come, in it again");
            Vector3d back = replica.position(new Vector3d());
            helper.assertTrue(
                    Math.abs(back.z - c.z - 0.3) < 0.01 && Math.abs(back.x - recorded.x) < 0.01,
                    "where the server last said: " + back.sub(c.x, c.y, c.z));
            helper.assertTrue(!SyncedBodies.isStandIn(standIn), "standing in no more");
            helper.assertTrue(
                    SyncedBodies.networkId(replica) == 1 && stage.physics.sync().bodyFor(1) == replica,
                    "the number the replica's again");
            helper.assertTrue(
                    !stage.physics.rewind().history().bodies().contains(replica),
                    "the stand-in's record not the replica's");

            // a run this very tick, asked by something else: the replica stays where the server said, not taken along
            // where the stand-in was run
            int runs = stage.physics.rewind().resimulations();
            stage.physics.rewind().requestResimulation(stage.physics.ticks() - 1);
            stage.tick();
            helper.assertTrue(stage.physics.rewind().resimulations() == runs + 1, "run again");
            double x = replica.position(new Vector3d()).x - recorded.x;
            helper.assertTrue(Math.abs(x) < 0.01, "the replica where the server said: " + x);
        } finally {
            NeoForge.EVENT_BUS.unregister(onAdded);
            NeoForge.EVENT_BUS.unregister(onRemoved);
        }
        helper.succeed();
    }

    /**
     * A stand-in starts where the server last said the body was, run on to now with the bubble — not where the server
     * was a round trip ago, nor where its maker put it.
     */
    @GameTest(template = "empty", batch = "minebox3d_predicted", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aStandInStartsWhereTheServerSaidRunOnToNow(GameTestHelper helper) {
        try (Stage stage = new Stage(helper)) {
            Vec3 c = stage.centre;
            stage.spawn(1, c.x, c.y + 0.4, c.z, OTHER_TAG);
            stage.physics.sync().beforeSteps(1 / 20f);
            stage.ticks(helper, 6);
            // flying along x at 2 m/s as of three ticks ago, high above the floor: nothing slows it but gravity
            long then = stage.physics.ticks() - 3;
            stage.physics
                    .sync()
                    .apply(new BodySyncPayload(
                            List.of(),
                            List.of(new BodySyncPayload.State(1, c.x + 1, c.y + 6, c.z, 0, 0, 0, 1, 2, 0, 0, 0, 0, 0)),
                            new int[0],
                            false,
                            then,
                            (int) then));
            Body standIn = standInBody(stage, c.x + 5, c.y + 3, c.z + 5);
            stage.physics.sync().standIn(OTHER_TAG, "crate", standIn);
            int before = stage.physics.rewind().resimulations();
            stage.tick();
            helper.assertTrue(stage.physics.rewind().resimulations() == before + 1, "the ticks since run again");
            Vector3d at = standIn.position(new Vector3d());
            // three ticks run again and this one: four at 2 m/s, falling meanwhile (one tick would be 0.1 and 0.05)
            double x = at.x - c.x;
            double fell = c.y + 6 - at.y;
            helper.assertTrue(Math.abs(x - 1.4) < 0.02, "run on from where the server said: " + x);
            helper.assertTrue(fell > 0.5 && fell < 1, "falling all the while: " + fell);
            helper.assertTrue(Math.abs(at.z - c.z) < 0.01, "not where its maker put it: " + (at.z - c.z));
        }
        helper.succeed();
    }

    /**
     * Taken in on a tick something else asks to run again from further back: the stand-in is in that run, where the
     * replica it took over was recorded and then where the server said — whether the replica was recorded then or
     * never (far off till now), when it comes into the run at the server's tick. Not left where its maker put it.
     */
    @GameTest(template = "empty", batch = "minebox3d_predicted", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aStandInIsInARunFromFurtherBack(GameTestHelper helper) {
        for (boolean recorded : new boolean[] {true, false}) {
            try (Stage stage = new Stage(helper)) {
                Vec3 c = stage.centre;
                stage.spawn(1, recorded ? c.x : c.x + 30, c.y + 0.4, c.z, OTHER_TAG);
                stage.physics.sync().beforeSteps(1 / 20f);
                stage.ticks(helper, 8);
                long then = stage.physics.ticks() - 3;
                Body replica = stage.physics.sync().replica(1);
                helper.assertTrue(
                        stage.physics.rewind().history().has(then - 3, replica) == recorded,
                        "recorded before: " + recorded);
                stage.physics
                        .sync()
                        .apply(new BodySyncPayload(
                                List.of(),
                                List.of(new BodySyncPayload.State(
                                        1, c.x + 1, c.y + 6, c.z, 0, 0, 0, 1, 2, 0, 0, 0, 0, 0)),
                                new int[0],
                                false,
                                then,
                                (int) then));
                Body standIn = standInBody(stage, c.x + 5, c.y + 3, c.z + 5);
                stage.physics.sync().standIn(OTHER_TAG, "crate", standIn);
                stage.physics.rewind().requestResimulation(then - 2);
                int before = stage.physics.rewind().resimulations();
                stage.tick();
                helper.assertTrue(stage.physics.rewind().resimulations() == before + 1, "one run, from further back");
                Vector3d early = stage.physics.rewind().history().position(then - 2, standIn, new Vector3d());
                helper.assertTrue(
                        recorded ? early != null && Math.abs(early.x - c.x) < 0.05 : early == null,
                        "run from where the replica was then (" + recorded + "): " + early);
                Vector3d at = standIn.position(new Vector3d());
                double x = at.x - c.x;
                helper.assertTrue(
                        Math.abs(x - 1.4) < 0.02, "run on from where the server said (" + recorded + "): " + x);
                helper.assertTrue(
                        Math.abs(at.z - c.z) < 0.01, "not where its maker put it (" + recorded + "): " + (at.z - c.z));
            }
        }
        helper.succeed();
    }

    /** Let go and taken in again before the server says more: the new one starts from the newest word, not an older. */
    @GameTest(template = "empty", batch = "minebox3d_predicted", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aStandInMadeAgainStartsFromTheNewestWord(GameTestHelper helper) {
        try (Stage stage = new Stage(helper)) {
            Vec3 c = stage.centre;
            stage.spawn(1, c.x, c.y + 0.4, c.z, OTHER_TAG);
            stage.physics.sync().beforeSteps(1 / 20f);
            stage.ticks(helper, 3);
            Body first = standInBody(stage, c.x, c.y + 0.4, c.z);
            stage.physics.sync().standIn(OTHER_TAG, "crate", first);
            stage.ticks(helper, 3);
            long then = stage.physics.ticks() - 1;
            stage.state(1, c.x + 2, c.y + 0.4, c.z, then);
            stage.physics.sync().stopStandingIn(first);
            first.destroy();

            Body second = standInBody(stage, c.x - 5, c.y + 3, c.z);
            stage.physics.sync().standIn(OTHER_TAG, "crate", second);
            stage.tick();
            double x = second.position(new Vector3d()).x - c.x;
            helper.assertTrue(Math.abs(x - 2) < 0.05, "from the word said while the first stood in: " + x);
        }
        helper.succeed();
    }

    /** One whose server state no predictor could place is put where the server last said, nothing run again. */
    @GameTest(template = "empty", batch = "minebox3d_predicted", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aStandInWithNothingToRunAgainStartsWhereTheServerSaid(GameTestHelper helper) {
        try (Stage stage = new Stage(helper)) {
            Vec3 c = stage.centre;
            stage.spawn(1, c.x + 2, c.y + 0.4, c.z, OTHER_TAG);
            Body standIn = standInBody(stage, c.x - 3, c.y + 3, c.z);
            int before = stage.physics.rewind().resimulations();
            stage.physics.sync().standIn(OTHER_TAG, "crate", standIn);
            stage.tick();
            helper.assertTrue(stage.physics.rewind().resimulations() == before, "nothing run again");
            double x = standIn.position(new Vector3d()).x - c.x;
            helper.assertTrue(Math.abs(x - 2) < 0.05, "where the server said: " + x);
        }
        helper.succeed();
    }

    /**
     * The body sent afresh while stood in for, or only once a stand-in is there, waits as a replica put away; one whose
     * stand-in went without a word comes back.
     */
    @GameTest(template = "empty", batch = "minebox3d_predicted", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aStandInKeepsItsBodySentAfreshOrLaterAndGivesItBackWhenGone(GameTestHelper helper) {
        List<Body> added = new ArrayList<>();
        Consumer<SyncedBodyEvent.Added> onAdded = event -> added.add(event.getReplica());
        NeoForge.EVENT_BUS.addListener(SyncedBodyEvent.Added.class, onAdded);
        try (Stage stage = new Stage(helper)) {
            Vec3 c = stage.centre;
            Body standIn = standInBody(stage, c.x + 1, c.y + 0.4, c.z);
            stage.physics.sync().standIn(OTHER_TAG, "crate", standIn);
            stage.spawn(1, c.x + 1, c.y + 0.4, c.z, OTHER_TAG);
            helper.assertTrue(stage.physics.sync().replica(1) == null, "sent after: put away");
            helper.assertTrue(added.isEmpty(), "never said to have come");
            stage.spawn(1, c.x + 2, c.y + 0.4, c.z, OTHER_TAG);
            helper.assertTrue(stage.physics.sync().replica(1) == null, "sent afresh: put away again");
            helper.assertTrue(added.isEmpty(), "and not said to have come either");

            standIn.destroy();
            stage.physics.sync().beforeSteps(1 / 20f);
            Body replica = stage.physics.sync().replica(1);
            helper.assertTrue(replica != null && added.contains(replica), "its stand-in gone: the replica back");
            double x = replica.position(new Vector3d()).x - c.x;
            helper.assertTrue(Math.abs(x - 2) < 0.01, "as last sent: " + x);
        } finally {
            NeoForge.EVENT_BUS.unregister(onAdded);
        }
        helper.succeed();
    }

    /**
     * The server retagging a body stood in for: on the replica put away, whom the stand-in lets through as the server's
     * body does, and the body sent afresh under its new tag still waits for the stand-in.
     */
    @GameTest(template = "empty", batch = "minebox3d_predicted", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aRetagReachesTheStandInAndTheReplicaItKeeps(GameTestHelper helper) {
        try (Stage stage = new Stage(helper)) {
            Vec3 c = stage.centre;
            stage.spawn(1, c.x + 1, c.y + 0.4, c.z, OTHER_TAG);
            Body replica = stage.physics.sync().replica(1);
            Body standIn = standInBody(stage, c.x + 1, c.y + 0.4, c.z);
            stage.physics.sync().standIn(OTHER_TAG, "crate", standIn);
            long retagged = 1L << 62 | 9;
            stage.retag(1, retagged, 42L);
            helper.assertTrue(
                    replica.tag() == retagged && Arrays.equals(replica.moreIgnoredTags(), new long[] {42L}),
                    "the replica kept retagged");
            helper.assertTrue(
                    Arrays.equals(standIn.moreIgnoredTags(), new long[] {42L}), "the stand-in lets the same through");
            stage.spawn(1, c.x + 2, c.y + 0.4, c.z, retagged);
            helper.assertTrue(
                    stage.physics.sync().replica(1) == null
                            && stage.physics.sync().bodyFor(1) == standIn,
                    "sent afresh under its new tag: still stood in for");
        }
        helper.succeed();
    }

    /**
     * The server's word of a body stood in for, with no frame of the predictor's to hold it against: nothing run again
     * from it, the stand-in run on as it was; kept, where the replica comes back to.
     */
    @GameTest(template = "empty", batch = "minebox3d_predicted", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aStandInsWordWithNoFrameIsKeptNotHeldAgainstIt(GameTestHelper helper) {
        try (Stage stage = new Stage(helper)) {
            Vec3 c = stage.centre;
            stage.spawn(1, c.x + 1, c.y + 0.4, c.z, OTHER_TAG);
            stage.physics.sync().beforeSteps(1 / 20f);
            stage.ticks(helper, 3);
            Body replica = stage.physics.sync().replica(1);
            Body standIn = standInBody(stage, c.x + 1, c.y + 0.4, c.z);
            stage.physics.sync().standIn(OTHER_TAG, "crate", standIn);
            stage.tick();
            int before = stage.physics.rewind().resimulations();
            stage.physics
                    .sync()
                    .apply(new BodySyncPayload(
                            List.of(),
                            List.of(Stage.state(1, c.x + 3, c.y + 0.4, c.z)),
                            new int[0],
                            false,
                            stage.physics.ticks(),
                            BodySyncPayload.NO_FRAME));
            stage.tick();
            helper.assertTrue(stage.physics.rewind().resimulations() == before, "nothing run again");
            double x = standIn.position(new Vector3d()).x - c.x;
            helper.assertTrue(Math.abs(x - 1) < 0.05, "the stand-in run on as it was: " + x);
            stage.physics.sync().stopStandingIn(standIn);
            standIn.destroy();
            x = replica.position(new Vector3d()).x - c.x;
            helper.assertTrue(Math.abs(x - 3) < 0.01, "the replica back where that word said: " + x);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "minebox3d_predicted", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void withNothingPredictingTheReplicasFollowAsEver(GameTestHelper helper) {
        try (Stage stage = new Stage(helper)) {
            Vec3 c = stage.centre;
            stage.spawn(1, c.x, c.y + 3, c.z, 0);
            Body crate = stage.physics.sync().replica(1);
            stage.physics.sync().setPredictor(null);
            stage.physics.sync().beforeSteps(1 / 20f);
            stage.ticks(helper, 5);
            helper.assertTrue(crate.type() == BodyType.KINEMATIC, "following");
            helper.assertTrue(crate.position(new Vector3d()).y > c.y + 2.9, "where the server said");
            helper.assertTrue(!stage.physics.rewind().isWatching(), "and nothing held");
            helper.assertTrue(LevelRewind.BUBBLE_RADIUS > 0, "the bubble's");
        }
        helper.succeed();
    }
}
