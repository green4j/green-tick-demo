package io.github.green4j.tick.operator;

import io.fabric8.kubernetes.api.model.Namespaced;
import io.fabric8.kubernetes.client.CustomResource;
import io.fabric8.kubernetes.model.annotation.Group;
import io.fabric8.kubernetes.model.annotation.Version;
import io.github.green4j.kjucon.status.StandardStatus;

import java.util.List;

/**
 * The whole platform as one resource, composed of the resources of its parts: two TimeBases, TickMeta, a
 * TickConnector per market, TickAggregator, TickStream and TickQuery. Its status, kept by kjucon, follows them all.
 */
@Group(TickPlatform.GROUP)
@Version("v1")
public class TickPlatform extends CustomResource<TickPlatform.Spec, StandardStatus> implements Namespaced {
    public static final String GROUP = "tick.green4j.github.io";
    private static final long serialVersionUID = 1L;

    public static class Spec {
        private String image = "green-tick:dev";
        private String timebaseImage = "finos/timebase-ce-server:6.2.34-java17";
        private String discas; // its nodes, 0=host:port,...; no live settings without it
        private List<String> markets = List.of("COBX", "TTNX");
        private int rate = 20; // messages a second of each simulated market

        public String getImage() {
            return image;
        }

        public void setImage(final String image) {
            this.image = image;
        }

        public String getTimebaseImage() {
            return timebaseImage;
        }

        public void setTimebaseImage(final String timebaseImage) {
            this.timebaseImage = timebaseImage;
        }

        public String getDiscas() {
            return discas;
        }

        public void setDiscas(final String discas) {
            this.discas = discas;
        }

        public List<String> getMarkets() {
            return markets;
        }

        public void setMarkets(final List<String> markets) {
            this.markets = markets;
        }

        public int getRate() {
            return rate;
        }

        public void setRate(final int rate) {
            this.rate = rate;
        }
    }
}
