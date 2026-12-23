package com.lowdragmc.minebox3d.test.gametest;

import com.lowdragmc.minebox3d.mc.LevelBodies;
import com.lowdragmc.minebox3d.mc.LevelPhysics;
import com.lowdragmc.minebox3d.physics.Body;
import com.lowdragmc.minebox3d.physics.BodyDef;
import com.lowdragmc.minebox3d.physics.BodyType;
import com.lowdragmc.minebox3d.physics.Geometry;
import com.lowdragmc.minebox3d.physics.ShapeDef;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.PositionAndRotation;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket;
import net.minecraft.network.protocol.game.ServerboundClientTickEndPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundMoveVehiclePacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.PositionMoveRotation;
import net.minecraft.world.entity.animal.equine.Horse;
import net.minecraft.world.entity.animal.pig.Pig;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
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
public final class ClientGroundGameTest {

    /** a player's client, played by the test */
    private static final class Client {
        final ServerPlayer player;

        Client(GameTestHelper helper, double x, double y, double z) {
            player = MockPlayers.join(helper);
            player.setGameMode(GameType.SURVIVAL);
            putAt(helper.absoluteVec(new Vec3(x, y, z)));
        }

        /** Teleported there, its client having heard of it, and of every teleport before. */
        void putAt(Vec3 at) {
            player.connection.teleport(at.x, at.y, at.z, 0, 0);
            arrive();
        }

        /**
         * Its client hears of every teleport the server sent it, and answers with where that put it: until then the
         * server takes no move of it. The answers come in a later tick of the server's than the teleports.
         */
        void arrive() {
            EmbeddedChannel toClient =
                    (EmbeddedChannel) player.connection.getConnection().channel();
            List<ClientboundPlayerPositionPacket> teleports = new ArrayList<>();
            for (Object sent; (sent = toClient.readOutbound()) != null; ) {
                if (sent instanceof ClientboundPlayerPositionPacket teleport) {
                    teleports.add(teleport);
                }
            }
            player.connection.resetPosition();
            for (ClientboundPlayerPositionPacket teleport : teleports) {
                PositionMoveRotation at = PositionMoveRotation.calculateAbsolute(
                        PositionMoveRotation.of(player), teleport.change(), teleport.relatives());
                player.connection.handleAcceptTeleportPacket(new ServerboundAcceptTeleportationPacket(
                        teleport.id(), at.position().x, at.position().y, at.position().z, at.yRot(), at.xRot()));
            }
        }

        void says(Vec3 at, boolean onGround) {
            player.connection.handleMovePlayer(new ServerboundMovePlayerPacket.Pos(at, onGround, false));
        }

        void says(boolean onGround) {
            player.connection.handleMovePlayer(new ServerboundMovePlayerPacket.StatusOnly(onGround, false));
        }

        /** A tick of its client's ends, after which it may say anew where it is, and the server's of it goes. */
        void tick() {
            player.connection.handleClientTickEnd(ServerboundClientTickEndPacket.INSTANCE);
            player.connection.tick();
        }

        /** How many blocks its client was sent since this was last asked, everything else sent let go. */
        int blocksSent() {
            EmbeddedChannel toClient =
                    (EmbeddedChannel) player.connection.getConnection().channel();
            int blocks = 0;
            for (Object sent; (sent = toClient.readOutbound()) != null; ) {
                if (sent instanceof ClientboundBlockUpdatePacket) {
                    blocks++;
                }
            }
            return blocks;
        }

        void gone() {
            MockPlayers.leave(player);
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

    /** Minecraft sends a client that stands where the server has no block the blocks below again: not on a body. */
    @GameTest(batch = "minebox3d_client_ground_air")
    public static void standingOnABodyIsNotStandingOnAir(GameTestHelper helper) {
        area(helper);
        Body body = floor(helper, BodyType.STATIC, 1.5, 3, 1.5, 0.25f);
        Client onBody = new Client(helper, 1.5, 3, 1.5), onAir = new Client(helper, 6.5, 3, 1.5);
        for (Client client : List.of(onBody, onAir)) {
            // past the first ten seconds, in which Minecraft sends none
            for (int i = 0; i < 201; i++) {
                client.tick();
            }
            client.putAt(helper.absoluteVec(new Vec3(client == onBody ? 1.5 : 6.5, 3, 1.5)));
            client.blocksSent();
            client.says(client.player.position(), true);
        }
        int body0 = onBody.blocksSent(), air = onAir.blocksSent();
        onBody.gone();
        onAir.gone();
        body.destroy();
        helper.assertTrue(air > 0, "one in the air is sent the blocks below");
        helper.assertTrue(body0 == 0, "one on a body is not: " + body0);
        helper.succeed();
    }

    @GameTest(batch = "minebox3d_client_ground_still")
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

    @GameTest(batch = "minebox3d_client_ground_landing")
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
        helper.assertTrue(client.player.onGround(), "a glide lands on a body as on a block");
        // the tick after it is on the ground, Minecraft ends the glide (LivingEntity.updateFallFlying)
        client.tick();
        helper.assertFalse(client.player.isFallFlying(), "and ends there");
        body.destroy();
        client.gone();
        helper.setBlock(new BlockPos(1, 1, 1), Blocks.AIR);
        helper.succeed();
    }

    @GameTest(batch = "minebox3d_client_ground_not")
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

    @GameTest(batch = "minebox3d_client_ground_forgets")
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

        Pig seat = helper.spawn(EntityTypes.PIG, new Vec3(1.5, 3, 1.5));
        player.startRiding(seat, true, true);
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
    @GameTest(batch = "minebox3d_client_ground_jump")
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
    @GameTest(batch = "minebox3d_client_ground_late", timeoutTicks = 400)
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
        Horse horse = helper.spawn(EntityTypes.HORSE, new Vec3(x, y, z));
        horse.setTamed(true);
        horse.setItemSlot(EquipmentSlot.SADDLE, new ItemStack(Items.SADDLE));
        return horse;
    }

    private static void steer(Client client, Entity vehicle, Vec3 to, boolean onGround) {
        client.player.connection.handleMoveVehicle(new ServerboundMoveVehiclePacket(
                PositionAndRotation.of(to, vehicle.getYRot(), vehicle.getXRot()), onGround));
    }

    /**
     * The horse, sound again, steered straight down from {@code from} to {@code to}, {@code step} a packet, where its
     * client says it lands; how much it is hurt. Its own tick goes between the packets: Minecraft sees there what it
     * falls through.
     */
    private static float drop(Client client, Horse horse, Vec3 from, double to, double step) {
        horse.setHealth(horse.getMaxHealth());
        horse.damageCooldownTime = 0;
        client.player.setHealth(client.player.getMaxHealth());
        client.player.damageCooldownTime = 0;
        horse.setPos(from);
        client.tick();
        steer(client, horse, from.add(0, 0.01, 0), false); // up: in the air, nothing gathered
        horse.resetFallDistance();
        client.tick();
        for (double y = from.y; y > to; ) {
            horse.tick();
            y = Math.max(to, y - step);
            steer(client, horse, new Vec3(from.x, y, from.z), y == to);
            client.tick();
        }
        return horse.getMaxHealth() - horse.getHealth();
    }

    @GameTest(batch = "minebox3d_client_ground_vehicle")
    public static void whatAPlayerSteersLandsOnABodyAsOnABlock(GameTestHelper helper) {
        area(helper);
        helper.setBlock(new BlockPos(6, 0, 1), Blocks.STONE);
        Body body = floor(helper, BodyType.STATIC, 1.5, 1, 1.5, 0.25f);
        Client client = new Client(helper, 6.5, 1, 1.5);
        Horse horse = horse(helper, 6.5, 1, 1.5);
        client.player.startRiding(horse, true, true);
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
            Vec3 on = helper.absoluteVec(new Vec3(1.5, y, 1.5));
            steer(client, horse, on, true);
            near(helper, horse.position().distanceTo(on), 0, "where its client steered it");
            helper.assertTrue(horse.onGround(), "on the step at " + y);
            helper.assertTrue(horse.fallDistance == 0, "no fall gathered: " + horse.fallDistance);
            horse.tick();
            client.tick();
            helper.assertTrue(horse.onGround(), "and still after its own tick, at " + y);
            near(helper, horse.position().distanceTo(on), 0, "nor has it fallen through");
        }
        steps[steps.length - 1].destroy();

        double ground = helper.absoluteVec(new Vec3(0, 1, 0)).y;
        Vec3 overBlock = helper.absoluteVec(new Vec3(6.5, 12, 1.5)), overBody = top.add(0, 3, 0);
        for (double step : new double[] {0.5, 1.4}) {
            float onBlock = drop(client, horse, overBlock, ground, step);
            float onBody = drop(client, horse, overBody, ground, step);
            helper.assertTrue(onBlock > 0, "eleven blocks down onto a block hurts the horse, " + step + " a packet");
            near(helper, onBody, onBlock, "and onto a body as much, " + step + " a packet");
            helper.assertTrue(horse.onGround(), "it stands on the body");
        }
        // a block of water over either breaks the fall of what is in it for a tick
        BlockPos onTheBlock = new BlockPos(6, 1, 1), onTheBody = new BlockPos(1, 1, 1);
        helper.setBlock(onTheBlock, Blocks.WATER);
        helper.setBlock(onTheBody, Blocks.WATER);
        near(helper, drop(client, horse, overBlock, ground, 0.5), 0, "into water over a block");
        near(helper, drop(client, horse, overBody, ground, 0.5), 0, "into water over a body");
        helper.setBlock(onTheBlock, Blocks.AIR);
        helper.setBlock(onTheBody, Blocks.AIR);
        // up off it, it does not
        steer(client, horse, horse.position().add(0, 0.4, 0), false);
        helper.assertFalse(horse.onGround(), "jumping, it is in the air");
        client.player.stopRiding();
        horse.discard();
        body.destroy();
        client.gone();
        helper.succeed();
    }
}
