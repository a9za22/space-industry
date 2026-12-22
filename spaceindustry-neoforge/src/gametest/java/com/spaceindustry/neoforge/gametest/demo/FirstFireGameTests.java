package com.spaceindustry.neoforge.gametest.demo;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.spaceindustry.neoforge.SpaceIndustryMod;
import com.spaceindustry.neoforge.block.HeatGrilleBlock;
import com.spaceindustry.neoforge.state.RoomWorldManager;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(SpaceIndustryMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class FirstFireGameTests {
    private static final BlockPos ORIGIN = new BlockPos(3, 1, 3);

    private static int command(GameTestHelper helper, String action) {
        ServerLevel level = helper.getLevel();
        var source = level.getServer().createCommandSourceStack().withLevel(level).withPermission(2)
                .withPosition(Vec3.atBottomCenterOf(helper.absolutePos(ORIGIN.offset(-2, 0, 3))))
                .withSuppressedOutput();
        try {
            return level.getServer().getCommands().getDispatcher().execute("firstfire " + action, source);
        } catch (CommandSyntaxException e) {
            helper.fail("First Fire command unavailable: " + action + " (" + e.getMessage() + ")");
            return -1;
        }
    }

    private static Container at(GameTestHelper helper, int x, int y, int z) {
        return (Container) helper.getLevel().getBlockEntity(helper.absolutePos(ORIGIN.offset(x, y, z)));
    }

    @GameTest(batch = "grilles", templateNamespace = SpaceIndustryMod.MOD_ID, template = "empty_20x12x20", timeoutTicks = 3700)
    public static void grille0(GameTestHelper h) { calibrate(h, 0); }

    @GameTest(batch = "grilles", templateNamespace = SpaceIndustryMod.MOD_ID, template = "empty_20x12x20", timeoutTicks = 3700)
    public static void grille10(GameTestHelper h) { calibrate(h, 1); }

    @GameTest(batch = "grilles", templateNamespace = SpaceIndustryMod.MOD_ID, template = "empty_20x12x20", timeoutTicks = 3700)
    public static void grille20(GameTestHelper h) { calibrate(h, 2); }

    @GameTest(batch = "grilles", templateNamespace = SpaceIndustryMod.MOD_ID, template = "empty_20x12x20", timeoutTicks = 3700)
    public static void grille60(GameTestHelper h) { calibrate(h, 6); }

    @GameTest(batch = "grilles", templateNamespace = SpaceIndustryMod.MOD_ID, template = "empty_20x12x20", timeoutTicks = 3700)
    public static void grille70(GameTestHelper h) { calibrate(h, 7); }

    @GameTest(batch = "grilles", templateNamespace = SpaceIndustryMod.MOD_ID, template = "empty_20x12x20", timeoutTicks = 3700)
    public static void grille80(GameTestHelper h) { calibrate(h, 8); }

    @GameTest(batch = "grilles", templateNamespace = SpaceIndustryMod.MOD_ID, template = "empty_20x12x20", timeoutTicks = 3700)
    public static void grille90(GameTestHelper h) { calibrate(h, 9); }

    @GameTest(batch = "grilles", templateNamespace = SpaceIndustryMod.MOD_ID, template = "empty_20x12x20", timeoutTicks = 3700)
    public static void grille100(GameTestHelper h) { calibrate(h, 10); }

    @GameTest(batch = "calibration", templateNamespace = SpaceIndustryMod.MOD_ID, template = "empty_20x12x20", timeoutTicks = 7200)
    public static void cutAtThirty(GameTestHelper helper) { calibrate(helper, 3); }

    @GameTest(batch = "calibration", templateNamespace = SpaceIndustryMod.MOD_ID, template = "empty_20x12x20", timeoutTicks = 7200)
    public static void cutAtForty(GameTestHelper helper) { calibrate(helper, 4); }

    @GameTest(batch = "calibration", templateNamespace = SpaceIndustryMod.MOD_ID, template = "empty_20x12x20", timeoutTicks = 7200)
    public static void cutAtFifty(GameTestHelper helper) { calibrate(helper, 5); }

    private static BlockPos setup(GameTestHelper h, int steps, boolean recycle) {
        h.assertTrue(command(h, "build") == 1, "Calibration layout");
        BlockPos origin = h.absolutePos(ORIGIN);
        ServerLevel level = h.getLevel();
        if (recycle) {
            h.setBlock(ORIGIN.offset(7, 1, 3), Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, Direction.WEST));
        }
        HeatGrilleBlock.setOpeningSteps(level, origin.offset(6, 2, 4), steps);
        for (int x : new int[]{8, 9}) {
            for (int z : new int[]{1, 3, 5}) {
                at(h, x, 4, z).setItem(0, new ItemStack(Items.WHEAT_SEEDS));
            }
        }
        return origin;
    }

    @GameTest(batch = "roof", templateNamespace = SpaceIndustryMod.MOD_ID, template = "empty_20x12x20", timeoutTicks = 3700)
    public static void glassRoofAtThirty(GameTestHelper h) { checkRoof(h, false); }

    @GameTest(batch = "roof", templateNamespace = SpaceIndustryMod.MOD_ID, template = "empty_20x12x20", timeoutTicks = 3700)
    public static void insulatedRoofAtThirty(GameTestHelper h) { checkRoof(h, true); }

    private static void checkRoof(GameTestHelper h, boolean insulated) {
        BlockPos origin = setup(h, 3, false);
        ServerLevel level = h.getLevel();
        RoomWorldManager rooms = RoomWorldManager.get(level);
        BlockPos furnace = origin.offset(5, 1, 3);
        BlockPos greenhouse = origin.offset(7, 2, 3);
        if (insulated) {
            // Keep every pane directly over a bed. Only the unused glass changes.
            for (int x : new int[]{10, 11}) {
                for (int z = 1; z <= 3; z++) {
                    level.setBlock(origin.offset(x, 5, z), Blocks.BRICKS.defaultBlockState(), Block.UPDATE_ALL);
                }
            }
        }
        h.assertTrue(command(h, "start") == 1, "Equal ore and coal supply");
        h.runAfterDelay(30, () -> {
            var room = rooms.roomAt(greenhouse);
            h.assertTrue(room != null && !room.frozen && Math.abs(room.scan.exposedConductance()
                    - (insulated ? 7.44 : 8.64)) < 1e-6, "Live roof edit must rescan and change heat loss");
            h.assertTrue(room.scan.bedSkylights().size() == 6
                    && room.scan.bedSkylights().values().stream().allMatch(sky -> sky.seesSky()),
                    "All six beds must keep their skylight");
        });

        h.onEachTick(new Runnable() {
            double hotTotal;
            double greenTotal;

            @Override
            public void run() {
                long tick = h.getTick();
                if (tick <= 2400 || tick % 5 != 0) return;
                hotTotal += rooms.roomAt(furnace).lastTempC;
                greenTotal += rooms.roomAt(greenhouse).lastTempC;
                if (tick != 3600) return;
                double hot = hotTotal / 240.0;
                double green = greenTotal / 240.0;
                com.mojang.logging.LogUtils.getLogger().info("Roof insulated={} points=240 smelter={} greenhouse={}",
                        insulated, hot, green);
                h.assertTrue(hot >= 70 && hot <= 84, "Smelter must stay in its full-speed range on average");
                h.assertTrue(insulated ? green >= 38 && green <= 43 : green < 38,
                        "Roof change must bring average crop temperature into its full-speed range");
                h.succeed();
            }
        });
    }

    @GameTest(batch = "calibration", templateNamespace = SpaceIndustryMod.MOD_ID, template = "empty_20x12x20", timeoutTicks = 5300)
    public static void oneCoal(GameTestHelper h) { coldStart(h, 1); }

    @GameTest(batch = "calibration", templateNamespace = SpaceIndustryMod.MOD_ID, template = "empty_20x12x20", timeoutTicks = 5300)
    public static void twoCoal(GameTestHelper h) { coldStart(h, 2); }

    @GameTest(batch = "calibration", templateNamespace = SpaceIndustryMod.MOD_ID, template = "empty_20x12x20", timeoutTicks = 5300)
    public static void threeCoal(GameTestHelper h) { coldStart(h, 3); }

    private static void coldStart(GameTestHelper h, int count) {
        BlockPos origin = setup(h, 4, true);
        ServerLevel level = h.getLevel();
        at(h, 5, 3, 3).setItem(0, new ItemStack(Items.COAL, count));
        for (int z : new int[]{2, 4}) at(h, 2, 4, z).setItem(0, new ItemStack(Items.RAW_IRON, 32));
        h.onEachTick(new Runnable() {
            double iron, harvest, brick, ignition, flameout;

            private CompoundTag data(int x, int y, int z) {
                return level.getBlockEntity(origin.offset(x, y, z)).saveWithoutMetadata(level.registryAccess());
            }

            public void run() {
                if (h.getTick() % 5 != 0) return;
                double t = h.getTick() / 20.0;
                if (iron == 0 && data(2, 2, 2).getInt("Produced") > 0) iron = t;
                if (harvest == 0 && data(8, 4, 1).getInt("Produced") > 0) harvest = t;
                if (brick == 0 && data(7, 2, 3).getInt("Produced") > 0) brick = t;
                CompoundTag fire = data(5, 1, 3);
                if (ignition == 0 && fire.getDouble("BioSeconds") > 0) ignition = t;
                if (flameout == 0 && fire.getDouble("CoalSeconds") > 0 && fire.getDouble("Remaining") == 0
                        && at(h, 5, 1, 3).isEmpty()) flameout = t;
                if (t == 255) {
                    com.mojang.logging.LogUtils.getLogger().info(
                            "T04 coal={} iron={} wheat={} briquette={} burn={} flameout={} (s, 0 = not observed)",
                            count, iron, harvest, brick, ignition, flameout);
                    h.assertTrue(iron > 0 && harvest > 0, "Cold start failed");
                    h.assertTrue(count == 1 ? ignition == 0 && flameout > 0 : brick > 0 && ignition >= 160,
                            "Fuel switching must wait for current coal");
                    h.succeed();
                }
            }
        });
    }

    @GameTest(batch = "endurance", templateNamespace = SpaceIndustryMod.MOD_ID, template = "empty_20x12x20", timeoutTicks = 36100)
    public static void recycledFuel(GameTestHelper h) { endurance(h, true); }

    @GameTest(batch = "endurance", templateNamespace = SpaceIndustryMod.MOD_ID, template = "empty_20x12x20", timeoutTicks = 36100)
    public static void coalOnly(GameTestHelper h) { endurance(h, false); }

    private static void endurance(GameTestHelper h, boolean recycle) {
        BlockPos origin = setup(h, 4, recycle);
        h.assertTrue(command(h, "start") == 1, "Enable supply");
        for (int minute = 1; minute <= 30; minute++) {
            int m = minute;
            h.runAtTickTime(1200L * m, () -> {
                ServerLevel level = h.getLevel();
                var fire = level.getBlockEntity(origin.offset(5, 1, 3)).saveWithoutMetadata(level.registryAccess());
                var dryer = level.getBlockEntity(origin.offset(7, 2, 3)).saveWithoutMetadata(level.registryAccess());
                int iron = at(h, 3, 1, 2).countItem(Items.IRON_INGOT) + at(h, 3, 1, 4).countItem(Items.IRON_INGOT);
                double coal = fire.getDouble("CoalSeconds"), bio = fire.getDouble("BioSeconds");
                com.mojang.logging.LogUtils.getLogger().info(
                        "T05 recycle={} minute={} iron={} briquettes={} coal_s={} bio_s={}",
                        recycle, m, iron, dryer.getInt("Produced"), coal, bio);
                if (m == 30) {
                    h.assertTrue(iron >= 480 && coal + bio >= 1798, "Factory stopped or starved");
                    h.assertTrue(recycle ? bio > 0 : bio == 0, "Unexpected return path");
                    h.succeed();
                }
            });
        }
    }

    // Independent batch: only normal server ticks, including all hopper transfers and feeder delays.
    private static void calibrate(GameTestHelper h, int steps) {
        BlockPos origin = setup(h, steps, true);
        ServerLevel level = h.getLevel();
        h.assertTrue(command(h, "start") == 1, "Enable limited supply");
        h.onEachTick(new Runnable() {
            int cutWait, samples, streak, longest;
            double total, hotTotal, max, peak;
            boolean stopped;

            private CompoundTag data(int x, int y, int z) {
                return level.getBlockEntity(origin.offset(x, y, z)).saveWithoutMetadata(level.registryAccess());
            }

            @Override
            public void run() {
                long tick = h.getTick();
                if (tick % 5 != 0 || tick <= 2400) return;
                double temp = RoomWorldManager.get(level).roomAt(origin.offset(7, 2, 3)).lastTempC;
                if (tick <= 3600) {
                    total += temp;
                    hotTotal += RoomWorldManager.get(level).roomAt(origin.offset(5, 1, 3)).lastTempC;
                    max = Math.max(max, temp);
                    if (tick == 3600) {
                        double hot = hotTotal / 240;
                        double green = total / 240;
                        com.mojang.logging.LogUtils.getLogger().info("T06 opening={} hot={} greenhouse={}", steps * 10, hot, green);
                        if (steps <= 1) h.assertTrue(hot >= 96 && green < 35, "Expected overheated smelter");
                        if (steps >= 6) h.assertTrue(green > 43, "Expected heat stress");
                        if (steps >= 9) h.assertTrue(green >= 48, "Expected stalled growth");
                        if (steps < 3 || steps > 5) {
                            h.succeed();
                            return;
                        }
                        h.assertTrue(data(5, 1, 3).getDouble("BioSeconds") > 0, "No briquette burned");
                        for (int z : new int[]{2, 4}) {
                            h.assertTrue(at(h, 3, 1, z).countItem(Items.IRON_INGOT) >= 18, "Insufficient iron");
                        }
                        h.assertTrue(command(h, "cut") == 1, "Cut ore");
                    }
                    return;
                }
                if (!stopped) {
                    cutWait++;
                    for (int z : new int[]{2, 4}) {
                        if (data(2, 2, z).contains("Locked") || !at(h, 2, 2, z).getItem(0).isEmpty()
                                || !at(h, 2, 3, z).isEmpty() || !at(h, 2, 4, z).isEmpty()) return;
                    }
                    stopped = true;
                    return;
                }
                peak = Math.max(peak, temp);
                streak = temp > 43 ? streak + 1 : 0;
                longest = Math.max(longest, streak);
                if (++samples == 360) {
                    double mean = total / 240;
                    boolean qualifies = mean >= 38 && max <= 42.2 && peak >= 44 && longest >= 40;
                    String result = String.format(java.util.Locale.ROOT,
                            "T13 %d%% mean=%.3f max=%.3f wait=%.2fs peak=%.3f streak=%.2fs qualified=%b",
                            steps * 10, mean, max, cutWait / 4.0, peak, longest / 4.0, qualifies);
                    com.mojang.logging.LogUtils.getLogger().info(result);
                    if (steps == 4) h.assertTrue(qualifies, result);
                    h.succeed();
                }
            }
        });
    }

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = "empty_20x12x20")
    public static void firstFireRejectsOccupiedSite(GameTestHelper helper) {
        BlockPos obstacle = ORIGIN.offset(12, 5, 6);
        helper.setBlock(obstacle, Blocks.GOLD_BLOCK);
        helper.assertTrue(command(helper, "build") == 0, "Must refuse occupied site");
        helper.assertTrue(helper.getBlockState(obstacle).is(Blocks.GOLD_BLOCK)
                && helper.getBlockState(ORIGIN).isAir(), "No partial build or overwrite");
        helper.setBlock(obstacle, Blocks.AIR);
        BlockPos blockedRoofExit = ORIGIN.offset(13, 7, 1);
        helper.setBlock(blockedRoofExit, Blocks.GOLD_BLOCK);
        helper.assertTrue(command(helper, "build") == 0, "Reject blocked ladder exit");
        helper.assertTrue(helper.getBlockState(ORIGIN).isAir(), "No build below blocked exit");
        helper.succeed();
    }

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = "empty_20x12x20")
    public static void firstFireLimitsAndCutsSupply(GameTestHelper helper) {
        helper.assertTrue(command(helper, "build") == 1, "Build before testing supply");
        Container north = at(helper, 2, 4, 2);
        Container south = at(helper, 2, 4, 4);
        Container coal = at(helper, 5, 3, 3);
        at(helper, 2, 3, 2).setItem(0, new ItemStack(Items.RAW_IRON, 1));
        at(helper, 2, 2, 2).setItem(0, new ItemStack(Items.RAW_IRON, 2));
        at(helper, 2, 2, 4).setItem(0, new ItemStack(Items.RAW_IRON, 2));
        south.setItem(0, new ItemStack(Items.DIAMOND));
        helper.assertTrue(command(helper, "start") == 1, "Start supply");
        helper.assertTrue(north.isEmpty() && south.countItem(Items.RAW_IRON) == 2
                && south.countItem(Items.DIAMOND) == 1 && coal.countItem(Items.COAL) == 2,
                "Count each line separately across hopper and input, keep other contents");
        south.clearContent();
        coal.clearContent();
        helper.assertTrue(command(helper, "cut") == 1, "Cut ore only");
        helper.assertTrue(south.isEmpty() && coal.countItem(Items.COAL) == 2, "Only coal still replenished");
        helper.assertTrue(command(helper, "stop") == 1, "Stop supply");
        coal.clearContent();
        helper.runAfterDelay(25, () -> {
            helper.assertTrue(coal.isEmpty() && south.isEmpty(), "Stop must prevent automatic supply");
            helper.succeed();
        });
    }

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = "empty_20x12x20")
    public static void firstFirePlayableLayout(GameTestHelper helper) {
        helper.assertTrue(command(helper, "build") == 1, "Build in clear site");
        var rooms = RoomWorldManager.get(helper.getLevel());
        var west = rooms.roomAt(helper.absolutePos(ORIGIN.offset(5, 1, 3)));
        var east = rooms.roomAt(helper.absolutePos(ORIGIN.offset(7, 2, 3)));
        helper.assertTrue(west != null && east != null && west.voxels.size() == 100 && east.voxels.size() == 100
                && Math.abs(west.scan.exposedConductance() - 4.64) < 1e-6
                && Math.abs(east.scan.exposedConductance() - 8.64) < 1e-6, "Two reference rooms");
        helper.assertTrue(east.scan.bedSkylights().size() == 6
                && east.scan.bedSkylights().values().stream().allMatch(s -> s.seesSky()), "Six sunlit beds");
        helper.assertTrue(helper.getBlockState(ORIGIN.offset(6, 2, 4)).getValue(HeatGrilleBlock.OPENING) == 0
                && helper.getBlockState(ORIGIN.offset(7, 1, 3)).is(Blocks.BARREL), "Manual teaching preset");
        helper.assertTrue(at(helper, -1, 0, 0).countItem(Items.RAW_IRON) == 8
                && at(helper, -1, 0, 6).countItem(Items.COAL) == 8, "Starter and reserve stocks");
        Container supplies = at(helper, -1, 0, 0);
        helper.assertTrue(supplies.countItem(Items.BRICKS) >= 6 && supplies.countItem(Items.GLASS) >= 6
                && supplies.countItem(Items.STONE_PICKAXE) == 1, "Roof experiment and reversal supplies");
        for (int y = 0; y <= 5; y++) {
            var rung = ORIGIN.offset(13, y, 1);
            var ladder = helper.getBlockState(rung);
            helper.assertTrue(ladder.is(Blocks.LADDER) && ladder.getValue(LadderBlock.FACING) == Direction.EAST,
                    "Continuous outside ladder to roof");
            helper.assertTrue(ladder.canSurvive(helper.getLevel(), helper.absolutePos(rung)), "Supported ladder");
        }
        helper.succeed();
    }

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = "empty_20x12x20")
    public static void firstFireAnalyzerComparesSpaces(GameTestHelper helper) {
        helper.assertTrue(command(helper, "build") == 1, "Build before inspection");
        BlockPos origin = helper.absolutePos(ORIGIN);
        var rooms = RoomWorldManager.get(helper.getLevel());
        rooms.injectHeat(origin.offset(5, 1, 3), 6000);
        BlockPos grille = origin.offset(6, 2, 4);
        HeatGrilleBlock.setOpeningSteps(helper.getLevel(), grille, 3);
        rooms.stepThermalNetwork(0.25);
        var compare = rooms.buildAnalyzerReport(grille);
        helper.assertTrue(compare.stream().anyMatch(line -> line.contains("西侧") && line.contains("°C"))
                && compare.stream().anyMatch(line -> line.contains("东侧") && line.contains("°C"))
                && compare.stream().anyMatch(line -> line.contains("西侧 → 东侧")), "Read actual heat and temperature on both sides");

        BlockPos roof = origin.offset(11, 5, 1);
        var roofReport = rooms.buildAnalyzerReport(roof, Direction.UP);
        helper.assertTrue(roofReport.stream().anyMatch(line -> line.contains("8.64"))
                && roofReport.stream().anyMatch(line -> line.contains("6/6")), "Inspect the greenhouse from outside its roof");
        helper.succeed();
    }
}
