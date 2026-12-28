package com.example.breachable;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * Server -> Client snapshot for the Weapon & TaCZ Attachment Customization Screen.
 * Carries primary/secondary weapon choices with real ItemStacks and every compatible TaCZ attachment per slot.
 */
public record WeaponModSyncPayload(
        boolean openScreen,
        String kitName,
        int selectedPrimaryIndex,
        int selectedSecondaryIndex,
        int selectedGadgetIndex,
        List<WeaponEntry> primaryWeapons,
        List<WeaponEntry> secondaryWeapons,
        List<GadgetOption> secondaryGadgets
) implements CustomPacketPayload {

    public record GadgetOption(String displayName, ItemStack iconStack) {}

    public record AttachmentOption(String id, String displayName, ItemStack iconStack) {}

    public record SlotGroup(
            String slotType,
            boolean supported,
            String equippedId,
            List<AttachmentOption> options
    ) {}

    public record WeaponEntry(
            String gunId,
            String displayName,
            ItemStack previewStack,
            List<SlotGroup> slots
    ) {}

    public static final CustomPacketPayload.Type<WeaponModSyncPayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "weapon_mod_sync"));

    public static final StreamCodec<RegistryFriendlyByteBuf, WeaponModSyncPayload> STREAM_CODEC =
            StreamCodec.of(WeaponModSyncPayload::write, WeaponModSyncPayload::read);

    private static void writeWeaponList(RegistryFriendlyByteBuf buf, List<WeaponEntry> list) {
        buf.writeVarInt(list.size());
        for (WeaponEntry w : list) {
            buf.writeUtf(w.gunId, 96);
            buf.writeUtf(w.displayName, 64);
            ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, w.previewStack);
            buf.writeVarInt(w.slots.size());
            for (SlotGroup sg : w.slots) {
                buf.writeUtf(sg.slotType, 24);
                buf.writeBoolean(sg.supported);
                buf.writeUtf(sg.equippedId, 96);
                buf.writeVarInt(sg.options.size());
                for (AttachmentOption opt : sg.options) {
                    buf.writeUtf(opt.id, 96);
                    buf.writeUtf(opt.displayName, 64);
                    ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, opt.iconStack);
                }
            }
        }
    }

    private static List<WeaponEntry> readWeaponList(RegistryFriendlyByteBuf buf) {
        int n = Math.min(buf.readVarInt(), 16);
        List<WeaponEntry> out = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            String gunId = buf.readUtf(96);
            String wName = buf.readUtf(64);
            ItemStack preview = ItemStack.OPTIONAL_STREAM_CODEC.decode(buf);
            int sn = Math.min(buf.readVarInt(), 12);
            List<SlotGroup> slots = new ArrayList<>(sn);
            for (int s = 0; s < sn; s++) {
                String slotType = buf.readUtf(24);
                boolean supported = buf.readBoolean();
                String eqId = buf.readUtf(96);
                int on = Math.min(buf.readVarInt(), 128);
                List<AttachmentOption> opts = new ArrayList<>(on);
                for (int o = 0; o < on; o++) {
                    String id = buf.readUtf(96);
                    String dn = buf.readUtf(64);
                    ItemStack icon = ItemStack.OPTIONAL_STREAM_CODEC.decode(buf);
                    opts.add(new AttachmentOption(id, dn, icon));
                }
                slots.add(new SlotGroup(slotType, supported, eqId, opts));
            }
            out.add(new WeaponEntry(gunId, wName, preview, slots));
        }
        return out;
    }

    private static void writeGadgetList(RegistryFriendlyByteBuf buf, List<GadgetOption> list) {
        buf.writeVarInt(list.size());
        for (GadgetOption g : list) {
            buf.writeUtf(g.displayName, 64);
            ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, g.iconStack);
        }
    }

    private static List<GadgetOption> readGadgetList(RegistryFriendlyByteBuf buf) {
        int n = Math.min(buf.readVarInt(), 8);
        List<GadgetOption> out = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            String dn = buf.readUtf(64);
            ItemStack icon = ItemStack.OPTIONAL_STREAM_CODEC.decode(buf);
            out.add(new GadgetOption(dn, icon));
        }
        return out;
    }

    private static void write(RegistryFriendlyByteBuf buf, WeaponModSyncPayload p) {
        buf.writeBoolean(p.openScreen);
        buf.writeUtf(p.kitName, 48);
        buf.writeVarInt(p.selectedPrimaryIndex);
        buf.writeVarInt(p.selectedSecondaryIndex);
        buf.writeVarInt(p.selectedGadgetIndex);
        writeWeaponList(buf, p.primaryWeapons);
        writeWeaponList(buf, p.secondaryWeapons);
        writeGadgetList(buf, p.secondaryGadgets);
    }

    private static WeaponModSyncPayload read(RegistryFriendlyByteBuf buf) {
        return new WeaponModSyncPayload(
                buf.readBoolean(),
                buf.readUtf(48),
                buf.readVarInt(),
                buf.readVarInt(),
                buf.readVarInt(),
                readWeaponList(buf),
                readWeaponList(buf),
                readGadgetList(buf)
        );
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
