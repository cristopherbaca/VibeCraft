package dev.vibecraft.script;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import static org.junit.jupiter.api.Assertions.*;

class SandboxTest {
    private static String run(String source) throws Exception { return new Sandbox("t", (kind, json) -> "{\"value\":null}").start(source, 300).toString(); }

    @Test void runsModernJavaScript() throws Exception {
        assertEquals("{\"a\":[2,4],\"b\":\"x1\"}", run("const f = ({n}) => n * 2; let m = new Map([['k', 1]]); ({a: [1, 2].map(n => f({n})), b: `x${m.get('k')}`})"));
    }

    @Test void hasNoWayToJava() throws Exception {
        assertEquals("[]", run("['java','javax','org','com','edu','net','Packages','JavaAdapter','JavaImporter','getClass','importClass','load','print','quit','require','process'].filter(n => typeof globalThis[n] !== 'undefined')"));
        for (String way : new String[]{"vibe.call.getClass()", "(function(){}).constructor('return Packages')()", "vibe.log.constructor('return this')().java.lang", "new Error().stack.getClass()", "Object.getPrototypeOf(vibe.call).getClass()"})
            assertThrows(Sandbox.ScriptError.class, () -> run(way), way);
        assertEquals("[]", run("var found = []; try { vibe.call('x', {a: 10n}) } catch (e) { for (var k of ['javaException', 'rhinoException']) if (e[k] !== undefined) found.push(k) } found"));
    }

    @Test void theApiCannotBeReplaced() throws Exception { assertEquals("\"function\"", run("try { vibe.call = 1 } catch (e) {} try { vibe = 2 } catch (e) {} typeof vibe.call")); }

    @Test @Timeout(20) void everyLoopEnds() {
        for (String loop : new String[]{"while (true) {}", "for (;;) try { throw 1 } catch (e) {}", "while (true) try { for (;;); } finally { continue }", "[3, 1, 2].sort(() => { while (true); })", "/^(a+)+$/.test('a'.repeat(40) + 'b')",
                "function f() { try { f() } finally { f() } } f()", "function* g() { while (true) yield 1 } for (var x of g()) ;", "var s = 'x'; while (true) s += s.length"})
            assertThrows(Sandbox.ScriptError.class, () -> run(loop), loop);
    }
}
