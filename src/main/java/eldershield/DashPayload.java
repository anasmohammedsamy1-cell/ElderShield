package eldershield;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

public record DashPayload() implements CustomPacketPayload {
    public static final Type<DashPayload> TYPE = new Type<>(ElderShield.id("dash"));
    public static final StreamCodec<RegistryFriendlyByteBuf, DashPayload> CODEC = StreamCodec.unit(new DashPayload());

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
