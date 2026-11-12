package io.github.green4j.tick.schema;

import com.epam.deltix.qsrv.hf.pub.ExchangeCodec;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

class MarketsTest {
    @Test
    void decodesAMarketOnceAndGivesTheSameNameEveryTime() {
        final long cobx = ExchangeCodec.codeToLong("COBX");
        final long ttnx = ExchangeCodec.codeToLong("TTNX");

        final String first = Markets.name(cobx);

        assertEquals("COBX", first);
        assertEquals("TTNX", Markets.name(ttnx));
        assertSame(first, Markets.name(cobx));
    }
}
