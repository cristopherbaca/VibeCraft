package dev.vibecraft.script;

import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonParser;
import org.mozilla.javascript.BaseFunction;
import org.mozilla.javascript.Context;
import org.mozilla.javascript.ContextFactory;
import org.mozilla.javascript.Function;
import org.mozilla.javascript.NativeJSON;
import org.mozilla.javascript.RhinoException;
import org.mozilla.javascript.ScriptRuntime;
import org.mozilla.javascript.Scriptable;
import org.mozilla.javascript.ScriptableObject;
import org.mozilla.javascript.Undefined;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * One JavaScript world for one script, on Mozilla Rhino. Belongs to one thread.
 *
 * <p>What keeps a script inside: the standard objects without Rhino's Java bridge, a class shutter that shows it no Java
 * class at all, and a single host function that takes and returns text. No Java object ever enters the script. What keeps it
 * short: the interpreter counts instructions and stops the script when its computing time is over or it was switched off.
 *
 * <p>This limits what a script can reach and how long it computes. It is not a security boundary like a separate process:
 * memory is shared with the game, and a single built-in call, such as sorting a huge array, cannot be interrupted.
 */
final class Sandbox {
    static final int MAX_JSON = 1024 * 1024;

    interface Host { String call(String kind, String json); }

    /** Text for the author of the script: what went wrong and where. */
    static final class ScriptError extends Exception {
        ScriptError(String message) { super(message); }
    }

    /** An Error, because scripts can catch exceptions but not this. */
    private static final class Stopped extends Error {
        Stopped(String message) { super(message, null, false, false); }
    }

    private static final ContextFactory FACTORY = new ContextFactory() {
        @Override protected Context makeContext() {
            Context cx = super.makeContext();
            cx.setInterpretedMode(true); // compiled scripts would become classes and could not be interrupted as finely
            cx.setLanguageVersion(Context.VERSION_ES6);
            cx.setInstructionObserverThreshold(5_000);
            cx.setMaximumInterpreterStackDepth(400);
            cx.setClassShutter(name -> false);
            return cx;
        }

        @Override protected boolean hasFeature(Context cx, int feature) { return feature != Context.FEATURE_ENHANCED_JAVA_ACCESS && super.hasFeature(cx, feature); }

        @Override protected void observeInstructionCount(Context cx, int count) { if (cx.getThreadLocal(Sandbox.class) instanceof Sandbox s) s.checkTime(); }
    };

    private static final String PRELUDE = read();

    private static String read() {
        try (var in = Sandbox.class.getResourceAsStream("/vibecraft/script/prelude.js")) { return new String(in.readAllBytes(), StandardCharsets.UTF_8); }
        catch (IOException e) { throw new java.io.UncheckedIOException(e); }
    }

    private final String name;
    private ScriptableObject scope;
    private Function dispatch;
    private long until;
    volatile boolean stopped;

    Sandbox(String name, Host host) throws ScriptError {
        this.name = name;
        run(5_000, cx -> {
            scope = cx.initSafeStandardObjects(null, false);
            BaseFunction bridge = new BaseFunction() {
                @Override public Object call(Context c, Scriptable s, Scriptable self, Object[] args) {
                    long waited = System.nanoTime();
                    String answer = host.call(ScriptRuntime.toString(args, 0), ScriptRuntime.toString(args, 1));
                    until += System.nanoTime() - waited; // only its own computing counts
                    checkTime();
                    return answer;
                }
            };
            ScriptRuntime.setFunctionProtoAndParent(bridge, cx, scope);
            Function setup = (Function) cx.evaluateString(scope, PRELUDE, "vibecraft", 1, null);
            dispatch = (Function) setup.call(cx, scope, scope, new Object[]{bridge});
            return null;
        });
    }

    private void checkTime() {
        if (stopped) throw new Stopped("The script was stopped.");
        if (System.nanoTime() - until > 0) throw new Stopped("The script computed for too long and was stopped. Is there an endless loop? Split long work with vibe.after or vibe.every.");
    }

    /** Rhino finds its parts through the thread's class loader, which on threads outside the game cannot see them. */
    private static Context enter() {
        Thread.currentThread().setContextClassLoader(Context.class.getClassLoader());
        return FACTORY.enterContext();
    }

    private static void exit(ClassLoader before) {
        Context.exit();
        Thread.currentThread().setContextClassLoader(before);
    }

    private interface Work { Object run(Context cx); }

    private JsonElement run(int millis, Work work) throws ScriptError {
        until = System.nanoTime() + millis * 1_000_000L;
        ClassLoader before = Thread.currentThread().getContextClassLoader();
        Context cx = enter();
        try {
            cx.putThreadLocal(Sandbox.class, this);
            return json(cx, work.run(cx));
        } catch (RhinoException e) { throw new ScriptError(describe(e)); }
        catch (Stopped e) { throw new ScriptError(e.getMessage()); }
        catch (StackOverflowError e) { throw new ScriptError("The functions call each other too deeply."); }
        catch (OutOfMemoryError e) { stopped = true; throw new ScriptError("The script used too much memory and was stopped."); }
        finally { exit(before); }
    }

    /** Runs the source. The value of its last expression is the result. */
    JsonElement start(String source, int millis) throws ScriptError { return run(millis, cx -> cx.evaluateString(scope, source, name, 1, null)); }

    /** Calls the function a script registered under this number. */
    JsonElement call(int id, String json, int millis) throws ScriptError { return run(millis, cx -> dispatch.call(cx, scope, scope, new Object[]{id, json})); }

    /** Checks the syntax without running anything. */
    static void check(String name, String source) throws ScriptError {
        ClassLoader before = Thread.currentThread().getContextClassLoader();
        Context cx = enter();
        try { cx.compileString(source, name, 1, null); }
        catch (RhinoException e) { throw new ScriptError(describe(e)); }
        catch (StackOverflowError e) { throw new ScriptError("The source is nested too deeply."); }
        finally { exit(before); }
    }

    private JsonElement json(Context cx, Object value) {
        if (value == null || Undefined.isUndefined(value) || value instanceof Function) return JsonNull.INSTANCE;
        Object text = NativeJSON.stringify(cx, scope, value, null, null);
        if (Undefined.isUndefined(text)) return JsonNull.INSTANCE;
        String s = text.toString();
        return s.length() > MAX_JSON ? new com.google.gson.JsonPrimitive("(the result is too large to show)") : JsonParser.parseString(s);
    }

    private static String describe(RhinoException e) {
        StringBuilder sb = new StringBuilder(e.details());
        if (e.lineNumber() > 0) sb.append(" (").append(e.sourceName()).append(" line ").append(e.lineNumber()).append(')');
        if (e.lineSource() != null) sb.append("\n  ").append(e.lineSource().strip());
        String stack = e.getScriptStackTrace().lines().filter(l -> !l.contains("vibecraft:")).limit(6).map(String::strip).reduce("", (a, b) -> a + "\n  " + b);
        return sb.append(stack).toString();
    }
}
