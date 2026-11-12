package io.github.green4j.tick.operator;

import io.fabric8.kubernetes.api.model.Namespaced;
import io.fabric8.kubernetes.client.CustomResource;
import io.fabric8.kubernetes.model.annotation.Group;
import io.fabric8.kubernetes.model.annotation.Version;
import io.github.green4j.kjucon.status.StandardStatus;

/**
 * The TickConnector of one market, with the rate of its simulated market. A TickPlatform composes it; it can be applied on its own too.
 */
@Group(TickPlatform.GROUP)
@Version("v1")
public class TickConnector extends CustomResource<TickConnector.Spec, StandardStatus> implements Namespaced {
    private static final long serialVersionUID = 1L;

    public static class Spec {
        public String image = "green-tick:dev";
        public String market;
        public int rate = 20; // messages a second
        public String meta; // the URL of TickMeta
        public String timebase; // the URL of the day TimeBase
        public String discas; // its nodes, 0=host:port,...; the rate follows ticks/config/rate there
    }
}
