package dev.vibecraft.ai;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** Chooses which connection answers. Decides from the words of the request alone; no model is asked. */
public final class ModelRouter {
    public enum Kind { CHAT, BUILD, ENGINEERING }

    /** @param chain never empty; the first is used and the others only when it is unavailable */
    public record Route(List<Connection> chain, Kind kind, boolean isPrivate) {}

    private static final Pattern ENGINEERING = words("create", "contraption", "redstone", "train", "airship", "airplane", "plane", "helicopter", "vehicle", "car", "engine", "machine", "factory", "gearbox", "automatic", "automated", "conveyor", "elevator", "drill", "windmill", "waterwheel", "propeller",
            "tren", "avión", "avion", "helicóptero", "helicoptero", "vehículo", "vehiculo", "coche", "carro", "motor", "máquina", "maquina", "fábrica", "fabrica", "automática", "automatica", "automático", "automatico", "elevador", "ascensor", "molino", "dirigible", "nave");
    private static final Pattern BUILD = words("build", "construct", "make", "design", "decorate", "expand", "add", "replace", "remove", "place", "house", "castle", "tower", "bridge", "city", "village", "temple", "garden",
            "construye", "construir", "construyeme", "constrúyeme", "haz", "hazme", "crea", "diseña", "decora", "amplía", "amplia", "agrega", "añade", "reemplaza", "quita", "pon", "casa", "castillo", "torre", "puente", "ciudad", "aldea", "pueblo", "templo", "jardín", "jardin");

    private ModelRouter() {}

    private static Pattern words(String... w) { return Pattern.compile("(?<![\\p{L}])(" + String.join("|", w) + ")s?(?![\\p{L}])", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE); }

    public static Kind classify(String prompt) {
        boolean build = BUILD.matcher(prompt).find();
        if (ENGINEERING.matcher(prompt).find() && (build || prompt.length() > 60)) return Kind.ENGINEERING;
        return build || prompt.length() > 400 ? Kind.BUILD : Kind.CHAT;
    }

    /** @param isPrivate the request may only go to a model on this computer or home network */
    public static Route route(Connections all, String prompt, boolean isPrivate) throws AiException {
        if (all.isEmpty()) throw new AiException(AiException.Kind.KEY, "VibeCraft is not set up yet. Run /vibe setup.");
        Kind kind = classify(prompt);
        List<String> ids = new ArrayList<>();
        if (isPrivate) ids.add(all.role("private"));
        if (all.autoRoute()) ids.add(all.role(kind.name().toLowerCase(Locale.ROOT)));
        if (all.active() != null) ids.add(all.active().id);
        ids.addAll(all.fallbacks());
        if (isPrivate) all.all().forEach(c -> ids.add(c.id));
        List<Connection> chain = new ArrayList<>();
        for (String id : ids) {
            Connection c = all.find(id);
            if (c == null || c.model.isBlank() || isPrivate && !c.local() || chain.stream().anyMatch(x -> x.id.equals(c.id))) continue;
            chain.add(c);
        }
        if (chain.isEmpty()) throw new AiException(isPrivate ? "A private request needs a local model, and none is connected. Add Ollama or LM Studio with /vibe setup." : "Choose a model first: /vibe setup");
        return new Route(List.copyOf(chain), kind, isPrivate);
    }
}
