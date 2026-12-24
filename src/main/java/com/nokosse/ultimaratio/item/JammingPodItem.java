package com.nokosse.ultimaratio.item;

import com.atsuishio.superbwarfare.client.tooltip.component.CellImageComponent;
import com.nokosse.ultimaratio.client.JammingPodItemClient;
import com.nokosse.ultimaratio.init.ModBlocks;
import net.minecraft.ChatFormatting;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.inventory.tooltip.TooltipComponent;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.minecraftforge.client.extensions.common.IClientItemExtensions;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.capabilities.ICapabilityProvider;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.energy.IEnergyStorage;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * EW jamming pod: a battery that goes into a jet's inventory and hangs on its pylon (RafaleEntity). Held like the GO12.
 * Chargers can only fill it: SBW vehicles empty any battery in their inventory, which must not happen to the pod.
 */
public class JammingPodItem extends Item {
    public static final int CAPACITY = 1_200_000;
    /** A full pod jams for 2 min. */
    private static final int DRAIN = CAPACITY / 2400;
    private static final String ENERGY = "Energy";

    public JammingPodItem() {
        super(new Item.Properties().stacksTo(1));
    }

    public static int energy(ItemStack stack) {
        CompoundTag tag = stack.getTag();
        return tag == null ? 0 : Mth.clamp(tag.getInt(ENERGY), 0, CAPACITY);
    }

    /** One tick of jamming. */
    public static void drain(ItemStack stack) {
        stack.getOrCreateTag().putInt(ENERGY, Math.max(0, energy(stack) - DRAIN));
    }

    public static ItemStack charged() {
        ItemStack stack = new ItemStack(ModBlocks.EW_JAMMING_POD.get());
        stack.getOrCreateTag().putInt(ENERGY, CAPACITY);
        return stack;
    }

    @Override
    public ICapabilityProvider initCapabilities(ItemStack stack, @Nullable CompoundTag nbt) {
        IEnergyStorage storage = new IEnergyStorage() {
            @Override
            public int receiveEnergy(int max, boolean simulate) {
                int taken = Math.min(Math.max(max, 0), CAPACITY - energy(stack));
                if (!simulate && taken > 0) {
                    stack.getOrCreateTag().putInt(ENERGY, energy(stack) + taken);
                }
                return taken;
            }

            @Override
            public int extractEnergy(int max, boolean simulate) {
                return 0;
            }

            @Override
            public int getEnergyStored() {
                return energy(stack);
            }

            @Override
            public int getMaxEnergyStored() {
                return CAPACITY;
            }

            @Override
            public boolean canExtract() {
                return false;
            }

            @Override
            public boolean canReceive() {
                return true;
            }
        };
        LazyOptional<IEnergyStorage> lazy = LazyOptional.of(() -> storage);
        return new ICapabilityProvider() {
            @Override
            public <T> @NotNull LazyOptional<T> getCapability(@NotNull Capability<T> capability, @Nullable Direction side) {
                return ForgeCapabilities.ENERGY.orEmpty(capability, lazy);
            }
        };
    }

    @Override
    public boolean isBarVisible(ItemStack stack) {
        return true;
    }

    @Override
    public int getBarWidth(ItemStack stack) {
        return Math.round(13F * energy(stack) / CAPACITY);
    }

    @Override
    public int getBarColor(ItemStack stack) {
        return 0x33CCFF;
    }

    /** SBW's battery gauge (bar and FE count) under the item's name. */
    @Override
    public Optional<TooltipComponent> getTooltipImage(ItemStack stack) {
        return Optional.of(new CellImageComponent(stack));
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("des.ultimaratio.ew_jamming_pod.1").withStyle(ChatFormatting.GRAY));
    }

    @Override
    public void initializeClient(Consumer<IClientItemExtensions> consumer) {
        consumer.accept(new IClientItemExtensions() {
            @Override
            public BlockEntityWithoutLevelRenderer getCustomRenderer() {
                return JammingPodItemClient.renderer();
            }
        });
    }
}
