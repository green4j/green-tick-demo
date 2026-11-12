package io.github.green4j.tick.operator;

import io.fabric8.kubernetes.api.model.Service;
import io.fabric8.kubernetes.api.model.apps.Deployment;
import io.github.green4j.kjucon.InvalidResourceException;
import io.github.green4j.kjucon.ReconcileContext;
import io.github.green4j.kjucon.compose.Composition;
import io.github.green4j.kjucon.compose.CompositionFactory;

/**
 * TickQuery is a Deployment and its Service; it is ready once it answers /v1/help.
 */
public final class TickQueryComposition implements CompositionFactory<TickQuery> {
    static final int PORT = 8082;

    @Override
    public Composition<TickQuery> create(final ReconcileContext<TickQuery> context) {
        final TickQuery.Spec spec = context.primary().getSpec();
        if (spec == null || spec.timebase == null) {
            throw new InvalidResourceException("spec.timebase is required");
        }
        final String name = context.primary().getMetadata().getName();
        final Composition.Builder<TickQuery> queryOf = Composition.builder();
        queryOf.component(name, Service.class, (ctx, meta) -> Workloads.service(meta, PORT, spec.nodePort));
        queryOf.component(name, Deployment.class, (ctx, meta) -> Workloads.deployment(meta, spec.image,
                "tick-query", PORT, Workloads.env("QUERY_HOST", "0.0.0.0", "TIMEBASE_URL", spec.timebase),
                null, Workloads.http("/v1/help", PORT)));
        return queryOf.build();
    }
}
