package eldershield;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.world.phys.Vec3;

public class ElderShieldClient implements ClientModInitializer {
    private boolean wasDown;
    private int tapWindow, cooldown, dashTicks;
    private Vec3 dir = Vec3.ZERO;

    @Override
    public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            var p = client.player;
            if (p == null) return;
            boolean down = client.options.keySprint.isDown();
            boolean pressed = down && !wasDown;
            wasDown = down;
            if (cooldown > 0) cooldown--;
            boolean has = ElderShield.holding(p);

            if (pressed && has) {
                if (tapWindow > 0 && cooldown == 0) {
                    ClientPlayNetworking.send(new DashPayload());
                    dir = Vec3.directionFromRotation(0, p.getYRot());
                    dashTicks = ElderShield.DASH_TICKS;
                    cooldown = ElderShield.DASH_COOLDOWN;
                    tapWindow = 0;
                } else tapWindow = 7;
            } else if (tapWindow > 0) tapWindow--;

            if (dashTicks > 0) {
                dashTicks--;
                p.setDeltaMovement(dir.x * 1.1, p.getDeltaMovement().y, dir.z * 1.1);
                // bounce back off the first enemy, like Terraria
                if (!p.level().getEntitiesOfClass(net.minecraft.world.entity.monster.Monster.class,
                        p.getBoundingBox().inflate(0.4), e -> e.isAlive()).isEmpty()) {
                    p.setDeltaMovement(-dir.x * 0.6, 0.35, -dir.z * 0.6);
                    dashTicks = 0;
                }
            }

            // double swim speed: one extra helping of water acceleration
            if (has && p.isInWater()) p.moveRelative(0.02f, new Vec3(p.xxa, 0, p.zza));
        });
    }
}
