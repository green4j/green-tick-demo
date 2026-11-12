package io.github.green4j.tick.schema;

import io.github.green4j.discas.client.DisCasClient;
import io.github.green4j.discas.client.DisCasClientFactory;
import io.github.green4j.discas.client.KeyWatch;
import io.github.green4j.discas.client.Version;
import io.github.green4j.discas.client.WatchListener;
import io.github.green4j.discas.client.WatchResult;
import io.github.green4j.discas.client.transport.TcpClientBootstrap;
import io.github.green4j.discas.common.cli.config.ConfigSupport;
import io.github.green4j.discas.common.client.ClientTransportConfig;
import io.github.green4j.discas.common.client.ReadConsistency;
import io.github.green4j.discas.common.identity.ClientId;

import java.nio.charset.StandardCharsets;
import java.util.function.LongConsumer;

/**
 * A setting that changes while a service runs, with no restart: the key {@code ticks/config/<name>} in discas,
 * watched. With no value there, or with no discas at all ({@code DISCAS_NODES} unset), the service keeps the value
 * it started with.
 */
public final class LiveSetting implements AutoCloseable {
    public static final String PREFIX = "ticks/config/";
    static final String NODES = System.getenv("DISCAS_NODES"); // 0=host:7002,1=host:7002,2=host:7002

    private final DisCasClient client;
    private final KeyWatch watch;

    private LiveSetting(final DisCasClient client, final KeyWatch watch) {
        this.client = client;
        this.watch = watch;
    }

    /**
     * @param initial  the value the service started with, applied again when the key is deleted
     * @param onChange called on the client's thread with every new value; must not block
     * @return what stops the watch, or null with no discas
     */
    public static LiveSetting watch(final String name, final String clientId, final long initial,
                                    final LongConsumer onChange) {
        if (NODES == null || NODES.isBlank()) {
            return null;
        }
        final DisCasClient client = DisCasClientFactory.create(ClientId.of(clientId),
                new TcpClientBootstrap(ConfigSupport.parseMembers(NODES, "nodes"), ClientTransportConfig.defaults()));
        final String key = PREFIX + name;
        final KeyWatch watch = client.watch(key, Version.INITIAL, ReadConsistency.LINEARIZABLE, new WatchListener() {
            @Override
            public void changed(final WatchResult result) {
                if (result.value() == null) {
                    onChange.accept(initial);
                    return;
                }
                final String text = StandardCharsets.UTF_8.decode(result.value().duplicate()).toString().trim();
                try {
                    onChange.accept(Long.parseLong(text));
                } catch (final NumberFormatException notANumber) {
                    System.out.printf("%s: \"%s\" is not a number, ignored%n", key, text);
                }
            }

            @Override
            public void failed(final Throwable cause) {
                System.out.printf("%s: the watch stopped: %s%n", key, cause);
            }
        });
        return new LiveSetting(client, watch);
    }

    @Override
    public void close() {
        watch.close();
        client.close();
    }
}
