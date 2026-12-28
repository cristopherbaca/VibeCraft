package dev.createpilot.item;

import dev.createpilot.mod.CreatePilot;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ArmorMaterial;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.item.Tiers;
import net.minecraft.world.item.component.Unbreakable;
import net.minecraft.world.item.crafting.Ingredient;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.NeoForgeMod;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.List;
import java.util.Map;

/** Vibecoded Armor and sword, by Cristopher Baca. The full set makes its wearer immortal; the sword kills anything else in one hit. */
public final class VibecodedGear {
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(CreatePilot.MOD_ID);
    private static final DeferredRegister<ArmorMaterial> MATERIALS = DeferredRegister.create(Registries.ARMOR_MATERIAL, CreatePilot.MOD_ID);
    private static final DeferredRegister<CreativeModeTab> TABS = DeferredRegister.create(Registries.CREATIVE_MODE_TAB, CreatePilot.MOD_ID);

    private static final DeferredHolder<ArmorMaterial, ArmorMaterial> MATERIAL = MATERIALS.register("vibecoded", () -> new ArmorMaterial(
            Map.of(ArmorItem.Type.HELMET, 30, ArmorItem.Type.CHESTPLATE, 30, ArmorItem.Type.LEGGINGS, 30, ArmorItem.Type.BOOTS, 30, ArmorItem.Type.BODY, 30),
            50, SoundEvents.ARMOR_EQUIP_NETHERITE, () -> Ingredient.EMPTY, List.of(new ArmorMaterial.Layer(id("vibecoded"))), 20, 0.25f));

    public static final DeferredItem<ArmorItem> HELMET = armor("vibecoded_helmet", ArmorItem.Type.HELMET);
    public static final DeferredItem<ArmorItem> CHESTPLATE = armor("vibecoded_chestplate", ArmorItem.Type.CHESTPLATE);
    public static final DeferredItem<ArmorItem> LEGGINGS = armor("vibecoded_leggings", ArmorItem.Type.LEGGINGS);
    public static final DeferredItem<ArmorItem> BOOTS = armor("vibecoded_boots", ArmorItem.Type.BOOTS);
    public static final DeferredItem<SwordItem> SWORD = ITEMS.register("vibecoded_sword", () -> new SwordItem(Tiers.NETHERITE, properties().attributes(
            SwordItem.createAttributes(Tiers.NETHERITE, 2048, 16)
                    .withModifierAdded(Attributes.ENTITY_INTERACTION_RANGE, new AttributeModifier(id("sword_reach"), 5, AttributeModifier.Operation.ADD_VALUE), EquipmentSlotGroup.MAINHAND)
                    .withTooltip(false))) {
        @Override public boolean onLeftClickEntity(ItemStack stack, Player player, Entity entity) {
            if (!(entity instanceof LivingEntity target)) return false;
            if (!player.level().isClientSide) smite(player, target);
            return true;
        }

        // Sweeping hits, and mobs holding the sword.
        @Override public boolean hurtEnemy(ItemStack stack, LivingEntity target, LivingEntity attacker) {
            if (attacker instanceof Player p && !target.level().isClientSide) smite(p, target);
            return true;
        }

        @Override public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
            lines.add(rainbow("Infinity").copy().append(Component.literal(" Attack Damage").withStyle(ChatFormatting.DARK_GREEN)));
            lines.add(AUTHOR);
        }
    });

    static {
        TABS.register("vibecoded", () -> CreativeModeTab.builder().title(Component.translatable("itemGroup.createpilot.vibecoded")).icon(() -> SWORD.get().getDefaultInstance())
                .displayItems((p, out) -> List.of(HELMET, CHESTPLATE, LEGGINGS, BOOTS, SWORD).forEach(out::accept)).build());
    }

    private static final Component AUTHOR = Component.literal("by Cristopher Baca").withStyle(ChatFormatting.DARK_GRAY, ChatFormatting.ITALIC);

    private record Bonus(net.minecraft.core.Holder<Attribute> attribute, double amount) {}
    private static final ResourceLocation BONUS_ID = id("full_set");

    private VibecodedGear() {}

    public static void register(IEventBus modBus) {
        // Items from version 0.2.0, when the set had another name.
        for (String part : List.of("helmet", "chestplate", "leggings", "boots", "sword")) ITEMS.addAlias(id("claude_" + part), id("vibecoded_" + part));
        ITEMS.register(modBus);
        MATERIALS.register(modBus);
        TABS.register(modBus);
        NeoForge.EVENT_BUS.addListener((PlayerTickEvent.Post e) -> { if (!e.getEntity().level().isClientSide) tick(e.getEntity()); });
        // Everything, including /kill and the void. Taking one piece off makes you mortal again.
        NeoForge.EVENT_BUS.addListener((LivingIncomingDamageEvent e) -> { if (wearsFullSet(e.getEntity())) e.setCanceled(true); });
        NeoForge.EVENT_BUS.addListener((LivingDeathEvent e) -> {
            if (!wearsFullSet(e.getEntity())) return;
            e.setCanceled(true);
            e.getEntity().setHealth(e.getEntity().getMaxHealth());
        });
    }

    private static DeferredItem<ArmorItem> armor(String name, ArmorItem.Type type) { return ITEMS.register(name, () -> new ArmorItem(MATERIAL, type, properties()) {
        @Override public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
            lines.add(rainbow("Full set: immortal"));
            lines.add(AUTHOR);
        }
    }); }

    private static Item.Properties properties() {
        return new Item.Properties().stacksTo(1).rarity(Rarity.EPIC).fireResistant().component(DataComponents.UNBREAKABLE, new Unbreakable(false));
    }

    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath(CreatePilot.MOD_ID, path); }

    private static Component rainbow(String text) {
        MutableComponent out = Component.empty();
        for (int i = 0; i < text.length(); i++) {
            float hue = Math.floorMod(System.currentTimeMillis() / 10 - i * 12L, 360L) / 360f;
            int color = Mth.hsvToRgb(hue, 0.6f, 1);
            out.append(Component.literal(text.substring(i, i + 1)).withStyle(s -> s.withColor(color)));
        }
        return out;
    }

    /** Infinite damage: no health, armor, shield or creative mode helps. Only the full Vibecoded set does. */
    public static void smite(Player attacker, LivingEntity target) {
        if (wearsFullSet(target)) return;
        var source = attacker.damageSources().playerAttack(attacker);
        target.invulnerableTime = 0;
        target.hurt(source, Float.MAX_VALUE);
        // The dragon handles its own death animation after a lethal hit.
        if (target.isDeadOrDying() || target.isRemoved() || target instanceof EnderDragon) return;
        target.setLastHurtByPlayer(attacker);
        target.setHealth(0);
        target.die(source);
    }

    public static boolean wearsFullSet(LivingEntity e) {
        return e.getItemBySlot(EquipmentSlot.HEAD).is(HELMET) && e.getItemBySlot(EquipmentSlot.CHEST).is(CHESTPLATE)
                && e.getItemBySlot(EquipmentSlot.LEGS).is(LEGGINGS) && e.getItemBySlot(EquipmentSlot.FEET).is(BOOTS);
    }

    public static void tick(Player p) {
        boolean full = wearsFullSet(p);
        for (Bonus b : List.of(new Bonus(NeoForgeMod.CREATIVE_FLIGHT, 1), new Bonus(Attributes.MAX_HEALTH, 80), new Bonus(Attributes.MOVEMENT_SPEED, 0.1), new Bonus(Attributes.STEP_HEIGHT, 1),
                new Bonus(Attributes.BLOCK_BREAK_SPEED, 1))) {
            var a = p.getAttribute(b.attribute);
            if (a == null || a.hasModifier(BONUS_ID) == full) continue;
            if (full) a.addTransientModifier(new AttributeModifier(BONUS_ID, b.amount, AttributeModifier.Operation.ADD_VALUE));
            else a.removeModifier(BONUS_ID);
        }
        if (!full) {
            if (p.getHealth() > p.getMaxHealth()) p.setHealth(p.getMaxHealth());
            return;
        }
        if (p.tickCount % 20 != 0) return;
        p.setHealth(p.getMaxHealth());
        p.getActiveEffects().stream().map(MobEffectInstance::getEffect).filter(x -> x.value().getCategory() == MobEffectCategory.HARMFUL).toList().forEach(p::removeEffect);
        p.getFoodData().eat(20, 1);
        p.clearFire();
        // No Haste here: it also shortens the arm swing until it cannot be seen. BLOCK_BREAK_SPEED above digs as fast.
        for (var effect : List.of(MobEffects.NIGHT_VISION, MobEffects.WATER_BREATHING))
            p.addEffect(new MobEffectInstance(effect, 300, 0, true, false, false));
    }
}
