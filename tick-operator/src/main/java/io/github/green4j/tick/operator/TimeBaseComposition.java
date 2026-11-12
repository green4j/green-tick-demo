package io.github.green4j.tick.operator;

import io.fabric8.kubernetes.api.model.ContainerBuilder;
import io.fabric8.kubernetes.api.model.ObjectMeta;
import io.fabric8.kubernetes.api.model.Quantity;
import io.fabric8.kubernetes.api.model.Service;
import io.fabric8.kubernetes.api.model.apps.StatefulSet;
import io.fabric8.kubernetes.api.model.apps.StatefulSetBuilder;
import io.github.green4j.kjucon.ReconcileContext;
import io.github.green4j.kjucon.compose.Composition;
import io.github.green4j.kjucon.compose.CompositionFactory;

/**
 * A TimeBase is a StatefulSet with a volume of its own, and its Service. It is ready once it accepts connections.
 */
public final class TimeBaseComposition implements CompositionFactory<TimeBase> {
    static final int PORT = 8011;
    static final String JAVA_OPTS = "-Xmx512m";

    @Override
    public Composition<TimeBase> create(final ReconcileContext<TimeBase> context) {
        return compose(context.primary());
    }

    static Composition<TimeBase> compose(final TimeBase timebase) {
        final TimeBase.Spec spec = timebase.getSpec() != null ? timebase.getSpec() : new TimeBase.Spec();
        final String name = timebase.getMetadata().getName();
        final Composition.Builder<TimeBase> timebaseOf = Composition.builder();
        timebaseOf.component(name, Service.class, (ctx, meta) -> Workloads.service(meta, PORT, 0));
        timebaseOf.component(name, StatefulSet.class, (ctx, meta) -> statefulSet(meta, spec));
        return timebaseOf.build();
    }

    private static StatefulSet statefulSet(final ObjectMeta meta, final TimeBase.Spec spec) {
        return new StatefulSetBuilder()
                .withMetadata(meta)
                .withNewSpec()
                .withServiceName(meta.getName())
                .withReplicas(1)
                .withNewSelector().addToMatchLabels("app", meta.getName()).endSelector()
                .withNewTemplate()
                .withNewMetadata().addToLabels("app", meta.getName()).endMetadata()
                .withNewSpec()
                .addToContainers(new ContainerBuilder()
                        .withName("timebase")
                        .withImage(spec.image)
                        .addNewEnv().withName("JAVA_OPTS").withValue(JAVA_OPTS).endEnv()
                        .addNewPort().withContainerPort(PORT).endPort()
                        .withReadinessProbe(Workloads.tcp(PORT))
                        .addNewVolumeMount().withName("home").withMountPath("/timebase-home").endVolumeMount()
                        .build())
                .endSpec()
                .endTemplate()
                .addNewVolumeClaimTemplate()
                .withNewMetadata().withName("home").endMetadata()
                .withNewSpec()
                .withAccessModes("ReadWriteOnce")
                .withNewResources().addToRequests("storage", new Quantity("1Gi")).endResources()
                .endSpec()
                .endVolumeClaimTemplate()
                .withNewPersistentVolumeClaimRetentionPolicy() // the days go with their TimeBase
                .withWhenDeleted("Delete")
                .withWhenScaled("Retain")
                .endPersistentVolumeClaimRetentionPolicy()
                .endSpec()
                .build();
    }
}
