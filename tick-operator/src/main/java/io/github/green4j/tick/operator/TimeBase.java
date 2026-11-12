package io.github.green4j.tick.operator;

import io.fabric8.kubernetes.api.model.Namespaced;
import io.fabric8.kubernetes.client.CustomResource;
import io.fabric8.kubernetes.model.annotation.Group;
import io.fabric8.kubernetes.model.annotation.Version;
import io.github.green4j.kjucon.status.StandardStatus;

/**
 * A TimeBase server: a StatefulSet with a volume of its own, and its Service. A TickPlatform composes it; it can be applied on its own too.
 */
@Group(TickPlatform.GROUP)
@Version("v1")
public class TimeBase extends CustomResource<TimeBase.Spec, StandardStatus> implements Namespaced {
    private static final long serialVersionUID = 1L;

    public static class Spec {
        public String image = "finos/timebase-ce-server:6.2.34-java17";
    }
}
