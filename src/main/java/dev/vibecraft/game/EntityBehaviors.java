package dev.vibecraft.game;

import dev.vibecraft.mod.VibeCraft;
import dev.vibecraft.tool.ToolException;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.AvoidEntityGoal;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;

import java.util.EnumSet;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/**
 * Behaviors added to a creature on top of its own. The game does not save goals, so the choice is kept in a tag on the
 * creature, and the goals are added again when it is loaded.
 */
public final class EntityBehaviors {
    static final String[] NAMES = {"default", "stay", "follow", "guard", "hostile", "timid"};
    private static final String TAG = "vibecraft.behavior.";
    private static final Map<Mob, java.util.List<Goal>> ADDED = new WeakHashMap<>();

    private EntityBehaviors() {}

    static void set(Mob mob, String behavior, UUID player) {
        if (!behavior.equals("default")) check(mob, behavior, player);
        for (Goal g : ADDED.getOrDefault(mob, java.util.List.of())) { mob.goalSelector.removeGoal(g); mob.targetSelector.removeGoal(g); }
        ADDED.remove(mob);
        mob.getTags().stream().filter(t -> t.startsWith(TAG)).toList().forEach(mob::removeTag);
        mob.setTarget(null);
        mob.getNavigation().stop();
        if (behavior.equals("default")) return;
        mob.addTag(TAG + behavior + (player == null ? "" : "." + player));
        add(mob, behavior, player);
    }

    static String get(Mob mob) { return mob.getTags().stream().filter(t -> t.startsWith(TAG)).map(t -> t.substring(TAG.length()).split("\\.")[0]).findFirst().orElse("default"); }

    private static void check(Mob mob, String behavior, UUID player) {
        if (!(mob instanceof PathfinderMob)) throw new ToolException("This creature does not walk on paths, so it has no behaviors besides its own.");
        if ((behavior.equals("guard") || behavior.equals("hostile")) && mob.getAttribute(Attributes.ATTACK_DAMAGE) == null) throw new ToolException("This creature cannot attack. Choose one that can, such as a wolf, an iron golem or a zombie.");
        if (behavior.equals("follow") && player == null) throw new ToolException("bad_input", "'follow' needs a player.");
    }

    private static void add(Mob mob, String behavior, UUID player) {
        PathfinderMob m = (PathfinderMob) mob;
        java.util.List<Goal> own = new java.util.ArrayList<>();
        switch (behavior) {
            case "stay" -> own.add(goal(mob, 0, new Stay(m)));
            case "follow" -> own.add(goal(mob, 1, new Follow(m, player)));
            case "timid" -> own.add(goal(mob, 0, new AvoidEntityGoal<>(m, Player.class, 12, 1.2, 1.5)));
            case "guard", "hostile" -> {
                own.add(goal(mob, 1, new MeleeAttackGoal(m, 1.2, true)));
                Goal target = behavior.equals("guard") ? new NearestAttackableTargetGoal<>(mob, Mob.class, 5, true, false, e -> e instanceof Enemy && e != mob) : new NearestAttackableTargetGoal<>(mob, Player.class, true);
                mob.targetSelector.addGoal(0, target);
                own.add(target);
            }
            default -> { }
        }
        ADDED.put(mob, own);
    }

    private static Goal goal(Mob mob, int priority, Goal g) { mob.goalSelector.addGoal(priority, g); return g; }

    /** Restores the behavior of a creature that was saved with one. */
    public static void onJoin(EntityJoinLevelEvent e) {
        if (e.getLevel().isClientSide() || !(e.getEntity() instanceof Mob mob) || ADDED.containsKey(mob)) return;
        for (String tag : mob.getTags()) if (tag.startsWith(TAG)) {
            String[] parts = tag.substring(TAG.length()).split("\\.");
            try {
                UUID player = parts.length > 1 ? UUID.fromString(parts[1]) : null;
                check(mob, parts[0], player);
                add(mob, parts[0], player);
            } catch (RuntimeException ex) { VibeCraft.LOGGER.warn("Ignoring the behavior tag {}: {}", tag, ex.getMessage()); }
            return;
        }
    }

    private static final class Stay extends Goal {
        private final PathfinderMob mob;
        Stay(PathfinderMob mob) { this.mob = mob; setFlags(EnumSet.of(Flag.MOVE, Flag.JUMP)); }
        @Override public boolean canUse() { return true; }
        @Override public void start() { mob.getNavigation().stop(); }
    }

    private static final class Follow extends Goal {
        private final PathfinderMob mob;
        private final UUID player;
        private LivingEntity to;
        private int wait;
        Follow(PathfinderMob mob, UUID player) { this.mob = mob; this.player = player; setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK)); }
        @Override public boolean canUse() { to = mob.level().getPlayerByUUID(player); return to != null && !to.isSpectator() && mob.distanceToSqr(to) > 16 && mob.distanceToSqr(to) < 64 * 64; }
        @Override public boolean canContinueToUse() { return to.isAlive() && to.level() == mob.level() && mob.distanceToSqr(to) > 6; }
        @Override public void stop() { mob.getNavigation().stop(); }
        @Override public void tick() { mob.getLookControl().setLookAt(to); if (--wait <= 0) { wait = adjustedTickDelay(10); mob.getNavigation().moveTo(to, 1.2); } }
    }
}
