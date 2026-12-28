package dev.vibecraft.item;

import dev.vibecraft.mod.VibeCraft;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.entity.PartEntity;

/**
 * Ends a creature's life directly instead of dealing damage, so health, armor, resistance, absorption, shields, totems
 * and the pause after a hit do not matter. It still dies the normal way: death events, drops, experience and statistics.
 */
public final class Elimination {
    /** REMOVED: the creature refused to die and was taken out of the world. PROTECTED: it is still alive. */
    public enum Result { ELIMINATED, REMOVED, PROTECTED }

    private Elimination() {}

    /** The creature behind a part, such as the head of the dragon. */
    static LivingEntity whole(Entity e) { return e instanceof PartEntity<?> part ? whole(part.getParent()) : e instanceof LivingEntity l ? l : null; }

    /** Server only. */
    public static Result eliminate(Player attacker, LivingEntity target) {
        if (!target.isAlive()) return Result.ELIMINATED;
        if (VibeMode.isImmune(target)) return Result.PROTECTED;
        if (target instanceof Player && (!(attacker instanceof ServerPlayer p) || !GearPolicy.get().mayEliminatePlayers(p))) return Result.PROTECTED;
        var source = attacker.damageSources().playerAttack(attacker);
        try {
            target.stopUsingItem();
            target.setLastHurtByPlayer(attacker);
            target.setLastHurtByMob(attacker);
            target.getCombatTracker().recordDamage(source, target.getHealth());
            target.setHealth(0);
            // The dragon plays its own death in its next ticks, which also opens the portal; die() would drop that.
            if (target instanceof net.minecraft.world.entity.boss.enderdragon.EnderDragon) return target.getHealth() <= 0 ? Result.ELIMINATED : refused(target);
            target.die(source);
        } catch (RuntimeException e) { VibeCraft.LOGGER.error("Eliminating {} failed", target, e); }
        return target.getHealth() <= 0 && target.isDeadOrDying() ? Result.ELIMINATED : refused(target);
    }

    /** Another mod kept it alive. */
    private static Result refused(LivingEntity target) {
        if (target instanceof Player || !GearPolicy.get().removeImmortalCreatures) return Result.PROTECTED;
        target.remove(Entity.RemovalReason.KILLED);
        if (!target.isRemoved()) return Result.PROTECTED;
        VibeCraft.LOGGER.info("{} refused to die and was removed", target.getType());
        return Result.REMOVED;
    }
}
