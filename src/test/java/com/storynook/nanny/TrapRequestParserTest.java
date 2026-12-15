package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

class TrapRequestParserTest {

    private static void check(String msg, TrapRequestParser.Kind kind, String name) {
        TrapRequestParser.Request r = TrapRequestParser.parse(msg);
        assertEquals(new TrapRequestParser.Request(kind, name), r, msg);
    }

    @Test void putNamedLittle() { check("Nana, put Alex in the trap", TrapRequestParser.Kind.HOLD, "alex"); }
    @Test void lockHimNoName() { check("lock him in the trap", TrapRequestParser.Kind.HOLD, null); }
    @Test void putMe() { check("put me in the trap", TrapRequestParser.Kind.HOLD, "me"); }
    @Test void putMyself() { check("put myself in the trap", TrapRequestParser.Kind.HOLD, "me"); }
    @Test void timeOutFor() { check("time out for Sam", TrapRequestParser.Kind.HOLD, "sam"); }
    @Test void letNamedOut() { check("Nana let Alex out", TrapRequestParser.Kind.RELEASE, "alex"); }
    @Test void letThemOut() { check("let them out of the trap", TrapRequestParser.Kind.RELEASE, null); }
    @Test void openTheTrap() { check("open the trap", TrapRequestParser.Kind.RELEASE, null); }
    @Test void curlyApostropheIsHandled() { check("Nana, don’t forget: lock Sam in the trap", TrapRequestParser.Kind.HOLD, "sam"); }

    @Test void letMeOut() { check("let me out", TrapRequestParser.Kind.RELEASE, "me"); }
    @Test void pleaseLetMeOut() { check("please let me out", TrapRequestParser.Kind.RELEASE, "me"); }
    @Test void imStuck() { check("I'm stuck", TrapRequestParser.Kind.RELEASE, "me"); }
    @Test void helpImStuck() { check("help I'm stuck", TrapRequestParser.Kind.RELEASE, "me"); }
    @Test void helpIAmStuckCurly() { check("help, I’m stuck!", TrapRequestParser.Kind.RELEASE, "me"); }
    @Test void stuckWithoutIsNothing() { assertNull(TrapRequestParser.parse("the door is stuck")); }

    @Test void fellInATrap() { assertNull(TrapRequestParser.parse("I fell in a trap in the cave")); }
    @Test void breadInChest() { assertNull(TrapRequestParser.parse("put the bread in the chest")); }
    @Test void nullMessage() { assertNull(TrapRequestParser.parse(null)); }
}
