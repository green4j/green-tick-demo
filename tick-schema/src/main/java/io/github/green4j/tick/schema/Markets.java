package io.github.green4j.tick.schema;

import com.epam.deltix.qsrv.hf.pub.ExchangeCodec;
import com.epam.deltix.qsrv.hf.pub.codec.AlphanumericCodec;

import java.util.Arrays;

/**
 * The name of a market from its code in a message, {@code "COBX"}: decoded once per market, then read by any thread
 * with no lock and no allocation. TimeBase's {@code ExchangeCodec.longToCode} is not used on a path: every call adds
 * an entry to a static map, which is never found again, so the heap grows with every message written.
 */
public final class Markets {
    private static volatile Market[] known = new Market[0];

    private Markets() {
    }

    /**
     * @param code the market of a message, as {@code ExchangeCodec.codeToLong("COBX")} gives it
     * @return its name, the same String every time
     */
    public static String name(final long code) {
        for (final Market market : known) {
            if (market.code == code) {
                return market.name;
            }
        }
        return add(code);
    }

    private static synchronized String add(final long code) {
        final Market[] was = known;
        for (final Market market : was) {
            if (market.code == code) {
                return market.name;
            }
        }
        final String name = new AlphanumericCodec(ExchangeCodec.MAX_LEN).decodeFromLong(code).toString();
        final Market[] now = Arrays.copyOf(was, was.length + 1);
        now[was.length] = new Market(code, name);
        known = now;
        return name;
    }

    private record Market(long code, String name) {
    }
}
