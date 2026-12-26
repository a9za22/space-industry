package com.spaceindustry.neoforge.gametest;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import com.simibubi.create.content.kinetics.belt.BeltBlockEntity;
import com.simibubi.create.content.kinetics.fan.EncasedFanBlock;
import com.spaceindustry.neoforge.block.components.FireboxGrateBlockEntity;
import com.spaceindustry.neoforge.block.components.ThermalHearthBedBlockEntity;
import com.spaceindustry.neoforge.state.RoomWorldManager;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Opt-in server regression. Uses production ticks, real Create transmission and natural crop growth. */
@GameTestHolder("spaceindustry_soak")
@PrefixGameTestTemplate(false)
public final class FirstFireSoakGameTests {
    private static final TicketType<ChunkPos> TEST_TICKET =
            TicketType.create("firstfire_soak", Comparator.comparingLong(ChunkPos::toLong));
    private static final int HOUR = 72_000;

    private FirstFireSoakGameTests() {}

    @GameTest(templateNamespace = "spaceindustry_soak", template = "empty_20x12x20", timeoutTicks = 216_100)
    public static void steamBeltAndLoadedFan(GameTestHelper helper) {
        String mode = System.getProperty("spaceindustry.soak", "hour");
        if (mode.equals("reload")) {
            new Reload(helper).start();
            return;
        }
        int ticks = switch (mode) {
            case "pulse" -> 16_000;
            case "hour" -> HOUR;
            case "long" -> 3 * HOUR;
            default -> throw new IllegalArgumentException("Use -PfirstFireSoak=pulse, hour, long or reload");
        };
        new Factory(helper, ticks, mode.equals("pulse")).start();
    }

    private static class Rig {
        final GameTestHelper test;
        final ServerLevel level;
        final RoomWorldManager rooms;
        final BlockPos origin;

        Rig(GameTestHelper test, BlockPos origin) {
            this.test = test;
            level = test.getLevel();
            rooms = RoomWorldManager.get(level);
            this.origin = origin;
        }

        void build() {
            var source = level.getServer().createCommandSourceStack().withLevel(level)
                    .withPosition(Vec3.atLowerCornerOf(origin)).withPermission(4);
            var commands = level.getServer().getCommands();
            commands.performPrefixedCommand(source, "firstfire build " + origin.getX() + " " + origin.getY() + " " + origin.getZ());
            commands.performPrefixedCommand(source, "firstfire start");
            var loop = rooms.steamLoopAt(at(3, 2, 0));
            test.assertTrue(loop != null && loop.state().waterMassKg() == 18.0, "expected the single 18 kg charge");
            connectTransmission();
        }

        BlockPos at(int x, int y, int z) {
            return origin.offset(x, y, z);
        }

        private void connectTransmission() {
            var shaft = AllBlocks.SHAFT.getDefaultState().setValue(BlockStateProperties.AXIS, Direction.Axis.Z);
            var pass = AllBlocks.ANDESITE_ENCASED_SHAFT.getDefaultState().setValue(BlockStateProperties.AXIS, Direction.Axis.Z);
            var small = AllBlocks.COGWHEEL.getDefaultState().setValue(BlockStateProperties.AXIS, Direction.Axis.Z);
            var large = AllBlocks.LARGE_COGWHEEL.getDefaultState().setValue(BlockStateProperties.AXIS, Direction.Axis.Z);
            level.setBlockAndUpdate(at(5, 1, 3), Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(at(5, 2, 3), shaft);
            level.setBlockAndUpdate(at(5, 2, 4), AllBlocks.GEARBOX.getDefaultState()
                    .setValue(BlockStateProperties.AXIS, Direction.Axis.Y));
            for (int y = 1; y <= 2; y++) {
                level.setBlockAndUpdate(at(5, y, 5), pass);
                level.setBlockAndUpdate(at(5, y, 6), small);
            }
            // The belt alone consumes 0 SU. This external fan is a real 8:1 positive load.
            for (int i = 0; i < 3; i++) {
                level.setBlockAndUpdate(at(5 - i, 2 + i, 7 + i), small);
                level.setBlockAndUpdate(at(4 - i, 3 + i, 7 + i), large);
            }
            level.setBlockAndUpdate(at(2, 5, 10), shaft);
            level.setBlockAndUpdate(at(2, 5, 11), AllBlocks.ENCASED_FAN.getDefaultState()
                    .setValue(EncasedFanBlock.FACING, Direction.SOUTH));
        }

        KineticBlockEntity drive(int x, int y, int z) {
            var part = level.getBlockEntity(at(x, y, z));
            if (part instanceof KineticBlockEntity kinetic && !kinetic.isRemoved()) return kinetic;
            throw new AssertionError("Missing drive at " + at(x, y, z) + " on tick " + level.getGameTime());
        }
    }

    private static final class Factory extends Rig {
        private final Set<ChunkPos> cropChunks = new HashSet<>();
        private final int duration;
        private final boolean pulse;
        private final int randomTickSpeed;
        private final long start;
        private long inhabited;
        private long nonce = -1;
        private int pulses;
        private int supplied = 8;
        private int collected;
        private int loadedTicks;
        private boolean wasRunning;
        private int starts;
        private int frozenTicks;
        private int dryTicks;
        private double vented;
        private double maxMassError;

        Factory(GameTestHelper test, int duration, boolean pulse) {
            super(test, test.absolutePos(new BlockPos(2, 2, 5)));
            this.duration = duration;
            this.pulse = pulse;
            start = level.getGameTime();
            randomTickSpeed = level.getGameRules().getInt(GameRules.RULE_RANDOMTICKING);
        }

        void start() {
            build();
            // Keep natural random ticks running in the absence of real players.
            for (int x = 8; x <= 10; x++) cropChunks.add(new ChunkPos(at(x, 2, 3)));
            cropChunks.add(new ChunkPos(at(8, 2, 2)));
            inhabited = level.getChunkAt(at(8, 2, 2)).getInhabitedTime();
            level.getGameRules().getRule(GameRules.RULE_RANDOMTICKING).set(3, level.getServer());
            for (var chunk : cropChunks) level.getChunkSource().addRegionTicket(TEST_TICKET, chunk, 2, chunk, true);
            test.onEachTick(() -> {
                try {
                    tick((int) (level.getGameTime() - start));
                } catch (RuntimeException | AssertionError failure) {
                    cleanup();
                    throw failure;
                }
            });
        }

        private void cleanup() {
            for (var chunk : cropChunks) level.getChunkSource().removeRegionTicket(TEST_TICKET, chunk, 2, chunk, true);
            level.getGameRules().getRule(GameRules.RULE_RANDOMTICKING).set(randomTickSpeed, level.getServer());
        }

        private void tick(int tick) {
            if (tick == 0) return;
            var piston = drive(5, 2, 1);
            var shaft = drive(5, 2, 2);
            var belt = (BeltBlockEntity) drive(3, 1, 4);
            var fan = drive(2, 5, 11);
            drive(5, 1, 6);
            drive(5, 2, 6);
            boolean running = piston.getSpeed() != 0;
            test.assertTrue(piston.getSpeed() == shaft.getSpeed() && running == (belt.getSpeed() != 0)
                            && running == (fan.getSpeed() != 0),
                    "piston, shaft, belt and fan must start and stop together");
            if (running) {
                test.assertTrue(piston.hasNetwork(), "turning piston must have a network");
                var net = piston.getOrCreateNetwork();
                test.assertTrue(!piston.hasSource() && net.sources.size() == 1 && net.sources.containsKey(piston)
                                && net.members.containsKey(shaft) && net.members.containsKey(belt)
                                && net.members.getOrDefault(fan, 0f) > 0,
                        "belt and loaded fan must share the piston as sole source");
                if (!wasRunning) starts++;
                loadedTicks++;
            }
            wasRunning = running;

            var loop = rooms.steamLoopAt(at(3, 2, 0));
            test.assertTrue(loop != null && !loop.openExhaust(), "steam circuit lost");
            var state = loop.state();
            if (nonce != state.lastCommitNonce()) {
                nonce = state.lastCommitNonce();
                vented += loop.lastDmRelief();
            }
            double mass = state.waterMassKg() + state.condensateMassKg() + state.highSteamMassKg()
                    + state.lowSteamMassKg() + state.pendingReturnKg();
            maxMassError = Math.max(maxMassError, Math.abs(mass + vented - 18));
            test.assertTrue(maxMassError < 1e-6, "water, steam and vented mass must balance");
            if (loop.frozen()) frozenTicks++;
            var sample = rooms.visualLoopSample(loop.loopId());
            if (sample != null && sample.dryBurn()) dryTicks++;

            if (pulse && tick >= 800 && tick % 73 == 0) {
                rooms.onBlockChanged(at(9, 2, 3));
                pulses++;
            }
            if (tick % 20 != 0) return;
            var bed = (ThermalHearthBedBlockEntity) level.getBlockEntity(at(2, 1, 4));
            var ore = (Container) level.getBlockEntity(at(4, 2, 4));
            int iron = collected + bed.getOutputCount();
            test.assertTrue(level.getEntitiesOfClass(ItemEntity.class, new AABB(origin).inflate(17),
                    item -> item.getItem().is(Items.RAW_IRON)).isEmpty(), "spilled ore");
            if (tick % HOUR == 0 || tick == duration) {
                System.getLogger("spaceindustry.soak").log(System.Logger.Level.INFO,
                        "SOAK tick=" + tick + " iron=" + iron + " input=" + supplied + " loaded=" + loadedTicks
                                + " starts=" + starts + " frozen=" + frozenTicks + " dry=" + dryTicks + " pulses=" + pulses
                                + " massKg=" + mass + " ventedKg=" + vented + " maxErrorKg=" + maxMassError);
            }
            if (tick == duration) {
                int inTransit = belt.getControllerBE().getInventory().getTransportedItems().stream()
                        .filter(it -> it.stack.is(Items.RAW_IRON)).mapToInt(it -> it.stack.getCount()).sum();
                int held = count(ore, Items.RAW_IRON) + inTransit + bed.getInputCount() + bed.lockedInputCount();
                test.assertTrue(iron + held == supplied, "raw ore balance must include in-flight and locked batches");
                test.assertTrue(level.getChunkAt(at(8, 2, 2)).getInhabitedTime() - inhabited > duration * 0.98,
                        "crop chunks must stay active");
                if (pulse) {
                    test.assertTrue(pulses == 209 && frozenTicks > 0 && starts > 50 && loadedTicks > 0 && iron > 8,
                            "structural invalidations must actually stop and restart production");
                } else {
                    test.assertTrue(loadedTicks >= duration * 0.95 && dryTicks == 0 && vented < 1e-8
                                    && iron >= 340 * (duration / HOUR),
                            "continuous production must keep its load, output and water");
                }
                cleanup();
                test.succeed();
                return;
            }
            if (bed.getOutputCount() >= 32) collected += bed.extractOneStackForPlayer().getCount();
            if (supplied - iron <= 4 && ore.getItem(0).isEmpty()) {
                refill(ore, Items.RAW_IRON, 4);
                supplied += 4;
            }
            var fuel = (Container) level.getBlockEntity(at(1, 2, 2));
            var grate = (FireboxGrateBlockEntity) level.getBlockEntity(at(1, 1, 2));
            if (count(fuel, Items.COAL) + grate.fireboxState().coalSlotCount() < 3 && fuel.getItem(0).isEmpty()) {
                refill(fuel, Items.COAL, 8);
            }
        }

        private static void refill(Container hopper, Item item, int size) {
            hopper.setItem(0, new ItemStack(item, size));
            hopper.setChanged();
        }

        private static int count(Container container, Item item) {
            int count = 0;
            for (int slot = 0; slot < container.getContainerSize(); slot++) {
                ItemStack stack = container.getItem(slot);
                if (stack.is(item)) count += stack.getCount();
            }
            return count;
        }
    }

    /** Move a real factory through simulation distance, actual unload and cold reload. */
    private static final class Reload extends Rig {
        private final Set<ChunkPos> chunks;
        private KineticBlockEntity before;
        private Snapshot snapshot;
        private double progress;
        private int iron;
        private double previousCondensate;
        private boolean pumped;

        private record Snapshot(long generation, long nonce, double water, double condensate,
                                double high, double low, double highU, double lowU, double pending, double roomU) {}

        Reload(GameTestHelper test) {
            super(test, remoteSite(test));
            chunks = Set.of(new ChunkPos(origin), new ChunkPos(at(10, 0, 0)));
        }

        private static BlockPos remoteSite(GameTestHelper test) {
            // Outside the test runner's tickets. The west and east rooms straddle the boundary.
            var center = new ChunkPos(test.absolutePos(BlockPos.ZERO));
            int x = center.x + (center.x < 0 ? 32 : -32);
            return new BlockPos(x * 16 + 9, 90, center.z * 16 + 3);
        }

        void start() {
            tickets(2, true);
            test.runAtTickTime(6_000, () -> test.fail("factory did not finish all three restarts"));
            var sequence = test.startSequence().thenWaitUntil(this::ticking)
                    .thenExecute(this::build).thenIdle(920);
            for (int cycle = 1; cycle <= 3; cycle++) {
                int round = cycle;
                sequence.thenWaitUntil(this::running)
                        .thenExecute(this::pause)
                        .thenWaitUntil(this::residentOnly)
                        .thenExecute(this::remember)
                        .thenExecuteFor(100, this::checkPause);
                if (round > 1) {
                    sequence.thenExecute(() -> tickets(0, false))
                            .thenWaitUntil(this::unloaded)
                            .thenExecuteFor(200, () -> {
                                unloaded();
                                checkOffline();
                            })
                            .thenExecute(() -> tickets(0, true))
                            .thenWaitUntil(this::residentOnly)
                            .thenExecute(() -> rooms.forceRescan(List.of()))
                            .thenExecuteFor(100, () -> {
                                residentOnly();
                                checkOffline();
                            });
                }
                sequence.thenExecute(this::resume)
                        .thenWaitUntil(this::ticking)
                        .thenWaitUntil(() -> test.assertTrue(!rooms.steamLoopAt(at(3, 2, 0)).frozen(),
                                "loop not revalidated"))
                        .thenExecuteFor(220, this::monitor)
                        .thenWaitUntil(this::running)
                        .thenWaitUntil(() -> test.assertTrue(bed().getOutputCount() > iron, "no new ingot"))
                        .thenExecute(() -> verify(round));
            }
            sequence.thenExecute(() -> tickets(2, false)).thenSucceed();
        }

        private void tickets(int radius, boolean add) {
            var source = level.getChunkSource();
            for (ChunkPos chunk : chunks) {
                if (add) source.addRegionTicket(TEST_TICKET, chunk, radius, chunk, radius == 2);
                else source.removeRegionTicket(TEST_TICKET, chunk, radius, chunk, radius == 2);
            }
        }

        private void ticking() {
            for (var chunk : chunks) {
                test.assertTrue(level.getChunkSource().isPositionTicking(chunk.toLong()), "not ticking");
            }
        }

        private void residentOnly() {
            for (var chunk : chunks) {
                var live = level.getChunkSource().getChunkNow(chunk.x, chunk.z);
                test.assertTrue(live != null && live.getFullStatus() == FullChunkStatus.FULL
                        && !level.getChunkSource().isPositionTicking(chunk.toLong()), "expected FULL without ticks");
            }
        }

        private void unloaded() {
            for (var chunk : chunks) {
                test.assertTrue(level.getChunkSource().getChunkNow(chunk.x, chunk.z) == null, "ticket retained");
            }
        }

        private ThermalHearthBedBlockEntity bed() {
            // A Level lookup would itself issue a ticket and invalidate the test.
            var pos = at(2, 1, 4);
            var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
            return (ThermalHearthBedBlockEntity) chunk.getBlockEntities().get(pos);
        }

        private Snapshot snapshot() {
            var s = rooms.steamLoopAt(at(3, 2, 0)).state();
            return new Snapshot(s.generation(), s.lastCommitNonce(), s.waterMassKg(), s.condensateMassKg(),
                    s.highSteamMassKg(), s.lowSteamMassKg(), s.highSteamInternalU(), s.lowSteamInternalU(),
                    s.pendingReturnKg(), rooms.roomAt(at(2, 1, 4)).storedHeatU);
        }

        private void running() {
            var piston = drive(5, 2, 1);
            var shaft = drive(5, 2, 2);
            var belt = drive(3, 1, 4);
            var fan = drive(2, 5, 11);
            test.assertTrue(piston.getSpeed() > 0 && shaft.getSpeed() == piston.getSpeed()
                            && belt.getSpeed() != 0 && fan.getSpeed() != 0 && drive(5, 2, -1).getSpeed() == 36,
                    "transmission or return pump stopped");
            var net = piston.getOrCreateNetwork();
            test.assertTrue(net.sources.size() == 1 && net.sources.containsKey(piston)
                            && net.members.containsKey(shaft) && net.members.containsKey(belt)
                            && net.members.getOrDefault(fan, 0f) > 0,
                    "loaded transmission not reconnected");
        }

        private void pause() {
            before = drive(5, 2, 1);
            tickets(0, true);
            tickets(2, false);
        }

        private void remember() {
            snapshot = snapshot();
            progress = bed().progress();
            iron = bed().getOutputCount();
        }

        private void checkPause() {
            residentOnly();
            test.assertTrue(progress == bed().progress() && iron == bed().getOutputCount(),
                    "hearth advanced outside simulation distance");
            test.assertTrue(snapshot.equals(snapshot()), "factory state changed outside simulation distance");
        }

        private void checkOffline() {
            var loop = rooms.steamLoopAt(at(3, 2, 0));
            test.assertTrue(loop != null && loop.frozen() && loop.needsReloadVerification(),
                    "unloaded or non-ticking loop was prematurely revalidated");
            test.assertTrue(snapshot.equals(snapshot()), "inventory, energy or nonce changed while offline");
        }

        private void resume() {
            tickets(2, true);
            tickets(0, false);
            pumped = false;
            previousCondensate = snapshot.condensate();
        }

        private void monitor() {
            drive(5, 1, 6);
            drive(5, 2, 6);
            test.assertTrue(drive(5, 2, 2).getSpeed() != 0 || drive(3, 1, 4).getSpeed() == 0,
                    "belt retained RPM after restart");
            double condensate = rooms.steamLoopAt(at(3, 2, 0)).state().condensateMassKg();
            pumped |= previousCondensate - condensate > 0.001;
            previousCondensate = condensate;
        }

        private void verify(int round) {
            running();
            var current = snapshot();
            double mass = current.water() + current.condensate() + current.high() + current.low() + current.pending();
            test.assertTrue((before == drive(5, 2, 1)) == (round == 1), "unexpected piston identity");
            test.assertTrue(pumped && current.nonce() > snapshot.nonce()
                            && snapshot.generation() == current.generation() && Math.abs(mass - 18) < 1e-6,
                    "failed to restore the original closed loop");
            System.getLogger("spaceindustry.soak").log(System.Logger.Level.INFO,
                    "SOAK reload=" + round + " newEntity=" + (before != drive(5, 2, 1))
                            + " iron=" + bed().getOutputCount() + " pump=" + drive(5, 2, -1).getSpeed()
                            + " shaft=" + drive(5, 2, 2).getSpeed() + " massKg=" + mass);
        }
    }
}
