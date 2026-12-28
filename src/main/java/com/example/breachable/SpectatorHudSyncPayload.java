package com.example.breachable;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * Server -> Spectator Client live telemetry packet:
 * syncs the spectated player's/bot's 9-slot hotbar, offhand, active slot, HP, kit, weapon name & ammo.
 */
public record SpectatorHudSyncPayload(
        boolean active,
        String targetName,
        String kitName,
        String teamSide,
        int allyIndex,
        int allyTotal,
        float hp,
        float maxHp,
        int selectedSlot,
        List<ItemStack> hotbar,
        ItemStack offhand,
        boolean hasGun,
        String weaponName,
        int loadedAmmo,
        int maxMag,
        int reserveAmmo
) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<SpectatorHudSyncPayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "spectator_hud_sync"));

    public static final StreamCodec<RegistryFriendlyByteBuf, SpectatorHudSyncPayload> STREAM_CODEC =
            StreamCodec.of(SpectatorHudSyncPayload::write, SpectatorHudSyncPayload::read);

    public static SpectatorHudSyncPayload inactive() {
        return new SpectatorHudSyncPayload(false, "", "", "", 0, 0, 0, 20, 0, List.of(), ItemStack.EMPTY, false, "", 0, 0, 0);
    }

    private static void write(RegistryFriendlyByteBuf buf, SpectatorHudSyncPayload p) {
        buf.writeBoolean(p.active);
        if (!p.active) return;
        buf.writeUtf(p.targetName, 48);
        buf.writeUtf(p.kitName, 48);
        buf.writeUtf(p.teamSide, 12);
        buf.writeVarInt(p.allyIndex);
        buf.writeVarInt(p.allyTotal);
        buf.writeFloat(p.hp);
        buf.writeFloat(p.maxHp);
        buf.writeVarInt(p.selectedSlot);
        int count = Math.min(9, p.hotbar.size());
        buf.writeVarInt(count);
        for (int i = 0; i < count; i++) {
            ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, p.hotbar.get(i));
        }
        ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, p.offhand);
        buf.writeBoolean(p.hasGun);
        buf.writeUtf(p.weaponName, 48);
        buf.writeVarInt(p.loadedAmmo);
        buf.writeVarInt(p.maxMag);
        buf.writeVarInt(p.reserveAmmo);
    }

    private static SpectatorHudSyncPayload read(RegistryFriendlyByteBuf buf) {
        boolean active = buf.readBoolean();
        if (!active) return inactive();
        String targetName = buf.readUtf(48);
        String kitName = buf.readUtf(48);
        String teamSide = buf.readUtf(12);
        int allyIndex = buf.readVarInt();
        int allyTotal = buf.readVarInt();
        float hp = buf.readFloat();
        float maxHp = buf.readFloat();
        int selectedSlot = buf.readVarInt();
        int count = Math.min(9, buf.readVarInt());
        List<ItemStack> hotbar = new ArrayList<>(9);
        for (int i = 0; i < count; i++) {
            hotbar.add(ItemStack.OPTIONAL_STREAM_CODEC.decode(buf));
        }
        while (hotbar.size() < 9) hotbar.add(ItemStack.EMPTY);
        ItemStack offhand = ItemStack.OPTIONAL_STREAM_CODEC.decode(buf);
        boolean hasGun = buf.readBoolean();
        String weaponName = buf.readUtf(48);
        int loadedAmmo = buf.readVarInt();
        int maxMag = buf.readVarInt();
        int reserveAmmo = buf.readVarInt();
        return new SpectatorHudSyncPayload(
                true, targetName, kitName, teamSide, allyIndex, allyTotal,
                hp, maxHp, selectedSlot, hotbar, offhand,
                hasGun, weaponName, loadedAmmo, maxMag, reserveAmmo
        );
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
