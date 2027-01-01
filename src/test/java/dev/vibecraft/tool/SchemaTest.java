package dev.vibecraft.tool;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** The messages matter: the AI corrects its call from them. */
class SchemaTest {
    private static final JsonObject SCHEMA = Schema.object().req("at", Schema.pos(), "").opt("count", Schema.integer(1, 64), "").opt("speed", Schema.number(0, 1.5), "").opt("any", Schema.integer(), "")
            .opt("mode", Schema.oneOf("solid", "walls"), "").opt("on", Schema.bool(), "").opt("inner", Schema.any(), "")
            .opt("items", Schema.array(Schema.object().req("id", Schema.string(), "").build(), 2), "").build();

    private static void accept(String json) { assertDoesNotThrow(() -> Schema.validate(SCHEMA, JsonParser.parseString(json), ""), json); }

    private static void refuse(String json, String why) {
        ToolException e = assertThrows(ToolException.class, () -> Schema.validate(SCHEMA, JsonParser.parseString(json), ""), json);
        assertEquals("bad_input", e.code());
        assertEquals("Invalid argument: " + why, e.getMessage());
    }

    @Test void acceptsWhatFits() {
        accept("{at:[1,2,3]}");
        accept("{at:[1.0,-2,3],count:64,speed:1.5,any:2147483647,mode:'walls',on:true,inner:{x:[1,{y:null}]},items:[{id:'a'},{id:''}]}");
    }

    @Test void namesTheField() {
        refuse("[]", "input must be an object");
        refuse("{}", "at is required");
        refuse("{at:null}", "at is required");
        refuse("{at:[1,2]}", "at needs at least 3 items");
        refuse("{at:[1,2,3,4]}", "at has 4 items; the maximum is 3");
        refuse("{at:[1,'2',3]}", "at[1] must be an integer");
        refuse("{at:[1,2.5,3]}", "at[1] must be an integer");
        refuse("{at:[1,2,3],items:[{id:'a'},{}]}", "items[1].id is required");
        refuse("{at:[1,2,3],items:[{id:1}]}", "items[0].id must be a string");
        refuse("{at:[1,2,3],mode:'round'}", "mode must be one of [\"solid\",\"walls\"]");
        refuse("{at:[1,2,3],on:'true'}", "on must be true or false");
        refuse("{at:[1,2,3],inner:3}", "inner must be an object");
        ToolException e = assertThrows(ToolException.class, () -> Schema.validate(SCHEMA, JsonParser.parseString("{at:[1,2,3],cuont:1}"), ""));
        assertTrue(e.getMessage().startsWith("Invalid argument: cuont is not a known argument; allowed: [at, count,"), e.getMessage());
    }

    @Test void numbersStayInTheirRange() {
        refuse("{at:[1,2,3],count:0}", "count must be between 1 and 64");
        refuse("{at:[1,2,3],count:65}", "count must be between 1 and 64");
        refuse("{at:[1,2,3],any:3e9}", "any must be an integer");
        refuse("{at:[1,2,3],speed:1.6}", "speed must be between 0.0 and 1.5");
        refuse("{at:[1,2,3],speed:'fast'}", "speed must be a number");
    }
}
