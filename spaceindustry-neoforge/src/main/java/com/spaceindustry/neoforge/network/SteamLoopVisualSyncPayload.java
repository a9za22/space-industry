package com.spaceindustry.neoforge.network;

import com.spaceindustry.neoforge.SpaceIndustryMod;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.ArrayList;
import java.util.List;

/**
 * Server-to-client steam-loop visual snapshot, emitted at the 2-4 Hz thermal
 * step cadence and filtered by {@link VisualSyncFilter}. Drives Flywheel
 * piston/louver/thermometer visuals, relief/condenser particles, spatial audio
 * and the M1 client goggle snapshot cache for all loop ports.
 */
public record SteamLoopVisualSyncPayload(
        String loopId,
        List<BlockPos> portCells,
        double pHighKpa,
        double pLowKpa,
        double deltaPKpa,
        double rpm,
        double suOutput,
        double baseCapacity,
        double waterKg,
        double condKg,
        int waterMb,
        int waterCapMb,
        double condCapKg,
        double reliefSetpointKpa,
        double hotRoomTempC,
        double coldRoomTempC,
        String regime,
        boolean dryBurn,
        boolean reliefActive,
        boolean surging,
        boolean heatStress,
        boolean frozen
) implements CustomPacketPayload {
    public static final String CHANNEL_NAME = "steam_loop_visual_sync";
    public static final int MAX_PORT_CELLS = 4096;
    public static final Type<SteamLoopVisualSyncPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(SpaceIndustryMod.MOD_ID, CHANNEL_NAME));

    public SteamLoopVisualSyncPayload {
        loopId = loopId == null ? "" : loopId;
        portCells = portCells == null ? List.of() : List.copyOf(portCells);
        regime = regime == null ? "" : regime;
    }

    public static final StreamCodec<RegistryFriendlyByteBuf, SteamLoopVisualSyncPayload> STREAM_CODEC =
            new StreamCodec<>() {
                @Override
                public SteamLoopVisualSyncPayload decode(RegistryFriendlyByteBuf buf) {
                    String loopId = buf.readUtf(256);
                    int portCount = buf.readVarInt();
                    if (portCount < 0 || portCount > MAX_PORT_CELLS) {
                        throw new IllegalArgumentException("Invalid port cell count " + portCount);
                    }
                    List<BlockPos> ports = new ArrayList<>(portCount);
                    for (int i = 0; i < portCount; i++) {
                        ports.add(buf.readBlockPos());
                    }
                    double pHigh = buf.readDouble();
                    double pLow = buf.readDouble();
                    double deltaP = buf.readDouble();
                    double rpm = buf.readDouble();
                    double suOutput = buf.readDouble();
                    double baseCapacity = buf.readDouble();
                    double waterKg = buf.readDouble();
                    double condKg = buf.readDouble();
                    int waterMb = buf.readVarInt();
                    int waterCapMb = buf.readVarInt();
                    double condCapKg = buf.readDouble();
                    double setpoint = buf.readDouble();
                    double hotTemp = buf.readDouble();
                    double coldTemp = buf.readDouble();
                    String regime = buf.readUtf(32);
                    int flags = buf.readUnsignedByte();
                    boolean dryBurn = (flags & 1) != 0;
                    boolean reliefActive = (flags & 2) != 0;
                    boolean surging = (flags & 4) != 0;
                    boolean heatStress = (flags & 8) != 0;
                    boolean frozen = (flags & 16) != 0;
                    return new SteamLoopVisualSyncPayload(
                            loopId, ports, pHigh, pLow, deltaP, rpm, suOutput, baseCapacity,
                            waterKg, condKg, waterMb, waterCapMb, condCapKg, setpoint,
                            hotTemp, coldTemp, regime,
                            dryBurn, reliefActive, surging, heatStress, frozen);
                }

                @Override
                public void encode(RegistryFriendlyByteBuf buf, SteamLoopVisualSyncPayload value) {
                    buf.writeUtf(value.loopId(), 256);
                    List<BlockPos> ports = value.portCells();
                    buf.writeVarInt(ports.size());
                    for (BlockPos pos : ports) {
                        buf.writeBlockPos(pos);
                    }
                    buf.writeDouble(value.pHighKpa());
                    buf.writeDouble(value.pLowKpa());
                    buf.writeDouble(value.deltaPKpa());
                    buf.writeDouble(value.rpm());
                    buf.writeDouble(value.suOutput());
                    buf.writeDouble(value.baseCapacity());
                    buf.writeDouble(value.waterKg());
                    buf.writeDouble(value.condKg());
                    buf.writeVarInt(value.waterMb());
                    buf.writeVarInt(value.waterCapMb());
                    buf.writeDouble(value.condCapKg());
                    buf.writeDouble(value.reliefSetpointKpa());
                    buf.writeDouble(value.hotRoomTempC());
                    buf.writeDouble(value.coldRoomTempC());
                    buf.writeUtf(value.regime(), 32);
                    int flags = (value.dryBurn() ? 1 : 0)
                            | (value.reliefActive() ? 2 : 0)
                            | (value.surging() ? 4 : 0)
                            | (value.heatStress() ? 8 : 0)
                            | (value.frozen() ? 16 : 0);
                    buf.writeByte(flags);
                }
            };

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(SteamLoopVisualSyncPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            Player player = context.player();
            if (player != null) {
                ClientVisualSyncHandler.applyLoop(player.level().dimension(), payload);
            }
        });
    }
}
