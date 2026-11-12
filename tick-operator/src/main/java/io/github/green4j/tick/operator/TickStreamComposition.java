package io.github.green4j.tick.operator;

import io.fabric8.kubernetes.api.model.Service;
import io.fabric8.kubernetes.api.model.apps.Deployment;
import io.github.green4j.kjucon.InvalidResourceException;
import io.github.green4j.kjucon.ReconcileContext;
import io.github.green4j.kjucon.compose.Composition;
import io.github.green4j.kjucon.compose.CompositionFactory;

/**
 * TickStream is a Deployment and its Service; it is ready once it accepts WebSocket connections.
 */
public final class TickStreamComposition implements CompositionFactory<TickStream> {
    static final int PORT = 8081;

    @Override
    public Composition<TickStream> create(final ReconcileContext<TickStream> context) {
        final TickStream.Spec spec = context.primary().getSpec();
        if (spec == null || spec.timebase == null) {
            throw new InvalidResourceException("spec.timebase is required");
        }
        final String name = context.primary().getMetadata().getName();
        final Composition.Builder<TickStream> streamOf = Composition.builder();
        streamOf.component(name, Service.class, (ctx, meta) -> Workloads.service(meta, PORT, spec.nodePort));
        streamOf.component(name, Deployment.class, (ctx, meta) -> Workloads.deployment(meta, spec.image,
                "tick-stream", PORT, Workloads.env("STREAM_HOST", "0.0.0.0", "TIMEBASE_URL", spec.timebase),
                null, Workloads.tcp(PORT)));
        return streamOf.build();
    }
}
