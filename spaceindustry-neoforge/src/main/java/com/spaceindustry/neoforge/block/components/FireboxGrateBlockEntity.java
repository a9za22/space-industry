package com.spaceindustry.neoforge.block.components;

import com.spaceindustry.core.config.SimParams;
import com.spaceindustry.core.sim.BurnerState;
import com.spaceindustry.core.spatial.RoomStatus;
import com.spaceindustry.core.steam.FireboxGrateState;
import com.spaceindustry.neoforge.registry.ModBlockEntities;
import com.spaceindustry.neoforge.registry.ModItems;
import com.spaceindustry.neoforge.state.RoomWorldManager;
import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.wrapper.InvWrapper;

import java.util.ArrayList;
import java.util.List;

/**
 * Owns the firebox fuel slot and residual burn through {@link FireboxGrateState}.
 * Exposes a two-slot {@link Container}/item capability (slot 0 coal, slot 1
 * briquette) so hoppers/chutes can feed it from top or side.
 */
public class FireboxGrateBlockEntity extends BlockEntity
        implements IHaveGoggleInformation, ComponentLifecycle.Teardownable, Container {
    public static final int SLOT_COAL = 0;
    public static final int SLOT_BRIQUETTE = 1;
    public static final int SLOT_COUNT = 2;

    private FireboxGrateState fireboxState = new FireboxGrateState(SimParams.defaults());
    private double simTime;
    private boolean tornDown;
    private FireboxGrateState.RemovedFuel pendingDrops;
    private boolean coalSlotCharcoal;
    private final IItemHandler itemHandler = new InvWrapper(this);
    private int clientSyncCooldown;
    private int lastSyncedDiscreteSignature = Integer.MIN_VALUE;
    private int lastSyncedFullSignature = Integer.MIN_VALUE;

    public FireboxGrateBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.FIREBOX_GRATE.get(), pos, state);
    }

    public FireboxGrateState fireboxState() {
        return fireboxState;
    }

    public IItemHandler getItemHandler(Direction side) {
        return itemHandler;
    }

    public void serverTick() {
        if (tornDown || level == null || level.isClientSide) {
            return;
        }
        RoomWorldManager.RuntimeRoom room = ComponentLifecycle.findRoom(level, worldPosition);
        double roomTempC = (room != null) ? room.lastTempC : SimParams.defaults().ambientTempC();
        boolean breached = room == null || room.status != RoomStatus.CLOSED;
        boolean frozen = room != null && (room.frozen || room.status == RoomStatus.PENDING_UNLOADED);
        double dt = 0.05;
        BurnerState.BurnStep step = fireboxState.tick(dt, roomTempC, breached, frozen, simTime);
        simTime += dt;
        if (fireboxState.coalSlotCount() <= 0) {
            coalSlotCharcoal = false;
        }
        if (step.heatEmitted() > 0.0 && room != null && room.status == RoomStatus.CLOSED && !frozen
                && level instanceof net.minecraft.server.level.ServerLevel server) {
            RoomWorldManager.get(server).injectFuelHeat(worldPosition, step.heatEmitted());
            roomTempC = room.lastTempC;
        }
        BlackbodyGlow.updateIfChanged(level, worldPosition, roomTempC);
        if (level instanceof net.minecraft.server.level.ServerLevel server) {
            syncClientIfNeeded(server);
        }
    }

    private void syncClientIfNeeded(net.minecraft.server.level.ServerLevel server) {
        int coal = fireboxState.coalSlotCount();
        int briquette = fireboxState.briquetteSlotCount();
        int discreteSignature = (((fireboxState.activeFuel().ordinal() * 31)
                + coal) * 31 + briquette) * 2 + (fireboxState.isSmothered() ? 1 : 0);
        discreteSignature = discreteSignature * 2 + (coalSlotCharcoal ? 1 : 0);
        int remainingSeconds = (int) Math.ceil(Math.max(0.0, fireboxState.remainingFuelSeconds()));
        int fullSignature = discreteSignature * 31 + remainingSeconds;
        boolean discreteChanged = discreteSignature != lastSyncedDiscreteSignature;
        if (clientSyncCooldown > 0) {
            clientSyncCooldown--;
        }
        if ((discreteChanged || fullSignature != lastSyncedFullSignature)
                && (discreteChanged || clientSyncCooldown <= 0)) {
            lastSyncedDiscreteSignature = discreteSignature;
            lastSyncedFullSignature = fullSignature;
            clientSyncCooldown = 10;
            server.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(),
                    net.minecraft.world.level.block.Block.UPDATE_CLIENTS);
        }
    }

    @Override
    public void teardownOnce() {
        if (tornDown) {
            return;
        }
        tornDown = true;
        pendingDrops = fireboxState.onRemoved();
    }

    @Override
    public List<ItemStack> teardownDrops() {
        if (pendingDrops == null) {
            return List.of();
        }
        FireboxGrateState.RemovedFuel removed = pendingDrops;
        pendingDrops = null;
        List<ItemStack> drops = new ArrayList<>(2);
        if (removed.coal() > 0) {
            drops.add(new ItemStack(coalSlotCharcoal ? Items.CHARCOAL : Items.COAL, removed.coal()));
        }
        if (removed.briquette() > 0) {
            drops.add(new ItemStack(ModItems.BIOMASS_BRIQUETTE.get(), removed.briquette()));
        }
        return drops;
    }

    @Override
    public boolean addToGoggleTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
        if (level != null && level.isClientSide) {
            return addSyncedGoggleTooltip(tooltip, isPlayerSneaking);
        }
        return appendFireboxLines(tooltip);
    }

    /**
     * Client-side (or GameTest-invoked) goggle rendering from the BE-local
     * state synced through {@link #getUpdateTag} / {@link #getUpdatePacket}.
     */
    public boolean addSyncedGoggleTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
        return appendFireboxLines(tooltip);
    }

    private boolean appendFireboxLines(List<Component> tooltip) {
        tooltip.add(Component.literal("砌筑火膛栅 · 燃料 " + fireboxState.activeFuel()
                + " · 余燃 " + String.format("%.1f", fireboxState.remainingFuelSeconds()) + " s"));
        tooltip.add(Component.literal("料槽 煤 " + fireboxState.coalSlotCount()
                + " · 压块 " + fireboxState.briquetteSlotCount()
                + (fireboxState.isSmothered() ? " · 闷火(>=150°C)" : "")));
        double tempC = ComponentLifecycle.roomTempC(level, worldPosition);
        tooltip.add(Component.literal(String.format("所在房间 %.2f°C%s",
                tempC, tempC >= 150.0 ? " · 热应激!" : "")));
        return true;
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveWithoutMetadata(registries);
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    // ------------------------------------------------------------------
    // Container / item capability (top/side hopper & chute input)
    // ------------------------------------------------------------------

    @Override
    public int getContainerSize() {
        return SLOT_COUNT;
    }

    @Override
    public boolean isEmpty() {
        return fireboxState.coalSlotCount() == 0 && fireboxState.briquetteSlotCount() == 0;
    }

    @Override
    public ItemStack getItem(int slot) {
        if (slot == SLOT_COAL) {
            int count = fireboxState.coalSlotCount();
            if (count <= 0) {
                return ItemStack.EMPTY;
            }
            return new ItemStack(coalSlotCharcoal ? Items.CHARCOAL : Items.COAL, count);
        }
        if (slot == SLOT_BRIQUETTE) {
            int count = fireboxState.briquetteSlotCount();
            return count > 0 ? new ItemStack(ModItems.BIOMASS_BRIQUETTE.get(), count) : ItemStack.EMPTY;
        }
        return ItemStack.EMPTY;
    }

    @Override
    public ItemStack removeItem(int slot, int amount) {
        ItemStack present = getItem(slot);
        if (present.isEmpty() || amount <= 0) {
            return ItemStack.EMPTY;
        }
        int take = Math.min(amount, present.getCount());
        int extracted = slot == SLOT_COAL
                ? fireboxState.extractCoal(take)
                : fireboxState.extractBriquette(take);
        if (extracted <= 0) {
            return ItemStack.EMPTY;
        }
        if (slot == SLOT_COAL && fireboxState.coalSlotCount() <= 0) {
            coalSlotCharcoal = false;
        }
        ItemStack result = present.copy();
        result.setCount(extracted);
        setChanged();
        return result;
    }

    @Override
    public ItemStack removeItemNoUpdate(int slot) {
        ItemStack present = getItem(slot);
        if (present.isEmpty()) {
            return ItemStack.EMPTY;
        }
        return removeItem(slot, present.getCount());
    }

    @Override
    public void setItem(int slot, ItemStack stack) {
        if (tornDown || level == null || level.isClientSide) {
            return;
        }
        if (slot == SLOT_COAL) {
            boolean incoming = stack != null && !stack.isEmpty();
            if (fireboxState.burner().coalBuffer() > 0 && incoming
                    && !(coalSlotCharcoal ? stack.is(Items.CHARCOAL) : stack.is(Items.COAL))) {
                // Never relabel or convert buffered fuel: reject a mismatched
                // incoming fuel type (or invalid item) while the slot is occupied.
                return;
            }
        }
        int current = slot == SLOT_COAL
                ? fireboxState.coalSlotCount()
                : slot == SLOT_BRIQUETTE ? fireboxState.briquetteSlotCount() : 0;
        int desired = (stack == null || stack.isEmpty() || !canPlaceItem(slot, stack))
                ? 0
                : Math.min(stack.getCount(), getMaxStackSize());
        if (slot == SLOT_COAL && desired > 0) {
            coalSlotCharcoal = stack.is(Items.CHARCOAL);
        }
        int delta = desired - current;
        if (delta > 0) {
            if (slot == SLOT_COAL) {
                fireboxState.loadCoal(delta);
            } else if (slot == SLOT_BRIQUETTE) {
                fireboxState.loadBriquette(delta);
            }
        } else if (delta < 0) {
            if (slot == SLOT_COAL) {
                fireboxState.extractCoal(-delta);
            } else if (slot == SLOT_BRIQUETTE) {
                fireboxState.extractBriquette(-delta);
            }
        }
        if (slot == SLOT_COAL && fireboxState.coalSlotCount() <= 0) {
            coalSlotCharcoal = false;
        }
        setChanged();
    }

    @Override
    public boolean canPlaceItem(int slot, ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        if (slot == SLOT_COAL) {
            if (fireboxState.burner().coalBuffer() > 0) {
                return coalSlotCharcoal ? stack.is(Items.CHARCOAL) : stack.is(Items.COAL);
            }
            return stack.is(Items.COAL) || stack.is(Items.CHARCOAL);
        }
        if (slot == SLOT_BRIQUETTE) {
            return stack.is(ModItems.BIOMASS_BRIQUETTE.get());
        }
        return false;
    }

    @Override
    public void clearContent() {
        fireboxState.extractCoal(fireboxState.coalSlotCount());
        fireboxState.extractBriquette(fireboxState.briquetteSlotCount());
        coalSlotCharcoal = false;
    }

    @Override
    public boolean stillValid(Player player) {
        return Container.stillValidBlockEntity(this, player);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        BurnerState.Snapshot snap = fireboxState.burner().snapshot();
        tag.putInt("Coal", snap.coalBuffer());
        tag.putInt("Briquette", snap.briquetteBuffer());
        tag.putString("Fuel", snap.activeFuel().name());
        tag.putDouble("Remaining", snap.remainingFuelSeconds());
        tag.putBoolean("Smothered", snap.smothered());
        tag.putDouble("CoalBurned", snap.coalBurnedSeconds());
        tag.putDouble("BriquetteBurned", snap.briquetteBurnedSeconds());
        tag.putDouble("Flameout", snap.flameoutSeconds());
        tag.putDouble("SmotherSeconds", snap.smotherSeconds());
        tag.putDouble("FirstBriquette", snap.firstBriquetteBurnTime());
        tag.putBoolean("CoalCharcoal", coalSlotCharcoal);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        FireboxGrateState loaded = new FireboxGrateState(BurnerState.fromSnapshot(
                SimParams.defaults(),
                new BurnerState.Snapshot(
                        tag.getInt("Coal"),
                        tag.getInt("Briquette"),
                        com.spaceindustry.core.sim.FuelType.valueOf(safeFuel(tag.getString("Fuel"))),
                        tag.getDouble("Remaining"),
                        tag.getBoolean("Smothered"),
                        tag.getDouble("CoalBurned"),
                        tag.getDouble("BriquetteBurned"),
                        tag.getDouble("Flameout"),
                        tag.getDouble("SmotherSeconds"),
                        tag.contains("FirstBriquette") ? tag.getDouble("FirstBriquette") : Double.NaN)));
        fireboxState = loaded;
        coalSlotCharcoal = tag.getBoolean("CoalCharcoal");
        if (fireboxState.coalSlotCount() <= 0) {
            coalSlotCharcoal = false;
        }
    }

    private static String safeFuel(String raw) {
        try {
            com.spaceindustry.core.sim.FuelType.valueOf(raw);
            return raw;
        } catch (RuntimeException e) {
            return com.spaceindustry.core.sim.FuelType.NONE.name();
        }
    }
}
