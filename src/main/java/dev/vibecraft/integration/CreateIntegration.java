package dev.vibecraft.integration;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.simibubi.create.api.stress.BlockStressValues;
import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import com.simibubi.create.content.contraptions.IDisplayAssemblyExceptions;
import com.simibubi.create.content.contraptions.glue.SuperGlueEntity;
import com.simibubi.create.content.kinetics.base.IRotate;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.scrollValue.ScrollValueBehaviour;
import dev.vibecraft.agent.AgentTask;
import dev.vibecraft.tool.Json;
import dev.vibecraft.tool.Schema;
import dev.vibecraft.tool.ToolException;
import dev.vibecraft.action.Action.Trait;
import dev.vibecraft.action.ActionRegistry;
import dev.vibecraft.action.Permission;
import dev.vibecraft.world.BuildHistory;
import dev.vibecraft.world.Builder;
import dev.vibecraft.world.WorldTools;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** Rotation, stress, value boxes and glue. Also covers addon blocks, since they build on the same Create classes. */
public final class CreateIntegration implements ModIntegration {
    @Override public Set<String> requires() { return Set.of("create"); }

    @Override
    public void registerActions(ActionRegistry actions) {
        ActionRegistry.Group read = actions.in("create", Permission.READ), build = actions.in("create", Permission.BUILD);
        read.add("check_kinetics", "Reads real rotation state for every kinetic block in a box: speed in RPM, network, stress used and available, overstressed or stopped parts. "
                + "Use it after building any machine; rotation needs about a second to spread, which this waits for.", WorldTools.box(), CreateIntegration::check);
        build.add("set_block_setting", "Reads or changes the value boxes on a Create-style block (motor speed, bearing thrust direction, engine direction, chute filters count...). "
                        + "Call without 'value' to list the settings with their current values.",
                Schema.object().req("pos", Schema.pos(), "").opt("index", Schema.integer(0, 15), "Which setting, default 0").opt("value", Schema.integer(-100000, 100000), ""), CreateIntegration::setting, Trait.GUARDS_ITSELF);
        build.add("apply_super_glue", "Glues every touching block pair inside the box, as Super Glue does. Needed for Create contraptions (bearings, pistons, trains). Keep the box tight: anything inside sticks.",
                WorldTools.box(), (t, a) -> glue(t, a, box -> new SuperGlueEntity(t.level, box)), Trait.NEEDS_PLAN);
    }

    interface GlueFactory { Entity create(AABB box); }

    static JsonObject glue(AgentTask t, JsonObject a, GlueFactory factory) throws InterruptedException {
        BoundingBox b = Json.box(a);
        BlockPos min = new BlockPos(b.minX(), b.minY(), b.minZ()), max = new BlockPos(b.maxX(), b.maxY(), b.maxZ());
        t.checkBuild(min);
        t.checkBuild(max);
        if (Math.max(b.getXSpan(), Math.max(b.getYSpan(), b.getZSpan())) > 24) throw new ToolException("Glue boxes may be at most 24 blocks long. Use several overlapping boxes.");
        return t.onServer(() -> {
            Entity e = factory.create(new AABB(b.minX(), b.minY(), b.minZ(), b.maxX() + 1, b.maxY() + 1, b.maxZ() + 1));
            if (!t.level.addFreshEntity(e)) throw new ToolException("The game refused the glue here.");
            t.history.spawned(e);
            return Json.object("glued", true);
        });
    }

    private static JsonObject check(AgentTask t, JsonObject a) throws InterruptedException {
        BoundingBox b = Json.box(a);
        if (Json.volume(b) > 100_000) throw new ToolException("Box too large; the limit is 100000 blocks");
        t.checkRead(b);
        t.sleepTicks(25);
        return t.onServer(() -> {
            Map<Long, JsonObject> networks = new TreeMap<>();
            JsonArray stopped = new JsonArray(), parts = new JsonArray(), errors = new JsonArray();
            int total = 0;
            for (BlockPos p : BlockPos.betweenClosed(b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ())) {
                var be = t.level.getBlockEntity(p);
                if (be instanceof IDisplayAssemblyExceptions x && x.getLastAssemblyException() != null)
                    errors.add(Json.object("pos", p.immutable(), "assembly_error", x.getLastAssemblyException().component.getString()));
                if (!(be instanceof KineticBlockEntity k)) continue;
                total++;
                String name = Builder.name(be.getBlockState());
                if (k.getTheoreticalSpeed() == 0) { if (stopped.size() < 40) stopped.add(Json.object("pos", p.immutable(), "block", name)); }
                else if (parts.size() < 60) parts.add(Json.object("pos", p.immutable(), "block", name, "rpm", k.getSpeed()));
                if (k.hasNetwork()) {
                    var n = k.getOrCreateNetwork();
                    float stress = n.calculateStress(), capacity = n.calculateCapacity();
                    networks.putIfAbsent(n.id, Json.object("members", n.getSize(), "power_sources", n.sources.size(), "stress_used", stress, "stress_capacity", capacity, "overstressed", k.isOverStressed()));
                }
            }
            JsonArray nets = new JsonArray();
            networks.values().forEach(nets::add);
            return Json.object("kinetic_blocks", total, "networks", nets, "turning", parts, "not_turning", stopped, "assembly_errors", errors.isEmpty() ? null : errors);
        });
    }

    private static JsonObject setting(AgentTask t, JsonObject a) throws InterruptedException {
        BlockPos p = Json.pos(a, "pos");
        if (a.has("value")) t.checkInteract(p); else t.checkRead(p);
        return t.onServer(() -> {
            if (!(t.level.getBlockEntity(p) instanceof SmartBlockEntity be)) throw new ToolException("That block has no Create settings.");
            List<ScrollValueBehaviour> boxes = new ArrayList<>();
            for (var x : be.getAllBehaviours()) if (x instanceof ScrollValueBehaviour s) boxes.add(s);
            if (a.has("value")) {
                int i = Json.num(a, "index", 0);
                if (i >= boxes.size()) throw new ToolException("That block has " + boxes.size() + " settings.");
                t.history.record(p);
                boxes.get(i).setValue(a.get("value").getAsInt());
                be.setChanged();
                be.sendData();
            }
            JsonArray list = new JsonArray();
            for (ScrollValueBehaviour s : boxes) list.add(Json.object("index", list.size(), "label", s.label.getString(), "value", s.getValue(), "shown_as", s.formatValue()));
            return Json.object("settings", list);
        });
    }

    @Override
    public void describe(BlockState state, JsonObject out, Set<String> roles) {
        if (state.getBlock() instanceof IRotate r) {
            roles.add("kinetic");
            out.addProperty("rotation_axis", r.getRotationAxis(state).getName());
        }
        double impact = BlockStressValues.getImpact(state.getBlock()), capacity = BlockStressValues.getCapacity(state.getBlock());
        if (impact > 0) out.addProperty("stress_impact_per_rpm", impact);
        if (capacity > 0) { roles.add("power source"); out.addProperty("stress_capacity_per_rpm", capacity); }
    }

    /** Shaft connections need the level, so they are reported separately. */
    static List<String> shaftFaces(net.minecraft.world.level.LevelReader level, BlockPos pos, BlockState state) {
        List<String> faces = new ArrayList<>();
        if (state.getBlock() instanceof IRotate r) for (Direction d : Direction.values()) if (r.hasShaftTowards(level, pos, state, d)) faces.add(d.getName());
        return faces;
    }

    /** Running contraptions would drop their blocks back into the restored area, so they go first. */
    @Override
    public void beforeUndo(BuildHistory history) {
        for (Entity e : history.level().getAllEntities())
            if (e instanceof AbstractContraptionEntity c && history.changed(BlockPos.containing(c.getAnchorVec()))) pending.add(c);
        pending.forEach(Entity::discard);
        pending.clear();
    }

    private final List<Entity> pending = new ArrayList<>();
}
