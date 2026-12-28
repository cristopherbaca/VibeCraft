package dev.vibecraft.ai;

import java.util.LinkedHashMap;
import java.util.Map;

/** One saved way to reach a model. Written to connections.json, so it never holds a key: see CredentialStore. */
public final class Connection {
    public String id = "", provider = "", name = "", model = "";
    /** Empty for the provider's own address. */
    public String baseUrl = "";
    /** Header that carries the key for a custom service. Empty for "Authorization: Bearer". */
    public String keyHeader = "";
    public Map<String, String> headers = new LinkedHashMap<>();
    /** Longest silence before a request counts as dead. Local models may need minutes to load. */
    public int timeoutSeconds = 120;
    /** For local models: how much context to ask for. 0 decides by itself. */
    public int contextTokens;
    public Capabilities capabilities = new Capabilities();

    public AiProvider provider() throws AiException { return Providers.require(provider); }

    public String url() throws AiException {
        if (baseUrl.isBlank()) return provider().defaultUrl();
        return provider().runsLocally() ? baseUrl.strip().replaceFirst("(/api)?(/v1)?/*$", "") : baseUrl.strip(); // people copy the address with its /v1
    }

    /** Fields left out of a file written by hand. */
    void fill() {
        if (name == null) name = "";
        if (model == null) model = "";
        if (baseUrl == null) baseUrl = "";
        if (keyHeader == null) keyHeader = "";
        if (headers == null) headers = new LinkedHashMap<>();
        if (capabilities == null) capabilities = new Capabilities();
    }

    /** Whether everything stays on this computer or in the local network. */
    public boolean local() {
        try { return provider().usesNetwork() && Http.isLocal(url()); } catch (AiException e) { return false; }
    }

    public String title() { return (name.isBlank() ? provider : name) + (model.isBlank() ? "" : " · " + model); }

    public Connection copy() {
        Connection c = new Connection();
        c.id = id; c.provider = provider; c.name = name; c.model = model; c.baseUrl = baseUrl; c.keyHeader = keyHeader;
        c.headers = new LinkedHashMap<>(headers);
        c.timeoutSeconds = timeoutSeconds; c.contextTokens = contextTokens; c.capabilities = capabilities;
        return c;
    }
}
