package dev.vibebuilding.skills;

import dev.vibebuilding.mod.VibeBuilding;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Building guides the AI loads on demand. A skill is a Markdown file with a header between "---" lines:
 * id, name, description, version, and optionally mods (comma separated ids that must be installed).
 */
public final class SkillRegistry {
    public record Skill(String id, String name, String description, String version, List<String> mods, String body) {}

    private final Map<String, Skill> skills = new LinkedHashMap<>();

    public static SkillRegistry load(Path customDir, Predicate<String> modLoaded) throws IOException {
        SkillRegistry r = new SkillRegistry();
        try (var in = SkillRegistry.class.getResourceAsStream("/vibebuilding/skills/index.txt")) {
            for (String id : new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\\s+")) {
                try (var s = SkillRegistry.class.getResourceAsStream("/vibebuilding/skills/" + id + ".md")) {
                    r.add(parse(new String(s.readAllBytes(), StandardCharsets.UTF_8)), modLoaded);
                }
            }
        }
        Files.createDirectories(customDir);
        try (var files = Files.list(customDir)) {
            for (Path p : files.filter(f -> f.toString().endsWith(".md")).sorted().toList()) {
                try { r.add(parse(Files.readString(p)), modLoaded); } // a custom skill may replace a built-in one
                catch (IllegalArgumentException e) { VibeBuilding.LOGGER.warn("Skipping skill {}: {}", p.getFileName(), e.getMessage()); }
            }
        }
        return r;
    }

    private void add(Skill s, Predicate<String> modLoaded) { if (s.mods.stream().allMatch(modLoaded)) skills.put(s.id, s); }

    public static Skill parse(String text) {
        String[] parts = text.replace("\r\n", "\n").split("(?m)^---\\s*$", 3);
        if (parts.length < 3 || !parts[0].isBlank()) throw new IllegalArgumentException("missing --- header");
        Map<String, String> head = new LinkedHashMap<>();
        for (String line : parts[1].strip().split("\n")) {
            int c = line.indexOf(':');
            if (c > 0) head.put(line.substring(0, c).strip(), line.substring(c + 1).strip());
        }
        for (String k : List.of("id", "name", "description", "version")) if (head.getOrDefault(k, "").isEmpty()) throw new IllegalArgumentException("missing " + k);
        List<String> mods = Arrays.stream(head.getOrDefault("mods", "").split(",")).map(String::strip).filter(s -> !s.isEmpty()).toList();
        return new Skill(head.get("id"), head.get("name"), head.get("description"), head.get("version"), mods, parts[2].strip());
    }

    public Collection<Skill> all() { return skills.values(); }
    public Skill get(String id) { return skills.get(id); }
}
