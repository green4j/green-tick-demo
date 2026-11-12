package io.github.green4j.tick.operator;

import io.fabric8.kubernetes.api.model.EnvVar;
import io.fabric8.kubernetes.api.model.apps.Deployment;
import io.github.green4j.kjucon.InvalidResourceException;
import io.github.green4j.kjucon.ReconcileContext;
import io.github.green4j.kjucon.compose.Composition;
import io.github.green4j.kjucon.compose.CompositionFactory;

import java.util.List;

/**
 * TickAggregator is a Deployment: it serves nothing, so it has no Service.
 */
public final class TickAggregatorComposition implements CompositionFactory<TickAggregator> {

    @Override
    public Composition<TickAggregator> create(final ReconcileContext<TickAggregator> context) {
        final TickAggregator.Spec spec = context.primary().getSpec();
        if (spec == null || spec.timebase == null) {
            throw new InvalidResourceException("spec.timebase is required");
        }
        final String name = context.primary().getMetadata().getName();
        final Composition.Builder<TickAggregator> aggregatorOf = Composition.builder();
        final List<EnvVar> env = Workloads.env("TIMEBASE_URL", spec.timebase);
        if (spec.discas != null) {
            env.add(new EnvVar("DISCAS_NODES", spec.discas, null));
        }
        aggregatorOf.component(name, Deployment.class, (ctx, meta) -> Workloads.deployment(meta, spec.image,
                "tick-aggregator", null, env, null, null));
        return aggregatorOf.build();
    }
}
