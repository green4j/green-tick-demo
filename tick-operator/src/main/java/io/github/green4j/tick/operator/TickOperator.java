package io.github.green4j.tick.operator;

import io.fabric8.kubernetes.api.model.ConfigMap;
import io.fabric8.kubernetes.api.model.HasMetadata;
import io.fabric8.kubernetes.api.model.Service;
import io.fabric8.kubernetes.api.model.apps.Deployment;
import io.fabric8.kubernetes.api.model.apps.StatefulSet;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.KubernetesClientBuilder;
import io.github.green4j.kjucon.Operator;
import io.github.green4j.kjucon.ReconcileRequest;
import io.github.green4j.kjucon.compose.Component;
import io.github.green4j.kjucon.compose.CompositionObserver;
import io.github.green4j.kjucon.compose.CompositionReconciler;
import io.github.green4j.kjucon.compose.Readiness;

import java.util.List;
import java.util.concurrent.CountDownLatch;

/**
 * The operator of TickPlatforms, with kjucon, in two levels: a TickPlatform is composed of the custom resources of
 * its parts, and each of those of its Kubernetes objects, by a controller of its own. Every level is applied in
 * dependency order, kept so and reported in the status. It talks to the cluster of the current kubeconfig context.
 */
public final class TickOperator {
    private TickOperator() {
    }

    public static Operator create(final KubernetesClient client, final String namespace) {
        final Operator.Builder builder = Operator.builder()
                .client(client)
                .watchNamespace(namespace)
                .labelDomain(TickPlatform.GROUP);
        final Progress progress = new Progress();
        builder.controller(TickPlatform.class, CompositionReconciler.builder(new TickPlatformComposition())
                .manages(TimeBase.class, TickMeta.class, TickConnector.class, TickAggregator.class,
                        TickStream.class, TickQuery.class)
                .observer(progress).build()).name("tickplatforms");
        builder.controller(TimeBase.class, CompositionReconciler.builder(new TimeBaseComposition())
                .manages(Service.class, StatefulSet.class).observer(progress).build()).name("timebases");
        builder.controller(Discas.class, CompositionReconciler.builder(new DiscasComposition())
                .manages(Service.class, StatefulSet.class, Deployment.class).observer(progress).build())
                .name("discases");
        builder.controller(TickMeta.class, CompositionReconciler.builder(new TickMetaComposition())
                .manages(Service.class, Deployment.class).observer(progress).build()).name("tickmetas");
        builder.controller(TickConnector.class, CompositionReconciler.builder(new TickConnectorComposition())
                .manages(ConfigMap.class, Deployment.class).observer(progress).build()).name("tickconnectors");
        builder.controller(TickAggregator.class, CompositionReconciler.builder(new TickAggregatorComposition())
                .manages(Deployment.class).observer(progress).build()).name("tickaggregators");
        builder.controller(TickStream.class, CompositionReconciler.builder(new TickStreamComposition())
                .manages(Service.class, Deployment.class).observer(progress).build()).name("tickstreams");
        builder.controller(TickQuery.class, CompositionReconciler.builder(new TickQueryComposition())
                .manages(Service.class, Deployment.class).observer(progress).build()).name("tickqueries");
        return builder.build();
    }

    public static void main(final String[] args) throws InterruptedException {
        try (KubernetesClient client = new KubernetesClientBuilder().build()) {
            final String namespace = client.getNamespace() != null ? client.getNamespace() : "default";
            final CountDownLatch stopped = new CountDownLatch(1);
            Runtime.getRuntime().addShutdownHook(new Thread(stopped::countDown));
            try (Operator operator = create(client, namespace)) {
                operator.start();
                System.out.printf("TickOperator on %s, namespace %s%n", client.getMasterUrl(), namespace);
                stopped.await();
            }
        }
    }

    /**
     * Prints what happens to the components of every level: the TickPlatform and each of its parts.
     */
    private static final class Progress implements CompositionObserver {
        @Override
        public void onComponentWaiting(final ReconcileRequest primary,
                                       final Component<?, ?> component,
                                       final List<Component<?, ?>> blockedBy) {
            System.out.printf("  %s: %s waits for %s%n", primary.name(), component, blockedBy);
        }

        @Override
        public void onComponentReadinessChanged(final ReconcileRequest primary,
                                                final Component<?, ?> component,
                                                final Readiness from,
                                                final Readiness to) {
            System.out.printf("  %s: %s %s%n", primary.name(), component, to);
        }

        @Override
        public void onPruned(final ReconcileRequest primary, final HasMetadata object) {
            System.out.printf("  %s: pruned %s/%s%n", primary.name(), object.getKind(), object.getMetadata().getName());
        }

        @Override
        public void onDeleted(final ReconcileRequest primary, final HasMetadata object) {
            System.out.printf("  %s: deleted %s/%s%n", primary.name(), object.getKind(),
                    object.getMetadata().getName());
        }

        @Override
        public void onCompositionReadinessChanged(final ReconcileRequest primary,
                                                  final Readiness from,
                                                  final Readiness to) {
            System.out.printf("%s is %s%n", primary.name(), to);
        }
    }
}
