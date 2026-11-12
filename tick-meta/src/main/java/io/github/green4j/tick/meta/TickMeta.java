package io.github.green4j.tick.meta;

import io.github.green4j.newa.lang.Life;
import io.github.green4j.newa.rest.RestApi;
import io.github.green4j.newa.rest.RestApiBuilder;
import io.github.green4j.newa.rest.RestServer;
import io.github.green4j.newa.rest.handles.JsonHelp;
import io.github.green4j.newa.rest.handles.JsonJvmInfo;
import io.github.green4j.newa.rest.handles.JsonJvmThreadDump;
import io.github.green4j.newa.server.NettyServer;

/**
 * The metadata service: the markets and the instruments, hard-coded. This file is the whole service: newa
 * builds the API from the handlers below, and each handler writes its JSON straight into the response buffer.
 */
public final class TickMeta {
    record Market(String id, String name) {
    }

    static final Market[] MARKETS = {
            new Market("COBX", "Cobalt Exchange"),
            new Market("TTNX", "Titanium Exchange"),
    };

    static final String[] INSTRUMENTS = {
            "ACME", "BOLT", "CRUX", "DYNA", "EMBR", "FLUX", "GRID", "HALO", "IONX", "JADE",
    };

    static final String HOST = System.getenv().getOrDefault("META_HOST", "127.0.0.1");
    static final int PORT = Integer.parseInt(System.getenv().getOrDefault("META_PORT", "8080"));

    private TickMeta() {
    }

    public static RestApi api() {
        final RestApiBuilder api = new RestApiBuilder("TickMeta", "Markets and instruments", 1, "0.0.1");

        api.getJson("/health", (context, out) -> {
            out.startObject();
            out.objectMember("status");
            out.stringValue("UP");
            out.endObject();
        });
        api.root().getJson("/jvm", new JsonJvmInfo()).withDescription("The JVM: memory, CPU, collectors.");
        api.root().getJson("/jvm/threads", new JsonJvmThreadDump()).withDescription("Every thread and its stack.");

        api.getJson("/markets", (context, out) -> {
            out.startArray();
            for (final Market market : MARKETS) {
                out.startObject();
                out.objectMember("id");
                out.stringValue(market.id());
                out.objectMember("name");
                out.stringValue(market.name());
                out.endObject();
            }
            out.endArray();
        });

        api.getJson("/instruments", (context, out) -> {
            out.startArray();
            for (final String instrument : INSTRUMENTS) {
                out.stringValue(instrument);
            }
            out.endArray();
        });

        return api.buildWithHelp(JsonHelp.factory());
    }

    public static NettyServer start(final String host, final int port) throws InterruptedException {
        return RestServer.start(api(), host, port);
    }

    public static void main(final String[] args) throws Exception {
        new Life().run(() -> {
            final NettyServer server = start(HOST, PORT);
            System.out.printf("TickMeta on http://%s:%d/v1/help%n", HOST, server.port());
            return server;
        });
    }
}
