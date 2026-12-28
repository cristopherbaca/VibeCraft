package dev.vibecreator.item;

import dev.vibecreator.mod.VibeCreator;
import net.minecraft.ChatFormatting;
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

/** VibeCreator Armor and sword, by Cristopher Baca. The full set makes its wearer immortal; the sword kills anything else in one hit. */
public final class VibeCreatorGear {
    static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(VibeCreator.MOD_ID);
    private static final DeferredRegister<ArmorMaterial> MATERIALS = DeferredRegister.create(Registries.ARMOR_MATERIAL, VibeCreator.MOD_ID);
    private static final DeferredRegister<CreativeModeTab> TABS = DeferredRegister.create(Registries.CREATIVE_MODE_TAB, VibeCreator.MOD_ID);

    private static final DeferredHolder<ArmorMaterial, ArmorMaterial> MATERIAL = MATERIALS.register("vibecreator", () -> new ArmorMaterial(
            Map.of(ArmorItem.Type.HELMET, 30, ArmorItem.Type.CHESTPLATE, 30, ArmorItem.Type.LEGGINGS, 30, ArmorItem.Type.BOOTS, 30, ArmorItem.Type.BODY, 30),
            50, SoundEvents.ARMOR_EQUIP_NETHERITE, () -> Ingredient.EMPTY, List.of(new ArmorMaterial.Layer(id("vibecreator"))), 20, 0.25f));

    public static final DeferredItem<ArmorItem> HELMET = armor("vibecreator_helmet", ArmorItem.Type.HELMET);
    public static final DeferredItem<ArmorItem> CHESTPLATE = armor("vibecreator_chestplate", ArmorItem.Type.CHESTPLATE);
    public static final DeferredItem<ArmorItem> LEGGINGS = armor("vibecreator_leggings", ArmorItem.Type.LEGGINGS);
    public static final DeferredItem<ArmorItem> BOOTS = armor("vibecreator_boots", ArmorItem.Type.BOOTS);
    public static final DeferredItem<SwordItem> SWORD = ITEMS.register("vibecreator_sword", () -> new SwordItem(Tiers.NETHERITE, properties().attributes(
            SwordItem.createAttributes(Tiers.NETHERITE, 2048, 16)
                    .withModifierAdded(Attributes.ENTITY_INTERACTION_RANGE, new AttributeModifier(id("sword_reach"), 5, AttributeModifier.Operation.ADD_VALUE), EquipmentSlotGroup.MAINHAND)
                    .withTooltip(false))) {
        @Override public boolean onLeftClickEntity(ItemStack stack, Player player, Entity entity) {
            if (!(entity instanceof LivingEntity target)) return false;
            if (!player.level().isClientSide) smite(player, target);
            return true;
        }

        /** Right click: a shockwave that wipes out monsters. Sneaking: blink to where you look. */
        @Override public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
            ItemStack stack = player.getItemInHand(hand);
            if (level instanceof ServerLevel server) {
                if (player.isShiftKeyDown()) blink(server, player); else shockwave(server, player);
                player.getCooldowns().addCooldown(this, player.isShiftKeyDown() ? 10 : 30);
            }
            return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
        }

        // Sweeping hits, and mobs holding the sword.
        @Override public boolean hurtEnemy(ItemStack stack, LivingEntity target, LivingEntity attacker) {
            if (attacker instanceof Player p && !target.level().isClientSide) smite(p, target);
            return true;
        }

        @Override public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
            lines.add(rainbow("Infinity").copy().append(Component.literal(" Attack Damage").withStyle(ChatFormatting.DARK_GREEN)));
            lines.add(hint("shockwave"));
            lines.add(hint("blink"));
            lines.add(AUTHOR);
        }
    });

    static {
        TABS.register("vibecreator", () -> CreativeModeTab.builder().title(Component.translatable("itemGroup.vibecreator.vibecreator")).icon(() -> SWORD.get().getDefaultInstance())
                .displayItems((p, out) -> List.of(HELMET, CHESTPLATE, LEGGINGS, BOOTS, SWORD, VibeItems.PICKAXE, VibeItems.TABLET, VibeItems.CORE, VibeItems.INGOT, VibeItems.BLOCK_ITEM).forEach(out::accept)).build());
    }

    static final Component AUTHOR = Component.literal("by Cristopher Baca").withStyle(ChatFormatting.DARK_GRAY, ChatFormatting.ITALIC);

    private record Bonus(net.minecraft.core.Holder<Attribute> attribute, double amount) {}
    private static final ResourceLocation BONUS_ID = id("full_set");

    private VibeCreatorGear() {}

    public static void register(IEventBus modBus) {
        // Earlier names of the mod: VibeBuilding before 2.0, CreatePilot before 1.0. Items in older worlds keep working.
        for (String part : List.of("helmet", "chestplate", "leggings", "boots", "sword", "pickaxe")) {
            ITEMS.addAlias(ResourceLocation.fromNamespaceAndPath("vibebuilding", "vibecoded_" + part), id("vibecreator_" + part));
            for (String old : List.of("claude_", "vibecoded_")) ITEMS.addAlias(ResourceLocation.fromNamespaceAndPath("createpilot", old + part), id("vibecreator_" + part));
        }
        for (String same : List.of("vibe_core", "vibe_ingot", "vibe_block", "blueprint_tablet")) ITEMS.addAlias(ResourceLocation.fromNamespaceAndPath("vibebuilding", same), id(same));
        VibeItems.register(modBus);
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
            for (String k : List.of("fly", "smash", "punch")) lines.add(hint(k));
            lines.add(AUTHOR);
        }
    }); }

    static Item.Properties properties() {
        return new Item.Properties().stacksTo(1).rarity(Rarity.EPIC).fireResistant().component(DataComponents.UNBREAKABLE, new Unbreakable(false));
    }

    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath(VibeCreator.MOD_ID, path); }

    static Component hint(String key) { return Component.translatable("tooltip.vibecreator." + key).withStyle(ChatFormatting.AQUA); }

    static Component rainbow(String text) {
        MutableComponent out = Component.empty();
        for (int i = 0; i < text.length(); i++) {
            float hue = Math.floorMod(System.currentTimeMillis() / 10 - i * 12L, 360L) / 360f;
            int color = Mth.hsvToRgb(hue, 0.6f, 1);
            out.append(Component.literal(text.substring(i, i + 1)).withStyle(s -> s.withColor(color)));
        }
        return out;
    }

    /** Infinite damage: no health, armor, shield or creative mode helps. Only the full VibeCreator set does. */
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

    /** Only monsters: villagers, pets, animals and other players are left alone. */
    public static int shockwave(ServerLevel level, Player player) {
        int hit = 0;
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, player.getBoundingBox().inflate(24), e -> e instanceof Enemy && e.isAlive())) {
            if (hit++ < 16) {
                var bolt = EntityType.LIGHTNING_BOLT.create(level);
                bolt.moveTo(e.position());
                bolt.setVisualOnly(true);
                level.addFreshEntity(bolt);
            }
            smite(player, e);
        }
        for (int r = 2; r <= 24; r += 2) for (int i = 0; i < r * 5; i++) {
            double a = Math.PI * 2 * i / (r * 5);
            level.sendParticles(r % 4 == 0 ? ParticleTypes.END_ROD : ParticleTypes.SOUL_FIRE_FLAME, player.getX() + Math.cos(a) * r, player.getY() + 0.3, player.getZ() + Math.sin(a) * r, 1, 0, 0.1, 0, 0.01);
        }
        level.playSound(null, player.blockPosition(), SoundEvents.WARDEN_SONIC_BOOM, SoundSource.PLAYERS, 1, 1.3f);
        return hit;
    }

    /** The sparkle behind a flying player. Their own client draws its own, so it never covers a first-person view. */
    public static net.minecraft.core.particles.ParticleOptions trail(Player p) { return p.tickCount % 4 == 0 ? ParticleTypes.END_ROD
            : new net.minecraft.core.particles.DustParticleOptions(new org.joml.Vector3f(Vec3.fromRGB24(net.minecraft.util.Mth.hsvToRgb(p.tickCount % 60 / 60f, 0.9f, 1)).toVector3f()), 1.3f); }

    /** In front of the block being looked at, or 100 blocks ahead. */
    public static Vec3 blinkTarget(Player player) {
        var hit = player.pick(100, 1, false);
        Vec3 to = hit.getLocation();
        if (hit instanceof BlockHitResult b && hit.getType() == HitResult.Type.BLOCK) to = Vec3.atBottomCenterOf(b.getBlockPos().relative(b.getDirection()));
        return to;
    }

    private static void blink(ServerLevel level, Player player) {
        Vec3 to = blinkTarget(player);
        level.sendParticles(ParticleTypes.REVERSE_PORTAL, player.getX(), player.getY() + 1, player.getZ(), 60, 0.3, 0.8, 0.3, 0.05);
        player.teleportTo(to.x, to.y, to.z);
        player.resetFallDistance();
        level.sendParticles(ParticleTypes.REVERSE_PORTAL, to.x, to.y + 1, to.z, 60, 0.3, 0.8, 0.3, 0.05);
        level.playSound(null, player.blockPosition(), SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 1, 1.4f);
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
        if (p.getAbilities().flying && p.level() instanceof ServerLevel level && p.tickCount % 2 == 0)
            for (var other : level.players()) if (other != p) level.sendParticles(other, trail(p), false, p.getX(), p.getY() + 0.9, p.getZ(), 2, 0.35, 0.2, 0.35, 0.01);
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
