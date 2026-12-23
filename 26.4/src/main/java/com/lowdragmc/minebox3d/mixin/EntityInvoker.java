package com.lowdragmc.minebox3d.mixin;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** What Minecraft keeps to itself of an entity's moves, for {@code EntityCollisions}. */
@Mixin(Entity.class)
public interface EntityInvoker {

    /** A move's collision, its step-up included — for a proxy's prediction. */
    @Invoker("collide")
    Vec3 minebox3d$collide(Vec3 motion);

    /** The restitution of its own that it bounces off what it hits with (a sulfur cube with a block in it). */
    @Invoker("getEntityBounciness")
    double minebox3d$bounciness();
}
