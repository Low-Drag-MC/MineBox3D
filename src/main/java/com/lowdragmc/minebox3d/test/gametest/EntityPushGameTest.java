package com.lowdragmc.minebox3d.test.gametest;

import com.lowdragmc.minebox3d.MineBox3D;
import com.lowdragmc.minebox3d.mc.LevelPhysics;
import com.lowdragmc.minebox3d.mc.entity.EntityPushedByBodyEvent;
import com.lowdragmc.minebox3d.mc.entity.EntityShapes;
import com.lowdragmc.minebox3d.mc.sync.PushedPayload;
import com.lowdragmc.minebox3d.physics.Body;
import com.lowdragmc.minebox3d.physics.BodyDef;
import com.lowdragmc.minebox3d.physics.BodyType;
import com.lowdragmc.minebox3d.physics.Geometry;
import com.lowdragmc.minebox3d.physics.ShapeDef;
import com.lowdragmc.minebox3d.physics.WorldDef;
import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * <b>Bodies push the entities they run into</b> (design doc {@code 04-entities-and-bodies.md} §2, batch 4a): as a
 * collision of the two masses, two bodies together no harder than their speed, only by the body's own motion,
 * through a cancellable event; never for an entity a provider makes immovable or one hanging on a wall, nor when
 * pushing is off (a server's choice, and a private physics' default). A body riding a falling entity lands with it.
 *
 * <p>⚠️ The targets are armor stands, not no-AI mobs: a no-AI mob does not move at all, pushed or not
 * ({@code LivingEntity.travel} moves only what {@code isEffectiveAi}, which no-AI turns off). And the bodies are only
 * launched once the stands tick: a freshly spawned entity may not for a while (TestArea.forceChunks).
 */
@GameTestHolder(MineBox3D.MOD_ID)
public final class EntityPushGameTest {

    private static final String CANCEL = "minebox3d_test_push_cancelled";
    private static final String IMMOVABLE = "minebox3d_test_immovable";
    private static final String HURT = "minebox3d_test_hurt_by_push";
    /** the last event of each of the tests' entities, and the first */
    private static final Map<Entity, EntityPushedByBodyEvent> EVENTS = new ConcurrentHashMap<>();

    private static final Map<Entity, EntityPushedByBodyEvent> FIRST = new ConcurrentHashMap<>();

    static {
        // live for the whole test server; only entities a test tags are touched
        NeoForge.EVENT_BUS.addListener((EntityPushedByBodyEvent event) -> {
            EVENTS.put(event.getEntity(), event);
            FIRST.putIfAbsent(event.getEntity(), event);
            if (event.getEntity().getTags().contains(CANCEL)) {
                event.setCanceled(true);
            }
            if (event.getEntity() instanceof ServerPlayer player
                    && player.getTags().contains(HURT)) {
                player.knockback(0.4, 0, 1);
                player.hurtMarked = true;
            }
        });
        EntityShapes.register(new EntityShapes.Provider() {
            @Nullable
            @Override
            public List<Geometry> shapes(Entity entity) {
                return null;
            }

            @Override
            public float mass(Entity entity) {
                return entity.getTags().contains(IMMOVABLE) ? Float.POSITIVE_INFINITY : Float.NaN;
            }
        });
    }

    private static LevelPhysics physics(GameTestHelper helper) {
        LevelPhysics physics = LevelPhysics.of(helper.getLevel());
        if (physics == null) {
            helper.fail("Box3D is not available: physics could not start");
        }
        return physics;
    }

    /** The area cleared, and its chunks ticking entities (TestArea.forceChunks). */
    private static void area(GameTestHelper helper, int x1, int z1) {
        TestArea.clear(helper, -1, 0, -1, x1, 4, z1);
        TestArea.forceChunks(helper, -1, -1, x1, z1, true);
    }

    private static void done(GameTestHelper helper, int x1, int z1) {
        TestArea.forceChunks(helper, -1, -1, x1, z1, false);
        helper.succeed();
    }

    private static void ice(GameTestHelper helper, int x1, int z1) {
        for (int x = -1; x <= x1; x++) {
            for (int z = -1; z <= z1; z++) {
                helper.setBlock(x, -1, z, Blocks.BLUE_ICE);
            }
        }
    }

    /** A frictionless box sliding along +x at {@code speed} on the ground. */
    private static Body slider(GameTestHelper helper, double x, double z, float density, float speed) {
        return slider(physics(helper), helper, x, z, density, speed);
    }

    private static Body slider(
            LevelPhysics physics, GameTestHelper helper, double x, double z, float density, float speed) {
        Vec3 at = helper.absoluteVec(new Vec3(x, 0.4, z));
        Body body = physics.createBody(
                new BodyDef().type(BodyType.DYNAMIC).position(at.x, at.y, at.z).linearVelocity(speed, 0, 0));
        body.createShape(new ShapeDef().density(density).friction(0), Geometry.Box.of(0.4f, 0.4f, 0.4f));
        return body;
    }

    /** Something to push: an armor stand, 54 kg by its box. */
    private static ArmorStand target(GameTestHelper helper, double x, double z) {
        return helper.spawn(EntityType.ARMOR_STAND, new Vec3(x, 0, z));
    }

    private static boolean ticking(GameTestHelper helper, Entity... entities) {
        return TestArea.ticks(helper, entities);
    }

    private static double relativeX(GameTestHelper helper, Body body) {
        return body.position(new Vector3d()).x
                - helper.absolutePos(BlockPos.ZERO).getX();
    }

    @GameTest(template = "empty", batch = "minebox3d_push_mass", timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void aSlidingBoxPushesAStandAndAHeavierOnePushesItFurther(GameTestHelper helper) {
        area(helper, 14, 6);
        ArmorStand light = target(helper, 4, 1.5);
        ArmorStand heavy = target(helper, 4, 4.5);
        double lightStart = light.getX(), heavyStart = heavy.getX();
        Body[] boxes = new Body[2];
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(ticking(helper, light, heavy), "the stands tick"))
                .thenExecute(() -> {
                    boxes[0] = slider(helper, 0.5, 1.5, 60, 6); // a crate, 31 kg against the stand's 54
                    boxes[1] = slider(helper, 0.5, 4.5, 4000, 6); // iron, 2 t
                })
                .thenExecuteAfter(30, () -> {
                    Body crate = boxes[0], iron = boxes[1];
                    // the first hit: an inelastic collision of 31 kg and 54 kg at 6 m/s moves the stand at 2.2 m/s;
                    // of 2 t and 54 kg, at 5.8
                    EntityPushedByBodyEvent first = FIRST.get(light);
                    helper.assertTrue(
                            first != null && Math.abs(first.getVelocityChange().x - 2.19) < 0.5,
                            "the crate's first push, as the masses say: "
                                    + (first == null ? "none" : first.getVelocityChange()));
                    first = FIRST.get(heavy);
                    helper.assertTrue(
                            first != null && Math.abs(first.getVelocityChange().x - 5.84) < 0.6,
                            "the iron's first push: " + (first == null ? "none" : first.getVelocityChange()));
                    double lightMoved = light.getX() - lightStart, heavyMoved = heavy.getX() - heavyStart;
                    helper.assertTrue(lightMoved > 0.1, "the crate pushed its stand along +x: " + lightMoved);
                    helper.assertTrue(
                            heavyMoved > 2 * lightMoved,
                            "the iron pushed its stand much further: " + heavyMoved + " vs " + lightMoved);
                    // never faster than what pushed it: 6 m/s for a second and a half
                    helper.assertTrue(heavyMoved < 9, "and no further than the iron could take it: " + heavyMoved);
                    helper.assertTrue(
                            Math.abs(light.getZ() - helper.absoluteVec(new Vec3(4, 0, 1.5)).z) < 0.1,
                            "along the push, not sideways");
                    helper.assertTrue(
                            relativeX(helper, iron) > 4.5,
                            "the iron ploughed on past where the stand stood: " + relativeX(helper, iron));
                    helper.assertTrue(iron.linearVelocity(new Vector3f()).length() < 6.05f, "and never sped up");
                    helper.assertTrue(relativeX(helper, crate) < relativeX(helper, iron), "the crate was stopped more");
                    EntityPushedByBodyEvent event = EVENTS.get(heavy);
                    helper.assertTrue(event != null && event.getBody() == iron, "the event names the body that pushed");
                    crate.destroy();
                    iron.destroy();
                    light.discard();
                    heavy.discard();
                    done(helper, 14, 6);
                });
    }

    @GameTest(template = "empty", batch = "minebox3d_push_one_way", timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void anEntityMovingIntoARestingBoxIsNotPushedBack(GameTestHelper helper) {
        area(helper, 8, 4);
        Vec3 at = helper.absoluteVec(new Vec3(4, 0.4, 1.5));
        Body box =
                physics(helper).createBody(new BodyDef().type(BodyType.DYNAMIC).position(at.x, at.y, at.z));
        box.createShape(new ShapeDef().density(500), Geometry.Box.of(0.4f, 0.4f, 0.4f));
        ArmorStand stand = helper.spawn(EntityType.ARMOR_STAND, new Vec3(1.5, 0, 1.5));
        boolean[] walking = {false};
        // walked into the box, a fifth of a block a tick
        helper.onEachTick(() -> {
            if (walking[0] && stand.isAlive()) {
                stand.setPos(stand.getX() + 0.2, stand.getY(), stand.getZ());
            }
        });
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(ticking(helper, stand), "the stand ticks"))
                .thenExecute(() -> walking[0] = true)
                .thenExecuteAfter(25, () -> {
                    Vector3d p = box.position(new Vector3d());
                    helper.assertTrue(p.x > at.x + 0.5, "the stand shoved the box");
                    helper.assertTrue(
                            stand.getDeltaMovement().x >= 0 && !EVENTS.containsKey(stand), "and was not pushed back");
                    box.destroy();
                    stand.discard();
                    done(helper, 8, 4);
                });
    }

    /**
     * What a client moves is pushed there, by the push itself: a player, and a boat one steers, which the server leaves
     * be. A client without MineBox3D is told the server's motion of its player, undamped; a boat a mod moves on the
     * server is pushed on the server. A player hurt by it is told of the knockback first.
     */
    @GameTest(template = "empty", batch = "minebox3d_push_client", timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void whatAClientMovesIsPushedByItsClient(GameTestHelper helper) {
        area(helper, 14, 15);
        ServerPlayer walks = join(helper, 1.5, true), plain = join(helper, 4.5, false);
        ServerPlayer steers = join(helper, 7.5, true), sits = join(helper, 10.5, true);
        ServerPlayer hurt = join(helper, 13.5, true);
        hurt.addTag(HURT);
        List<ServerPlayer> players = List.of(walks, plain, steers, sits, hurt);
        Entity boat = steered(helper, steers), moved = EntityAuthorityGameTest.movedByTheServer(steered(helper, sits));
        List<Body> boxes = new ArrayList<>();
        double[] fastest = new double[2];
        helper.onEachTick(() -> {
            // between the physics and the entities' own tick, which stops a boat a player steers
            fastest[0] = Math.max(fastest[0], boat.getDeltaMovement().x);
            fastest[1] = Math.max(fastest[1], moved.getDeltaMovement().x);
        });
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(ticking(helper, walks, plain, boat, moved, hurt), "they tick"))
                .thenExecute(() -> {
                    players.forEach(EntityPushGameTest::sent);
                    for (int i = 0; i < players.size(); i++) {
                        boxes.add(slider(helper, 1.5, 1.5 + 3 * i, 4000, 6));
                    }
                })
                .thenExecuteAfter(20, () -> {
                    toldThePush(helper, walks, walks);
                    toldThePush(helper, steers, boat);
                    helper.assertTrue(fastest[0] == 0, "the server leaves the boat be: " + fastest[0]);

                    Vec3 push = pushOf(helper, plain);
                    List<Vec3> motions = new ArrayList<>();
                    for (Object packet : sent(plain)) {
                        if (packet instanceof ClientboundSetEntityMotionPacket motion
                                && motion.getId() == plain.getId()) {
                            motions.add(new Vec3(motion.getXa(), motion.getYa(), motion.getZa()));
                        }
                    }
                    helper.assertTrue(
                            !motions.isEmpty() && Math.abs(motions.getFirst().x - push.x) < 1.0e-3,
                            "a client without the mod is told the whole of it: " + motions + " of " + push);

                    push = pushOf(helper, moved);
                    helper.assertTrue(
                            pushesIn(sent(sits), moved).isEmpty(), "one the server moves is not its client's");
                    helper.assertTrue(fastest[1] > 0.9 * push.x, "but pushed here: " + fastest[1] + " of " + push);

                    List<Object> sent = sent(hurt);
                    int pushed = -1, knocked = -1;
                    for (int i = 0; i < sent.size(); i++) {
                        if (!pushesIn(List.of(sent.get(i)), hurt).isEmpty()) {
                            pushed = i;
                        } else if (sent.get(i) instanceof ClientboundSetEntityMotionPacket motion
                                && motion.getId() == hurt.getId()) {
                            knocked = i;
                        }
                    }
                    helper.assertTrue(
                            knocked >= 0 && knocked < pushed,
                            "the knockback, then the push: " + knocked + ", " + pushed);

                    boxes.forEach(Body::destroy);
                    for (Entity entity : List.of(boat, moved)) {
                        entity.discard();
                    }
                    players.forEach(EntityPushGameTest::leave);
                    done(helper, 14, 15);
                });
    }

    /** Its client gone before it showed the push, the boat is the server's to push: no part of the old push is left. */
    @GameTest(template = "empty", batch = "minebox3d_push_left", timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void aBoatLeftMidPushIsPushedAnew(GameTestHelper helper) {
        area(helper, 14, 4);
        ice(helper, 14, 4);
        ServerPlayer player = join(helper, 1.5, true);
        Entity boat = steered(helper, player);
        Body[] ram = new Body[1];
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(ticking(helper, boat), "the boat ticks"))
                .thenExecute(() -> ram[0] = slider(helper, 1.5, 1.5, 4000, 6))
                .thenWaitUntil(() -> helper.assertTrue(EVENTS.containsKey(boat), "the boat is run into"))
                .thenExecute(() -> {
                    player.stopRiding();
                    leave(player);
                    ram[0].destroy();
                    EVENTS.remove(boat);
                    ram[0] = slider(helper, 1.5, 1.5, 4000, 3);
                })
                .thenExecuteAfter(25, () -> {
                    EntityPushedByBodyEvent push = EVENTS.get(boat);
                    helper.assertTrue(
                            push != null && FIRST.get(boat).getVelocityChange().x > 4, "a slower one pushes it too");
                    helper.assertTrue(
                            ram[0].linearVelocity(new Vector3f()).x > 1,
                            "and does not stop: " + relativeX(helper, ram[0]));
                    ram[0].destroy();
                    boat.discard();
                    done(helper, 14, 4);
                });
    }

    /** A mod's fake player in the level is pushed, and has no client to tell. */
    @GameTest(template = "empty", batch = "minebox3d_push_fake", timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void aFakePlayerIsPushedOnTheServer(GameTestHelper helper) {
        area(helper, 14, 4);
        FakePlayer fake = new FakePlayer(helper.getLevel(), new GameProfile(UUID.randomUUID(), "test-fake-player"));
        fake.moveTo(helper.absoluteVec(new Vec3(4, 0, 1.5)));
        helper.getLevel().addNewPlayer(fake);
        ArmorStand beside = target(helper, 4, 3);
        Body[] ram = new Body[1];
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(ticking(helper, beside), "the stand beside it ticks"))
                .thenExecute(() -> ram[0] = slider(helper, 1.5, 1.5, 4000, 6))
                .thenWaitUntil(() -> helper.assertTrue(EVENTS.containsKey(fake), "it is run into"))
                .thenExecuteAfter(2, () -> {
                    helper.assertTrue(fake.getDeltaMovement().x > 0.2, "pushed: " + fake.getDeltaMovement());
                    helper.assertFalse(physics(helper).isStopped(), "and the physics go on");
                    ram[0].destroy();
                    beside.discard();
                    helper.getLevel().removePlayerImmediately(fake, Entity.RemovalReason.DISCARDED);
                    done(helper, 14, 4);
                });
    }

    /**
     * On ice nothing slows a boat: run into from behind, still or gliding, it goes no faster than what ran into it. Nor
     * does one whose moves push nothing.
     */
    @GameTest(template = "empty", batch = "minebox3d_push_glide", timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void aBoatOnIceIsPushedNoFasterThanTheBodyGoes(GameTestHelper helper) {
        area(helper, 30, 10);
        ice(helper, 30, 10);
        Entity still = helper.spawn(EntityType.BOAT, new Vec3(5, 0, 1.5));
        Entity glides = helper.spawn(EntityType.BOAT, new Vec3(5, 0, 5));
        Entity gentle = EntityAuthorityGameTest.pushingNothing(helper.spawn(EntityType.BOAT, new Vec3(5, 0, 8.5)));
        List<Entity> boats = List.of(still, glides, gentle);
        Body[] rams = new Body[3];
        double[] fastest = new double[3];
        helper.onEachTick(() -> {
            for (int i = 0; i < 3; i++) {
                fastest[i] = Math.max(fastest[i], boats.get(i).getDeltaMovement().x * 20);
            }
        });
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(
                        ticking(helper, still, glides, gentle) && boats.stream().allMatch(Entity::onGround),
                        "the boats stand"))
                .thenExecute(() -> {
                    for (int i = 0; i < 3; i++) {
                        rams[i] = slider(helper, 2, 1.5 + 3.5 * i, 4000, 10);
                    }
                    glides.setDeltaMovement(0.25, 0, 0);
                    gentle.setDeltaMovement(0.25, 0, 0);
                })
                .thenExecuteAfter(30, () -> {
                    for (int i = 0; i < 3; i++) {
                        helper.assertTrue(
                                fastest[i] > 8 && fastest[i] < 11, "run into at 10: " + Arrays.toString(fastest));
                        rams[i].destroy();
                        boats.get(i).discard();
                    }
                    done(helper, 30, 10);
                });
    }

    /**
     * The same where clients glide the boats at 6 m/s, or stand, whenever the push gets to them and however unevenly
     * their moves get here: some ticks none does, the next two do. Nor does the body stop at where the boat was.
     */
    @GameTest(template = "empty", batch = "minebox3d_push_glide_client", timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void aBoatItsClientGlidesIsPushedNoFasterThanTheBodyGoes(GameTestHelper helper) {
        int[][] moves = {{1}, {1}, {1}, {1}, {0, 2}, {2, 0}, {1, 1, 0, 2}, {1, 0, 2, 1}, {0, 2, 1, 1}, {2, 1, 1, 0}};
        int[] late = {1, 4, 1, 4, 2, 2, 2, 2, 2, 2};
        int lanes = moves.length, width = 3 * lanes;
        area(helper, 40, width);
        List<ServerPlayer> players = new ArrayList<>();
        List<Entity> boats = new ArrayList<>();
        for (int i = 0; i < lanes; i++) {
            players.add(join(helper, 1.5 + 3 * i, true));
            boats.add(steered(helper, players.get(i)));
        }
        List<Body> rams = new ArrayList<>();
        double[] x = new double[lanes], speed = new double[lanes];
        List<Map<Integer, Double>> pushes = new ArrayList<>();
        int[] tick = {0};
        helper.onEachTick(() -> {
            if (rams.isEmpty()) {
                return;
            }
            for (int i = 0; i < lanes; i++) {
                for (Vec3 push : pushesIn(sent(players.get(i)), boats.get(i))) {
                    pushes.get(i).merge(tick[0] + late[i], push.x, Double::sum);
                }
                for (int move = moves[i][tick[0] % moves[i].length]; move > 0; move--) {
                    x[i] += speed[i];
                }
                speed[i] += pushes.get(i).getOrDefault(tick[0], 0.0);
                Entity boat = boats.get(i);
                boat.setPos(x[i], boat.getY(), boat.getZ());
            }
            tick[0]++;
        });
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(ticking(helper, boats.toArray(Entity[]::new)), "the boats tick"))
                .thenExecute(() -> {
                    for (int i = 0; i < lanes; i++) {
                        sent(players.get(i));
                        pushes.add(new HashMap<>());
                        x[i] = boats.get(i).getX();
                        speed[i] = i < 2 ? 0 : 0.3;
                    }
                    for (int i = 0; i < lanes; i++) {
                        rams.add(slider(helper, 1, 1.5 + 3 * i, 4000, 14));
                    }
                })
                .thenExecuteAfter(35, () -> {
                    List<String> wrong = new ArrayList<>();
                    for (int i = 0; i < lanes; i++) {
                        float ram = rams.get(i).linearVelocity(new Vector3f()).x;

                        if (!(speed[i] * 20 > 9 && speed[i] * 20 < 14 && ram > 5)) {
                            wrong.add(speed[i] * 20 + " m/s with moves as " + Arrays.toString(moves[i]) + ", the ram "
                                    + ram);
                        }
                    }
                    helper.assertTrue(wrong.isEmpty(), "run into at 14: " + wrong);
                    rams.forEach(Body::destroy);
                    boats.forEach(Entity::discard);
                    players.forEach(EntityPushGameTest::leave);
                    done(helper, 40, width);
                });
    }

    @SuppressWarnings("removal")
    private static ServerPlayer join(GameTestHelper helper, double z, boolean withMod) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.setGameMode(GameType.SURVIVAL);
        player.moveTo(helper.absoluteVec(new Vec3(4, 0, z)));
        if (withMod) {
            NetworkRegistry.onMinecraftRegister(player.connection.getConnection(), Set.of(PushedPayload.TYPE.id()));
        }
        return player;
    }

    private static void leave(ServerPlayer player) {
        player.server.getPlayerList().remove(player);
    }

    private static Entity steered(GameTestHelper helper, ServerPlayer player) {
        Entity boat = helper.spawn(EntityType.BOAT, helper.relativeVec(player.position()));
        player.startRiding(boat, true);
        helper.assertTrue(boat.getControllingPassenger() == player, "steering it");
        return boat;
    }

    /** The first push the entity was given, blocks a tick. */
    private static Vec3 pushOf(GameTestHelper helper, Entity entity) {
        EntityPushedByBodyEvent first = FIRST.get(entity);
        helper.assertTrue(first != null && first.getVelocityChange().x > 3, entity + " is pushed");
        return first.getVelocityChange().scale(1 / 20.0);
    }

    private static void toldThePush(GameTestHelper helper, ServerPlayer player, Entity entity) {
        Vec3 push = pushOf(helper, entity);
        List<Object> sent = sent(player);
        List<Vec3> pushes = pushesIn(sent, entity);
        helper.assertTrue(
                !pushes.isEmpty() && pushes.getFirst().distanceTo(push) < 1.0e-3,
                "its client is told the push: " + pushes + " of " + push);
        helper.assertTrue(
                sent.stream()
                        .noneMatch(packet -> packet instanceof ClientboundSetEntityMotionPacket motion
                                && motion.getId() == entity.getId()),
                "and not a motion in place of its own");
    }

    private static List<Vec3> pushesIn(List<Object> sent, Entity entity) {
        List<Vec3> pushes = new ArrayList<>();
        for (Object packet : sent) {
            if (packet instanceof ClientboundCustomPayloadPacket custom
                    && custom.payload() instanceof PushedPayload push
                    && push.entity() == entity.getId()) {
                pushes.add(new Vec3(push.x(), push.y(), push.z()));
            }
        }
        return pushes;
    }

    /** What the player's client was sent since this was last asked. */
    private static List<Object> sent(ServerPlayer player) {
        EmbeddedChannel toClient =
                (EmbeddedChannel) player.connection.getConnection().channel();
        List<Object> sent = new ArrayList<>();
        for (Object packet; (packet = toClient.readOutbound()) != null; ) {
            sent.add(packet);
        }
        return sent;
    }

    @GameTest(template = "empty", batch = "minebox3d_push_cancel", timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void aCancelledPushOrAnImmovableEntityLeavesItWhereItIs(GameTestHelper helper) {
        area(helper, 10, 8);
        ArmorStand cancelled = target(helper, 4, 1.5);
        cancelled.addTag(CANCEL);
        ArmorStand immovable = target(helper, 4, 4.5);
        immovable.addTag(IMMOVABLE);
        double cancelledStart = cancelled.getX(), immovableStart = immovable.getX();
        Body[] boxes = new Body[2];
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(ticking(helper, cancelled, immovable), "the stands tick"))
                .thenExecute(() -> {
                    boxes[0] = slider(helper, 0.5, 1.5, 4000, 6);
                    boxes[1] = slider(helper, 0.5, 4.5, 4000, 6);
                })
                .thenWaitUntil(() -> helper.assertTrue(EVENTS.containsKey(cancelled), "the push was offered"))
                .thenExecuteAfter(10, () -> {
                    helper.assertTrue(boxes[1].linearVelocity(new Vector3f()).x < 1, "and stops what hits it");
                    helper.assertTrue(
                            boxes[0].linearVelocity(new Vector3f()).x < 1, "a cancelled push holds it like a wall");
                    helper.assertTrue(Math.abs(cancelled.getX() - cancelledStart) < 0.05, "and, cancelled, not taken");
                    helper.assertTrue(
                            Math.abs(immovable.getX() - immovableStart) < 0.05 && !EVENTS.containsKey(immovable),
                            "an infinite mass is never pushed");
                    boxes[0].destroy();
                    boxes[1].destroy();
                    cancelled.discard();
                    immovable.discard();
                    done(helper, 10, 8);
                });
    }

    /** A stand running at 6 m/s into a crumb crawling at 0.3 m/s barely notices it — not stopped dead by it. */
    @GameTest(template = "empty", batch = "minebox3d_push_head_on", timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void anEntityRunningIntoALightBodyComingAtItKeepsGoing(GameTestHelper helper) {
        // room ahead: knocked at the stand's pace, the crumb must not reach the barriers by the check (it stops there)
        area(helper, 16, 4);
        ArmorStand stand = target(helper, 1.5, 1.5);
        boolean[] running = {false};
        helper.onEachTick(() -> {
            if (running[0] && stand.isAlive()) {
                stand.setDeltaMovement(0.3, stand.getDeltaMovement().y, 0);
            }
        });
        Body[] crumb = new Body[1];
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(ticking(helper, stand), "the stand ticks"))
                .thenExecute(() -> {
                    running[0] = true;
                    // 0.6 kg
                    Vec3 at = helper.absoluteVec(new Vec3(7, 0.2, 1.5));
                    crumb[0] = physics(helper)
                            .createBody(new BodyDef()
                                    .type(BodyType.DYNAMIC)
                                    .position(at.x, at.y, at.z)
                                    .linearVelocity(-0.3f, 0, 0));
                    crumb[0].createShape(new ShapeDef().density(10).friction(0), Geometry.Box.of(0.2f, 0.2f, 0.2f));
                })
                .thenExecuteAfter(25, () -> {
                    running[0] = false;
                    EntityPushedByBodyEvent event = FIRST.get(stand);
                    helper.assertTrue(
                            event == null || event.getVelocityChange().length() < 0.5,
                            "pushed by no more than the crumb has to give: "
                                    + (event == null ? "none" : event.getVelocityChange()));
                    // else this proves nothing: they did meet, and the crumb was knocked ahead at the stand's pace
                    helper.assertTrue(
                            crumb[0].linearVelocity(new Vector3f()).x > 3,
                            "the crumb was knocked ahead: " + crumb[0].linearVelocity(new Vector3f()));
                    crumb[0].destroy();
                    stand.discard();
                    done(helper, 16, 4);
                });
    }

    @GameTest(template = "empty", batch = "minebox3d_push_side_by_side", timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void twoBodiesTogetherPushNoHarderThanTheirSpeed(GameTestHelper helper) {
        area(helper, 14, 4);
        ArmorStand stand = target(helper, 4, 1.5);
        Body[] irons = new Body[2];
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(ticking(helper, stand), "the stand ticks"))
                .thenExecute(() -> {
                    irons[0] = slider(helper, 0.5, 1.05, 4000, 6);
                    irons[1] = slider(helper, 0.5, 1.95, 4000, 6);
                })
                .thenExecuteAfter(20, () -> {
                    EntityPushedByBodyEvent event = FIRST.get(stand);
                    helper.assertTrue(
                            event != null && event.getVelocityChange().x > 4 && event.getVelocityChange().x < 6.5,
                            "about the irons' 6 m/s, not 12: " + (event == null ? "none" : event.getVelocityChange()));
                    irons[0].destroy();
                    irons[1].destroy();
                    stand.discard();
                    done(helper, 14, 4);
                });
    }

    /**
     * A crate riding on a falling stand lands with it: the stand's proxy is not driven into the ground and flung back.
     */
    @GameTest(template = "empty", batch = "minebox3d_push_landing", timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void aBodyRidingAFallingEntityLandsWithIt(GameTestHelper helper) {
        area(helper, 4, 4);
        ArmorStand stand = helper.spawn(EntityType.ARMOR_STAND, new Vec3(1.5, 3, 1.5));
        stand.setNoGravity(true);
        Body[] crate = new Body[1];
        double[] worst = {0};
        helper.onEachTick(() -> {
            if (crate[0] != null && crate[0].isValid()) {
                double above = crate[0].position(new Vector3d()).y - (stand.getY() + stand.getBbHeight() + 0.2);
                worst[0] = Math.max(worst[0], above);
            }
        });
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(ticking(helper, stand), "the stand ticks"))
                .thenExecute(() -> {
                    Vec3 at = helper.absoluteVec(new Vec3(1.5, 3 + stand.getBbHeight() + 0.2, 1.5));
                    crate[0] = physics(helper)
                            .createBody(new BodyDef().type(BodyType.DYNAMIC).position(at.x, at.y, at.z));
                    crate[0].createShape(new ShapeDef().density(300), Geometry.Box.of(0.2f, 0.2f, 0.2f));
                })
                .thenExecuteAfter(10, () -> stand.setNoGravity(false))
                .thenExecuteAfter(40, () -> {
                    helper.assertTrue(stand.onGround(), "the stand landed");
                    helper.assertTrue(
                            worst[0] < 0.3, "the crate never left its head by more than a little: " + worst[0]);
                    double resting = crate[0].position(new Vector3d()).y - (stand.getY() + stand.getBbHeight() + 0.2);
                    helper.assertTrue(Math.abs(resting) < 0.1, "and rests on it: " + resting);
                    crate[0].destroy();
                    stand.discard();
                    done(helper, 4, 4);
                });
    }

    /**
     * An item frame hanging in a body's way stays on its wall: a push would break it off
     * ({@code BlockAttachedEntity.push}).
     */
    @GameTest(template = "empty", batch = "minebox3d_push_frame", timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void aHangingEntityIsNeverPushedOffItsWall(GameTestHelper helper) {
        area(helper, 8, 4);
        helper.setBlock(new BlockPos(6, 0, 1), Blocks.STONE);
        ItemFrame frame = new ItemFrame(helper.getLevel(), helper.absolutePos(new BlockPos(5, 0, 1)), Direction.WEST);
        helper.getLevel().addFreshEntity(frame);
        Body iron = slider(helper, 1.5, 1.5, 4000, 6);
        helper.runAfterDelay(30, () -> {
            helper.assertTrue(frame.isAlive(), "the frame is still on its wall");
            helper.assertTrue(
                    physics(helper).entities().proxyOf(frame) != null, "and it did meet the iron (it has a proxy)");
            frame.discard();
            iron.destroy();
            done(helper, 8, 4);
        });
    }

    @GameTest(template = "empty", batch = "minebox3d_push_off", timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void aServerThatTurnsPushingOffGetsNone(GameTestHelper helper) {
        area(helper, 10, 4);
        ArmorStand stand = target(helper, 4, 1.5);
        double start = stand.getX();
        Body[] iron = new Body[1];
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(ticking(helper, stand), "the stand ticks"))
                .thenExecute(() -> {
                    physics(helper).entities().settings().pushEntities(false);
                    iron[0] = slider(helper, 0.5, 1.5, 4000, 6);
                })
                .thenExecuteAfter(20, () -> {
                    physics(helper).entities().settings().pushEntities(true);
                    helper.assertTrue(
                            Math.abs(stand.getX() - start) < 0.05 && !EVENTS.containsKey(stand), "not pushed");
                    helper.assertTrue(
                            relativeX(helper, iron[0]) < 4, "the iron stopped at the stand as before (kinematic)");
                    iron[0].destroy();
                    stand.discard();
                    done(helper, 10, 4);
                });
    }

    /**
     * A body of two boxes made over a stand, one box in front of the other: let out of the back one, it brings the
     * front one onto the stand's other side. Held between the two, the impulses Box3D gives it each way cancel: the
     * body takes back no more than that, and the stand is pushed no harder.
     */
    @GameTest(template = "empty", batch = "minebox3d_push_wedged", timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void aStandCaughtBetweenTwoBoxesOfABodyFlingsNeither(GameTestHelper helper) {
        area(helper, 10, 10);
        ArmorStand stand = target(helper, 4.5, 3.8);
        Body[] body = new Body[1];
        float[] fastest = new float[1];
        helper.onEachTick(() -> {
            if (body[0] != null && body[0].isValid()) {
                float speed = body[0].linearVelocity(new Vector3f()).length();
                fastest[0] = Math.max(fastest[0], speed);
            }
        });
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(ticking(helper, stand), "the stand ticks"))
                .thenExecute(() -> {
                    // the back box swallows the stand 0.55 into its front face, the front one 0.05 short of the stand,
                    // the body sliding towards it
                    Vec3 at = helper.absoluteVec(new Vec3(4.5, 0, 4.5));
                    body[0] = physics(helper)
                            .createBody(new BodyDef()
                                    .type(BodyType.DYNAMIC)
                                    .position(at.x, at.y, at.z)
                                    .linearVelocity(0, 0, 1));
                    ShapeDef shape = new ShapeDef().density(500).friction(0);
                    body[0].createShape(shape, Geometry.Box.of(1.0f, 0.3f, 1.0f, 0, 0.3f, 0));
                    body[0].createShape(shape, Geometry.Box.of(0.9f, 0.2f, 0.25f, 0, 0.2f, -1.25f));
                })
                .thenExecuteAfter(30, () -> {
                    // Box3D lets a body out of what it overlaps at a few m/s, spinning it as its shapes come out one
                    // after the other (up to 5 seen); flung, it went at hundreds
                    helper.assertTrue(fastest[0] < 8, "the body was never flung: " + fastest[0] + " m/s at most");
                    // pushed, the first and the last
                    EntityPushedByBodyEvent first = FIRST.get(stand), last = EVENTS.get(stand);
                    Vec3 firstPush = first == null ? Vec3.ZERO : first.getVelocityChange();
                    Vec3 lastPush = last == null ? Vec3.ZERO : last.getVelocityChange();
                    helper.assertTrue(
                            firstPush.length() < 8 && lastPush.length() < 8,
                            "nor the stand: " + firstPush + ", " + lastPush);
                    body[0].destroy();
                    stand.discard();
                    done(helper, 10, 10);
                });
    }

    /**
     * A private physics (a mod's own simulation) reads the level's entities but does not push them unless its maker
     * turns it on (doc 04 §9.3): two of them side by side, as made and turned on, each with iron sliding at a stand.
     */
    @GameTest(template = "empty", batch = "minebox3d_push_private", timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void aPrivatePhysicsPushesNoEntityUnlessItsMakerSaysSo(GameTestHelper helper) {
        area(helper, 10, 7);
        ArmorStand left = target(helper, 4, 1.5);
        ArmorStand pushed = target(helper, 4, 4.5);
        double leftStart = left.getX(), pushedStart = pushed.getX();
        LevelPhysics quiet = LevelPhysics.create(helper.getLevel(), new WorldDef().gravity(0, LevelPhysics.GRAVITY, 0));
        LevelPhysics loud = LevelPhysics.create(helper.getLevel(), new WorldDef().gravity(0, LevelPhysics.GRAVITY, 0));
        if (quiet == null || loud == null) {
            helper.fail("Box3D is not available");
            return;
        }
        helper.assertFalse(quiet.entities().settings().pushEntities(), "off in a private physics as made");
        helper.assertTrue(physics(helper).entities().settings().pushEntities(), "on in the level's own");
        loud.entities().settings().pushEntities(true);
        // stepped by their maker, once a game tick
        helper.onEachTick(() -> {
            if (quiet.world().isOpen() && loud.world().isOpen()) {
                quiet.tick();
                loud.tick();
            }
        });
        Body[] iron = new Body[2];
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(ticking(helper, left, pushed), "the stands tick"))
                .thenExecute(() -> {
                    iron[0] = slider(quiet, helper, 0.5, 1.5, 4000, 6);
                    iron[1] = slider(loud, helper, 0.5, 4.5, 4000, 6);
                })
                .thenExecuteAfter(20, () -> {
                    helper.assertFalse(quiet.isStopped() || loud.isStopped(), "both ran");
                    helper.assertTrue(
                            quiet.entities().proxyOf(left) != null, "the quiet one did meet its stand (a proxy)");
                    helper.assertTrue(
                            Math.abs(left.getX() - leftStart) < 0.05 && !EVENTS.containsKey(left),
                            "and did not push it: moved " + (left.getX() - leftStart));
                    helper.assertTrue(
                            relativeX(helper, iron[0]) < 4,
                            "its iron stopped at the stand, as at a wall: " + relativeX(helper, iron[0]));
                    helper.assertTrue(
                            pushed.getX() - pushedStart > 0.5 && EVENTS.containsKey(pushed),
                            "the one turned on pushed its stand: moved " + (pushed.getX() - pushedStart));
                    quiet.close();
                    loud.close();
                    left.discard();
                    pushed.discard();
                    done(helper, 10, 7);
                });
    }
}
