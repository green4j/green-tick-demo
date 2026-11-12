package io.github.green4j.tick.stream;

import io.github.green4j.newa.websocket.ClientSession;
import io.github.green4j.newa.websocket.subscriptions.Channel;
import io.github.green4j.newa.websocket.subscriptions.EntitySubscriptions;
import io.netty.buffer.ByteBuf;

/**
 * The subscriptions by instrument. The snapshot of an instrument is the latest consolidated quote and the latest
 * bar, kept as the frames they were sent as; trades are events and have no snapshot.
 * <p>
 * One thread publishes, the reader of TimeBase, but a snapshot is sent on the event loop of the session that
 * subscribes. The lock of an instrument is between the two: a frame the reader releases while a subscriber retains
 * it would go back to the pool under the subscriber's feet. It guards only the swap of a frame and the taking of a
 * reference to it; the release, the fan-out and the sending of the snapshot are outside, so neither side waits for
 * the other's I/O.
 */
final class InstrumentChannel extends Channel<InstrumentChannel.Instrument> {
    @Override
    protected Instrument newEntitySubscriptions(final String instrument) {
        return new Instrument(instrument);
    }

    static final class Instrument extends EntitySubscriptions {
        private ByteBuf lastQuote;
        private ByteBuf lastBar;

        Instrument(final String instrument) {
            super(instrument);
        }

        void publishQuote(final ByteBuf frame) {
            final ByteBuf replaced;
            synchronized (this) { // the state first...
                replaced = lastQuote;
                lastQuote = frame;
            }
            release(replaced); // no subscriber can take it any more
            publishText(frame); // ...then the fan-out; the frame stays the snapshot
        }

        void publishBar(final ByteBuf frame) {
            final ByteBuf replaced;
            synchronized (this) {
                replaced = lastBar;
                lastBar = frame;
            }
            release(replaced);
            publishText(frame);
        }

        void publishTrade(final ByteBuf frame) {
            publishTextAndRelease(frame);
        }

        @Override
        protected void onClientSessionSubscribed(final ClientSession session, final long publicationSequence) {
            final ByteBuf quote;
            final ByteBuf bar;
            synchronized (this) {
                quote = lastQuote != null ? lastQuote.retainedDuplicate() : null;
                bar = lastBar != null ? lastBar.retainedDuplicate() : null;
            }
            // still on the event loop of the session: an update the reader sends it now is queued behind this
            if (quote != null) {
                session.sendText(quote);
            }
            if (bar != null) {
                session.sendText(bar);
            }
        }

        @Override
        protected synchronized void onClosed() {
            release(lastQuote);
            release(lastBar);
            lastQuote = null;
            lastBar = null;
        }

        private static void release(final ByteBuf frame) {
            if (frame != null) {
                frame.release();
            }
        }
    }
}
