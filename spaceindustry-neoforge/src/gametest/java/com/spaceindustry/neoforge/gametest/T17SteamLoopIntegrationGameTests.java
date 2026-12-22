package com.spaceindustry.neoforge.gametest;

import com.spaceindustry.core.spatial.RoomStatus;
import com.spaceindustry.core.world.VoxelPos;
import com.spaceindustry.neoforge.SpaceIndustryMod;
import com.spaceindustry.neoforge.block.components.BlackbodyGlow;
import com.spaceindustry.neoforge.block.components.CondenserBankBlockEntity;
import com.spaceindustry.neoforge.block.components.ConductivePlateBlockEntity;
import com.spaceindustry.neoforge.block.components.EvaporatorCasingBlockEntity;
import com.spaceindustry.neoforge.block.components.FireboxGrateBlockEntity;
import com.spaceindustry.neoforge.block.components.PressureReliefValveBlockEntity;
import com.spaceindustry.neoforge.block.components.SteamPistonBlockEntity;
import com.spaceindustry.neoforge.block.components.ThermalLouverBlock;
import com.spaceindustry.neoforge.block.components.ThermalLouverBlockEntity;
import com.spaceindustry.neoforge.block.components.WallThermometerBlockEntity;
import com.spaceindustry.neoforge.network.ClientVisualSyncHandler;
import com.spaceindustry.neoforge.network.RoomVisualSyncPayload;
import com.spaceindustry.neoforge.network.SteamLoopVisualSyncPayload;
import com.spaceindustry.neoforge.network.VisualSyncFilter;
import com.spaceindustry.neoforge.registry.ModBlocks;
import com.spaceindustry.neoforge.state.RoomWorldManager;
import com.spaceindustry.neoforge.state.SpaceIndustrySavedData;
import com.spaceindustry.neoforge.state.SteamLoopRuntime;
import com.spaceindustry.neoforge.world.NeoForgeWorldView;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.kinetics.KineticNetwork;
import com.simibubi.create.content.kinetics.RotationPropagator;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;

import javax.management.MBeanServer;
import javax.management.ObjectName;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@GameTestHolder(SpaceIndustryMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class T17SteamLoopIntegrationGameTests {
    private static final String TEMPLATE = "empty_16x10x16";

    private T17SteamLoopIntegrationGameTests() {
    }

    // ------------------------------------------------------------------
    // Dirty-threshold filter contract
    // ------------------------------------------------------------------

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = TEMPLATE)
    public static void visualSyncDirtyFilterSuppressesBelowThresholdAndEmitsOnFlagFlip(GameTestHelper h) {
        VisualSyncFilter.LoopSample base = loopSample(
                50.0, 10.0, 40.0, 12.0,
                false, false, false, false, false,
                "NORMAL", 450.0, 130.0, 20.0);
        h.assertTrue(VisualSyncFilter.shouldEmit((VisualSyncFilter.LoopSample) null, base),
                "first loop sample must emit");
        h.assertTrue(VisualSyncFilter.shouldEmitLoop(null, base),
                "first loop sample (loop alias) must emit");

        // Everything below threshold: |dT|<0.5, |dP|<2, |dRPM|<1, no flag flip.
        VisualSyncFilter.LoopSample below = loopSample(
                51.99, 11.99, 40.99, 12.4,
                false, false, false, false, false,
                "NORMAL", 450.0, 130.49, 20.49);
        h.assertTrue(!VisualSyncFilter.shouldEmit(base, below),
                "sub-threshold loop delta must be suppressed");
        h.assertTrue(!VisualSyncFilter.shouldEmitLoop(base, below),
                "sub-threshold loop delta (loop alias) must be suppressed");

        // SU-only change must not bypass the dirty thresholds.
        VisualSyncFilter.LoopSample suOnly = loopSample(
                50.0, 10.0, 40.0, 90.0,
                false, false, false, false, false,
                "NORMAL", 450.0, 130.0, 20.0);
        h.assertTrue(!VisualSyncFilter.shouldEmit(base, suOnly),
                "SU-only change without threshold/flag change must be suppressed");

        // Numeric thresholds emit at >= 0.5 C, >= 2 kPa, >= 1 RPM.
        h.assertTrue(VisualSyncFilter.shouldEmit(base, loopSample(
                        50.0, 10.0, 40.0, 12.0, false, false, false, false, false,
                        "NORMAL", 450.0, 130.5, 20.0)),
                "|dT_hot| == 0.5 C must emit");
        h.assertTrue(VisualSyncFilter.shouldEmit(base, loopSample(
                        50.0, 10.0, 40.0, 12.0, false, false, false, false, false,
                        "NORMAL", 450.0, 130.0, 20.5)),
                "|dT_cold| == 0.5 C must emit");
        h.assertTrue(VisualSyncFilter.shouldEmit(base, loopSample(
                        52.0, 10.0, 40.0, 12.0, false, false, false, false, false,
                        "NORMAL", 450.0, 130.0, 20.0)),
                "|dP_high| == 2.0 kPa must emit");
        h.assertTrue(VisualSyncFilter.shouldEmit(base, loopSample(
                        50.0, 12.0, 40.0, 12.0, false, false, false, false, false,
                        "NORMAL", 450.0, 130.0, 20.0)),
                "|dP_low| == 2.0 kPa must emit");
        h.assertTrue(VisualSyncFilter.shouldEmit(base, loopSample(
                        50.0, 10.0, 41.0, 12.0, false, false, false, false, false,
                        "NORMAL", 450.0, 130.0, 20.0)),
                "|dRPM| == 1.0 must emit");

        // Discrete flag flips emit immediately even when numeric deltas are tiny.
        h.assertTrue(VisualSyncFilter.shouldEmit(base, loopSample(
                        50.0, 10.0, 40.0, 12.0, true, false, false, false, false,
                        "NORMAL", 450.0, 130.0, 20.0)),
                "dryBurn flips to true must emit immediately");
        h.assertTrue(VisualSyncFilter.shouldEmit(base, loopSample(
                        50.0, 10.0, 40.0, 12.0, false, true, false, false, false,
                        "NORMAL", 450.0, 130.0, 20.0)),
                "reliefActive flips to true must emit immediately");
        h.assertTrue(VisualSyncFilter.shouldEmit(base, loopSample(
                        50.0, 10.0, 40.0, 12.0, false, false, true, false, false,
                        "NORMAL", 450.0, 130.0, 20.0)),
                "surging flips to true must emit immediately");
        h.assertTrue(VisualSyncFilter.shouldEmit(base, loopSample(
                        50.0, 10.0, 40.0, 12.0, false, false, false, true, false,
                        "NORMAL", 450.0, 130.0, 20.0)),
                "heatStress flips to true must emit immediately");
        h.assertTrue(VisualSyncFilter.shouldEmit(base, loopSample(
                        50.0, 10.0, 40.0, 12.0, false, false, false, false, true,
                        "NORMAL", 450.0, 130.0, 20.0)),
                "frozen flips to true must emit immediately");

        // Clearing a flag also emits immediately.
        VisualSyncFilter.LoopSample flagged = loopSample(
                50.0, 10.0, 40.0, 12.0, true, true, true, true, false,
                "NORMAL", 450.0, 130.0, 20.0);
        VisualSyncFilter.LoopSample cleared = loopSample(
                50.0, 10.0, 40.0, 12.0, false, true, true, true, false,
                "NORMAL", 450.0, 130.0, 20.0);
        h.assertTrue(VisualSyncFilter.shouldEmit(flagged, cleared),
                "dryBurn flipping back to false must emit immediately");

        // Regime and setpoint changes are discrete state changes.
        h.assertTrue(VisualSyncFilter.shouldEmit(base, loopSample(
                        50.0, 10.0, 40.0, 12.0, false, false, false, false, false,
                        "OVERLOAD_STALL", 450.0, 130.0, 20.0)),
                "regime change must emit");
        h.assertTrue(VisualSyncFilter.shouldEmit(base, loopSample(
                        50.0, 10.0, 40.0, 12.0, false, false, false, false, false,
                        "NORMAL", 400.0, 130.0, 20.0)),
                "relief setpoint change must emit");

        // Room payload filter: |dT| >= 0.5 C or discrete flag/status flip.
        VisualSyncFilter.RoomSample roomBase = new VisualSyncFilter.RoomSample(
                25.0, false, false, "CLOSED");
        h.assertTrue(VisualSyncFilter.shouldEmit((VisualSyncFilter.RoomSample) null, roomBase),
                "first room sample must emit");
        h.assertTrue(VisualSyncFilter.shouldEmitRoom(null, roomBase),
                "first room sample (room alias) must emit");
        h.assertTrue(!VisualSyncFilter.shouldEmit(roomBase,
                        new VisualSyncFilter.RoomSample(25.49, false, false, "CLOSED")),
                "sub-threshold room temperature delta must be suppressed");
        h.assertTrue(VisualSyncFilter.shouldEmit(roomBase,
                        new VisualSyncFilter.RoomSample(25.5, false, false, "CLOSED")),
                "|dT| == 0.5 C room delta must emit");
        h.assertTrue(VisualSyncFilter.shouldEmit(roomBase,
                        new VisualSyncFilter.RoomSample(25.0, true, false, "CLOSED")),
                "room heatStress flip must emit immediately");
        h.assertTrue(VisualSyncFilter.shouldEmit(roomBase,
                        new VisualSyncFilter.RoomSample(25.0, false, true, "CLOSED")),
                "room frozen flip must emit immediately");
        h.assertTrue(VisualSyncFilter.shouldEmit(roomBase,
                        new VisualSyncFilter.RoomSample(25.0, false, false, "BREACHED")),
                "room status change must emit immediately");
        h.succeed();
    }

    private static VisualSyncFilter.LoopSample loopSample(
            double pHigh, double pLow, double rpm, double suOutput,
            boolean dryBurn, boolean reliefActive, boolean surging, boolean heatStress, boolean frozen,
            String regime, double setpoint, double hotRoomTempC, double coldRoomTempC) {
        return new VisualSyncFilter.LoopSample(
                pHigh, pLow, rpm, suOutput,
                dryBurn, reliefActive, surging, heatStress, frozen,
                regime, setpoint, hotRoomTempC, coldRoomTempC);
    }

    // ------------------------------------------------------------------
    // Blackbody tint ladder (pure helper shared with client tint provider)
    // ------------------------------------------------------------------

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = TEMPLATE)
    public static void blackbodyTintLadderMatchesGlowBands(GameTestHelper h) {
        h.assertTrue((BlackbodyGlow.tintRgbForTempC(20.0) & 0xFFFFFF)
                        == (BlackbodyGlow.tintRgbForLevel(0) & 0xFFFFFF),
                "below 45 C tint must equal level 0 tint");
        h.assertTrue((BlackbodyGlow.tintRgbForTempC(44.9) & 0xFFFFFF)
                        == (BlackbodyGlow.tintRgbForLevel(0) & 0xFFFFFF),
                "44.9 C must still use level 0 tint");
        int cold = BlackbodyGlow.tintRgbForLevel(0);
        int warm = BlackbodyGlow.tintRgbForLevel(BlackbodyGlow.levelForTempC(70.0));
        int hot = BlackbodyGlow.tintRgbForLevel(BlackbodyGlow.levelForTempC(100.0));
        int glowing = BlackbodyGlow.tintRgbForLevel(BlackbodyGlow.levelForTempC(130.0));
        int whiteHot = BlackbodyGlow.tintRgbForLevel(15);
        h.assertTrue(red(warm) >= red(cold) && green(warm) != green(cold),
                "60-85 C band must warm up the cold tint");
        int warmLum = luminance(warm);
        int hotLum = luminance(hot);
        int glowingLum = luminance(glowing);
        int whiteLum = luminance(whiteHot);
        h.assertTrue(hotLum > warmLum, "85-120 C band must be brighter than 60-85 C band");
        h.assertTrue(glowingLum >= hotLum, "120-150 C band must be at least as bright as 85-120 C band");
        h.assertTrue(whiteLum > coldLum() && whiteLum >= hotLum,
                ">=150 C tint must be near white-hot and brighter than cold/hot tints");
        h.assertTrue(red(whiteHot) >= 240 && green(whiteHot) >= 220 && blue(whiteHot) >= 170,
                "level 15 tint must be near white-hot, got #" + Integer.toHexString(whiteHot));
        h.assertTrue(red(hot) > 200 && green(hot) > 70,
                "85-120 C tint must be incandescent red-orange, got #" + Integer.toHexString(hot));
        h.succeed();
    }

    private static int coldLum() {
        return luminance(BlackbodyGlow.tintRgbForLevel(0));
    }

    private static int red(int rgb) {
        return (rgb >> 16) & 0xFF;
    }

    private static int green(int rgb) {
        return (rgb >> 8) & 0xFF;
    }

    private static int blue(int rgb) {
        return rgb & 0xFF;
    }

    private static int luminance(int rgb) {
        return (red(rgb) * 3 + green(rgb) * 6 + blue(rgb)) / 10;
    }

    // ------------------------------------------------------------------
    // M1: payload codec + client visual cache drives all 8 goggle tooltips
    // ------------------------------------------------------------------

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = TEMPLATE)
    public static void clientVisualSyncCodecAndGoggleInfoClosure(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        ResourceKey<Level> dim = level.dimension();
        ClientVisualSyncHandler.clearAll();

        BlockPos fireboxRel = new BlockPos(1, 2, 2);
        BlockPos plateRel = new BlockPos(2, 2, 2);
        BlockPos louverRel = new BlockPos(3, 2, 2);
        BlockPos evapRel = new BlockPos(4, 2, 2);
        BlockPos pistonRel = new BlockPos(5, 2, 2);
        BlockPos reliefRel = new BlockPos(6, 2, 2);
        BlockPos condRel = new BlockPos(7, 2, 2);
        BlockPos thermometerRel = new BlockPos(4, 3, 2); // directly above the evaporator port

        h.setBlock(fireboxRel, ModBlocks.FIREBOX_GRATE.get().defaultBlockState());
        h.setBlock(plateRel, ModBlocks.CONDUCTIVE_PLATE.get().defaultBlockState()
                .setValue(BlackbodyGlow.BLACKBODY_LEVEL, 10));
        h.setBlock(louverRel, ModBlocks.THERMAL_LOUVER.get().defaultBlockState()
                .setValue(ThermalLouverBlock.FACING, Direction.EAST)
                .setValue(ThermalLouverBlock.OPENING, 40));
        h.setBlock(evapRel, ModBlocks.EVAPORATOR_CASING.get().defaultBlockState());
        h.setBlock(pistonRel, ModBlocks.STEAM_PISTON.get().defaultBlockState());
        h.setBlock(reliefRel, ModBlocks.PRESSURE_RELIEF_VALVE.get().defaultBlockState());
        h.setBlock(condRel, ModBlocks.CONDENSER_BANK.get().defaultBlockState());
        h.setBlock(thermometerRel, ModBlocks.WALL_THERMOMETER.get().defaultBlockState());

        BlockPos fireboxAbs = h.absolutePos(fireboxRel);
        BlockPos plateAbs = h.absolutePos(plateRel);
        BlockPos louverAbs = h.absolutePos(louverRel);
        BlockPos evapAbs = h.absolutePos(evapRel);
        BlockPos pistonAbs = h.absolutePos(pistonRel);
        BlockPos reliefAbs = h.absolutePos(reliefRel);
        BlockPos condAbs = h.absolutePos(condRel);
        BlockPos thermometerAbs = h.absolutePos(thermometerRel);

        FireboxGrateBlockEntity firebox = (FireboxGrateBlockEntity) level.getBlockEntity(fireboxAbs);
        ConductivePlateBlockEntity plate = (ConductivePlateBlockEntity) level.getBlockEntity(plateAbs);
        ThermalLouverBlockEntity louver = (ThermalLouverBlockEntity) level.getBlockEntity(louverAbs);
        EvaporatorCasingBlockEntity evap = (EvaporatorCasingBlockEntity) level.getBlockEntity(evapAbs);
        SteamPistonBlockEntity piston = (SteamPistonBlockEntity) level.getBlockEntity(pistonAbs);
        PressureReliefValveBlockEntity valve = (PressureReliefValveBlockEntity) level.getBlockEntity(reliefAbs);
        CondenserBankBlockEntity cond = (CondenserBankBlockEntity) level.getBlockEntity(condAbs);
        WallThermometerBlockEntity thermometer =
                (WallThermometerBlockEntity) level.getBlockEntity(thermometerAbs);
        h.assertTrue(firebox != null && plate != null && louver != null && evap != null
                        && piston != null && valve != null && cond != null && thermometer != null,
                "all 8 component block entities must exist");

        int minX = fireboxAbs.getX() - 1;
        int maxX = condAbs.getX() + 1;
        int minY = fireboxAbs.getY() - 1;
        int maxY = thermometerAbs.getY() + 1;
        int minZ = fireboxAbs.getZ() - 1;
        int maxZ = fireboxAbs.getZ() + 1;
        RoomVisualSyncPayload roomPayload = new RoomVisualSyncPayload(
                "room-m1", new BlockPos(minX, minY, minZ), minX, minY, minZ, maxX, maxY, maxZ,
                128.5, 127.25, "CLOSED", false, false);
        List<BlockPos> ports = List.of(evapAbs, pistonAbs, reliefAbs, condAbs);
        SteamLoopVisualSyncPayload loopPayload = new SteamLoopVisualSyncPayload(
                "loop-m1", ports,
                312.5, 118.25, 194.25,
                77.5, 12.34, 0.159225,
                3.25, 0.875, 3250, 4000, 1.0,
                250.0, 128.5, 42.25, "NORMAL",
                false, false, false, false, false);

        // Codec round-trip through RegistryFriendlyByteBuf.
        RegistryFriendlyByteBuf roomBuf = new RegistryFriendlyByteBuf(Unpooled.buffer(), level.registryAccess());
        RoomVisualSyncPayload.STREAM_CODEC.encode(roomBuf, roomPayload);
        RoomVisualSyncPayload decodedRoom = RoomVisualSyncPayload.STREAM_CODEC.decode(roomBuf);
        h.assertTrue(decodedRoom.equals(roomPayload),
                "RoomVisualSyncPayload codec round-trip must preserve equality: " + decodedRoom);

        RegistryFriendlyByteBuf loopBuf = new RegistryFriendlyByteBuf(Unpooled.buffer(), level.registryAccess());
        SteamLoopVisualSyncPayload.STREAM_CODEC.encode(loopBuf, loopPayload);
        SteamLoopVisualSyncPayload decodedLoop = SteamLoopVisualSyncPayload.STREAM_CODEC.decode(loopBuf);
        h.assertTrue(decodedLoop.equals(loopPayload),
                "SteamLoopVisualSyncPayload codec round-trip must preserve equality: " + decodedLoop);

        // Feed the decoded snapshots into the client visual cache.
        ClientVisualSyncHandler.applyRoom(dim, decodedRoom);
        ClientVisualSyncHandler.applyLoop(dim, decodedLoop);

        ClientVisualSyncHandler.RoomSnapshot roomSnap = ClientVisualSyncHandler.roomAt(dim, plateAbs);
        h.assertTrue(roomSnap != null && roomSnap.tempC() == 128.5,
                "client cache must resolve room by position, got " + roomSnap);
        h.assertTrue(Math.abs(ClientVisualSyncHandler.roomTempC(dim, plateAbs, -999.0) - 128.5) < 1e-9,
                "client cache roomTempC must return synced room temperature");
        ClientVisualSyncHandler.LoopSnapshot loopSnap = ClientVisualSyncHandler.loopAtPort(dim, pistonAbs);
        h.assertTrue(loopSnap != null && loopSnap.rpm() == 77.5
                        && Math.abs(loopSnap.deltaPKpa() - 194.25) < 1e-9,
                "client cache must resolve steam loop by port position, got " + loopSnap);
        h.assertTrue(ClientVisualSyncHandler.adjacentLoop(dim, thermometerAbs) == loopSnap,
                "adjacentLoop must resolve a loop from a neighbouring port position");

        // Firebox: local BE sync NBT round-trip + goggle from local synced state.
        firebox.setItem(0, new ItemStack(Items.COAL, 2));
        h.assertTrue(firebox.fireboxState().coalSlotCount() == 2, "firebox slot must hold 2 coal");
        CompoundTag fireboxTag = firebox.getUpdateTag(level.registryAccess());
        h.assertTrue(fireboxTag.getInt("Coal") == 2 && fireboxTag.contains("Fuel"),
                "firebox update tag must carry synced fuel state, got " + fireboxTag);
        h.assertTrue(firebox.getUpdatePacket() != null, "firebox must expose an update packet");
        List<Component> fireboxLines = new ArrayList<>();
        h.assertTrue(firebox.addSyncedGoggleTooltip(fireboxLines, false) && !fireboxLines.isEmpty(),
                "firebox synced goggle must add lines");
        String fireboxText = joinLines(fireboxLines);
        h.assertTrue(fireboxText.contains("砌筑火膛栅") && fireboxText.contains("料槽 煤 2"),
                "firebox synced goggle must show fuel slots, got: " + fireboxText);

        // Conductive plate: synced room temp + blackbody blockstate level.
        List<Component> plateLines = new ArrayList<>();
        h.assertTrue(plate.addSyncedGoggleTooltip(plateLines, false), "plate synced goggle must return true");
        String plateText = joinLines(plateLines);
        h.assertTrue(plateText.contains("128.50°C") && plateText.contains("黑体亮度 10"),
                "plate synced goggle must show synced T and blackbody level, got: " + plateText);

        // Thermal louver: local blockstate + kinetic info remains available.
        List<Component> louverLines = new ArrayList<>();
        h.assertTrue(louver.addSyncedGoggleTooltip(louverLines, false), "louver synced goggle must return true");
        String louverText = joinLines(louverLines);
        h.assertTrue(louverText.contains("机械风门") && louverText.contains("开度 40%"),
                "louver synced goggle must show opening, got: " + louverText);

        // Evaporator: T_hot, P_high, water level from synced loop snapshot.
        List<Component> evapLines = new ArrayList<>();
        h.assertTrue(evap.addSyncedGoggleTooltip(evapLines, false), "evaporator synced goggle must return true");
        String evapText = joinLines(evapLines);
        h.assertTrue(evapText.contains("128.50°C") && evapText.contains("P_high 312.50 kPa")
                        && evapText.contains("水位 3250 / 4000 mB") && !evapText.contains("干烧警告"),
                "evaporator synced goggle must show live T/P_high/water, got: " + evapText);

        // Condenser: P_low + condensate level from synced loop snapshot.
        List<Component> condLines = new ArrayList<>();
        h.assertTrue(cond.addSyncedGoggleTooltip(condLines, false), "condenser synced goggle must return true");
        String condText = joinLines(condLines);
        h.assertTrue(condText.contains("P_low 118.25 kPa") && condText.contains("凝水 0.875 / 1.000 kg"),
                "condenser synced goggle must show P_low/condensate, got: " + condText);

        // Piston: regime, RPM, SU, base capacity, both pressures from synced snapshot.
        List<Component> pistonLines = new ArrayList<>();
        h.assertTrue(piston.addSyncedGoggleTooltip(pistonLines, false), "piston synced goggle must return true");
        String pistonText = joinLines(pistonLines);
        h.assertTrue(pistonText.contains("工况 NORMAL") && pistonText.contains("RPM 77.50")
                        && pistonText.contains("SU 12.340") && pistonText.contains("基础容量 0.1592")
                        && pistonText.contains("P_high 312.50 kPa") && pistonText.contains("P_low 118.25 kPa"),
                "piston synced goggle must show regime/RPM/SU/capacity/pressures, got: " + pistonText);

        // Relief valve: synced setpoint (BE NBT) + synced P_high.
        for (int i = 0; i < 4; i++) {
            valve.adjustSetpoint(true); // 450 -> 250 kPa
        }
        h.assertTrue(Math.abs(valve.setpointKpa() - 250.0) < 1e-9,
                "relief valve setpoint must step down to 250 kPa, got " + valve.setpointKpa());
        CompoundTag valveTag = valve.getUpdateTag(level.registryAccess());
        h.assertTrue(Math.abs(valveTag.getDouble("SetpointKpa") - 250.0) < 1e-9,
                "relief valve update tag must carry synced setpoint, got " + valveTag);
        h.assertTrue(valve.getUpdatePacket() != null, "relief valve must expose an update packet");
        List<Component> valveLines = new ArrayList<>();
        h.assertTrue(valve.addSyncedGoggleTooltip(valveLines, false), "valve synced goggle must return true");
        String valveText = joinLines(valveLines);
        h.assertTrue(valveText.contains("设定 250 kPa") && valveText.contains("P_high 312.50 kPa"),
                "valve synced goggle must show setpoint and P_high, got: " + valveText);

        // Wall thermometer: synced room temp + adjacent loop dP.
        List<Component> thermoLines = new ArrayList<>();
        h.assertTrue(thermometer.addSyncedGoggleTooltip(thermoLines, false),
                "thermometer synced goggle must return true");
        String thermoText = joinLines(thermoLines);
        h.assertTrue(thermoText.contains("室温 128.50°C") && thermoText.contains("ΔP 194.25 kPa"),
                "thermometer synced goggle must show T/dP, got: " + thermoText);

        // Warning payload: dryBurn / reliefActive / surging / heatStress propagate to goggle warnings.
        SteamLoopVisualSyncPayload warningLoop = new SteamLoopVisualSyncPayload(
                "loop-m1", ports,
                333.0, 140.0, 193.0,
                12.5, 0.5, 0.04,
                0.0, 0.0, 0, 4000, 1.0,
                250.0, 160.0, 99.0, "NORMAL",
                true, true, true, true, false);
        ClientVisualSyncHandler.applyLoop(dim, warningLoop);

        evapLines.clear();
        evap.addSyncedGoggleTooltip(evapLines, false);
        String evapWarnText = joinLines(evapLines);
        h.assertTrue(evapWarnText.contains("160.00°C") && evapWarnText.contains("水位 0 / 4000 mB")
                        && evapWarnText.contains("干烧警告!"),
                "evaporator warning goggle must show dry-burn warning, got: " + evapWarnText);

        pistonLines.clear();
        piston.addSyncedGoggleTooltip(pistonLines, false);
        String pistonWarnText = joinLines(pistonLines);
        h.assertTrue(pistonWarnText.contains("干烧") && pistonWarnText.contains("喘振")
                        && pistonWarnText.contains("泄压"),
                "piston warning goggle must show dry-burn/surge/relief warnings, got: " + pistonWarnText);

        valveLines.clear();
        valve.addSyncedGoggleTooltip(valveLines, false);
        String valveWarnText = joinLines(valveLines);
        h.assertTrue(valveWarnText.contains("泄压中!"),
                "valve warning goggle must show relief-active warning, got: " + valveWarnText);

        thermoLines.clear();
        thermometer.addSyncedGoggleTooltip(thermoLines, false);
        String thermoWarnText = joinLines(thermoLines);
        h.assertTrue(thermoWarnText.contains("热应激"),
                "thermometer warning goggle must show heat stress, got: " + thermoWarnText);

        // Cache clearing resets lookups cleanly.
        ClientVisualSyncHandler.clearAll();
        h.assertTrue(ClientVisualSyncHandler.loopAtPort(dim, pistonAbs) == null
                        && ClientVisualSyncHandler.roomAt(dim, plateAbs) == null,
                "clearAll must drop synced client snapshots");
        h.succeed();
    }

    private static String joinLines(List<Component> lines) {
        StringBuilder sb = new StringBuilder();
        for (Component c : lines) {
            if (sb.length() > 0) {
                sb.append('\n');
            }
            sb.append(c.getString());
        }
        return sb.toString();
    }

    // ------------------------------------------------------------------
    // Full T17 end-to-end steam loop + debounced surging / reliefActive
    // ------------------------------------------------------------------

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = TEMPLATE)
    public static void fullT17SteamLoopEndToEndWithSurgingAndReliefDebounce(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        RoomWorldManager mgr = RoomWorldManager.get(level);
        ClientVisualSyncHandler.clearAll();
        int ox = 1, oy = 1, oz = 2;
        buildDoubleRoom(h, ox, oy, oz);

        // Hot west room: firebox_grate heats the room; steam piston + relief valve are interior devices.
        // Shared wall x=6 holds the evaporator casing; condenser bank sits in the cold east room.
        BlockPos fireboxRel = rel(ox, oy, oz, 2, 2, 2);
        BlockPos pistonRel = rel(ox, oy, oz, 5, 1, 3);
        BlockPos reliefRel = rel(ox, oy, oz, 5, 1, 4);
        BlockPos evapRel = rel(ox, oy, oz, 6, 1, 3);
        BlockPos condRel = rel(ox, oy, oz, 7, 1, 3);
        h.setBlock(fireboxRel, ModBlocks.FIREBOX_GRATE.get().defaultBlockState());
        h.setBlock(pistonRel, ModBlocks.STEAM_PISTON.get().defaultBlockState());
        h.setBlock(reliefRel, ModBlocks.PRESSURE_RELIEF_VALVE.get().defaultBlockState());
        h.setBlock(evapRel, ModBlocks.EVAPORATOR_CASING.get().defaultBlockState());
        h.setBlock(condRel, ModBlocks.CONDENSER_BANK.get().defaultBlockState());

        BlockPos westAnchorAbs = h.absolutePos(rel(ox, oy, oz, 2, 1, 2));
        BlockPos eastAnchorAbs = h.absolutePos(rel(ox, oy, oz, 9, 1, 2));
        BlockPos fireboxAbs = h.absolutePos(fireboxRel);
        BlockPos pistonAbs = h.absolutePos(pistonRel);
        BlockPos reliefAbs = h.absolutePos(reliefRel);
        BlockPos evapAbs = h.absolutePos(evapRel);
        BlockPos condAbs = h.absolutePos(condRel);

        mgr.loadFromSavedData(new SpaceIndustrySavedData());
        mgr.forceRescan(List.of(westAnchorAbs, eastAnchorAbs));
        RoomWorldManager.RuntimeRoom west = mgr.roomAt(westAnchorAbs);
        RoomWorldManager.RuntimeRoom east = mgr.roomAt(eastAnchorAbs);
        h.assertTrue(west != null && west.status == RoomStatus.CLOSED && west.voxels.size() == 100,
                "west hot room must be CLOSED with 100 voxels, got "
                        + (west == null ? "null" : west.status + "/" + west.voxels.size()));
        h.assertTrue(east != null && east.status == RoomStatus.CLOSED && east.voxels.size() == 100,
                "east cold room must be CLOSED with 100 voxels, got "
                        + (east == null ? "null" : east.status + "/" + east.voxels.size()));

        SteamLoopRuntime.ActiveLoop loop = mgr.steamLoopAt(evapAbs);
        h.assertTrue(loop != null, "steam loop must exist across evaporator/piston/condenser chain");
        h.assertTrue(loop.portCells().containsAll(List.of(
                        com.spaceindustry.neoforge.world.NeoForgeWorldView.toVoxelPos(evapAbs),
                        com.spaceindustry.neoforge.world.NeoForgeWorldView.toVoxelPos(pistonAbs),
                        com.spaceindustry.neoforge.world.NeoForgeWorldView.toVoxelPos(reliefAbs),
                        com.spaceindustry.neoforge.world.NeoForgeWorldView.toVoxelPos(condAbs))),
                "loop must own evaporator, piston, relief valve and condenser ports");
        h.assertTrue(west.roomId.equals(loop.hotRoomId())
                        && east.roomId.equals(loop.coldRoomId())
                        && west.roomId.equals(loop.pistonRoomId()),
                "loop must map hot/piston roles to west room and cold role to east room; hot="
                        + loop.hotRoomId() + " cold=" + loop.coldRoomId() + " piston=" + loop.pistonRoomId()
                        + " west=" + west.roomId + " east=" + east.roomId);

        // Create shaft placed after scan via direct chunk state write so no
        // neighbor-notify rescan/freeze is triggered on the scanned room/loop.
        BlockPos shaftRel = rel(ox, oy, oz, 5, 2, 3); // directly above the Y-axis piston
        BlockPos shaftAbs = h.absolutePos(shaftRel);
        BlockState shaftState = AllBlocks.SHAFT.get().defaultBlockState()
                .setValue(BlockStateProperties.AXIS, Direction.Axis.Y);
        level.getChunkAt(shaftAbs).setBlockState(shaftAbs, shaftState, false);
        h.assertTrue(level.getBlockEntity(shaftAbs) instanceof KineticBlockEntity,
                "Create shaft BE must exist adjacent to the piston");
        h.assertTrue(!loop.frozen() && !west.frozen && !east.frozen,
                "placing the shaft directly in the chunk must not freeze the active loop/rooms: loop="
                        + loop.frozen() + " west=" + west.frozen + " east=" + east.frozen);

        // Evaporator fed through its fill-only fluid capability (external Create fluid pipe endpoint).
        IFluidHandler evapHandler = level.getCapability(Capabilities.FluidHandler.BLOCK, evapAbs, Direction.UP);
        IFluidHandler condHandler = level.getCapability(Capabilities.FluidHandler.BLOCK, condAbs, Direction.UP);
        h.assertTrue(evapHandler != null && condHandler != null,
                "evaporator and condenser fluid capabilities must be registered");
        int initialFill = evapHandler.fill(new FluidStack(Fluids.WATER, 4000), IFluidHandler.FluidAction.EXECUTE);
        h.assertTrue(initialFill == 4000,
                "evaporator casing must accept 4000 mB water fill via external pipe, got " + initialFill);

        // Firebox loaded with solid fuel heats the west room to steam-capable temperature.
        FireboxGrateBlockEntity firebox = (FireboxGrateBlockEntity) level.getBlockEntity(fireboxAbs);
        h.assertTrue(firebox != null, "firebox BE must exist");
        IItemHandler fireboxItems = level.getCapability(Capabilities.ItemHandler.BLOCK, fireboxAbs, Direction.UP);
        h.assertTrue(fireboxItems != null, "firebox item capability must be registered");
        ItemStack remainder = fireboxItems.insertItem(0, new ItemStack(Items.COAL, 8), false);
        h.assertTrue(remainder.isEmpty(), "firebox must accept 8 coal, remainder=" + remainder);
        int preheatTicks = 0;
        while (west.lastTempC < 120.0 && preheatTicks < 4000) {
            firebox.serverTick();
            preheatTicks++;
        }
        h.assertTrue(west.lastTempC >= 120.0,
                "firebox_grate must heat the hot room to >=120 C, got " + west.lastTempC
                        + " after " + preheatTicks + " ticks");
        h.assertTrue(mgr.savedData().fuelHeat() > 0.0,
                "firebox combustion heat must be accounted in the fuel heat ledger");
        h.assertTrue(level.getBlockState(fireboxAbs).getValue(BlackbodyGlow.BLACKBODY_LEVEL) > 0,
                "firebox blackbody glow level must update from the heated room");

        // Baseline dynamic run: firebox keeps burning, external pipe returns condensate to the evaporator.
        double baselineSu = 0.0;
        int totalReturnedMb = 0;
        int loopEmits = mgr.loopVisualEmitCount(loop.loopId());
        boolean prevSurging = false;
        for (int step = 0; step < 40; step++) {
            for (int t = 0; t < 5; t++) {
                firebox.serverTick(); // 5 x 0.05 s = 0.25 s of combustion per thermal substep
            }
            mgr.stepThermalNetwork(0.25);
            totalReturnedMb += returnCondensate(evapHandler, condHandler);
            baselineSu = loop.lastSuOutput();
        }
        h.assertTrue(baselineSu > 1.0,
                "steam loop must output positive SU in normal operation, got " + baselineSu);
        h.assertTrue(totalReturnedMb > 0,
                "external pipe return must drain condensate and refill the evaporator, got 0 mB");
        h.assertTrue(Math.abs(loopTotalMass(loop) - 4.0) < 1e-6,
                "closed loop with external return must conserve 4.0 kg mass, got " + loopTotalMass(loop));
        VisualSyncFilter.LoopSample baselineSample = mgr.visualLoopSample(loop.loopId());
        h.assertTrue(baselineSample != null && !baselineSample.surging() && !baselineSample.reliefActive(),
                "normal baseline must not be surging or relieving, got " + baselineSample);

        // Piston drives the adjacent Create shaft.
        SteamPistonBlockEntity piston = (SteamPistonBlockEntity) level.getBlockEntity(pistonAbs);
        h.assertTrue(piston != null, "steam piston BE must exist");
        piston.refreshKinetics();
        float pistonSpeed = piston.getGeneratedSpeed();
        h.assertTrue(pistonSpeed > 0.0f,
                "piston must report positive generated RPM after steam loop runs, got " + pistonSpeed);
        KineticNetwork network = piston.getOrCreateNetwork();
        h.assertTrue(network != null, "piston must belong to a Create KineticNetwork");
        KineticBlockEntity shaftBe = (KineticBlockEntity) level.getBlockEntity(shaftAbs);
        RotationPropagator.handleAdded(level, shaftAbs, shaftBe);
        piston.refreshKinetics();
        h.assertTrue(Math.abs(shaftBe.getSpeed() - pistonSpeed) < 1e-3f,
                "Create shaft must be driven at piston RPM " + pistonSpeed + ", got " + shaftBe.getSpeed());

        // Server goggle on the piston keeps Create generator/stress lines via super.addToGoggleTooltip.
        List<Component> serverPistonLines = new ArrayList<>();
        h.assertTrue(piston.addToGoggleTooltip(serverPistonLines, false),
                "piston server goggle must return true");
        String serverPistonText = joinLines(serverPistonLines);
        h.assertTrue(serverPistonText.contains("往复热压活塞")
                        && serverPistonText.contains("RPM") && serverPistonText.contains("SU"),
                "piston server goggle must include steam loop facts, got: " + serverPistonText);
        h.assertTrue(serverPistonLines.size() >= 2,
                "piston goggle must retain Create generator stats (super) in addition to loop facts, lines="
                        + serverPistonText);
        h.assertTrue(serverPistonText.contains("Create 发电机应力输出"),
                "piston server goggle must include Create-style generator stress stats, got: "
                        + serverPistonText);

        // Sealing the cold room traps condenser heat: T_cold climbs toward the hot side,
        // P_low rises, SU_output drops and the debounced backpressure surging flag activates after 3 s.
        int firstRatioStep = -1;
        int surgeFlipStep = -1;
        int prevEmit = mgr.loopVisualEmitCount(loop.loopId());
        double sealedSu = baselineSu;
        for (int step = 0; step < 60; step++) {
            resetTwinRooms(mgr, westAnchorAbs, eastAnchorAbs, 130.0, 90.0);
            mgr.stepThermalNetwork(0.25);
            totalReturnedMb += returnCondensate(evapHandler, condHandler);
            sealedSu = loop.lastSuOutput();
            VisualSyncFilter.LoopSample sample = mgr.visualLoopSample(loop.loopId());
            h.assertTrue(sample != null, "sealed loop visual sample must exist");
            double ratio = sample.pHighKpa() > 1e-9 ? sample.pLowKpa() / sample.pHighKpa() : 0.0;
            if (ratio >= 0.5 && firstRatioStep < 0) {
                firstRatioStep = step;
            }
            int emits = mgr.loopVisualEmitCount(loop.loopId());
            if (sample.surging() && !prevSurging) {
                surgeFlipStep = step;
                h.assertTrue(emits > prevEmit,
                        "surging flag flip must emit a payload immediately at step " + step);
                prevSurging = true;
                break;
            }
            prevEmit = emits;
        }
        h.assertTrue(firstRatioStep >= 0,
                "sealed cold room must push backpressure ratio P_low/P_high over 0.5");
        h.assertTrue(surgeFlipStep >= 0,
                "sealed cold room must activate surging after 3 s debounce (firstRatioStep="
                        + firstRatioStep + ")");
        int surgeHoldSteps = surgeFlipStep - firstRatioStep + 1;
        h.assertTrue(surgeHoldSteps >= 12,
                "surging must require 3 s (12 substeps) continuous backpressure, got " + surgeHoldSteps);
        h.assertTrue(surgeHoldSteps <= 15,
                "surging must activate promptly after 3 s, got " + surgeHoldSteps + " steps");
        h.assertTrue(sealedSu < baselineSu * 0.75,
                "sealing the cold room must drop SU_output: baseline=" + baselineSu + " sealed=" + sealedSu);
        h.assertTrue(Math.abs(loopTotalMass(loop) - 4.0) < 1e-6,
                "sealed loop with external return must conserve mass, got " + loopTotalMass(loop));
        VisualSyncFilter.LoopSample sealedSample = mgr.visualLoopSample(loop.loopId());
        h.assertTrue(sealedSample != null && sealedSample.surging(),
                "final sealed loop sample must report surging");

        // Overpressure: lower the relief valve setpoint to its minimum stepped value (50 kPa),
        // hold the hot room in the over-temperature state and verify reliefActive debounces 3 s.
        PressureReliefValveBlockEntity valve =
                (PressureReliefValveBlockEntity) level.getBlockEntity(reliefAbs);
        h.assertTrue(valve != null, "pressure relief valve BE must exist");
        for (int i = 0; i < 8; i++) {
            valve.adjustSetpoint(true); // 450 -> 50 kPa
        }
        h.assertTrue(Math.abs(valve.setpointKpa() - 50.0) < 1e-9,
                "relief valve setpoint must step down to 50 kPa, got " + valve.setpointKpa());
        h.assertTrue(Math.abs(loop.reliefSetpointKpa() - 50.0) < 1e-9,
                "relief valve setpoint must sync into loop, got " + loop.reliefSetpointKpa());
        double massBeforeRelief = loopTotalMass(loop);
        int ventStartStep = -1;
        int reliefFlipStep = -1;
        boolean prevRelief = false;
        int prevEmit2 = mgr.loopVisualEmitCount(loop.loopId());
        for (int step = 0; step < 45; step++) {
            resetTwinRooms(mgr, westAnchorAbs, eastAnchorAbs, 160.0, 20.0);
            mgr.stepThermalNetwork(0.25);
            returnCondensate(evapHandler, condHandler);
            boolean venting = loop.lastDmRelief() > 1e-12;
            if (venting && ventStartStep < 0) {
                ventStartStep = step;
            }
            VisualSyncFilter.LoopSample sample = mgr.visualLoopSample(loop.loopId());
            int emits = mgr.loopVisualEmitCount(loop.loopId());
            if (sample.reliefActive() && !prevRelief) {
                reliefFlipStep = step;
                h.assertTrue(emits > prevEmit2,
                        "reliefActive flag flip must emit a payload immediately at step " + step);
                prevRelief = true;
                break;
            }
            if (venting) {
                h.assertTrue(!sample.reliefActive(),
                        "reliefActive must stay false during the 3 s debounce window at step " + step);
            }
            prevEmit2 = emits;
        }
        h.assertTrue(ventStartStep >= 0,
                "overpressure must open the relief valve (dmRelief > 0)");
        h.assertTrue(reliefFlipStep >= 0, "reliefActive must activate after 3 s of venting");
        int reliefHoldSteps = reliefFlipStep - ventStartStep + 1;
        h.assertTrue(reliefHoldSteps >= 12,
                "reliefActive must require 3 s (12 substeps) continuous venting, got " + reliefHoldSteps);
        h.assertTrue(reliefHoldSteps <= 15,
                "reliefActive must activate promptly after 3 s, got " + reliefHoldSteps + " steps");
        h.assertTrue(loopTotalMass(loop) < massBeforeRelief,
                "relief venting must reduce loop mass: before=" + massBeforeRelief
                        + " after=" + loopTotalMass(loop));
        double pHighAfterRelief = loop.state().gaugePressureHighKpa(mgr.params().steamParams());
        h.assertTrue(pHighAfterRelief <= 65.0,
                "relief regulation must cap P_high near the 50 kPa setpoint, got " + pHighAfterRelief);
        VisualSyncFilter.RoomSample hotRoomSample = mgr.visualRoomSample(west.roomId);
        h.assertTrue(hotRoomSample != null && hotRoomSample.heatStress(),
                "hot room held at >=150 C must report debounced heatStress, got " + hotRoomSample);

        mgr.loadFromSavedData(new SpaceIndustrySavedData());
        ClientVisualSyncHandler.clearAll();
        h.succeed();
    }

    private static int returnCondensate(IFluidHandler evapHandler, IFluidHandler condHandler) {
        FluidStack drained = condHandler.drain(new FluidStack(Fluids.WATER, 1_000_000),
                IFluidHandler.FluidAction.EXECUTE);
        if (drained.isEmpty()) {
            return 0;
        }
        int amount = drained.getAmount();
        int filled = evapHandler.fill(new FluidStack(Fluids.WATER, amount),
                IFluidHandler.FluidAction.EXECUTE);
        if (filled != amount) {
            throw new AssertionError("external return fill accepted " + filled + " / " + amount + " mB");
        }
        return filled;
    }

    private static double loopTotalMass(SteamLoopRuntime.ActiveLoop loop) {
        return loop.state().waterMassKg() + loop.state().condensateMassKg()
                + loop.state().highSteamMassKg() + loop.state().lowSteamMassKg()
                + loop.state().pendingReturnKg();
    }

    // ------------------------------------------------------------------
    // Initial per-player chunk-watch snapshots (fallback + border chunks)
    // ------------------------------------------------------------------

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = TEMPLATE)
    public static void visualSyncChunkWatchSnapshotsCoverOverlapAndBorderChunks(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        RoomWorldManager mgr = RoomWorldManager.get(level);
        ClientVisualSyncHandler.clearAll();
        mgr.loadFromSavedData(new SpaceIndustrySavedData());

        BlockPos origin = h.absolutePos(BlockPos.ZERO);
        int relX0 = Math.floorMod(-origin.getX(), 16);
        int relZ0 = Math.floorMod(-origin.getZ(), 16);
        int relX15 = Math.floorMod(15 - origin.getX(), 16);
        int relZ15 = Math.floorMod(15 - origin.getZ(), 16);
        BlockPos edge0Pos = origin.offset(relX0, 2, relZ0);
        BlockPos edge15Pos = origin.offset(relX15, 2, relZ15);
        VoxelPos roomVoxelEdge0 = NeoForgeWorldView.toVoxelPos(edge0Pos);
        VoxelPos roomVoxelEdge15 = NeoForgeWorldView.toVoxelPos(edge15Pos);
        Set<VoxelPos> roomVoxels = Set.of(roomVoxelEdge0, roomVoxelEdge15);

        VoxelPos loopPortEdge0 = NeoForgeWorldView.toVoxelPos(origin.offset(relX0, 4, relZ0));
        VoxelPos loopPortEdge15 = NeoForgeWorldView.toVoxelPos(origin.offset(relX15, 4, relZ15));

        SpaceIndustrySavedData data = new SpaceIndustrySavedData();
        data.replaceRooms(List.of(new SpaceIndustrySavedData.PersistedRoom(
                "room-watch", RoomStatus.CLOSED, 0.0, 0.0, roomVoxelEdge0, roomVoxels, true)));
        data.replaceSteamLoops(List.of(new SpaceIndustrySavedData.PersistedSteamLoop(
                "loop-watch", 1L,
                Set.of(loopPortEdge0, loopPortEdge15), Set.of(), Set.of(),
                1.0, 0.0, 0.0, 0.0,
                0.0, 0.0, 0.0, 0.0,
                0.0, 0L)));
        mgr.loadFromSavedData(data);

        ChunkPos edgeChunk0 = new ChunkPos(edge0Pos);
        ChunkPos edgeChunk15 = new ChunkPos(edge15Pos);

        h.assertTrue(mgr.visualRoomSample("room-watch") == null,
                "persisted room must not have a dirty-filter sample before first rescan");
        h.assertTrue(mgr.visualLoopSample("loop-watch") == null,
                "persisted loop must not have a dirty-filter sample before first rescan");

        List<RoomVisualSyncPayload> roomOverlap0 = mgr.roomVisualSnapshotsForChunk(edgeChunk0);
        h.assertTrue(roomOverlap0.size() == 1 && "room-watch".equals(roomOverlap0.get(0).roomId()),
                "room snapshot must cover overlapping chunk " + edgeChunk0 + ", got " + roomOverlap0);
        List<RoomVisualSyncPayload> roomOverlap15 = mgr.roomVisualSnapshotsForChunk(edgeChunk15);
        h.assertTrue(roomOverlap15.size() == 1 && "room-watch".equals(roomOverlap15.get(0).roomId()),
                "room snapshot must cover overlapping chunk " + edgeChunk15 + ", got " + roomOverlap15);
        assertRoomSnapshot(h, mgr, new ChunkPos(edgeChunk0.x - 1, edgeChunk0.z), "west border chunk");
        assertRoomSnapshot(h, mgr, new ChunkPos(edgeChunk0.x, edgeChunk0.z - 1), "north border chunk");
        assertRoomSnapshot(h, mgr, new ChunkPos(edgeChunk15.x + 1, edgeChunk15.z), "east border chunk");
        assertRoomSnapshot(h, mgr, new ChunkPos(edgeChunk15.x, edgeChunk15.z + 1), "south border chunk");
        ChunkPos unrelated = new ChunkPos(edgeChunk0.x + 16, edgeChunk0.z + 16);
        h.assertTrue(mgr.roomVisualSnapshotsForChunk(unrelated).isEmpty(),
                "unrelated chunk must not return room snapshots");
        h.assertTrue(mgr.roomVisualSnapshotsForChunk(edgeChunk0).equals(roomOverlap0),
                "steady room snapshots must repeat identically on subsequent chunk watch events");

        List<SteamLoopVisualSyncPayload> loopOverlap0 = mgr.loopVisualSnapshotsForChunk(edgeChunk0);
        h.assertTrue(loopOverlap0.size() == 1 && "loop-watch".equals(loopOverlap0.get(0).loopId())
                        && loopOverlap0.get(0).portCells().size() == 2,
                "loop snapshot must cover overlapping chunk " + edgeChunk0 + ", got " + loopOverlap0);
        List<SteamLoopVisualSyncPayload> loopOverlap15 = mgr.loopVisualSnapshotsForChunk(edgeChunk15);
        h.assertTrue(loopOverlap15.size() == 1 && "loop-watch".equals(loopOverlap15.get(0).loopId()),
                "loop snapshot must cover overlapping chunk " + edgeChunk15 + ", got " + loopOverlap15);
        assertLoopSnapshot(h, mgr, new ChunkPos(edgeChunk0.x - 1, edgeChunk0.z), "west border chunk");
        assertLoopSnapshot(h, mgr, new ChunkPos(edgeChunk0.x, edgeChunk0.z - 1), "north border chunk");
        assertLoopSnapshot(h, mgr, new ChunkPos(edgeChunk15.x + 1, edgeChunk15.z), "east border chunk");
        assertLoopSnapshot(h, mgr, new ChunkPos(edgeChunk15.x, edgeChunk15.z + 1), "south border chunk");
        h.assertTrue(mgr.loopVisualSnapshotsForChunk(unrelated).isEmpty(),
                "unrelated chunk must not return loop snapshots");
        h.assertTrue(mgr.loopVisualSnapshotsForChunk(edgeChunk0).equals(loopOverlap0),
                "idle loop snapshots must repeat identically on subsequent chunk watch events");

        // Null player is a no-op (no PacketDistributor call).
        mgr.sendVisualSnapshotsForChunk(null, edgeChunk0);

        mgr.loadFromSavedData(new SpaceIndustrySavedData());
        ClientVisualSyncHandler.clearAll();
        h.succeed();
    }

    private static void assertRoomSnapshot(GameTestHelper h, RoomWorldManager mgr, ChunkPos pos, String label) {
        List<RoomVisualSyncPayload> snapshots = mgr.roomVisualSnapshotsForChunk(pos);
        h.assertTrue(snapshots.size() == 1 && "room-watch".equals(snapshots.get(0).roomId()),
                "room snapshot must cover " + label + " " + pos + ", got " + snapshots);
    }

    private static void assertLoopSnapshot(GameTestHelper h, RoomWorldManager mgr, ChunkPos pos, String label) {
        List<SteamLoopVisualSyncPayload> snapshots = mgr.loopVisualSnapshotsForChunk(pos);
        h.assertTrue(snapshots.size() == 1 && "loop-watch".equals(snapshots.get(0).loopId()),
                "loop snapshot must cover " + label + " " + pos + ", got " + snapshots);
    }

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = TEMPLATE)
    public static void clearCacheResetsVisualSyncTrackersOnRemovedManagers(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        RoomWorldManager mgr = RoomWorldManager.get(level);
        ClientVisualSyncHandler.clearAll();
        mgr.loadFromSavedData(new SpaceIndustrySavedData());

        int ox = 1, oy = 1, oz = 2;
        buildDoubleRoom(h, ox, oy, oz);
        h.setBlock(rel(ox, oy, oz, 5, 1, 3), ModBlocks.STEAM_PISTON.get().defaultBlockState());
        h.setBlock(rel(ox, oy, oz, 5, 1, 4), ModBlocks.PRESSURE_RELIEF_VALVE.get().defaultBlockState());
        h.setBlock(rel(ox, oy, oz, 6, 1, 3), ModBlocks.EVAPORATOR_CASING.get().defaultBlockState());
        h.setBlock(rel(ox, oy, oz, 7, 1, 3), ModBlocks.CONDENSER_BANK.get().defaultBlockState());

        BlockPos westAnchorAbs = h.absolutePos(rel(ox, oy, oz, 2, 1, 2));
        BlockPos eastAnchorAbs = h.absolutePos(rel(ox, oy, oz, 9, 1, 2));
        BlockPos evapAbs = h.absolutePos(rel(ox, oy, oz, 6, 1, 3));
        mgr.forceRescan(List.of(westAnchorAbs, eastAnchorAbs));

        RoomWorldManager.RuntimeRoom west = mgr.roomAt(westAnchorAbs);
        SteamLoopRuntime.ActiveLoop loop = mgr.steamLoopAt(evapAbs);
        h.assertTrue(west != null && loop != null,
                "twin-room fixture must produce a room and steam loop before clearCache");
        h.assertTrue(mgr.totalRoomVisualEmits() > 0 && mgr.totalLoopVisualEmits() > 0,
                "forceRescan must emit initial room/loop visual snapshots");
        h.assertTrue(mgr.visualRoomSample(west.roomId) != null && mgr.visualLoopSample(loop.loopId()) != null,
                "forceRescan must populate latest visual samples");
        h.assertTrue(mgr.roomVisualEmitCount(west.roomId) > 0 && mgr.loopVisualEmitCount(loop.loopId()) > 0,
                "forceRescan must increment per-room/per-loop emit counters");
        String roomId = west.roomId;
        String loopId = loop.loopId();

        RoomWorldManager.clearCache();

        h.assertTrue(mgr.totalRoomVisualEmits() == 0 && mgr.totalLoopVisualEmits() == 0,
                "clearCache must reset total visual emit counters on removed managers");
        h.assertTrue(mgr.roomVisualEmitCount(roomId) == 0 && mgr.loopVisualEmitCount(loopId) == 0,
                "clearCache must reset per-room/per-loop emit counters on removed managers");
        h.assertTrue(mgr.visualRoomSample(roomId) == null && mgr.visualLoopSample(loopId) == null,
                "clearCache must drop cached latest visual samples on removed managers");

        RoomWorldManager fresh = RoomWorldManager.get(level);
        h.assertTrue(fresh != mgr, "clearCache must discard the cached manager instance");
        h.assertTrue(fresh.totalRoomVisualEmits() == 0 && fresh.totalLoopVisualEmits() == 0,
                "fresh manager after clearCache must start with zero visual emit counts");
        h.assertTrue(fresh.visualRoomSample(roomId) == null && fresh.visualLoopSample(loopId) == null,
                "fresh manager after clearCache must not expose stale visual samples");

        fresh.savedData().replaceRooms(List.of());
        fresh.savedData().replaceSteamLoops(List.of());
        fresh.loadFromSavedData(new SpaceIndustrySavedData());
        ClientVisualSyncHandler.clearAll();
        h.succeed();
    }

    // ------------------------------------------------------------------
    // Dedicated-server classloading isolation proof
    // ------------------------------------------------------------------

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = TEMPLATE)
    public static void dedicatedServerLoadsNoClientOrFlywheelVisualClasses(GameTestHelper h) {
        String histogram = gcClassHistogram();
        List<String> loaded = parseHistogramClassNames(histogram);
        h.assertTrue(loaded.size() > 100, "class histogram must enumerate loaded classes, got " + loaded.size());
        h.assertTrue(loaded.contains("com.spaceindustry.neoforge.SpaceIndustryMod")
                        || loaded.stream().anyMatch(n -> n.startsWith("com.spaceindustry.neoforge.state.")),
                "class histogram must include project classes");
        List<String> clientClasses = loaded.stream()
                .filter(n -> n.startsWith("com.spaceindustry.neoforge.client."))
                .toList();
        h.assertTrue(clientClasses.isEmpty(),
                "dedicated server must not load com.spaceindustry.neoforge.client.* classes: " + clientClasses);
        List<String> flywheelVisualClasses = loaded.stream()
                .filter(n -> n.startsWith("dev.engine_room.flywheel.lib.visual.")
                        || n.startsWith("dev.engine_room.flywheel.api.visual.")
                        || n.startsWith("dev.engine_room.flywheel.lib.visualization."))
                .toList();
        h.assertTrue(flywheelVisualClasses.isEmpty(),
                "dedicated server must not load Flywheel visual classes: " + flywheelVisualClasses);
        List<String> mcClientClasses = loaded.stream()
                .filter(n -> n.startsWith("net.minecraft.client."))
                .toList();
        h.assertTrue(mcClientClasses.isEmpty(),
                "dedicated server must not load net.minecraft.client.* classes: " + mcClientClasses);
        h.succeed();
    }

    private static String gcClassHistogram() {
        try {
            MBeanServer server = ManagementFactory.getPlatformMBeanServer();
            ObjectName diagnostic = new ObjectName("com.sun.management:type=DiagnosticCommand");
            Object result = server.invoke(diagnostic, "gcClassHistogram",
                    new Object[]{new String[0]}, new String[]{"[Ljava.lang.String;"});
            return String.valueOf(result);
        } catch (Exception e) {
            throw new AssertionError("failed to invoke JVM gcClassHistogram diagnostic command", e);
        }
    }

    private static List<String> parseHistogramClassNames(String histogram) {
        List<String> out = new ArrayList<>();
        if (histogram == null) {
            return out;
        }
        for (String line : histogram.split("\\R")) {
            String trimmed = line.trim();
            int colon = trimmed.indexOf(':');
            if (colon <= 0) {
                continue;
            }
            String before = trimmed.substring(0, colon);
            boolean numeric = !before.isEmpty();
            for (int i = 0; i < before.length(); i++) {
                if (!Character.isDigit(before.charAt(i))) {
                    numeric = false;
                    break;
                }
            }
            if (!numeric) {
                continue;
            }
            String[] parts = trimmed.substring(colon + 1).trim().split("\\s+");
            if (parts.length < 3) {
                continue;
            }
            out.add(parts[2]);
        }
        return out;
    }

    // ------------------------------------------------------------------
    // Shared twin-room fixture
    // ------------------------------------------------------------------

    private static void buildDoubleRoom(GameTestHelper h, int ox, int oy, int oz) {
        for (int x = 0; x <= 12; x++) {
            for (int y = 0; y <= 5; y++) {
                for (int z = 0; z <= 6; z++) {
                    boolean shell = (x == 0 || x == 12 || x == 6 || y == 0 || y == 5 || z == 0 || z == 6);
                    h.setBlock(new BlockPos(ox + x, oy + y, oz + z), shell ? Blocks.BRICKS : Blocks.AIR);
                }
            }
        }
    }

    private static BlockPos rel(int ox, int oy, int oz, int x, int y, int z) {
        return new BlockPos(ox + x, oy + y, oz + z);
    }

    private static void resetTwinRooms(RoomWorldManager mgr, BlockPos westAnchor, BlockPos eastAnchor,
                                       double westTempC, double eastTempC) {
        var params = mgr.params();
        RoomWorldManager.RuntimeRoom west = mgr.roomAt(westAnchor);
        RoomWorldManager.RuntimeRoom east = mgr.roomAt(eastAnchor);
        west.storedHeatU = west.scan.effectiveHeatCapacityU(params) * (westTempC - params.ambientTempC());
        west.lastTempC = westTempC;
        east.storedHeatU = east.scan.effectiveHeatCapacityU(params) * (eastTempC - params.ambientTempC());
        east.lastTempC = eastTempC;
    }
}
