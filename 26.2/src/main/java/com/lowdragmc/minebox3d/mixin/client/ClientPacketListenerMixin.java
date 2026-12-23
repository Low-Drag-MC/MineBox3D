package com.lowdragmc.minebox3d.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.lowdragmc.minebox3d.mc.sync.BodySyncPayload;
import com.lowdragmc.minebox3d.mc.sync.SyncedRiders;
import java.util.Optional;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.PositionMoveRotation;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The client and entities standing on bodies (design doc {@code 04-entities-and-bodies.md} §11.2 #3): one the server
 * says stands on a body here is kept there on the replica (SyncedRiders), so where Minecraft's own packets have it is
 * let go meanwhile (the last kept for when it leaves the body) — what they ease it to in {@code EntityMixin}, where
 * they put it at once here; and where the server puts this client's player, it is held till the bodies around are sent.
 */
@Mixin(ClientPacketListener.class)
public abstract class ClientPacketListenerMixin {

    /** Too far off, or its chunk not ticking here: put there without easing. */
    @WrapOperation(
            method = "handleEntityPositionSync",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/entity/Entity;snapTo(Lnet/minecraft/world/phys/Vec3;FF)V"))
    private void minebox3d$keepPlaced(Entity entity, Vec3 at, float yaw, float pitch, Operation<Void> original) {
        if (!SyncedRiders.keepsPlaced(entity, Optional.of(at), Optional.of(yaw), Optional.of(pitch))) {
            original.call(entity, at, yaw, pitch);
        }
    }

    /** A teleport too far to ease: it goes there, and once more when it is let go, if it is kept here meanwhile. */
    @WrapOperation(
            method = "setValuesFromPositionPacket",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/entity/Entity;setPos(Lnet/minecraft/world/phys/Vec3;)V"))
    private static void minebox3d$missedTeleport(
            Entity entity, Vec3 at, Operation<Void> original, @Local(ordinal = 2) PositionMoveRotation to) {
        SyncedRiders.keepsPlaced(entity, Optional.of(at), Optional.of(to.yRot()), Optional.of(to.xRot()));
        original.call(entity, at);
    }

    /** One kept on its body goes on as smoothly as one easing: who rides it here is not put anew. */
    @ModifyExpressionValue(
            method = "handleEntityPositionSync",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;isInterpolating()Z"))
    private boolean minebox3d$movesSmoothly(boolean interpolating, @Local Entity entity) {
        return interpolating || SyncedRiders.placedHere(entity);
    }

    @WrapOperation(
            method = "handleRotateMob",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;lerpHeadTo(FI)V"))
    private void minebox3d$keepPlacedHead(Entity entity, float yaw, int steps, Operation<Void> original) {
        if (!SyncedRiders.keepsPlacedHead(entity, yaw)) {
            original.call(entity, yaw, steps);
        }
    }

    @Inject(method = "handleMovePlayer", at = @At("RETURN"))
    private void minebox3d$putHere(ClientboundPlayerPositionPacket packet, CallbackInfo ci) {
        SyncedRiders.putHere(((ClientPacketListener) (Object) this).hasChannel(BodySyncPayload.TYPE));
    }
}
