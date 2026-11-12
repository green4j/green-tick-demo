package io.github.green4j.tick.operator;

import io.fabric8.kubernetes.api.model.ContainerBuilder;
import io.fabric8.kubernetes.api.model.EnvVar;
import io.fabric8.kubernetes.api.model.EnvVarBuilder;
import io.fabric8.kubernetes.api.model.ObjectMeta;
import io.fabric8.kubernetes.api.model.Quantity;
import io.fabric8.kubernetes.api.model.Service;
import io.fabric8.kubernetes.api.model.ServiceBuilder;
import io.fabric8.kubernetes.api.model.apps.Deployment;
import io.fabric8.kubernetes.api.model.apps.DeploymentBuilder;
import io.fabric8.kubernetes.api.model.apps.StatefulSet;
import io.fabric8.kubernetes.api.model.apps.StatefulSetBuilder;
import io.github.green4j.kjucon.InvalidResourceException;
import io.github.green4j.kjucon.ReconcileContext;
import io.github.green4j.kjucon.compose.Component;
import io.github.green4j.kjucon.compose.Composition;
import io.github.green4j.kjucon.compose.CompositionFactory;

import java.util.ArrayList;
import java.util.List;

/**
 * A discas cluster is a StatefulSet of its nodes, all started at once, each with a volume of its own and a stable
 * name through a headless Service, and an HTTP agent for callers off the JVM. A node is ready once it serves with
 * a quorum.
 */
public final class DiscasComposition implements CompositionFactory<Discas> {
    static final int PEER_PORT = 7001;
    static final int CLIENT_PORT = 7002;
    static final int OBSERVABILITY_PORT = 9600;
    static final int AGENT_PORT = 8500;

    @Override
    public Composition<Discas> create(final ReconcileContext<Discas> context) {
        return compose(context.primary());
    }

    static Composition<Discas> compose(final Discas discas) {
        final Discas.Spec spec = discas.getSpec() != null ? discas.getSpec() : new Discas.Spec();
        if (spec.nodes < 1) {
            throw new InvalidResourceException("spec.nodes must be positive");
        }
        final String name = discas.getMetadata().getName();
        final Composition.Builder<Discas> discasOf = Composition.builder();
        discasOf.component(name, Service.class, (ctx, meta) -> headless(meta));
        final Component<Discas, StatefulSet> nodes = discasOf.component(name, StatefulSet.class,
                (ctx, meta) -> nodes(meta, spec));
        final String agent = name + "-agent";
        discasOf.component(agent, Service.class, (ctx, meta) -> Workloads.service(meta, AGENT_PORT, spec.nodePort));
        discasOf.component(agent, Deployment.class, (ctx, meta) -> agent(meta, spec, name))
                .dependsOn(nodes);
        return discasOf.build();
    }

    /**
     * @return {@code 0=name-0.name:port,1=name-1.name:port,...}: every node, by its stable name
     */
    static String members(final String name, final int nodes, final int port) {
        final List<String> members = new ArrayList<>();
        for (int i = 0; i < nodes; i++) {
            members.add(i + "=" + name + "-" + i + "." + name + ":" + port);
        }
        return String.join(",", members);
    }

    private static Service headless(final ObjectMeta meta) {
        return new ServiceBuilder().withMetadata(meta)
                .withNewSpec()
                .withClusterIP("None")
                .withPublishNotReadyAddresses(true) // the nodes find each other before they are ready
                .addToSelector("app", meta.getName())
                .addNewPort().withName("peer").withPort(PEER_PORT).endPort()
                .addNewPort().withName("client").withPort(CLIENT_PORT).endPort()
                .endSpec()
                .build();
    }

    private static StatefulSet nodes(final ObjectMeta meta, final Discas.Spec spec) {
        final String name = meta.getName();
        final EnvVar nodeId = new EnvVarBuilder().withName("DISCAS_NODE_ID").withNewValueFrom()
                .withNewFieldRef().withFieldPath("metadata.labels['apps.kubernetes.io/pod-index']").endFieldRef()
                .endValueFrom().build();
        return new StatefulSetBuilder()
                .withMetadata(meta)
                .withNewSpec()
                .withServiceName(name)
                .withReplicas(spec.nodes)
                .withPodManagementPolicy("Parallel") // a new cluster needs every member to start
                .withNewSelector().addToMatchLabels("app", name).endSelector()
                .withNewTemplate()
                .withNewMetadata().addToLabels("app", name).endMetadata()
                .withNewSpec()
                .withNewSecurityContext().withFsGroup(1000L).endSecurityContext()
                .addToContainers(new ContainerBuilder()
                        .withName("discas")
                        .withImage(spec.image)
                        .withArgs("node")
                        .withEnv(nodeId,
                                new EnvVar("DISCAS_CLUSTER_ID", name, null),
                                new EnvVar("DISCAS_MEMBERS", members(name, spec.nodes, PEER_PORT), null),
                                new EnvVar("JAVA_OPTS", "-Xmx128m", null))
                        .addNewPort().withName("peer").withContainerPort(PEER_PORT).endPort()
                        .addNewPort().withName("client").withContainerPort(CLIENT_PORT).endPort()
                        .withReadinessProbe(Workloads.http("/ready", OBSERVABILITY_PORT))
                        .addNewVolumeMount().withName("data").withMountPath("/var/lib/discas").endVolumeMount()
                        .build())
                .endSpec()
                .endTemplate()
                .addNewVolumeClaimTemplate()
                .withNewMetadata().withName("data").endMetadata()
                .withNewSpec()
                .withAccessModes("ReadWriteOnce")
                .withNewResources().addToRequests("storage", new Quantity("100Mi")).endResources()
                .endSpec()
                .endVolumeClaimTemplate()
                .withNewPersistentVolumeClaimRetentionPolicy() // a demo: the cluster goes with its resource
                .withWhenDeleted("Delete")
                .withWhenScaled("Retain")
                .endPersistentVolumeClaimRetentionPolicy()
                .endSpec()
                .build();
    }

    private static Deployment agent(final ObjectMeta meta, final Discas.Spec spec, final String cluster) {
        return new DeploymentBuilder()
                .withMetadata(meta)
                .withNewSpec()
                .withReplicas(1)
                .withNewSelector().addToMatchLabels("app", meta.getName()).endSelector()
                .withNewTemplate()
                .withNewMetadata().addToLabels("app", meta.getName()).endMetadata()
                .withNewSpec()
                .addToContainers(new ContainerBuilder()
                        .withName("agent")
                        .withImage(spec.image)
                        .withArgs("agent")
                        .withEnv(new EnvVar("DISCAS_NODES", members(cluster, spec.nodes, CLIENT_PORT), null),
                                new EnvVar("DISCAS_CLIENT_ID", meta.getName(), null),
                                new EnvVar("DISCAS_HTTP_BIND", "0.0.0.0:" + AGENT_PORT, null),
                                new EnvVar("JAVA_OPTS", "-Xmx96m", null))
                        .addNewPort().withContainerPort(AGENT_PORT).endPort()
                        .withReadinessProbe(Workloads.http("/v1/agent/health", AGENT_PORT))
                        .build())
                .endSpec()
                .endTemplate()
                .endSpec()
                .build();
    }
}
