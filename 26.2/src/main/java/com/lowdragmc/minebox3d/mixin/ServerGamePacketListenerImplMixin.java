package com.lowdragmc.minebox3d.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import com.lowdragmc.minebox3d.mc.entity.EntityCollisions;
import com.lowdragmc.minebox3d.mc.sync.SyncedRiders;
import java.util.Set;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundMoveVehiclePacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.PositionMoveRotation;
import net.minecraft.world.entity.Relative;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Slice;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The server and a player standing on a body (design doc {@code 04-entities-and-bodies.md} §11.2 #2 / #3):
 * <ul>
 * <li>its move — or its vehicle's — is put in the server's frame before it is checked: the position the move handler
 * reads is where on the server's body the client said, right before, that it stands (SyncedRiders.convert);</li>
 * <li>a body under it is something around, for the flying kick;</li>
 * <li>wherever the server puts it, its client is told when the bodies around are sent (SyncedRiders.putSomewhere);</li>
 * <li>whether its client last said it is on the ground is kept, for the server's own run of the player, which meets no
 * bodies (EntityCollisions.collided, §29).</li>
 * </ul>
 */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class ServerGamePacketListenerImplMixin implements EntityCollisions.ClientWord {

    @Shadow
    public ServerPlayer player;

    /** Kept here, not read off the player: what the server's own run leaves there is not the client's word. */
    @Unique
    private boolean minebox3d$saysOnGround;

    @Override
    public boolean minebox3d$saysOnGround() {
        return minebox3d$saysOnGround;
    }

    /** Of a move the server took: one it refused says nothing of where the player is. */
    @Inject(
            method = "handleMovePlayer",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerPlayer;setOnGroundWithMovement(ZZLnet/minecraft/world/phys/Vec3;)V"))
    private void minebox3d$keepWord(ServerboundMovePlayerPacket packet, CallbackInfo ci) {
        minebox3d$saysOnGround = packet.isOnGround();
    }

    @ModifyReturnValue(method = "noBlocksAround", at = @At("RETURN"))
    private boolean minebox3d$noBodiesAround(boolean noBlocks, Entity entity) {
        return noBlocks && !EntityCollisions.isBodyUnder(entity);
    }

    // the move's own read of its position (the first getX(0) only checks it is a number): x, then y and z of the same

    @ModifyExpressionValue(
            method = "handleMovePlayer",
            at =
                    @At(
                            value = "INVOKE",
                            ordinal = 1,
                            target = "Lnet/minecraft/network/protocol/game/ServerboundMovePlayerPacket;getX(D)D"))
    private double minebox3d$moveX(
            double x, ServerboundMovePlayerPacket packet, @Share("converted") LocalRef<Vec3> converted) {
        if (packet.hasPosition()) {
            converted.set(
                    SyncedRiders.convert(player, false, x, packet.getY(player.getY()), packet.getZ(player.getZ())));
        }
        return converted.get() == null ? x : converted.get().x;
    }

    @ModifyExpressionValue(
            method = "handleMovePlayer",
            at =
                    @At(
                            value = "INVOKE",
                            ordinal = 1,
                            target = "Lnet/minecraft/network/protocol/game/ServerboundMovePlayerPacket;getY(D)D"))
    private double minebox3d$moveY(double y, @Share("converted") LocalRef<Vec3> converted) {
        return converted.get() == null ? y : converted.get().y;
    }

    @ModifyExpressionValue(
            method = "handleMovePlayer",
            at =
                    @At(
                            value = "INVOKE",
                            ordinal = 1,
                            target = "Lnet/minecraft/network/protocol/game/ServerboundMovePlayerPacket;getZ(D)D"))
    private double minebox3d$moveZ(double z, @Share("converted") LocalRef<Vec3> converted) {
        return converted.get() == null ? z : converted.get().z;
    }

    /** The vehicle's: every read of its position once the vehicle is known, the checks for numbers before it left be. */
    @ModifyExpressionValue(
            method = "handleMoveVehicle",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/network/protocol/game/ServerboundMoveVehiclePacket;position()Lnet/minecraft/world/phys/Vec3;"),
            slice =
                    @Slice(
                            from =
                                    @At(
                                            value = "INVOKE",
                                            target =
                                                    "Lnet/minecraft/server/level/ServerPlayer;getRootVehicle()Lnet/minecraft/world/entity/Entity;")))
    private Vec3 minebox3d$vehiclePosition(
            Vec3 position, ServerboundMoveVehiclePacket packet, @Share("converted") LocalRef<Vec3> converted) {
        if (converted.get() == null) {
            Vec3 there = SyncedRiders.convert(player, true, position.x, position.y, position.z);
            converted.set(there == null ? position : there);
        }
        return converted.get();
    }

    @Inject(method = "teleport(Lnet/minecraft/world/entity/PositionMoveRotation;Ljava/util/Set;)V", at = @At("RETURN"))
    private void minebox3d$putSomewhere(PositionMoveRotation to, Set<Relative> relative, CallbackInfo ci) {
        minebox3d$saysOnGround = false; // said of where it was
        SyncedRiders.putSomewhere(player);
    }
}
