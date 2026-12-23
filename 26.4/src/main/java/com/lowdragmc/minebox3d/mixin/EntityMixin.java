package com.lowdragmc.minebox3d.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.lowdragmc.minebox3d.mc.entity.EntityBases;
import com.lowdragmc.minebox3d.mc.entity.EntityCollisions;
import com.lowdragmc.minebox3d.mc.sync.SyncedRiders;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.PositionPath;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Minecraft's entity movement sees the level's bodies (design doc {@code 04-entities-and-bodies.md} §11, 4c-1 / 4c-2):
 * every {@code Entity.move} first gathers the bodies near it (and is pushed out of one it is stuck in), the
 * axis-by-axis collision — the move's and its step-up's — cuts each axis by them after the blocks, and the move's
 * end finds the body it stands on now. All the work is in {@link EntityCollisions} and {@link EntityBases}; the entity
 * keeps its base here.
 */
@Mixin(Entity.class)
public abstract class EntityMixin implements EntityBases.Holder {

    @Unique
    @Nullable
    private EntityBases.Base minebox3d$base;

    @Override
    public EntityBases.@Nullable Base minebox3d$base() {
        return minebox3d$base;
    }

    @Override
    public void minebox3d$setBase(EntityBases.@Nullable Base base) {
        minebox3d$base = base;
    }

    @Shadow
    @Final
    private ArrayDeque<Entity.Movement> movementThisTick;

    /** The parts of its way that were a body's doing: of this tick's, and of the last one taken along the blocks. */
    @Unique
    @Nullable
    private List<Entity.Movement> minebox3d$carried;

    @Override
    public void minebox3d$carried(Entity.Movement part) {
        if (minebox3d$wasLastCarried() && movementThisTick.getLast().to().equals(part.from())) {
            // no tick of its own since: one part, or Minecraft puts the first of a hundred together as another
            minebox3d$carried.removeLast();
            Vec3 from = movementThisTick.removeLast().from();
            part = new Entity.Movement(from, part.to(), part.to().subtract(from));
        } else if (minebox3d$carried == null) {
            minebox3d$carried = new ArrayList<>();
        } else if (minebox3d$carried.size() >= 100) { // its way is never taken along the blocks
            minebox3d$carried.clear();
        }
        ((Entity) (Object) this).addMovementThisTick(part);
        minebox3d$carried.add(part);
    }

    @Unique
    private boolean minebox3d$wasLastCarried() {
        return minebox3d$carried != null
                && !minebox3d$carried.isEmpty()
                && minebox3d$carried.getLast() == movementThisTick.peekLast();
    }

    /**
     * This tick's way is about to be taken along the blocks, the last one let go: its carried parts too. Minecraft has
     * a gap between its last part and where the entity is now be a part of it. Teleported off the body it went none:
     * from where its tick began, as Minecraft has it for one that did not move.
     */
    @Inject(method = "applyEffectsFromBlocks()V", at = @At("HEAD"))
    private void minebox3d$takeCarried(CallbackInfo ci) {
        minebox3d$letGoCarried();
        Entity self = (Entity) (Object) this;
        if (minebox3d$wasLastCarried() && !movementThisTick.getLast().to().equals(self.position())) {
            movementThisTick.add(new Entity.Movement(self.oldPosition(), self.position()));
        }
    }

    @Unique
    private void minebox3d$letGoCarried() {
        if (minebox3d$carried != null) {
            minebox3d$carried.removeIf(part -> !EntityBases.isAmong(part, movementThisTick));
            if (minebox3d$carried.isEmpty()) {
                minebox3d$carried = null;
            }
        }
    }

    /**
     * Minecraft gathers an entity's fall from the way it went. Down with a lift is no fall, nor is up with one less of
     * one: the way without the parts a body carried it.
     */
    @WrapOperation(
            method = "applyEffectsFromBlocks(Ljava/util/List;Z)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/Entity;updateFallDistanceAndCheckFallDamage(DZLnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;)V"))
    private void minebox3d$fallByItself(
            Entity self,
            double up,
            boolean onGround,
            BlockState state,
            BlockPos pos,
            Operation<Void> original,
            List<Entity.Movement> way) {
        original.call(
                self,
                minebox3d$carried == null ? up : EntityBases.upWithout(minebox3d$carried, way),
                onGround,
                state,
                pos);
    }

    /**
     * On a client, where Minecraft's packets have an entity the server says stands on a body: let go meanwhile
     * (SyncedRiders). Of the way a packet has it take there, its end: the way is over by the time it is let go.
     */
    @Inject(
            method = "moveOrInterpolateTo(Lnet/minecraft/world/entity/PositionPath;FFZ)V",
            at = @At("HEAD"),
            cancellable = true)
    private void minebox3d$keepPlaced(
            @Nullable PositionPath position, float yaw, float pitch, boolean hasRotation, CallbackInfo ci) {
        Entity self = (Entity) (Object) this;
        if (self.level().isClientSide()
                && SyncedRiders.keepsPlaced(
                        self, position == null ? null : position.endPosition(), yaw, pitch, hasRotation)) {
            ci.cancel();
        }
    }

    @Inject(method = "move", at = @At("HEAD"))
    private void minebox3d$beginMove(MoverType type, Vec3 motion, CallbackInfo ci) {
        EntityCollisions.beginMove((Entity) (Object) this, type, motion);
    }

    @Inject(method = "move", at = @At("RETURN"))
    private void minebox3d$endMove(MoverType type, Vec3 motion, CallbackInfo ci) {
        EntityCollisions.endMove((Entity) (Object) this);
    }

    @Inject(method = "collide", at = @At("HEAD"))
    private void minebox3d$collide(Vec3 motion, CallbackInfoReturnable<Vec3> cir) {
        EntityCollisions.collide(motion);
    }

    /**
     * Whether it stepped up: what it stepped over is not pushed. And, in the server's own run of a player, held up by
     * the body it stands on there.
     */
    @ModifyReturnValue(method = "collide", at = @At("RETURN"))
    private Vec3 minebox3d$collided(Vec3 result, Vec3 motion) {
        return EntityCollisions.collided((Entity) (Object) this, motion, result);
    }

    /** The step-up's own sweeps. */
    @WrapOperation(
            method = "collide",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/Entity;collideWithShapes(Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/AABB;Ljava/util/List;)Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 minebox3d$stepUpWithBodies(Vec3 motion, AABB box, List<VoxelShape> shapes, Operation<Vec3> original) {
        return EntityCollisions.isActive()
                ? EntityCollisions.collideWithShapes(motion, box, shapes, false)
                : original.call(motion, box, shapes);
    }

    @WrapOperation(
            method = "collide",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/Entity;collectCandidateStepUpHeights(Lnet/minecraft/world/phys/AABB;Ljava/util/List;FF)[F"))
    private float[] minebox3d$stepOntoBodies(
            AABB box, List<VoxelShape> shapes, float stepHeight, float clippedY, Operation<float[]> original) {
        return EntityCollisions.stepUpHeights(original.call(box, shapes, stepHeight, clippedY), box, stepHeight);
    }

    /** The move's sweep (and anyone else's {@code collideBoundingBox} during a move, or a proxy's prediction). */
    @WrapOperation(
            method =
                    "collideBoundingBox(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/AABB;Lnet/minecraft/world/level/Level;Ljava/util/List;)Lnet/minecraft/world/phys/Vec3;",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/Entity;collideWithShapes(Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/AABB;Ljava/util/List;)Lnet/minecraft/world/phys/Vec3;"))
    private static Vec3 minebox3d$collideWithBodies(
            Vec3 motion, AABB box, List<VoxelShape> shapes, Operation<Vec3> original) {
        return EntityCollisions.isActive()
                ? EntityCollisions.collideWithShapes(motion, box, shapes, true)
                : original.call(motion, box, shapes);
    }
}
