package io.github.green4j.tick.stream;

import io.github.green4j.jelly.JsonParser;
import io.github.green4j.jelly.JsonParserListenerAdapter;
import io.github.green4j.newa.websocket.ClientSession;
import io.github.green4j.newa.websocket.Receiver;

/**
 * What a client sends: {@code {"subscribe":["ACME","BOLT"]}} or {@code {"unsubscribe":["ACME"]}}, read with a
 * green-jelly listener straight from the frame's text.
 */
final class Commands implements Receiver.Text {
    private final InstrumentChannel channel;
    private final ThreadLocal<Listener> listeners = ThreadLocal.withInitial(Listener::new);

    Commands(final InstrumentChannel channel) {
        this.channel = channel;
    }

    @Override
    public void text(final ClientSession session, final CharSequence message, final boolean last) {
        final Listener listener = listeners.get();
        listener.session = session;
        listener.parser.parseAndEoj(message);
    }

    private final class Listener extends JsonParserListenerAdapter {
        private final JsonParser parser = new JsonParser().setListener(this);
        private ClientSession session;
        private boolean subscribe;
        private boolean unsubscribe;

        @Override
        public boolean onObjectMember(final CharSequence name) {
            subscribe = "subscribe".contentEquals(name);
            unsubscribe = "unsubscribe".contentEquals(name);
            return true;
        }

        @Override
        public boolean onStringValue(final CharSequence instrument) {
            if (subscribe) {
                channel.subscribe(session, instrument);
            } else if (unsubscribe) {
                channel.unsubscribe(session, instrument);
            }
            return true;
        }
    }
}
