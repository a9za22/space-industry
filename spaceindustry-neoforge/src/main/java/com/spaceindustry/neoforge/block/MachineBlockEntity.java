package com.spaceindustry.neoforge.block;

import com.spaceindustry.core.config.SimParams;
import com.spaceindustry.core.sim.BurnerState;
import com.spaceindustry.core.sim.CropBedState;
import com.spaceindustry.core.sim.DebouncedAlert;
import com.spaceindustry.core.sim.DryerState;
import com.spaceindustry.core.sim.FuelType;
import com.spaceindustry.core.sim.SmelterState;
import com.spaceindustry.core.spatial.RoomStatus;
import com.spaceindustry.neoforge.registry.ModBlockEntities;
import com.spaceindustry.neoforge.registry.ModBlocks;
import com.spaceindustry.neoforge.registry.ModItems;
import com.spaceindustry.neoforge.state.RoomWorldManager;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.Containers;
import net.minecraft.world.WorldlyContainer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** Visible stacks are authoritative. A running batch (or planted seed) is held outside the hopper slots. */
public final class MachineBlockEntity extends BlockEntity implements WorldlyContainer {
    private static final SimParams P = SimParams.defaults();
    private static final int[] NONE = {}, INPUT = {0}, OUTPUT = {1}, FUELS = {0, 1};
    private final NonNullList<ItemStack> slots = NonNullList.withSize(2, ItemStack.EMPTY);
    private final boolean furnace, bed, smelter;
    private final Item input, product;
    private final DebouncedAlert warning;
    private final DebouncedAlert scorch = alert(P.dryerScorchOnC(), P.dryerScorchOffC());
    private ItemStack locked = ItemStack.EMPTY;
    private double progress;
    private int produced;
    private BurnerState burner;
    private String status = "等待结算";

    public MachineBlockEntity(BlockPos pos, BlockState state) {
        super(state.is(ModBlocks.BURNER_CORE.get()) ? ModBlockEntities.BURNER_CORE.get()
                : ModBlockEntities.PROCESSOR.get(), pos, state);
        furnace = state.is(ModBlocks.BURNER_CORE.get());
        bed = state.is(ModBlocks.CROP_BED.get());
        smelter = state.is(ModBlocks.SMELTING_BENCH.get());
        input = furnace ? Items.COAL : bed ? Items.WHEAT_SEEDS : smelter ? Items.RAW_IRON : Items.WHEAT;
        product = bed ? Items.WHEAT : smelter ? Items.IRON_INGOT : ModItems.BIOMASS_BRIQUETTE.get();
        warning = bed ? alert(Math.nextUp(P.cropHeatStressOnC()), P.cropHeatStressOffC())
                : smelter ? alert(P.smelterOverheatOnC(), P.smelterOverheatOffC())
                : alert(P.dryerNearScorchOnC(), P.dryerScorchOffC());
        if (furnace) burner = new BurnerState(P);
    }

    private static DebouncedAlert alert(double on, double off) {
        return new DebouncedAlert(on, off, true, P.alertDebounceSeconds());
    }

    private boolean available() {
        if (!(level instanceof ServerLevel server)) return false;
        var room = RoomWorldManager.get(server).roomAt(worldPosition);
        return room != null && !room.frozen && room.status == RoomStatus.CLOSED;
    }

    @Override public int getContainerSize() { return slots.size(); }
    @Override public boolean isEmpty() { return slots.stream().allMatch(ItemStack::isEmpty); }
    @Override public ItemStack getItem(int slot) { return slots.get(slot); }
    @Override public boolean stillValid(Player player) { return Container.stillValidBlockEntity(this, player); }
    @Override public void clearContent() { slots.clear(); setChanged(); }

    @Override
    public void setItem(int slot, ItemStack stack) {
        slots.set(slot, stack);
        stack.limitSize(getMaxStackSize(stack));
        setChanged();
    }

    @Override
    public ItemStack removeItem(int slot, int count) {
        ItemStack taken = ContainerHelper.removeItem(slots, slot, count);
        if (!taken.isEmpty()) setChanged();
        return taken;
    }

    @Override
    public ItemStack removeItemNoUpdate(int slot) {
        return ContainerHelper.takeItem(slots, slot);
    }

    @Override
    public int[] getSlotsForFace(Direction side) {
        if (side == Direction.DOWN) return furnace ? NONE : OUTPUT;
        if (furnace) return FUELS;
        return bed || (smelter && side != Direction.UP) ? NONE : INPUT;
    }

    @Override
    public boolean canPlaceItem(int slot, ItemStack stack) {
        return available() && !bed && (slot == 0 && stack.is(input) || slot == 1 && furnace && stack.is(product));
    }

    @Override
    public boolean canPlaceItemThroughFace(int slot, ItemStack stack, Direction side) {
        return side != Direction.DOWN && (!smelter || side == Direction.UP) && canPlaceItem(slot, stack);
    }

    @Override
    public boolean canTakeItemThroughFace(int slot, ItemStack stack, Direction side) {
        return !furnace && slot == 1 && side == Direction.DOWN && available();
    }

    boolean accepts(ItemStack stack) {
        return stack.is(input) || furnace && stack.is(product);
    }

    void insertByHand(Player player, ItemStack stack) {
        if (!available() || !accepts(stack)) return;
        int slot = stack.is(input) ? 0 : 1;
        ItemStack current = getItem(slot);
        if (bed && (!locked.isEmpty() || !current.isEmpty())) return;
        if (!current.isEmpty() && !ItemStack.isSameItemSameComponents(current, stack)) return;
        int amount = bed ? 1 : Math.min(stack.getCount(), getMaxStackSize(stack) - current.getCount());
        if (amount <= 0) return;
        setItem(slot, stack.copyWithCount(current.getCount() + amount));
        stack.consume(amount, player);
    }

    void collect(Player player) {
        if (!furnace && available() && !getItem(1).isEmpty()) {
            ItemStack result = removeItem(1, getItem(1).getCount());
            if (!player.getInventory().add(result)) player.drop(result, false);
        }
    }

    void dismantle(ServerLevel server) {
        Containers.dropContents(server, worldPosition, slots);
        if (!locked.isEmpty()) {
            Block.popResource(server, worldPosition, locked);
            locked = ItemStack.EMPTY;
        }
    }

    /** Returns signed energy in U, evaluated at the beginning of this thermal substep. */
    public double step(double dt, double temp, boolean condition, boolean breached) {
        if (breached && !furnace) {
            setActive(bed && !locked.isEmpty());
            return 0;
        }
        if (furnace) return burn(dt, temp, breached);
        warning.update(temp, dt);
        if (bed) {
            grow(dt, temp, condition);
            setActive(!locked.isEmpty());
            return 0;
        }
        double used = process(dt, temp, condition);
        setActive(used > 0);
        return -used;
    }

    private void setActive(boolean active) {
        BlockState state = getBlockState();
        if (state.getValue(MachineBlock.ACTIVE) != active) {
            level.setBlock(worldPosition, state.setValue(MachineBlock.ACTIVE, active), Block.UPDATE_CLIENTS);
        }
    }

    private double burn(double dt, double temp, boolean breached) {
        ItemStack coal = getItem(0), bio = getItem(1);
        int a = coal.is(input) ? coal.getCount() : 0;
        int b = bio.is(product) ? bio.getCount() : 0;
        burner.setCoalBuffer(a);
        burner.setBriquetteBuffer(b);
        boolean first = !burner.hasFirstBriquetteBurned();
        boolean paused = burner.isSmothered();
        double heat = burner.tick(dt, temp, breached, false, level.getGameTime() / 20.0).heatEmitted();
        coal.shrink(a - burner.coalBuffer());
        bio.shrink(b - burner.briquetteBuffer());
        if (first && burner.hasFirstBriquetteBurned()) {
            for (Player player : level.players()) {
                if (player.distanceToSqr(worldPosition.getCenter()) < 32 * 32) {
                    player.displayClientMessage(Component.literal("第一块生物质燃料已点燃"), true);
                }
            }
        }
        setActive(heat > 0);
        if (heat > 0 || paused != burner.isSmothered()) setChanged();
        return heat;
    }

    private boolean hasSpace(int amount) {
        ItemStack out = getItem(1);
        return out.isEmpty() || (ItemStack.isSameItemSameComponents(out, new ItemStack(product))
                && out.getCount() + amount <= getMaxStackSize(out));
    }

    private void deliver(int amount) {
        setItem(1, new ItemStack(product, getItem(1).getCount() + amount));
        produced += amount;
    }

    private void grow(double dt, double temp, boolean sky) {
        if (locked.isEmpty() && getItem(0).is(input)) locked = removeItem(0, 1);
        if (locked.isEmpty()) {
            status = "请用小麦种子播种";
            return;
        }
        CropBedState crop = new CropBedState(P, sky);
        crop.restorePlanted(progress);
        boolean space = hasSpace(1);
        if (space && crop.harvestIfMature()) deliver(1);
        int harvest = crop.tick(dt, temp, space && hasSpace(1));
        if (harvest > 0) deliver(harvest);
        if (progress != crop.progress()) {
            progress = crop.progress();
            setChanged();
        }
        status = crop.isMature() ? "已成熟 · 满仓" : warning.isActive() ? "热害" : sky ? "见天" : "遮光";
    }

    private double process(double dt, double temp, boolean clear) {
        if (!smelter) scorch.update(temp, dt);
        int need = smelter ? P.smelterInputPerBatch() : P.dryerInputPerBatch();
        int yield = smelter ? P.smelterOutputPerBatch() : P.dryerOutputPerBatch();
        double rate = (smelter ? P.smelterCurve() : P.dryerCurve()).sample(temp);
        if (!clear) status = "净空不足";
        else if (!hasSpace(yield)) status = "出料堵塞";
        else if (locked.isEmpty() && (!getItem(0).is(input) || getItem(0).getCount() < need)) {
            status = smelter ? "缺矿" : "缺小麦";
        } else if (rate <= 0) {
            status = !smelter && temp >= P.dryerScorchOnC() ? "高温停工" : "等待升温";
        } else {
            if (locked.isEmpty()) locked = removeItem(0, need);
            // Give the simulation only the reserved batch. Hoppers own the visible inventory.
            double heat;
            boolean running;
            if (smelter) {
                SmelterState machine = SmelterState.fromSnapshot(P,
                        new SmelterState.Snapshot(true, 0, 0, true, progress, 0, 0));
                heat = machine.tick(dt, temp, false);
                progress = machine.progress();
                running = machine.isLocked();
            } else {
                DryerState machine = DryerState.resume(P, true, progress);
                heat = machine.tick(dt, temp, false);
                progress = machine.progress();
                running = machine.isLocked();
            }
            if (!running) {
                locked = ItemStack.EMPTY;
                deliver(yield);
            }
            setChanged();
            status = "加工中";
            return heat;
        }
        return 0;
    }

    public String fuelReport() {
        if (!furnace) return "";
        double coal = burner.coalBurnedSeconds(), bio = burner.briquetteBurnedSeconds();
        if (coal + bio == 0) return "尚未运行";
        return String.format("累计燃烧 · 煤 %.1f 秒 · 压块 %.1f 秒 · 生物燃料占比 %.1f%%",
                coal, bio, bio * 100 / (coal + bio));
    }

    public String describe() {
        if (!available()) return "房间未封闭或等待复核 · 设备接口暂停";
        if (furnace) {
            String fuel = switch (burner.activeFuel()) {
                case COAL -> "煤";
                case BRIQUETTE -> "压块";
                case NONE -> "未点火";
            };
            String next = getItem(1).is(product) ? "压块" : getItem(0).is(input) ? "煤" : "无";
            return String.format("%s%s %.1f 秒 · 下一块 %s · 煤 %d / 压块 %d",
                    burner.isSmothered() ? "高温闷火 · " : "", fuel, burner.remainingFuelSeconds(),
                    next, getItem(0).getCount(), getItem(1).getCount());
        }
        String alert = scorch.isActive() ? "焦化停工 · " : !bed && warning.isActive()
                ? (smelter ? "过热 · " : "接近焦化 · ") : "";
        return String.format("%s%s · %.1f%% · 待用 %d / 成品 %d · 累计 %d",
                alert, status, progress * 100, getItem(0).getCount(), getItem(1).getCount(), produced);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        ContainerHelper.saveAllItems(tag, slots, registries);
        if (!locked.isEmpty()) tag.put("Locked", locked.save(registries));
        tag.putDouble("Progress", progress);
        tag.putInt("Produced", produced);
        if (furnace) {
            tag.putString("Fuel", burner.activeFuel().name());
            tag.putDouble("Remaining", burner.remainingFuelSeconds());
            tag.putBoolean("Smothered", burner.isSmothered());
            tag.putDouble("CoalSeconds", burner.coalBurnedSeconds());
            tag.putDouble("BioSeconds", burner.briquetteBurnedSeconds());
            tag.putDouble("FirstBio", burner.firstBriquetteBurnTime());
        }
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        slots.clear();
        ContainerHelper.loadAllItems(tag, slots, registries);
        locked = ItemStack.parseOptional(registries, tag.getCompound("Locked"));
        progress = locked.isEmpty() ? 0 : Math.clamp(tag.getDouble("Progress"), 0, 1);
        produced = tag.getInt("Produced");
        if (furnace) {
            FuelType fuel = switch (tag.getString("Fuel")) {
                case "COAL" -> FuelType.COAL;
                case "BRIQUETTE" -> FuelType.BRIQUETTE;
                default -> FuelType.NONE;
            };
            burner = BurnerState.fromSnapshot(P, new BurnerState.Snapshot(0, 0, fuel,
                    fuel == FuelType.NONE ? 0 : tag.getDouble("Remaining"), tag.getBoolean("Smothered"),
                    tag.getDouble("CoalSeconds"), tag.getDouble("BioSeconds"), 0, 0,
                    tag.contains("FirstBio") ? tag.getDouble("FirstBio") : Double.NaN));
        }
    }
}
