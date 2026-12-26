package eldershield;

import java.util.*;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.loot.v3.LootTableEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.loot.LootPool;
import net.minecraft.world.level.storage.loot.entries.LootItem;
import net.minecraft.world.phys.Vec3;

public class ElderShield implements ModInitializer {
    // Balance values
    static final float DASH_DAMAGE = 8f;
    static final double DASH_KNOCKBACK = 1.4, BLOCK_KNOCKBACK = 1.0;
    static final int DASH_TICKS = 8, DASH_COOLDOWN = 25;

    static Identifier id(String path) { return Identifier.fromNamespaceAndPath("eldershield", path); }

    static final ResourceKey<Item> KEY = ResourceKey.create(Registries.ITEM, id("elder_shield"));
    public static final Item SHIELD = Registry.register(BuiltInRegistries.ITEM, KEY, new ShieldOfElder(
            new Item.Properties()
                    .durability(672) // vanilla shield 336 x 2
                    .enchantable(14)
                    .repairable(TagKey.create(Registries.ITEM, id("repairs_elder_shield")))
                    // stops at 1 durability instead of breaking, like the elytra
                    .customDamage((stack, amount, entity, slot, onBreak) ->
                            Math.max(0, Math.min(amount, stack.getMaxDamage() - 1 - stack.getDamageValue())))
                    .setId(KEY)));

    public static boolean works(ItemStack s) {
        return s.is(SHIELD) && s.getDamageValue() < s.getMaxDamage() - 1;
    }

    public static boolean holding(Player p) {
        return works(p.getMainHandItem()) || works(p.getOffhandItem());
    }

    private static final class Dash {
        int ticks = DASH_TICKS, cooldown = DASH_COOLDOWN;
        final Set<UUID> hit = new HashSet<>();
    }
    private static final Map<UUID, Dash> DASHES = new HashMap<>();

    @Override
    public void onInitialize() {
        CreativeModeTabEvents.modifyOutputEvent(CreativeModeTabs.COMBAT).register(e -> e.accept(SHIELD));

        // Only the Elder Guardian drops it
        Identifier elder = Identifier.withDefaultNamespace("entities/elder_guardian");
        LootTableEvents.MODIFY.register((key, table, source, registries) -> {
            if (key.identifier().equals(elder)) {
                table.withPool(LootPool.lootPool().add(LootItem.lootTableItem(SHIELD)));
            }
        });

        PayloadTypeRegistry.serverboundPlay().register(DashPayload.TYPE, DashPayload.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(DashPayload.TYPE, (payload, context) -> {
            ServerPlayer p = context.player();
            if (holding(p) && DASHES.putIfAbsent(p.getUUID(), new Dash()) == null) p.resetFallDistance();
        });

        ServerTickEvents.END_SERVER_TICK.register(server -> {
            for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                boolean has = holding(p);
                bonus(p, Attributes.OXYGEN_BONUS, "breath", 1.0, has); // about 2x air time
                bonus(p, Attributes.ARMOR, "armor", 2.0, has);        // Terraria: +2 defense
                Dash d = DASHES.get(p.getUUID());
                if (d == null) continue;
                if (d.ticks-- > 0 && has) { p.resetFallDistance(); ram(p, d); }
                if (--d.cooldown <= 0) DASHES.remove(p.getUUID());
            }
        });

        ServerLivingEntityEvents.ALLOW_DAMAGE.register(ElderShield::allowDamage);
    }

    private static void bonus(ServerPlayer p, Holder<Attribute> attribute, String name, double value, boolean on) {
        AttributeInstance inst = p.getAttribute(attribute);
        if (inst == null) return;
        if (on) inst.addOrUpdateTransientModifier(
                new AttributeModifier(id(name), value, AttributeModifier.Operation.ADD_VALUE));
        else inst.removeModifier(id(name));
    }

    private static void ram(ServerPlayer p, Dash d) {
        ServerLevel level = (ServerLevel) p.level();
        Vec3 look = p.getLookAngle();
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, p.getBoundingBox().inflate(1.5),
                t -> t != p && t.isAlive() && (t instanceof Enemy || (t instanceof Mob m && m.getTarget() == p)))) {
            if (e.position().subtract(p.position()).dot(look) < 0 || !d.hit.add(e.getUUID())) continue;
            e.hurtServer(level, level.damageSources().playerAttack(p), DASH_DAMAGE);
            e.push(look.x * DASH_KNOCKBACK, 0.4, look.z * DASH_KNOCKBACK);
            hurtShield(p, p.getMainHandItem(), p.getOffhandItem(), 1);
        }
    }

    private static void hurtShield(Player p, ItemStack main, ItemStack off, int amount) {
        if (works(main)) main.hurtAndBreak(amount, p, EquipmentSlot.MAINHAND);
        else if (works(off)) off.hurtAndBreak(amount, p, EquipmentSlot.OFFHAND);
    }

    private static boolean allowDamage(LivingEntity entity, DamageSource source, float amount) {
        if (!(entity instanceof ServerPlayer p)) return true;
        Dash d = DASHES.get(p.getUUID());
        if (d != null && d.ticks > 0 && source.is(DamageTypeTags.IS_FALL)) return false; // "MLG" dash
        if (!(source.getEntity() instanceof LivingEntity attacker) || attacker == p) return true;

        if (d != null && d.ticks > 0) return false; // brief immunity while dashing

        if (!p.isUsingItem() || !works(p.getUseItem())) return true;
        if (source.is(DamageTypeTags.BYPASSES_SHIELD) || source.is(DamageTypes.THORNS)) return true;
        Vec3 from = source.getSourcePosition();
        if (from == null) return true;
        Vec3 dir = from.subtract(p.position()).multiply(1, 0, 1).normalize();
        if (dir.dot(Vec3.directionFromRotation(0, p.getYRot())) <= 0) return true; // hit from behind

        ServerLevel level = (ServerLevel) p.level();
        attacker.hurtServer(level, level.damageSources().thorns(p), amount);
        attacker.push(dir.x * BLOCK_KNOCKBACK, 0.3, dir.z * BLOCK_KNOCKBACK);
        p.getUseItem().hurtAndBreak(Math.max(1, (int) amount), p,
                p.getUsedItemHand() == InteractionHand.MAIN_HAND ? EquipmentSlot.MAINHAND : EquipmentSlot.OFFHAND);
        return false;
    }
}
