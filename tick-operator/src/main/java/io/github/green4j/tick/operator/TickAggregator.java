package io.github.green4j.tick.operator;

import io.fabric8.kubernetes.api.model.Namespaced;
import io.fabric8.kubernetes.client.CustomResource;
import io.fabric8.kubernetes.model.annotation.Group;
import io.fabric8.kubernetes.model.annotation.Version;
import io.github.green4j.kjucon.status.StandardStatus;

/**
 * TickAggregator: consolidated quotes and bars, written back to TimeBase. A TickPlatform composes it; it can be applied on its own too.
 */
@Group(TickPlatform.GROUP)
@Version("v1")
public class TickAggregator extends CustomResource<TickAggregator.Spec, StandardStatus> implements Namespaced {
    private static final long serialVersionUID = 1L;

    public static class Spec {
        public String image = "green-tick:dev";
        public String timebase;
        public String discas; // its nodes; the release delay follows ticks/config/release-delay-ms there
    }
}
