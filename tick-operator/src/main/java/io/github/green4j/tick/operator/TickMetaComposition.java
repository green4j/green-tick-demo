package io.github.green4j.tick.operator;

import io.fabric8.kubernetes.api.model.Service;
import io.fabric8.kubernetes.api.model.apps.Deployment;
import io.github.green4j.kjucon.ReconcileContext;
import io.github.green4j.kjucon.compose.Composition;
import io.github.green4j.kjucon.compose.CompositionFactory;

/**
 * TickMeta is a Deployment and its Service; it is ready once it answers /v1/health.
 */
public final class TickMetaComposition implements CompositionFactory<TickMeta> {
    static final int PORT = 8080;

    @Override
    public Composition<TickMeta> create(final ReconcileContext<TickMeta> context) {
        final TickMeta.Spec spec = context.primary().getSpec() != null
                ? context.primary().getSpec() : new TickMeta.Spec();
        final String name = context.primary().getMetadata().getName();
        final Composition.Builder<TickMeta> metaOf = Composition.builder();
        metaOf.component(name, Service.class, (ctx, meta) -> Workloads.service(meta, PORT, spec.nodePort));
        metaOf.component(name, Deployment.class, (ctx, meta) -> Workloads.deployment(meta, spec.image, "tick-meta",
                PORT, Workloads.env("META_HOST", "0.0.0.0"), null, Workloads.http("/v1/health", PORT)));
        return metaOf.build();
    }
}
