package com.spaceindustry.neoforge.network;

import com.spaceindustry.neoforge.SpaceIndustryMod;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Server-to-client room visual snapshot, emitted at the 2-4 Hz thermal step
 * cadence and filtered by {@link VisualSyncFilter}. Drives client-side
 * blackbody tint pulse, warm draft/heat-mist particles, thermal audio and the
 * M1 client goggle snapshot cache.
 */
public record RoomVisualSyncPayload(
        String roomId,
        BlockPos anchor,
        int minX,
        int minY,
        int minZ,
        int maxX,
        int maxY,
        int maxZ,
        double tempC,
        double prevTempC,
        String status,
        boolean frozen,
        boolean heatStress
) implements CustomPacketPayload {
    public static final String CHANNEL_NAME = "room_visual_sync";
    public static final Type<RoomVisualSyncPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(SpaceIndustryMod.MOD_ID, CHANNEL_NAME));

    public RoomVisualSyncPayload {
        roomId = roomId == null ? "" : roomId;
        anchor = anchor == null ? BlockPos.ZERO : anchor;
        status = status == null ? "" : status;
    }

    public static final StreamCodec<RegistryFriendlyByteBuf, RoomVisualSyncPayload> STREAM_CODEC =
            new StreamCodec<>() {
                @Override
                public RoomVisualSyncPayload decode(RegistryFriendlyByteBuf buf) {
                    String roomId = buf.readUtf(256);
                    BlockPos anchor = buf.readBlockPos();
                    int minX = buf.readVarInt();
                    int minY = buf.readVarInt();
                    int minZ = buf.readVarInt();
                    int maxX = buf.readVarInt();
                    int maxY = buf.readVarInt();
                    int maxZ = buf.readVarInt();
                    double tempC = buf.readDouble();
                    double prevTempC = buf.readDouble();
                    String status = buf.readUtf(64);
                    boolean frozen = buf.readBoolean();
                    boolean heatStress = buf.readBoolean();
                    return new RoomVisualSyncPayload(
                            roomId, anchor, minX, minY, minZ, maxX, maxY, maxZ,
                            tempC, prevTempC, status, frozen, heatStress);
                }

                @Override
                public void encode(RegistryFriendlyByteBuf buf, RoomVisualSyncPayload value) {
                    buf.writeUtf(value.roomId(), 256);
                    buf.writeBlockPos(value.anchor());
                    buf.writeVarInt(value.minX());
                    buf.writeVarInt(value.minY());
                    buf.writeVarInt(value.minZ());
                    buf.writeVarInt(value.maxX());
                    buf.writeVarInt(value.maxY());
                    buf.writeVarInt(value.maxZ());
                    buf.writeDouble(value.tempC());
                    buf.writeDouble(value.prevTempC());
                    buf.writeUtf(value.status(), 64);
                    buf.writeBoolean(value.frozen());
                    buf.writeBoolean(value.heatStress());
                }
            };

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(RoomVisualSyncPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            Player player = context.player();
            if (player != null) {
                ClientVisualSyncHandler.applyRoom(player.level().dimension(), payload);
            }
        });
    }
}
