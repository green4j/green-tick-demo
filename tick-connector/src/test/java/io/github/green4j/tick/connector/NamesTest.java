package io.github.green4j.tick.connector;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

class NamesTest {
    private final Names names = new Names("type", "id", "instrument", "price", "size", "time", "bid", "ask", "flags");

    @Test
    void aKnownNameIsTheSameString() {
        final String time = "time";

        assertSame(time, names.of(new StringBuilder("time")));
        assertEquals("instrument", names.of(new StringBuilder("instrument")));
    }

    @Test
    void anythingElseIsEmpty() {
        assertEquals("", names.of("tim"));
        assertEquals("", names.of("times"));
        assertEquals("", names.of("TYPE"));
        assertEquals("", names.of(""));
    }
}
