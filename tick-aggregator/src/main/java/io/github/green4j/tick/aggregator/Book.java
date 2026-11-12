package io.github.green4j.tick.aggregator;

import com.epam.deltix.dfp.Decimal;
import com.epam.deltix.dfp.Decimal64Utils;
import io.github.green4j.tick.schema.ConsolidatedQuote;
import io.github.green4j.tick.schema.Quote;

/**
 * The latest quote of one instrument on every market, and the consolidated best of them: the highest bid and the
 * lowest ask across the markets.
 */
final class Book {
    private static final int MAX_MARKETS = 8;

    private final long[] markets = new long[MAX_MARKETS];
    private final @Decimal long[] bids = new long[MAX_MARKETS];
    private final @Decimal long[] asks = new long[MAX_MARKETS];
    private int marketCount;

    private int bestBid = -1; // the index of the market with the best bid
    private int bestAsk = -1;

    /**
     * @return {@code true} if the consolidated quote has changed
     */
    boolean onQuote(final Quote quote) {
        final int m = indexOf(quote.getMarket());
        bids[m] = quote.getBid();
        asks[m] = quote.getAsk();

        @Decimal final long bid = bestBid < 0 ? Decimal64Utils.ZERO : bids[bestBid];
        @Decimal final long ask = bestAsk < 0 ? Decimal64Utils.ZERO : asks[bestAsk];
        final int bidMarket = bestBid;
        final int askMarket = bestAsk;

        bestBid = 0;
        bestAsk = 0;
        for (int i = 1; i < marketCount; i++) {
            if (Decimal64Utils.compareTo(bids[i], bids[bestBid]) > 0) {
                bestBid = i;
            }
            if (Decimal64Utils.compareTo(asks[i], asks[bestAsk]) < 0) {
                bestAsk = i;
            }
        }
        return bestBid != bidMarket || bestAsk != askMarket
                || Decimal64Utils.compareTo(bids[bestBid], bid) != 0
                || Decimal64Utils.compareTo(asks[bestAsk], ask) != 0;
    }

    void writeTo(final ConsolidatedQuote out) {
        out.setBid(bids[bestBid]);
        out.setBidMarket(markets[bestBid]);
        out.setAsk(asks[bestAsk]);
        out.setAskMarket(markets[bestAsk]);
        out.setSpread(Decimal64Utils.subtract(asks[bestAsk], bids[bestBid]));
    }

    private int indexOf(final long market) {
        for (int i = 0; i < marketCount; i++) {
            if (markets[i] == market) {
                return i;
            }
        }
        markets[marketCount] = market;
        return marketCount++;
    }
}
