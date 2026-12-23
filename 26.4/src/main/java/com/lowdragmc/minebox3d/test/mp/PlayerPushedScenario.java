package com.lowdragmc.minebox3d.test.mp;

import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenario;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioOptions;
import com.lowdragmc.minebox3d.mc.LevelBodies;
import com.lowdragmc.minebox3d.mc.LevelPhysics;
import com.lowdragmc.minebox3d.mc.entity.EntityBases;
import com.lowdragmc.minebox3d.mc.entity.EntityPushedByBodyEvent;
import com.lowdragmc.minebox3d.physics.Body;
import com.lowdragmc.minebox3d.physics.BodyDef;
import com.lowdragmc.minebox3d.physics.BodyType;
import com.lowdragmc.minebox3d.physics.Geometry;
import com.lowdragmc.minebox3d.physics.ShapeDef;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.vehicle.boat.Boat;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.VanillaGameEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;

/**
 * <b>What a body does to a player, as the player's own client has it</b> (design doc
 * {@code 04-entities-and-bodies.md} §30), over a real dedicated server and a real client:
 * <ul>
 * <li>A and an armor stand ride a lift down, then A in a boat: none is ever said to hit the ground;</li>
 * <li>A, standing, is run into: A goes as fast as the push the server gave, and the body along with A;</li>
 * <li>A, in a boat gliding on ice, is run into from behind: the boat keeps its speed and goes faster by the push.</li>
 * </ul>
 *
 * <p>{@code ./gradlew runMpTest -PldMpTest=group:minebox3d -PldTestHeadless}
 */
@LDLRegister(
        name = "mb3_mp_player_pushed",
        group = "minebox3d",
        registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class PlayerPushedScenario implements MPScenario {

    private static final String LIFT = "mb3_mp_lift";
    private static final String RAM = "mb3_mp_ram";
    private static final String STAND = "mb3_mp_lift_stand";
    private static final String BOAT = "mb3_mp_pushed_boat";
    private static final double GROUND = -60;
    private static final int ICE = 60;

    /** On the server, by entity id: how often it hit the ground; the first push a body gave it. */
    private static final Map<Integer, Integer> LANDINGS = new ConcurrentHashMap<>();

    private static final Map<Integer, Vec3> PUSHES = new ConcurrentHashMap<>();
    private static boolean listening;

    private static void listen() {
        if (!listening) {
            listening = true;
            NeoForge.EVENT_BUS.addListener((VanillaGameEvent event) -> {
                if (event.getCause() != null && event.getVanillaEvent().is(GameEvent.HIT_GROUND.key())) {
                    LANDINGS.merge(event.getCause().getId(), 1, Integer::sum);
                }
            });
            NeoForge.EVENT_BUS.addListener((EntityPushedByBodyEvent event) ->
                    PUSHES.putIfAbsent(event.getEntity().getId(), event.getVelocityChange()));
        }
        LANDINGS.clear();
        PUSHES.clear();
    }

    @Override
    public void configure(MPScenarioOptions options) {
        options.clients("A").tags("mp", "sync", "players");
    }

    private static LevelPhysics physics(ServerContext sc) {
        LevelPhysics physics = LevelPhysics.of(sc.server().overworld());
        if (physics == null) {
            throw new IllegalStateException("Box3D is not available on the server");
        }
        return physics;
    }

    @Nullable
    private static Body named(ServerContext sc, String name) {
        for (Body body : physics(sc).world().bodies()) {
            if (body.isValid() && name.equals(body.name())) {
                return body;
            }
        }
        return null;
    }

    @Nullable
    private static Entity called(ServerContext sc, String name) {
        for (Entity entity : sc.server().overworld().getAllEntities()) {
            if (entity.hasCustomName() && name.equals(entity.getCustomName().getString())) {
                return entity;
            }
        }
        return null;
    }

    private static void destroy(ServerContext sc, String name) {
        Body body = named(sc, name);
        if (body != null) {
            body.destroy();
        }
    }

    /** Two tonnes of iron without friction, on the ground at {@code x}, still. */
    private static void ram(ServerContext sc, double x) {
        Body ram = physics(sc)
                .createBody(new BodyDef()
                        .type(BodyType.DYNAMIC)
                        .position(x, GROUND + 0.4, 20.5)
                        .name(RAM));
        ram.createShape(new ShapeDef().density(4000).friction(0), Geometry.Box.of(0.4f, 0.4f, 0.4f));
        LevelBodies.setSynced(ram, true);
    }

    /** A boat with A at its oars. */
    private static void boat(ServerContext sc, double x, double y, double z) {
        Boat boat = EntityTypes.OAK_BOAT.create(sc.server().overworld(), EntitySpawnReason.COMMAND);
        boat.snapTo(x, y, z);
        boat.setCustomName(Component.literal(BOAT));
        sc.server().overworld().addFreshEntity(boat);
        sc.player("A").teleportTo(sc.server().overworld(), x, y, z, Set.of(), 0, 0, true);
        sc.player("A").startRiding(boat, true, false);
    }

    /** A's own speed along x in each tick recorded, m/s. */
    private static double[] speeds() {
        List<double[]> ticks = MpClient.tracked();
        double[] speeds = new double[Math.max(0, ticks.size() - 1)];
        for (int i = 0; i < speeds.length; i++) {
            speeds[i] = (ticks.get(i + 1)[0] - ticks.get(i)[0]) * 20;
        }
        return speeds;
    }

    private static double fastest(double[] speeds) {
        double fastest = 0;
        for (double speed : speeds) {
            fastest = Math.max(fastest, speed);
        }
        return fastest;
    }

    private static void still(ServerContext sc, String who, Integer entity) {
        int landings = LANDINGS.getOrDefault(entity, 0);
        sc.check(who + " never hit the ground on the way down", landings == 0, 0, landings);
    }

    @Override
    public void define(MPScenarioBuilder s) {
        s.server("A, playing survival, and a stand on a lift high up", sc -> {
                    listen();
                    sc.player("A").setGameMode(GameType.SURVIVAL);
                    Body lift = physics(sc)
                            .createBody(new BodyDef()
                                    .type(BodyType.KINEMATIC)
                                    .position(2.5, GROUND + 9.75, 20.5)
                                    .name(LIFT));
                    lift.createShape(new ShapeDef(), Geometry.Box.of(2, 0.25f, 2));
                    LevelBodies.setSynced(lift, true);
                    ArmorStand stand =
                            EntityTypes.ARMOR_STAND.create(sc.server().overworld(), EntitySpawnReason.COMMAND);
                    stand.snapTo(3.5, GROUND + 10.5, 21.5);
                    stand.setCustomName(Component.literal(STAND));
                    sc.server().overworld().addFreshEntity(stand);
                    sc.player("A").teleportTo(sc.server().overworld(), 1.5, GROUND + 10.5, 19.5, Set.of(), 0, 0, true);
                })
                .client(
                        "A",
                        "A stands on the lift",
                        b -> b.waitUntil("standing on it", ctx -> {
                            Body lift = MpClient.replica(LIFT);
                            return lift != null
                                    && MpClient.self().onGround()
                                    && EntityBases.baseOf(MpClient.self()) == lift;
                        }))
                .serverWaitUntil("both stand on it on the server", sc -> {
                    Body lift = named(sc, LIFT);
                    Entity stand = called(sc, STAND);
                    return stand != null
                            && EntityBases.baseOf(stand) == lift
                            && EntityBases.baseOf(sc.player("A")) == lift;
                })
                .serverSettle(10)
                .server("the lift goes down at 4 m/s", sc -> {
                    sc.check(
                            "they hit it as they came down on it",
                            LANDINGS.keySet()
                                    .containsAll(List.of(
                                            sc.player("A").getId(),
                                            called(sc, STAND).getId())),
                            "both",
                            LANDINGS);
                    LANDINGS.clear();
                    named(sc, LIFT).setLinearVelocity(0, -4, 0);
                })
                .serverSettle(30)
                .server("nobody hit the ground", sc -> {
                    named(sc, LIFT).setLinearVelocity(0, 0, 0);
                    double y = sc.player("A").getY() - GROUND;
                    sc.check("A went down with it", y < 5, "< 5", y);
                    still(sc, "A", sc.player("A").getId());
                    still(sc, "the stand", called(sc, STAND).getId());
                    boat(sc, 2.5, sc.player("A").getY(), 20.5);
                })
                .serverSettle(20)
                .server("A in a boat on it, down at 4 m/s again", sc -> {
                    LANDINGS.clear();
                    named(sc, LIFT).setLinearVelocity(0, -4, 0);
                })
                .serverSettle(12)
                .server("nor did the boat", sc -> {
                    named(sc, LIFT).setLinearVelocity(0, 0, 0);
                    Entity boat = called(sc, BOAT);
                    double y = boat.getY() - GROUND;
                    sc.check("the boat went down with it", y < 3 && boat.getY() > GROUND, "(0, 3)", y);
                    still(sc, "the boat", boat.getId());
                    still(sc, "A in it", sc.player("A").getId());
                    sc.player("A").stopRiding();
                    boat.discard();
                    destroy(sc, LIFT);
                    sc.player("A").teleportTo(sc.server().overworld(), 4.5, GROUND, 20.5, Set.of(), 0, 0, true);
                    ram(sc, 0.5);
                })
                .client("A", "A on the ground, the ram in sight", b -> b.waitUntil(
                                "there",
                                ctx -> MpClient.replica(RAM) != null
                                        && MpClient.self().onGround()
                                        && MpClient.self().getX() > 4)
                        .step("record", ctx -> MpClient.track(RAM)))
                .server("the ram runs at A at 6 m/s", sc -> {
                    PUSHES.clear();
                    named(sc, RAM).setLinearVelocity(6, 0, 0);
                })
                .serverSettle(25)
                .fetch("push", "the push the server gave A", Double.class, sc -> PUSHES.getOrDefault(
                                sc.player("A").getId(), Vec3.ZERO)
                        .x)
                .client(
                        "A",
                        "A went by the push",
                        b -> b.step("how fast", ctx -> {
                            double push = ctx.get("push"), went = fastest(speeds());
                            ctx.check("pushed as the masses say", push > 5 && push < 6.5, "(5, 6.5) m/s", push);
                            ctx.check("A at that speed", went > 0.9 * push && went < 1.3 * push, "about " + push, went);
                            MpClient.track(null);
                        }))
                .server("A in a boat on ice, the ram behind it", sc -> {
                    // it met A at 3.8
                    double went = named(sc, RAM).position(new Vector3d()).x;
                    sc.check("the ram did not stop at where A stood", went > 4.3, "> 4.3", went);
                    destroy(sc, RAM);
                    for (int x = -8; x < ICE; x++) {
                        for (int z = 19; z < 23; z++) {
                            sc.server()
                                    .overworld()
                                    .setBlockAndUpdate(
                                            new BlockPos(x, (int) GROUND - 1, z), Blocks.BLUE_ICE.defaultBlockState());
                        }
                    }
                    boat(sc, 2.5, GROUND, 20.5);
                    ram(sc, -3.5);
                })
                .client(
                        "A",
                        "A's client steers the boat, the ram in sight",
                        b -> b.waitUntil(
                                "there",
                                ctx -> MpClient.replica(RAM) != null
                                        && MpClient.self().getVehicle() != null
                                        && MpClient.self().getVehicle().onGround()))
                .serverSettle(10)
                .client(
                        "A",
                        "the boat glides off at 6 m/s",
                        b -> b.step("go", ctx -> {
                            MpClient.track(RAM);
                            MpClient.self().getVehicle().setDeltaMovement(0.3, 0, 0);
                        }))
                .server("the ram after it at 14", sc -> {
                    PUSHES.clear();
                    named(sc, RAM).setLinearVelocity(14, 0, 0);
                })
                .serverSettle(35)
                .fetch("push", "the push the server gave the boat", Double.class, sc -> PUSHES.getOrDefault(
                                called(sc, BOAT).getId(), Vec3.ZERO)
                        .x)
                .client("A", "the boat goes faster by it", b -> b.step("how fast", ctx -> boatSpeeds(ctx)))
                .teardownServer("clean up", sc -> {
                    sc.player("A").stopRiding();
                    for (String name : new String[] {STAND, BOAT}) {
                        Entity entity = called(sc, name);
                        if (entity != null) {
                            entity.discard();
                        }
                    }
                    destroy(sc, LIFT);
                    destroy(sc, RAM);
                    for (int x = -8; x < ICE; x++) {
                        for (int z = 19; z < 23; z++) {
                            sc.server()
                                    .overworld()
                                    .setBlockAndUpdate(
                                            new BlockPos(x, (int) GROUND - 1, z),
                                            Blocks.GRASS_BLOCK.defaultBlockState());
                        }
                    }
                    sc.player("A").setGameMode(GameType.CREATIVE);
                });
    }

    private static void boatSpeeds(TestContext ctx) {
        double push = ctx.get("push");
        double[] speeds = speeds();
        MpClient.track(null);
        ctx.check("pushed from behind", push > 4 && push < 12, "(4, 12) m/s", push);
        double fastest = fastest(speeds), slowest = fastest;
        for (int i = 2; i < speeds.length; i++) {
            slowest = Math.min(slowest, speeds[i]);
        }
        ctx.check("the boat never lost the speed it had", slowest > 4, "> 4 m/s", slowest);
        ctx.check("and has the push's more", fastest > 5 + 0.9 * push, "> " + (5 + 0.9 * push), fastest);
        ctx.check("but goes no faster than the ram", fastest < 16, "< 16 m/s", fastest);
    }
}
