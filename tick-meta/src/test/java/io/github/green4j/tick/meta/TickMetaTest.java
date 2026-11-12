package io.github.green4j.tick.meta;

import io.github.green4j.newa.server.NettyServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TickMetaTest {
    private static NettyServer server;
    private static HttpClient client;

    @BeforeAll
    static void start() throws InterruptedException {
        server = TickMeta.start("127.0.0.1", 0);
        client = HttpClient.newHttpClient();
    }

    @AfterAll
    static void stop() throws Exception {
        client.close();
        server.close();
    }

    @Test
    void healthIsUp() throws Exception {
        assertEquals("{\"status\":\"UP\"}", get("/v1/health"));
    }

    @Test
    void theJvmAndItsThreadsAreShown() throws Exception {
        assertTrue(get("/jvm").contains("\"heap\""), "/jvm");
        assertTrue(get("/jvm/threads").contains("\"threads\""), "/jvm/threads");
    }

    @Test
    void apiDescribesItself() throws Exception {
        final String help = get(TickMeta.api().helpPath());

        assertTrue(help.contains("markets") && help.contains("instruments"), help);
    }

    @Test
    void listsTheMarkets() throws Exception {
        assertEquals("[{\"id\":\"COBX\",\"name\":\"Cobalt Exchange\"},{\"id\":\"TTNX\",\"name\":\"Titanium Exchange\"}]",
                get("/v1/markets"));
    }

    @Test
    void listsTheInstruments() throws Exception {
        assertEquals("[\"ACME\",\"BOLT\",\"CRUX\",\"DYNA\",\"EMBR\",\"FLUX\",\"GRID\",\"HALO\",\"IONX\",\"JADE\"]",
                get("/v1/instruments"));
    }

    private static String get(final String path) throws Exception {
        return client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + server.port() + path)).build(),
                HttpResponse.BodyHandlers.ofString()).body();
    }
}
