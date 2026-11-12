package io.github.green4j.tick.operator;

import io.fabric8.kubernetes.api.model.ObjectMeta;
import io.github.green4j.kjucon.InvalidResourceException;
import io.github.green4j.kjucon.ReconcileContext;
import io.github.green4j.kjucon.compose.Component;
import io.github.green4j.kjucon.compose.Composition;
import io.github.green4j.kjucon.compose.CompositionFactory;

import java.util.Locale;

/**
 * What a TickPlatform is made of: not Kubernetes objects but the custom resources of its parts, each composed by
 * its own controller. The TimeBases and TickMeta come first; a TickConnector waits for the day TimeBase and
 * TickMeta, the other services for the day TimeBase. The live settings of the TickConnectors and TickAggregator
 * are in a discas cluster of its own, which the platform only uses: it outlives any platform. A market taken out of the list takes its TickConnector, and
 * everything under it, with it.
 */
public final class TickPlatformComposition implements CompositionFactory<TickPlatform> {
    static final int META_NODE_PORT = 30080;
    static final int STREAM_NODE_PORT = 30081;
    static final int QUERY_NODE_PORT = 30082;

    @Override
    public Composition<TickPlatform> create(final ReconcileContext<TickPlatform> context) {
        return compose(context.primary());
    }

    static Composition<TickPlatform> compose(final TickPlatform platform) {
        final String name = platform.getMetadata().getName();
        final TickPlatform.Spec spec = platform.getSpec() != null ? platform.getSpec() : new TickPlatform.Spec();
        if (spec.getMarkets() == null || spec.getMarkets().isEmpty() || spec.getRate() <= 0) {
            throw new InvalidResourceException("spec.markets must not be empty and spec.rate must be positive");
        }
        final String timebaseUrl = "dxtick://" + name + "-timebase:" + TimeBaseComposition.PORT;
        final String metaUrl = "http://" + name + "-meta:" + TickMetaComposition.PORT;
        final String discasNodes = spec.getDiscas(); // where the live settings are, if anywhere
        final Composition.Builder<TickPlatform> platformOf = Composition.builder();

        final Component<TickPlatform, TimeBase> timebase = platformOf.component(name + "-timebase",
                TimeBase.class, (ctx, meta) -> timebase(meta, spec));
        platformOf.component(name + "-timebase-history", TimeBase.class, // where end of day writes the days
                (ctx, meta) -> timebase(meta, spec));
        final Component<TickPlatform, TickMeta> meta = platformOf.component(name + "-meta", TickMeta.class,
                (ctx, m) -> tickMeta(m, spec));

        for (final String market : spec.getMarkets()) {
            platformOf.component(name + "-connector-" + market.toLowerCase(Locale.ROOT), TickConnector.class,
                            (ctx, m) -> connector(m, spec, market, metaUrl, timebaseUrl, discasNodes))
                    .dependsOn(timebase, meta); // applied once they are Ready
        }
        platformOf.component(name + "-aggregator", TickAggregator.class,
                (ctx, m) -> aggregator(m, spec, timebaseUrl, discasNodes)).dependsOn(timebase);
        platformOf.component(name + "-stream", TickStream.class,
                (ctx, m) -> stream(m, spec, timebaseUrl)).dependsOn(timebase);
        platformOf.component(name + "-query", TickQuery.class,
                (ctx, m) -> query(m, spec, timebaseUrl)).dependsOn(timebase);
        return platformOf.build();
    }

    private static TimeBase timebase(final ObjectMeta meta, final TickPlatform.Spec spec) {
        final TimeBase timebase = new TimeBase();
        timebase.setMetadata(meta);
        timebase.setSpec(new TimeBase.Spec());
        timebase.getSpec().image = spec.getTimebaseImage();
        return timebase;
    }

    private static TickMeta tickMeta(final ObjectMeta meta, final TickPlatform.Spec spec) {
        final TickMeta tickMeta = new TickMeta();
        tickMeta.setMetadata(meta);
        tickMeta.setSpec(new TickMeta.Spec());
        tickMeta.getSpec().image = spec.getImage();
        tickMeta.getSpec().nodePort = META_NODE_PORT;
        return tickMeta;
    }

    static TickConnector connector(final ObjectMeta meta, final TickPlatform.Spec spec, final String market,
                                   final String metaUrl, final String timebaseUrl, final String discasNodes) {
        final TickConnector connector = new TickConnector();
        connector.setMetadata(meta);
        connector.setSpec(new TickConnector.Spec());
        connector.getSpec().image = spec.getImage();
        connector.getSpec().market = market;
        connector.getSpec().rate = spec.getRate();
        connector.getSpec().meta = metaUrl;
        connector.getSpec().timebase = timebaseUrl;
        connector.getSpec().discas = discasNodes;
        return connector;
    }

    private static TickAggregator aggregator(final ObjectMeta meta, final TickPlatform.Spec spec,
                                             final String timebaseUrl, final String discasNodes) {
        final TickAggregator aggregator = new TickAggregator();
        aggregator.setMetadata(meta);
        aggregator.setSpec(new TickAggregator.Spec());
        aggregator.getSpec().image = spec.getImage();
        aggregator.getSpec().timebase = timebaseUrl;
        aggregator.getSpec().discas = discasNodes;
        return aggregator;
    }

    private static TickStream stream(final ObjectMeta meta, final TickPlatform.Spec spec, final String timebaseUrl) {
        final TickStream stream = new TickStream();
        stream.setMetadata(meta);
        stream.setSpec(new TickStream.Spec());
        stream.getSpec().image = spec.getImage();
        stream.getSpec().timebase = timebaseUrl;
        stream.getSpec().nodePort = STREAM_NODE_PORT;
        return stream;
    }

    private static TickQuery query(final ObjectMeta meta, final TickPlatform.Spec spec, final String timebaseUrl) {
        final TickQuery query = new TickQuery();
        query.setMetadata(meta);
        query.setSpec(new TickQuery.Spec());
        query.getSpec().image = spec.getImage();
        query.getSpec().timebase = timebaseUrl;
        query.getSpec().nodePort = QUERY_NODE_PORT;
        return query;
    }
}
