package io.github.green4j.tick.operator;

import io.fabric8.kubernetes.api.model.Namespaced;
import io.fabric8.kubernetes.client.CustomResource;
import io.fabric8.kubernetes.model.annotation.Group;
import io.fabric8.kubernetes.model.annotation.Plural;
import io.fabric8.kubernetes.model.annotation.Version;
import io.github.green4j.kjucon.status.StandardStatus;

/**
 * A discas cluster: its nodes and an HTTP agent, on a NodePort. A resource of its own, not a part of a
 * TickPlatform: platforms and the end-of-day pipelines share it, and its state outlives any platform.
 */
@Group(TickPlatform.GROUP)
@Version("v1")
@Plural("discases") // fabric8 would take "discas" for a plural already
public class Discas extends CustomResource<Discas.Spec, StandardStatus> implements Namespaced {
    private static final long serialVersionUID = 1L;

    public static class Spec {
        public String image = "green4j/discas:0.0.5";
        public int nodes = 3;
        public int nodePort; // of the agent; 0: a ClusterIP Service
    }
}
