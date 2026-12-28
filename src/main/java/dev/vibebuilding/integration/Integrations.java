package dev.vibebuilding.integration;

import dev.vibebuilding.mod.VibeBuilding;
import net.neoforged.fml.ModList;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Finds the integrations whose mods are present. Integration classes refer to optional mods directly, so they are
 * created through suppliers that only run after the mod check; without the mod the class is never loaded.
 */
public final class Integrations {
    private record Entry(Set<String> mods, Supplier<ModIntegration> factory) {}

    private static final Map<String, Entry> BUILT_IN = new LinkedHashMap<>();
    static {
        BUILT_IN.put("Create", new Entry(Set.of("create"), () -> new CreateIntegration()));
        BUILT_IN.put("Create Aeronautics", new Entry(Set.of("create", "sable", "simulated", "aeronautics"), () -> new AeronauticsIntegration()));
    }

    private Integrations() {}

    /** Other mods may add an integration during mod construction. */
    public static synchronized void register(String name, Set<String> mods, Supplier<ModIntegration> factory) { BUILT_IN.put(name, new Entry(mods, factory)); }

    public static synchronized List<ModIntegration> load() {
        List<ModIntegration> out = new ArrayList<>();
        BUILT_IN.forEach((name, e) -> {
            if (!e.mods.stream().allMatch(ModList.get()::isLoaded)) return;
            try {
                out.add(e.factory.get());
                VibeBuilding.LOGGER.info("Integration active: {}", name);
            } catch (LinkageError err) {
                // An incompatible version of an optional mod must not take the game down.
                VibeBuilding.LOGGER.error("The {} integration does not match the installed version and is disabled", name, err);
            }
        });
        return out;
    }
}
