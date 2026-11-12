package io.github.green4j.tick.operator;

import io.fabric8.kubernetes.api.model.ConfigMap;
import io.fabric8.kubernetes.api.model.ConfigMapBuilder;
import io.fabric8.kubernetes.api.model.EnvVar;
import io.fabric8.kubernetes.api.model.ObjectMeta;
import io.fabric8.kubernetes.api.model.apps.Deployment;
import io.github.green4j.kjucon.InvalidResourceException;
import io.github.green4j.kjucon.ReconcileContext;
import io.github.green4j.kjucon.compose.Component;
import io.github.green4j.kjucon.compose.Composition;
import io.github.green4j.kjucon.compose.CompositionFactory;

import java.util.List;

/**
 * A TickConnector is a ConfigMap with the rate of its market and a Deployment reading it: a new rate rolls the
 * pods of this TickConnector, and of nothing else.
 */
public final class TickConnectorComposition implements CompositionFactory<TickConnector> {

    @Override
    public Composition<TickConnector> create(final ReconcileContext<TickConnector> context) {
        return compose(context.primary());
    }

    static Composition<TickConnector> compose(final TickConnector connector) {
        final TickConnector.Spec spec = connector.getSpec();
        if (spec == null || spec.market == null || spec.meta == null || spec.timebase == null || spec.rate <= 0) {
            throw new InvalidResourceException("spec.market, spec.meta and spec.timebase are required, "
                    + "spec.rate must be positive");
        }
        final String name = connector.getMetadata().getName();
        final Composition.Builder<TickConnector> connectorOf = Composition.builder();
        final Component<TickConnector, ConfigMap> config = connectorOf.component(name + "-config", ConfigMap.class,
                (ctx, meta) -> rate(meta, spec));
        connectorOf.component(name, Deployment.class, (ctx, meta) -> deployment(meta, spec, name + "-config"))
                .rolloutOn(config); // a hash of the ConfigMap on the pod template
        return connectorOf.build();
    }

    private static ConfigMap rate(final ObjectMeta meta, final TickConnector.Spec spec) {
        return new ConfigMapBuilder().withMetadata(meta).addToData("RATE", Integer.toString(spec.rate)).build();
    }

    static Deployment deployment(final ObjectMeta meta, final TickConnector.Spec spec, final String config) {
        final List<EnvVar> env =
                Workloads.env("MARKET", spec.market, "META_URL", spec.meta, "TIMEBASE_URL", spec.timebase);
        if (spec.discas != null) {
            env.add(new EnvVar("DISCAS_NODES", spec.discas, null));
        }
        return Workloads.deployment(meta, spec.image, "tick-connector", null, env, config, null);
    }
}
