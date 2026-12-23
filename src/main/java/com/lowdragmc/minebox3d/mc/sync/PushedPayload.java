package com.lowdragmc.minebox3d.mc.sync;

import com.lowdragmc.minebox3d.MineBox3D;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * <b>A push a body gave what a client moves</b> (design doc {@code 04-entities-and-bodies.md} §30): server to the client
 * of the player, or of the one steering the vehicle, which adds it ({@code x, y, z}, blocks a tick) to the motion it
 * has. Minecraft's own motion packet would put the server's motion of the entity in its place.
 */
public record PushedPayload(int entity, float x, float y, float z) implements CustomPacketPayload {

    public static final Type<PushedPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(MineBox3D.MOD_ID, "pushed"));
    public static final StreamCodec<FriendlyByteBuf, PushedPayload> CODEC = StreamCodec.of(
            (buffer, payload) -> {
                buffer.writeVarInt(payload.entity);
                buffer.writeFloat(payload.x);
                buffer.writeFloat(payload.y);
                buffer.writeFloat(payload.z);
            },
            buffer ->
                    new PushedPayload(buffer.readVarInt(), buffer.readFloat(), buffer.readFloat(), buffer.readFloat()));

    public PushedPayload(Entity entity, Vec3 motion) {
        this(entity.getId(), (float) motion.x, (float) motion.y, (float) motion.z);
    }

    void apply(Level level) {
        Entity pushed = level.getEntity(entity);
        if (pushed != null) {
            pushed.setDeltaMovement(pushed.getDeltaMovement().add(x, y, z));
        }
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
