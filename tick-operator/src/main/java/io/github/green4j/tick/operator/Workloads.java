package io.github.green4j.tick.operator;

import io.fabric8.kubernetes.api.model.ContainerBuilder;
import io.fabric8.kubernetes.api.model.EnvVar;
import io.fabric8.kubernetes.api.model.ObjectMeta;
import io.fabric8.kubernetes.api.model.PodSpecBuilder;
import io.fabric8.kubernetes.api.model.Probe;
import io.fabric8.kubernetes.api.model.ProbeBuilder;
import io.fabric8.kubernetes.api.model.Service;
import io.fabric8.kubernetes.api.model.ServiceBuilder;
import io.fabric8.kubernetes.api.model.apps.Deployment;
import io.fabric8.kubernetes.api.model.apps.DeploymentBuilder;

import java.util.ArrayList;
import java.util.List;

/**
 * The Kubernetes objects the compositions share: a service of the image as a Deployment, its Service, probes.
 * A Deployment and its Service have the name of their component; the pods carry it as the label {@code app}.
 */
final class Workloads {
    static final String JAVA_OPTS = "-Xmx192m";

    private Workloads() {
    }

    /**
     * @param module    the service in the image: its start script is /opt/green-tick/module/bin/module
     * @param configMap whose entries become environment variables, or null
     */
    static Deployment deployment(final ObjectMeta meta,
                                 final String image,
                                 final String module,
                                 final Integer port,
                                 final List<EnvVar> env,
                                 final String configMap,
                                 final Probe readiness) {
        final List<EnvVar> all = new ArrayList<>(env);
        all.add(new EnvVar("JAVA_OPTS", JAVA_OPTS, null));
        final ContainerBuilder container = new ContainerBuilder()
                .withName(module)
                .withImage(image)
                .withCommand("/opt/green-tick/" + module + "/bin/" + module)
                .withEnv(all)
                .withReadinessProbe(readiness);
        if (port != null) {
            container.addNewPort().withContainerPort(port).endPort();
        }
        if (configMap != null) {
            container.addNewEnvFrom().withNewConfigMapRef().withName(configMap).endConfigMapRef().endEnvFrom();
        }
        return new DeploymentBuilder()
                .withMetadata(meta)
                .withNewSpec()
                .withReplicas(1)
                .withNewSelector().addToMatchLabels("app", meta.getName()).endSelector()
                .withNewTemplate()
                .withNewMetadata().addToLabels("app", meta.getName()).endMetadata()
                .withSpec(new PodSpecBuilder().addToContainers(container.build()).build())
                .endTemplate()
                .endSpec()
                .build();
    }

    /**
     * @param nodePort the port kind maps to localhost, or 0 for a Service inside the cluster
     */
    static Service service(final ObjectMeta meta, final int port, final int nodePort) {
        final ServiceBuilder service = new ServiceBuilder().withMetadata(meta);
        if (nodePort > 0) {
            return service.withNewSpec().withType("NodePort").addToSelector("app", meta.getName())
                    .addNewPort().withPort(port).withNewTargetPort(port).withNodePort(nodePort).endPort()
                    .endSpec().build();
        }
        return service.withNewSpec().addToSelector("app", meta.getName())
                .addNewPort().withPort(port).withNewTargetPort(port).endPort()
                .endSpec().build();
    }

    static List<EnvVar> env(final String... namesAndValues) {
        final List<EnvVar> env = new ArrayList<>();
        for (int i = 0; i < namesAndValues.length; i += 2) {
            env.add(new EnvVar(namesAndValues[i], namesAndValues[i + 1], null));
        }
        return env;
    }

    static Probe tcp(final int port) {
        return new ProbeBuilder().withNewTcpSocket().withNewPort(port).endTcpSocket()
                .withInitialDelaySeconds(3).withPeriodSeconds(2).build();
    }

    static Probe http(final String path, final int port) {
        return new ProbeBuilder().withNewHttpGet().withPath(path).withNewPort(port).endHttpGet()
                .withInitialDelaySeconds(3).withPeriodSeconds(2).build();
    }
}
