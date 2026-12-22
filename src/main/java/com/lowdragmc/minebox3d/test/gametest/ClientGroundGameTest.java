package com.lowdragmc.minebox3d.test.gametest;

import com.lowdragmc.minebox3d.MineBox3D;
import com.lowdragmc.minebox3d.mc.LevelBodies;
import com.lowdragmc.minebox3d.mc.LevelPhysics;
import com.lowdragmc.minebox3d.physics.Body;
import com.lowdragmc.minebox3d.physics.BodyDef;
import com.lowdragmc.minebox3d.physics.BodyType;
import com.lowdragmc.minebox3d.physics.Geometry;
import com.lowdragmc.minebox3d.physics.ShapeDef;
import java.util.ArrayDeque;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundMoveVehiclePacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.stats.Stats;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.animal.horse.Horse;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3d;

/**
 * <b>What a client moves stands on a body to the server too</b> (design doc {@code 04-entities-and-bodies.md} §29): the
 * server takes the client's word on bodies, so its own run of the player falls through them. A player whose client says
 * it is on the ground, a body at its feet, is on the ground as on a block — standing still, landing at speed, on a lift
 * its client sees late, out of a glide; one whose client says it is not, or with no body there, or thrown up, is not.
 * What a player steers lands on bodies as on blocks: it does not gather a fall going down them.
 *
 * <p>The players are mock ones: their packets and their connection's ticks are the test's to give.
 */
@GameTestHolder(MineBox3D.MOD_ID)
public final class ClientGroundGameTest {

    /** a player's client, played by the test */
    private static final class Client {
        final ServerPlayer player;

        @SuppressWarnings("removal")
        Client(GameTestHelper helper, double x, double y, double z) {
            player = helper.makeMockServerPlayerInLevel();
            player.setGameMode(GameType.SURVIVAL);
            putAt(helper.absoluteVec(new Vec3(x, y, z)));
        }

        /** Teleported there, its client having heard of it, and of every teleport before. */
        void putAt(Vec3 at) {
            player.connection.teleport(at.x, at.y, at.z, 0, 0);
            arrive();
        }

        void arrive() {
            for (int id = 0; id < 40; id++) {
                if (!waits()) {
                    return;
                }
                player.connection.handleAcceptTeleportPacket(new ServerboundAcceptTeleportationPacket(id));
            }
        }

        /** Whether the server waits for its client to hear of a teleport: it takes no move of it then. */
        private boolean waits() {
            float yaw = player.getYRot();
            float other = yaw == 45 ? 46 : 45;
            player.connection.handleMovePlayer(new ServerboundMovePlayerPacket.Rot(other, 0, false));
            boolean waits = player.getYRot() != other;
            if (!waits) {
                player.connection.handleMovePlayer(new ServerboundMovePlayerPacket.Rot(yaw, 0, false));
            }
            return waits;
        }

        void says(Vec3 at, boolean onGround) {
            player.connection.handleMovePlayer(new ServerboundMovePlayerPacket.Pos(at.x, at.y, at.z, onGround));
        }

        void says(boolean onGround) {
            player.connection.handleMovePlayer(new ServerboundMovePlayerPacket.StatusOnly(onGround));
        }

        void tick() {
            player.connection.tick();
        }

        void gone() {
            player.server.getPlayerList().remove(player);
        }
    }

    private static LevelPhysics physics(GameTestHelper helper) {
        LevelPhysics physics = LevelPhysics.of(helper.getLevel());
        if (physics == null) {
            helper.fail("Box3D is not available: physics could not start");
        }
        return physics;
    }

    /** A box, its top at {@code top}. */
    private static Body floor(GameTestHelper helper, BodyType type, double x, double top, double z, float hy) {
        Vec3 at = helper.absoluteVec(new Vec3(x, top - hy, z));
        Body body = physics(helper).createBody(new BodyDef().type(type).position(at.x, at.y, at.z));
        body.createShape(new ShapeDef(), Geometry.Box.of(1.5f, hy, 1.5f));
        return body;
    }

    private static void area(GameTestHelper helper) {
        TestArea.clear(helper, -1, 0, -1, 9, 14, 4);
    }

    private static void near(GameTestHelper helper, double got, double want, String what) {
        helper.assertTrue(Math.abs(got - want) < 1.0e-6, what + ": " + got + ", not " + want);
    }

    @GameTest(template = "empty", batch = "minebox3d_client_ground_still")
    @PrefixGameTestTemplate(false)
    public static void aPlayerStandingOnABodyIsOnTheGroundAsOnABlock(GameTestHelper helper) {
        area(helper);
        Body body = floor(helper, BodyType.STATIC, 1.5, 3, 1.5, 0.25f);
        helper.setBlock(new BlockPos(6, 2, 1), Blocks.STONE);
        Client onBody = new Client(helper, 1.5, 3, 1.5), onBlock = new Client(helper, 6.5, 3, 1.5);
        Vec3 stood = onBody.player.position();
        onBody.says(true);
        onBlock.says(true);
        // its client says nothing more while it stands still but where it is, once a second
        for (int i = 0; i < 60; i++) {
            onBody.tick();
            onBlock.tick();
            if (i > 0) {
                helper.assertTrue(onBlock.player.onGround(), "on the block, tick " + i);
                helper.assertTrue(onBody.player.onGround(), "on the body, tick " + i);
            }
            near(
                    helper,
                    onBody.player.getDeltaMovement().y,
                    onBlock.player.getDeltaMovement().y,
                    "the speed down, as on the block, tick " + i);
            near(helper, onBody.player.position().distanceTo(stood), 0, "where it stood, tick " + i);
        }
        near(helper, onBody.player.fallDistance, 0, "no fall gathered");

        // walking on it, as on the block
        for (int i = 1; i <= 8; i++) {
            onBody.says(stood.add(0.1 * i, 0, 0), true);
            onBody.tick();
            helper.assertTrue(onBody.player.onGround(), "walking on the body, step " + i);
            near(helper, onBody.player.getX(), stood.x + 0.1 * i, "where its client walked it");
        }
        // sneaking on it, nothing of it is held back
        onBody.player.setShiftKeyDown(true);
        for (int i = 7; i >= 0; i--) {
            onBody.says(stood.add(0.1 * i, 0, 0), true);
            onBody.tick();
            helper.assertTrue(onBody.player.onGround(), "sneaking on the body, step " + i);
            near(helper, onBody.player.getX(), stood.x + 0.1 * i, "where its client sneaked it");
        }
        body.destroy();
        onBody.gone();
        onBlock.gone();
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "minebox3d_client_ground_landing")
    @PrefixGameTestTemplate(false)
    public static void aPlayerLandingAtSpeedOnABodyIsHeldUpAtOnce(GameTestHelper helper) {
        area(helper);
        // thin, with lava below: falling through, the server's run would touch it
        Body body = floor(helper, BodyType.STATIC, 1.5, 5, 1.5, 0.05f);
        helper.setBlock(new BlockPos(1, 1, 1), Blocks.LAVA);
        Client client = new Client(helper, 1.5, 5, 1.5);
        client.player.setDeltaMovement(0, -3.9, 0);
        client.says(true);
        client.tick();
        helper.assertTrue(client.player.onGround(), "on the ground the tick it lands");
        near(helper, client.player.getDeltaMovement().y, -0.08 * 0.98F, "its fall ended");
        helper.assertFalse(client.player.isOnFire(), "it did not dip into what is below");

        client.player.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.ELYTRA));
        client.player.startFallFlying();
        client.player.setOnGround(false); // or the glide ends before it moves
        client.player.setDeltaMovement(0, -0.5, 0);
        client.tick();
        helper.assertFalse(client.player.isFallFlying(), "a glide ends on a body as on a block");
        body.destroy();
        client.gone();
        helper.setBlock(new BlockPos(1, 1, 1), Blocks.AIR);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "minebox3d_client_ground_not")
    @PrefixGameTestTemplate(false)
    public static void aPlayerIsNotOnABodyItsClientOrTheLevelSaysItIsNotOn(GameTestHelper helper) {
        area(helper);
        Body body = floor(helper, BodyType.STATIC, 1.5, 3, 1.5, 0.25f);
        Client client = new Client(helper, 1.5, 3, 1.5);
        ServerPlayer player = client.player;

        client.says(false);
        client.tick();
        client.tick();
        helper.assertFalse(player.onGround(), "its client says it is in the air: over a body, it is");
        helper.assertTrue(player.getDeltaMovement().y < -0.1, "and falls");

        client.says(true);
        client.tick();
        helper.assertTrue(player.onGround(), "on the body");
        // thrown up before its client has heard of it: as on a block, it goes up
        player.setDeltaMovement(0, 0.42, 0);
        client.tick();
        helper.assertFalse(player.onGround(), "thrown up, it is not on the ground");
        helper.assertTrue(player.getDeltaMovement().y > 0.3, "and goes on up: " + player.getDeltaMovement());
        for (int i = 0; i < 8; i++) {
            client.tick();
        }
        helper.assertTrue(player.onGround(), "its client never left: back on it, with no new word from it");

        LevelBodies.ignoreEntity(body, player, true);
        client.tick();
        helper.assertFalse(player.onGround(), "on a body that lets it through");
        LevelBodies.ignoreEntity(body, player, false);
        client.tick();
        helper.assertTrue(player.onGround(), "and once more on it");
        body.destroy();
        client.tick();
        helper.assertFalse(player.onGround(), "the body gone from under it");

        // no body under it, a wall right beside: its client lying holds it up nowhere
        double half = player.getBbWidth() / 2;
        Vec3 wallAt = player.position().add(half + 0.5, 0, 0);
        Body wall =
                physics(helper).createBody(new BodyDef().type(BodyType.STATIC).position(wallAt.x, wallAt.y, wallAt.z));
        wall.createShape(new ShapeDef(), Geometry.Box.of(0.5f, 3, 1));
        client.says(true);
        client.tick();
        helper.assertFalse(player.onGround(), "beside a wall is not on the ground");
        wall.destroy();
        client.gone();
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "minebox3d_client_ground_forgets")
    @PrefixGameTestTemplate(false)
    public static void aPlayerPutSomewhereOrSeatedIsNotWhereItsClientSaidBefore(GameTestHelper helper) {
        area(helper);
        Body body = floor(helper, BodyType.STATIC, 1.5, 3, 1.5, 0.25f);
        Client client = new Client(helper, 1.5, 3, 1.5);
        ServerPlayer player = client.player;
        client.says(true);
        client.tick(); // from no speed at all: on a block too it is the next that finds the ground
        client.tick();
        helper.assertTrue(player.onGround(), "on the body");

        Vec3 over = player.position().add(0, 0.3, 0);
        player.connection.teleport(over.x, over.y, over.z, 0, 0);
        client.tick();
        client.tick();
        helper.assertFalse(player.onGround(), "put over the body, its client yet to say: in the air");
        client.says(true);
        client.tick();
        helper.assertFalse(player.onGround(), "said before its client heard of the teleport: of where it was");
        client.arrive();
        client.says(true);
        client.tick();
        helper.assertTrue(player.onGround(), "its client says so of where it is now");

        Pig seat = helper.spawn(EntityType.PIG, new Vec3(1.5, 3, 1.5));
        player.startRiding(seat, true);
        client.arrive();
        client.tick();
        client.tick();
        double over3 = player.getY() - helper.absoluteVec(new Vec3(0, 3, 0)).y;
        helper.assertTrue(over3 < 0.5, "seated within reach of the body, or this proves nothing: " + over3);
        helper.assertFalse(player.onGround(), "seated, it is not on the body");
        player.stopRiding();
        seat.discard();
        body.destroy();
        client.gone();
        helper.succeed();
    }

    /** Leaving a body by a jump is a jump to the server: the statistic, its exhaustion, the speed up. */
    @GameTest(template = "empty", batch = "minebox3d_client_ground_jump")
    @PrefixGameTestTemplate(false)
    public static void aJumpOffABodyIsAJump(GameTestHelper helper) {
        area(helper);
        Body body = floor(helper, BodyType.STATIC, 1.5, 3, 1.5, 0.25f);
        Client client = new Client(helper, 1.5, 3, 1.5);
        ServerPlayer player = client.player;
        Vec3 stood = player.position();
        client.says(true);
        client.tick();
        client.tick();
        int jumps = player.getStats().getValue(Stats.CUSTOM.get(Stats.JUMP));
        client.says(stood.add(0, 0.42, 0), false);
        near(helper, player.getStats().getValue(Stats.CUSTOM.get(Stats.JUMP)), jumps + 1, "one jump more");
        near(helper, player.getDeltaMovement().y, 0.42F, "its speed up");
        client.tick();
        client.says(stood.add(0, 0.75, 0), false);
        client.tick();
        helper.assertFalse(player.onGround(), "in the air");
        near(helper, player.getStats().getValue(Stats.CUSTOM.get(Stats.JUMP)), jumps + 1, "and only one");
        body.destroy();
        client.gone();
        helper.succeed();
    }

    /** A body clients are not sent, its client's own copy three ticks behind the server's: up, down and along. */
    @GameTest(template = "empty", batch = "minebox3d_client_ground_late", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void aPlayerOnAMovingBodyItsClientSeesLateIsOnTheGround(GameTestHelper helper) {
        area(helper);
        TestArea.forceChunks(helper, -1, -1, 9, 4, true);
        Body lift = floor(helper, BodyType.KINEMATIC, 3, 4, 1.5, 0.25f);
        Client client = new Client(helper, 3, 4, 1.5);
        client.says(true);
        Vector3d from = lift.position(new Vector3d());
        Vec3 stood = client.player.position();
        ArrayDeque<Vec3> late = new ArrayDeque<>();
        for (int i = 0; i < 3; i++) {
            late.add(stood);
        }
        int[] tick = {0};
        double[] most = {0};
        helper.onEachTick(() -> {
            if (!lift.isValid()) {
                return;
            }
            int t = tick[0]++;
            if (t == 5) {
                lift.setLinearVelocity(0, 3, 0);
            } else if (t == 30) {
                lift.setLinearVelocity(0, -3, 0);
            } else if (t == 55) {
                lift.setLinearVelocity(3, 0, 0);
            }
            Vector3d now = lift.position(new Vector3d()).sub(from);
            most[0] = Math.max(most[0], now.length());
            late.add(stood.add(now.x, now.y, now.z));
            client.says(late.remove(), true);
            client.tick();
            if (t > 1) {
                helper.assertTrue(client.player.onGround(), "on the moving body, tick " + t);
            }
            if (t == 80) {
                helper.assertTrue(most[0] > 2, "the body moved: " + most[0]);
                lift.destroy();
                client.gone();
                TestArea.forceChunks(helper, -1, -1, 9, 4, false);
                helper.succeed();
            }
        });
    }

    // ---- what a player steers ---------------------------------------------------------------------

    private static Horse horse(GameTestHelper helper, double x, double y, double z) {
        Horse horse = helper.spawn(EntityType.HORSE, new Vec3(x, y, z));
        horse.setTamed(true);
        horse.equipSaddle(new ItemStack(Items.SADDLE), SoundSource.NEUTRAL);
        return horse;
    }

    private static void steer(Client client, Entity vehicle, Vec3 to) {
        Vec3 at = vehicle.position();
        vehicle.setPos(to);
        ServerboundMoveVehiclePacket packet = new ServerboundMoveVehiclePacket(vehicle);
        vehicle.setPos(at);
        client.player.connection.handleMoveVehicle(packet);
    }

    /**
     * The horse, sound again, steered straight down from {@code from} to {@code to}, {@code step} a packet; how much it
     * is hurt.
     */
    private static float drop(Client client, Horse horse, Vec3 from, double to, double step) {
        horse.setHealth(horse.getMaxHealth());
        horse.invulnerableTime = 0;
        client.player.setHealth(client.player.getMaxHealth());
        client.player.invulnerableTime = 0;
        horse.setPos(from);
        client.tick();
        steer(client, horse, from.add(0, 0.01, 0)); // up: in the air, nothing gathered
        horse.resetFallDistance();
        client.tick();
        for (double y = from.y; y > to; ) {
            y = Math.max(to, y - step);
            steer(client, horse, new Vec3(from.x, y, from.z));
            client.tick();
        }
        return horse.getMaxHealth() - horse.getHealth();
    }

    @GameTest(template = "empty", batch = "minebox3d_client_ground_vehicle")
    @PrefixGameTestTemplate(false)
    public static void whatAPlayerSteersLandsOnABodyAsOnABlock(GameTestHelper helper) {
        area(helper);
        helper.setBlock(new BlockPos(6, 0, 1), Blocks.STONE);
        Body body = floor(helper, BodyType.STATIC, 1.5, 1, 1.5, 0.25f);
        Client client = new Client(helper, 6.5, 1, 1.5);
        Horse horse = horse(helper, 6.5, 1, 1.5);
        client.player.startRiding(horse, true);
        client.arrive();
        client.tick();
        helper.assertTrue(horse.getControllingPassenger() == client.player, "the player steers the horse");

        // down half steps: no fall is gathered on the way
        Body[] steps = new Body[8];
        Vec3 top = helper.absoluteVec(new Vec3(1.5, 9, 1.5));
        horse.setPos(top.x, top.y - 4, top.z);
        client.tick();
        for (int i = 0; i < steps.length; i++) {
            double y = 5 - 0.5 * i;
            if (i > 0) {
                steps[i - 1].destroy();
            }
            steps[i] = floor(helper, BodyType.STATIC, 1.5, y, 1.5, 0.05f);
            steer(client, horse, helper.absoluteVec(new Vec3(1.5, y, 1.5)));
            helper.assertTrue(horse.onGround(), "on the step at " + y);
            helper.assertTrue(horse.fallDistance <= 0.5, "no fall gathered: " + horse.fallDistance);
        }
        steps[steps.length - 1].destroy();

        // on a lift that goes up, then down 0.45 ahead of what its client sees
        horse.setPos(top.add(0, -0.2, 0));
        client.tick();
        Body lift = floor(helper, BodyType.STATIC, 1.5, 9, 1.5, 0.05f);
        steer(client, horse, top);
        helper.assertFalse(horse.onGround(), "going up, as Minecraft has it on blocks");
        for (int i = 1; i <= 20; i++) {
            lift.destroy();
            lift = floor(helper, BodyType.STATIC, 1.5, 9 - 0.2 * i - 0.45, 1.5, 0.05f);
            steer(client, horse, top.add(0, -0.2 * i, 0));
            helper.assertTrue(horse.onGround() && horse.fallDistance == 0, "on the lift going down, packet " + i);
            client.tick();
        }
        lift.destroy();
        steer(client, horse, top.add(0, -4.2, 0));
        helper.assertFalse(horse.onGround(), "the lift gone, in the air");

        double ground = helper.absoluteVec(new Vec3(0, 1, 0)).y;
        Vec3 overBlock = helper.absoluteVec(new Vec3(6.5, 12, 1.5)), overBody = top.add(0, 3, 0);
        for (double step : new double[] {0.5, 1.4}) {
            float onBlock = drop(client, horse, overBlock, ground, step);
            float onBody = drop(client, horse, overBody, ground, step);
            helper.assertTrue(onBlock > 0, "eleven blocks down onto a block hurts the horse, " + step + " a packet");
            near(helper, onBody, onBlock, "and onto a body as much, " + step + " a packet");
            helper.assertTrue(horse.onGround(), "it stands on the body");
        }
        // a block of water over either breaks the fall
        BlockPos onTheBlock = new BlockPos(6, 1, 1), onTheBody = new BlockPos(1, 1, 1);
        helper.setBlock(onTheBlock, Blocks.WATER);
        helper.setBlock(onTheBody, Blocks.WATER);
        near(helper, drop(client, horse, overBlock, ground, 1.4), 0, "into water over a block");
        near(helper, drop(client, horse, overBody, ground, 1.4), 0, "into water over a body");
        helper.setBlock(onTheBlock, Blocks.AIR);
        helper.setBlock(onTheBody, Blocks.AIR);
        // up off it, it does not
        steer(client, horse, horse.position().add(0, 0.4, 0));
        helper.assertFalse(horse.onGround(), "jumping, it is in the air");
        client.player.stopRiding();
        horse.discard();
        body.destroy();
        client.gone();
        helper.succeed();
    }
}
