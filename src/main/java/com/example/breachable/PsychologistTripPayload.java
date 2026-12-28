package com.example.breachable;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.util.UUID;

/**
 * Server -> Victim Client packet stealthily starting a NeuraLink hallucination trip.
 * Carries the Psychologist's skin UUID, armor, and exact main weapon ItemStack (for the peripheral phantom).
 * Deliberately displays ZERO HUD/chat alerts so the target does not know they are hallucinating.
 */
public record PsychologistTripPayload(
        UUID mirageOwnerUuid,
        int durationTicks,
        boolean teamWide,
        ItemStack mainWeapon,
        ItemStack headArmor,
        ItemStack chestArmor,
        ItemStack legsArmor,
        ItemStack feetArmor
) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<PsychologistTripPayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "psychologist_trip"));

    public static final StreamCodec<RegistryFriendlyByteBuf, PsychologistTripPayload> STREAM_CODEC =
            StreamCodec.of(PsychologistTripPayload::write, PsychologistTripPayload::read);

    private static void write(RegistryFriendlyByteBuf buf, PsychologistTripPayload p) {
        buf.writeUUID(p.mirageOwnerUuid);
        buf.writeVarInt(p.durationTicks);
        buf.writeBoolean(p.teamWide);
        ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, p.mainWeapon);
        ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, p.headArmor);
        ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, p.chestArmor);
        ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, p.legsArmor);
        ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, p.feetArmor);
    }

    private static PsychologistTripPayload read(RegistryFriendlyByteBuf buf) {
        UUID owner = buf.readUUID();
        int dur = buf.readVarInt();
        boolean teamWide = buf.readBoolean();
        ItemStack weapon = ItemStack.OPTIONAL_STREAM_CODEC.decode(buf);
        ItemStack head = ItemStack.OPTIONAL_STREAM_CODEC.decode(buf);
        ItemStack chest = ItemStack.OPTIONAL_STREAM_CODEC.decode(buf);
        ItemStack legs = ItemStack.OPTIONAL_STREAM_CODEC.decode(buf);
        ItemStack feet = ItemStack.OPTIONAL_STREAM_CODEC.decode(buf);
        return new PsychologistTripPayload(owner, dur, teamWide, weapon, head, chest, legs, feet);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
