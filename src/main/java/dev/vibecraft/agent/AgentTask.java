package dev.vibecraft.agent;

import dev.vibecraft.action.Permission;
import dev.vibecraft.config.PilotConfig;
import dev.vibecraft.runtime.Source;
import dev.vibecraft.tool.ToolException;
import dev.vibecraft.world.BuildHistory;
import dev.vibecraft.world.TickQueue;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

/** One piece of work, such as a request to the AI or a run of a script: where it happens, what it may touch, and what it has changed. */
public final class AgentTask {
    /** {@link #activity} while the AI decides what to do next. */
    static final String THINKING = "thinking";
    private static final int MAX_SITE_CHUNKS = 1024, SITE_MINUTES = 3, ANSWER_SECONDS = 300;
    /** How often waiting looks whether it was cancelled. */
    private static final int POLL_MS = 200;

    public final ServerLevel level;
    /** Where the player is; moves along when the AI teleports them. */
    public volatile BlockPos origin;
    public final Direction facing;
    public final PilotConfig config;
    public final BuildHistory history;
    public final boolean readOnly;
    private final TickQueue queue;
    private final Consumer<String> chat;
    private final SynchronousQueue<String> answers = new SynchronousQueue<>();
    private final List<Predicate<BlockPos>> extraAreas = new ArrayList<>();
    private final SiteChunks site = new SiteChunks();
    private volatile boolean cancelled;
    private volatile boolean waiting;
    private int destroyed;
    private boolean destructionApproved, killingApproved;
    public volatile String stage = "Starting";
    public volatile String activity = THINKING;
    /** The connection that is answering, for the status line. */
    public volatile String modelName = "";
    /** The request may only go to a model on this computer or home network. */
    public volatile boolean isPrivate;
    public volatile int placed;
    public volatile boolean planned;
    /** Receives what is happening right now; empty when finished. */
    public volatile Consumer<String> status = s -> { };
    /** The last item used on a block. Belts and tracks remember their first click on the stack itself. */
    public ItemStack held = ItemStack.EMPTY;
    /** For the picture in the world: the planned site, the block being placed and the current step's progress. */
    public volatile BlockPos siteMin, siteMax, cursor;
    public volatile int stepDone, stepTotal;
    public volatile Runnable view = () -> { };
    /** Where the player marked with the Blueprint Tablet, or null. */
    public volatile String markedArea;
    /** Who asked, or null for the console. */
    public volatile UUID playerId;
    public final long startedNanos = System.nanoTime();
    /** Who acts. Decides which checks apply, and whether anybody can be asked. */
    public volatile Source source = Source.AGENT;
    /** Shown in the action log, e.g. the name of a script. */
    public volatile String actor = "";
    /** Permissions set to "ask" that the player has granted for this task. */
    public final Set<Permission> granted = ConcurrentHashMap.newKeySet();
    /** What a script declared it needs; null for no such limit. */
    public volatile Set<Permission> allowed;
    /** While set, {@link dev.vibecraft.world.Builder} only counts what it would change. */
    public volatile boolean preview;
    /** When the running action has to be finished, as System.nanoTime(); 0 for no limit. */
    private volatile long deadline;

    public AgentTask(ServerLevel level, BlockPos origin, Direction facing, PilotConfig config, TickQueue queue, boolean readOnly, Consumer<String> chat) {
        this.level = level;
        this.origin = origin;
        this.facing = facing;
        this.config = config;
        this.queue = queue;
        this.readOnly = readOnly;
        this.chat = chat;
        this.history = new BuildHistory(level);
    }

    /** The player who asked, while they are in the game. Server thread. */
    public ServerPlayer player() { return playerId == null ? null : level.getServer().getPlayerList().getPlayer(playerId); }

    public void say(String message) { chat.accept(message); }
    public void cancel() { cancelled = true; }
    public boolean isCancelled() { return cancelled; }

    /** Runs on the server thread and waits for the result. */
    public <T> T onServer(Supplier<T> work) throws InterruptedException {
        long until = deadline;
        // Work that is still waiting for a busy server when the time is up must not happen afterwards.
        return await(level.getServer().submit(() -> {
            if (cancelled || passed(until)) throw new CancellationException();
            return work.get();
        }));
    }

    private static boolean passed(long until) { return until != 0 && System.nanoTime() - until > 0; }

    public interface Work<T> { T run() throws Exception; }

    /** Runs one action with a time limit; inside another action the earlier limit counts. Waiting for the player's answer does not. */
    public <T> T within(int seconds, Work<T> work) throws Exception {
        long before = deadline, mine = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds);
        deadline = before != 0 && before - mine < 0 ? before : mine;
        try { return work.run(); } finally { deadline = before; }
    }

    private ToolException timeout() { return new ToolException("timeout", "This took too long and was stopped. What was already done stays. Split it into smaller steps."); }

    /** Runs many small jobs spread over ticks and waits for all of them. */
    public void inTicks(List<Runnable> jobs) throws InterruptedException { inTicks(jobs, Integer.MAX_VALUE); }

    public void inTicks(List<Runnable> jobs, int pace) throws InterruptedException {
        long until = deadline;
        await(queue.submit(jobs, () -> cancelled || passed(until), pace));
    }

    private <T> T await(CompletableFuture<T> future) throws InterruptedException {
        while (true) {
            try { return future.get(POLL_MS, TimeUnit.MILLISECONDS); }
            catch (TimeoutException e) {
                if (cancelled || !level.getServer().isRunning()) throw new InterruptedException();
                if (passed(deadline)) throw timeout();
            } catch (CancellationException e) { throw stopped(); }
            catch (ExecutionException e) {
                Throwable cause = e.getCause() instanceof CompletionException c && c.getCause() != null ? c.getCause() : e.getCause();
                if (cause instanceof CancellationException) throw stopped();
                if (cause instanceof RuntimeException r) throw r;
                throw new IllegalStateException(cause);
            }
        }
    }

    /** Work that was given up: because its time was over, or because the task was cancelled. */
    private InterruptedException stopped() {
        if (!cancelled && passed(deadline)) throw timeout();
        return new InterruptedException();
    }

    public void sleepTicks(int ticks) throws InterruptedException {
        long end = onServer(level::getGameTime) + ticks;
        long giveUp = System.nanoTime() + TimeUnit.SECONDS.toNanos(30 + ticks / 5);
        while (onServer(level::getGameTime) < end) {
            if (cancelled) throw new InterruptedException();
            if (passed(deadline)) throw timeout();
            if (System.nanoTime() > giveUp) return; // time stands still, e.g. after /tick freeze
            Thread.sleep(50);
        }
    }

    /** Asks the player something. Returns null when there is no answer within five minutes. */
    public String ask(String question) throws InterruptedException {
        if (source.isUnattended()) throw new ToolException("permission_denied", "This needs the player's answer, and nobody can be asked in the background: " + question);
        long asked = System.nanoTime();
        say(question);
        waiting = true;
        try {
            for (int i = 0; i < ANSWER_SECONDS && !cancelled; i++) {
                String a = answers.poll(1, TimeUnit.SECONDS);
                if (a != null) return a;
            }
            if (cancelled) throw new InterruptedException();
            return null;
        } finally {
            waiting = false;
            if (deadline != 0) deadline += System.nanoTime() - asked;
        }
    }

    /** @return false when no question is open */
    public boolean answer(String text) {
        try { return waiting && answers.offer(text, 500, TimeUnit.MILLISECONDS); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); return false; }
    }

    public boolean isWaiting() { return waiting; }

    /** Allows interaction with (not building in) an area outside the radius, e.g. an assembled vehicle's own blocks. */
    public void allowInteraction(Predicate<BlockPos> area) { extraAreas.add(area); }

    /** Everything that changes blocks may do so only here; loads nothing. */
    public void checkBuild(BlockPos pos) {
        checkReach(pos);
        checkLoaded(pos);
    }

    /** Loads the building site in the background, so a build can be larger than the player's view distance. */
    public void loadSite(BlockPos a, BlockPos b) throws InterruptedException {
        checkReach(a);
        checkReach(b);
        ChunkPos min = new ChunkPos(BlockPos.min(a, b)), max = new ChunkPos(BlockPos.max(a, b));
        long count = (max.x - min.x + 1L) * (max.z - min.z + 1L);
        if (count > MAX_SITE_CHUNKS) throw new ToolException("The site covers " + count + " chunks; the limit is " + MAX_SITE_CHUNKS + " (for example 500 by 500 blocks). Plan a smaller site.");
        List<ChunkPos> chunks = ChunkPos.rangeClosed(min, max).toList();
        onServer(() -> { site.hold(level, chunks); return null; });
        long giveUp = System.nanoTime() + TimeUnit.MINUTES.toNanos(SITE_MINUTES);
        while (!onServer(() -> chunks.stream().allMatch(c -> level.getChunkSource().getChunkNow(c.x, c.z) != null))) {
            if (cancelled) throw new InterruptedException();
            if (System.nanoTime() > giveUp) throw new ToolException("Loading the site took too long. Plan a smaller site or build closer to the player.");
            Thread.sleep(POLL_MS);
        }
    }

    /** Server thread. */
    public void releaseSite() { site.release(); }

    private void checkDistance(BlockPos pos) {
        BlockPos from = origin;
        if (Math.abs((long) pos.getX() - from.getX()) > config.maxRadius || Math.abs((long) pos.getZ() - from.getZ()) > config.maxRadius)
            throw new ToolException("Position " + pos.toShortString() + " is more than " + config.maxRadius + " blocks from the player at " + from.toShortString());
    }

    private void checkReach(BlockPos pos) {
        if (readOnly) throw new ToolException("This is an inspection. Nothing may be changed.");
        checkDistance(pos);
        if (level.isOutsideBuildHeight(pos))
            throw new ToolException("Position " + pos.toShortString() + " is outside the build height " + level.getMinBuildHeight() + ".." + (level.getMaxBuildHeight() - 1));
        if (!level.getWorldBorder().isWithinBounds(pos)) throw new ToolException("Position " + pos.toShortString() + " is outside the world border");
    }

    /** Loading or generating far chunks for the AI would freeze the game. */
    private void checkLoaded(BlockPos pos) {
        if (!level.hasChunk(pos.getX() >> 4, pos.getZ() >> 4))
            throw new ToolException("The area around " + pos.toShortString() + " is not loaded. Work closer to the player, or include it in the site given to submit_plan, which loads it.");
    }

    public void checkRead(BoundingBox b) {
        checkRead(new BlockPos(b.minX(), b.minY(), b.minZ()));
        checkRead(new BlockPos(b.maxX(), b.maxY(), b.maxZ()));
        if (extraAreas.stream().anyMatch(p -> p.test(new BlockPos(b.minX(), b.minY(), b.minZ())))) return;
        for (int x = b.minX() >> 4; x <= b.maxX() >> 4; x++) for (int z = b.minZ() >> 4; z <= b.maxZ() >> 4; z++) checkLoaded(new BlockPos(x << 4, b.minY(), z << 4));
    }

    /** Asks once per request, as soon as it would destroy more blocks that were not its own than the configured limit. */
    public void confirmDestruction(int more) throws InterruptedException {
        destroyed += more;
        int limit = config.confirmRemovalAbove;
        if (limit <= 0 || destructionApproved || destroyed <= limit) return;
        if (!confirmed("This request wants to replace or remove " + destroyed + " existing blocks. Allow it? Answer yes or no.")) {
            destroyed -= more;
            throw new ToolException("The player did not allow removing that many blocks. Choose another way or stop.");
        }
        destructionApproved = true;
    }

    /** Asks once per request before a command kills many creatures, or ones the player may care about. */
    public void confirmKilling(String question) throws InterruptedException {
        if (killingApproved) return;
        if (!confirmed(question)) throw new ToolException("The player did not allow this. Choose another way or stop.");
        killingApproved = true;
    }

    /** For permissions the owner set to "ask". Once per task. */
    public void requestPermission(Permission p) throws InterruptedException {
        if (granted.contains(p)) return;
        if (!confirmed("VibeCraft asks for the permission to " + p.meaning + ". Allow it for this request? Answer yes or no.")) throw new ToolException("permission_denied", "The player did not allow this: " + p.key() + ". Choose another way or stop.");
        granted.add(p);
    }

    public boolean confirmed(String question) throws InterruptedException {
        String a = ask(question);
        return a != null && a.strip().toLowerCase(Locale.ROOT).matches("(y|yes|s|si|s\u00ed|ok|sure|confirm|dale)[.! ]*");
    }

    public void checkInteract(BlockPos pos) {
        if (extraAreas.stream().noneMatch(p -> p.test(pos))) checkBuild(pos);
        else if (readOnly) throw new ToolException("This is an inspection. Nothing may be changed.");
    }

    public void checkRead(BlockPos pos) {
        if (extraAreas.stream().anyMatch(p -> p.test(pos))) return;
        checkDistance(pos);
        checkLoaded(pos);
    }
}
