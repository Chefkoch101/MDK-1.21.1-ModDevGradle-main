package com.example.breachable;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * Server -> Client packet enabling/disabling the R6-style Tactical Inventory HUD
 * and transmitting the operator's dynamically-sized list of virtual tactical hotbar slots (no 9-slot limit!).
 */
public record TacticalInvSyncPayload(
        boolean active,
        String teamSide,
        int selectedVirtualIndex,
        List<SlotEntry> slots
) implements CustomPacketPayload {

    public record SlotEntry(
            int backingInvSlot,
            String tag,
            int accentColor,
            boolean dynamic,
            ItemStack overflowStack
    ) {}

    public static final CustomPacketPayload.Type<TacticalInvSyncPayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "tactical_inv_sync"));

    public static final StreamCodec<RegistryFriendlyByteBuf, TacticalInvSyncPayload> STREAM_CODEC =
            StreamCodec.of(TacticalInvSyncPayload::write, TacticalInvSyncPayload::read);

    public static TacticalInvSyncPayload inactive() {
        return new TacticalInvSyncPayload(false, "", 0, List.of());
    }

    private static void write(RegistryFriendlyByteBuf buf, TacticalInvSyncPayload p) {
        buf.writeBoolean(p.active);
        buf.writeUtf(p.teamSide != null ? p.teamSide : "", 16);
        buf.writeVarInt(p.selectedVirtualIndex);
        buf.writeVarInt(p.slots.size());
        for (SlotEntry se : p.slots) {
            buf.writeVarInt(se.backingInvSlot);
            buf.writeUtf(se.tag != null ? se.tag : "", 12);
            buf.writeInt(se.accentColor);
            buf.writeBoolean(se.dynamic);
            // Only serialize full ItemStack when stored in server overflow stash beyond 36 Vanilla slots
            ItemStack toSend = se.backingInvSlot < 0 ? se.overflowStack : ItemStack.EMPTY;
            ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, toSend);
        }
    }

    private static TacticalInvSyncPayload read(RegistryFriendlyByteBuf buf) {
        boolean active = buf.readBoolean();
        String side = buf.readUtf(16);
        int selIdx = buf.readVarInt();
        int count = Math.min(buf.readVarInt(), 256);
        List<SlotEntry> list = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            int backing = buf.readVarInt();
            String tag = buf.readUtf(12);
            int accent = buf.readInt();
            boolean dyn = buf.readBoolean();
            ItemStack overflow = ItemStack.OPTIONAL_STREAM_CODEC.decode(buf);
            list.add(new SlotEntry(backing, tag, accent, dyn, overflow));
        }
        return new TacticalInvSyncPayload(active, side, selIdx, list);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
