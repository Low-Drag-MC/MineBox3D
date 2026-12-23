package com.lowdragmc.minebox3d.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.lowdragmc.minebox3d.mc.entity.EntityCollisions;
import com.lowdragmc.minebox3d.mc.sync.SyncedRiders;
import java.util.Set;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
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
import org.spongepowered.asm.mixin.injection.ModifyVariable;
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
            method = "handlePlayerPositionChange",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerPlayer;setOnGroundWithMovement(ZZLnet/minecraft/world/phys/Vec3;)V"))
    private void minebox3d$keepWord(
            double x,
            double y,
            double z,
            float yaw,
            float pitch,
            boolean onGround,
            boolean horizontalCollision,
            CallbackInfo ci) {
        minebox3d$saysOnGround = onGround;
    }

    /** One standing on a body is not standing on air: no blocks are missing on its client, to be sent again. */
    @WrapWithCondition(
            method = "handlePlayerPositionChange",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/network/ServerGamePacketListenerImpl;forceSendPlayerSupportBlocks()V"))
    private boolean minebox3d$standsOnNoBody(ServerGamePacketListenerImpl self) {
        return !EntityCollisions.isBodyUnder(player);
    }

    @ModifyReturnValue(method = "noBlocksAround", at = @At("RETURN"))
    private boolean minebox3d$noBodiesAround(boolean noBlocks, Entity entity) {
        return noBlocks && !EntityCollisions.isBodyUnder(entity);
    }

    /**
     * A move packet's position, on its way to be checked — not the one a client answers a teleport with, which goes
     * the same way: that is where the server put it.
     */
    @WrapOperation(
            method = "handleMovePlayer",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/network/ServerGamePacketListenerImpl;handlePlayerPositionChange(DDDFFZZ)V"))
    private void minebox3d$move(
            ServerGamePacketListenerImpl self,
            double x,
            double y,
            double z,
            float yaw,
            float pitch,
            boolean onGround,
            boolean horizontalCollision,
            Operation<Void> original,
            ServerboundMovePlayerPacket packet) {
        Vec3 there = packet.hasPosition() ? SyncedRiders.convert(player, false, x, y, z) : null;
        original.call(
                self,
                there == null ? x : there.x,
                there == null ? y : there.y,
                there == null ? z : there.z,
                yaw,
                pitch,
                onGround,
                horizontalCollision);
    }

    /** The vehicle's, once it is known to be the one the player steers: before the first read of where that is now. */
    @ModifyVariable(
            method = "handleMoveVehicle",
            at = @At(value = "INVOKE", ordinal = 0, target = "Lnet/minecraft/world/entity/Entity;getX()D"))
    private Vec3 minebox3d$moveVehicle(Vec3 to) {
        Vec3 there = SyncedRiders.convert(player, true, to.x, to.y, to.z);
        return there == null ? to : there;
    }

    @Inject(method = "teleport(Lnet/minecraft/world/entity/PositionMoveRotation;Ljava/util/Set;)V", at = @At("RETURN"))
    private void minebox3d$putSomewhere(PositionMoveRotation to, Set<Relative> relative, CallbackInfo ci) {
        minebox3d$saysOnGround = false; // said of where it was
        SyncedRiders.putSomewhere(player);
    }
}
