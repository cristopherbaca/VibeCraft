package dev.vibecraft.item;

import dev.vibecraft.mod.VibeCraft;
import net.minecraft.ChatFormatting;
import dev.vibecraft.item.Abilities.Ability;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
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

/** VibeCraft Armor and sword, by Cristopher Baca. The full set makes its wearer immortal; the sword kills anything else in one hit. */
public final class VibeGear {
    static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(VibeCraft.MOD_ID);
    private static final DeferredRegister<ArmorMaterial> MATERIALS = DeferredRegister.create(Registries.ARMOR_MATERIAL, VibeCraft.MOD_ID);
    private static final DeferredRegister<CreativeModeTab> TABS = DeferredRegister.create(Registries.CREATIVE_MODE_TAB, VibeCraft.MOD_ID);

    private static final DeferredHolder<ArmorMaterial, ArmorMaterial> MATERIAL = MATERIALS.register("vibecraft", () -> new ArmorMaterial(
            Map.of(ArmorItem.Type.HELMET, 30, ArmorItem.Type.CHESTPLATE, 30, ArmorItem.Type.LEGGINGS, 30, ArmorItem.Type.BOOTS, 30, ArmorItem.Type.BODY, 30),
            50, SoundEvents.ARMOR_EQUIP_NETHERITE, () -> Ingredient.EMPTY, List.of(new ArmorMaterial.Layer(id("vibe"))), 20, 0.25f));

    public static final DeferredItem<Suit> HELMET = armor("vibe_helmet", ArmorItem.Type.HELMET, Ability.of("scan", "off", "creatures", "creatures_ores"), Ability.on("night_vision"), Ability.on("hud"));
    public static final DeferredItem<Suit> CHESTPLATE = armor("vibe_chestplate", ArmorItem.Type.CHESTPLATE, Ability.on("vibe_mode"), Ability.on("immunity"), Ability.on("food"), Ability.on("aura"), Ability.of("color", "blue", "violet", "red", "green", "gold"));
    public static final DeferredItem<Suit> LEGGINGS = armor("vibe_leggings", ArmorItem.Type.LEGGINGS, Ability.of("speed", "normal", "fast", "off"), Ability.on("haste"), Ability.on("jump"));
    public static final DeferredItem<Suit> BOOTS = armor("vibe_boots", ArmorItem.Type.BOOTS, Ability.on("flight"), Ability.on("speed"), Ability.on("step"));
    public static final DeferredItem<VibeSword> SWORD = ITEMS.register("vibe_sword", VibeSword::new);

    /** Creative tab, by category: armor, weapons, tools, devices, station and materials. */
    private static final List<java.util.function.Supplier<? extends Item>> TAB = new java.util.ArrayList<>();

    static {
        TABS.register("vibecraft", () -> CreativeModeTab.builder().title(Component.translatable("itemGroup.vibecraft.vibecraft")).icon(() -> SWORD.get().getDefaultInstance())
                .displayItems((p, out) -> TAB.forEach(i -> out.accept(i.get()))).build());
    }

    private static void fillTab() {
        TAB.addAll(List.of(HELMET, CHESTPLATE, LEGGINGS, BOOTS, SWORD, VibeRanged.BOW, VibeRanged.CROSSBOW, VibeShield.SHIELD));
        TAB.addAll(List.of(VibeItems.PICKAXE, VibeTools.AXE, VibeTools.SHOVEL, VibeTools.HOE, VibeTools.SHEARS));
        TAB.addAll(List.of(VibeDevices.STAFF, VibeDevices.GAUNTLET, VibeDevices.WAND, VibeItems.TABLET, Navigator.COMPASS, Backpack.BACKPACK));
        TAB.addAll(List.of(VibeForge.ITEM, VibeItems.ENERGY_CORE, VibeItems.CORE, VibeItems.CELL, VibeItems.ALLOY, VibeItems.CRYSTAL, VibeItems.ESSENCE, VibeItems.SHARD, VibeItems.INGOT, VibeItems.BLOCK_ITEM));
    }

    static final Component AUTHOR = Component.literal("by Cristopher Baca").withStyle(ChatFormatting.DARK_GRAY, ChatFormatting.ITALIC);

    public static void register(IEventBus modBus) {
        // Earlier names of the mod: VibeCreator before 3.0, VibeBuilding before 2.0, CreatePilot before 1.0. Items in older worlds keep working.
        for (String part : List.of("helmet", "chestplate", "leggings", "boots", "sword", "pickaxe")) {
            ITEMS.addAlias(ResourceLocation.fromNamespaceAndPath("vibecreator", "vibecreator_" + part), id("vibe_" + part));
            ITEMS.addAlias(ResourceLocation.fromNamespaceAndPath("vibebuilding", "vibecoded_" + part), id("vibe_" + part));
            for (String old : List.of("claude_", "vibecoded_")) ITEMS.addAlias(ResourceLocation.fromNamespaceAndPath("createpilot", old + part), id("vibe_" + part));
        }
        for (String old : List.of("vibecreator", "vibebuilding"))
            for (String same : List.of("vibe_core", "vibe_ingot", "vibe_block", "blueprint_tablet")) ITEMS.addAlias(ResourceLocation.fromNamespaceAndPath(old, same), id(same));
        VibeItems.register(modBus);
        ITEMS.register(modBus);
        MATERIALS.register(modBus);
        TABS.register(modBus);
        Abilities.COMPONENTS.register(modBus);
        VibeSounds.SOUNDS.register(modBus);
        VibeTools.register();
        VibeRanged.register(modBus);
        VibeShield.register();
        VibeDevices.register();
        Navigator.register();
        Backpack.register(modBus);
        VibeForge.register(modBus);
        AreaWork.register();
        VibeMode.register();
        fillTab();
    }

    /** One piece of the armor. */
    public static final class Suit extends ArmorItem implements Abilities.Holder {
        private final List<Ability> abilities;

        Suit(Type type, Ability... abilities) {
            super(MATERIAL, type, properties());
            this.abilities = List.of(abilities);
        }

        @Override public List<Ability> abilities() { return abilities; }
        @Override public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
            lines.add(hint("suit_" + type.getName()));
            lines.add(energy("tooltip.vibecraft.full_set"));
            for (String k : List.of("fly", "smash", "punch")) lines.add(hint(k));
            Abilities.describe(stack, lines);
            lines.add(AUTHOR);
        }
    }

    private static DeferredItem<Suit> armor(String name, ArmorItem.Type type, Ability... abilities) { return ITEMS.register(name, () -> new Suit(type, abilities)); }

    static Item.Properties properties() {
        return new Item.Properties().stacksTo(1).rarity(Rarity.RARE).fireResistant().component(DataComponents.UNBREAKABLE, new Unbreakable(false));
    }

    static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath(VibeCraft.MOD_ID, path); }

    static Component hint(String key) { return Component.translatable("tooltip.vibecraft." + key).withStyle(ChatFormatting.AQUA); }

    /** Text whose color moves from blue to violet. */
    static Component energy(String key) {
        MutableComponent out = Component.empty();
        String text = Component.translatable(key).getString();
        for (int i = 0; i < text.length(); i++) {
            float t = 0.5f + 0.5f * Mth.sin(i * 0.3f - System.currentTimeMillis() / 250f);
            int color = Mth.hsvToRgb(Mth.lerp(t, 0.54f, 0.72f), 0.65f, 1);
            out.append(Component.literal(text.substring(i, i + 1)).withStyle(s -> s.withColor(color)));
        }
        return out;
    }

    public static boolean wearsFullSet(LivingEntity e) {
        return e.getItemBySlot(EquipmentSlot.HEAD).is(HELMET) && e.getItemBySlot(EquipmentSlot.CHEST).is(CHESTPLATE)
                && e.getItemBySlot(EquipmentSlot.LEGS).is(LEGGINGS) && e.getItemBySlot(EquipmentSlot.FEET).is(BOOTS);
    }
}
