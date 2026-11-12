package io.github.green4j.tick.operator;

import io.fabric8.kubernetes.api.model.Container;
import io.fabric8.kubernetes.api.model.HasMetadata;
import io.fabric8.kubernetes.api.model.ObjectMetaBuilder;
import io.fabric8.kubernetes.api.model.apps.Deployment;
import io.github.green4j.kjucon.InvalidResourceException;
import io.github.green4j.kjucon.compose.Component;
import io.github.green4j.kjucon.compose.Composition;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

class TickPlatformCompositionTest {
    private static final String DISCAS_NODES =
            "0=discas-0.discas:7002,1=discas-1.discas:7002,2=discas-2.discas:7002";

    @Test
    void aPlatformIsComposedOfTheResourcesOfItsPartsInDependencyOrder() {
        final Map<String, List<String>> dependencies =
                dependencies(TickPlatformComposition.compose(platform(List.of("COBX", "TTNX"), 20)));

        assertEquals(List.of(), dependencies.get("TimeBase/ticks-timebase"));
        assertEquals(List.of(), dependencies.get("TimeBase/ticks-timebase-history"));
        assertEquals(List.of(), dependencies.get("TickMeta/ticks-meta"));
        assertEquals(List.of("TickMeta/ticks-meta", "TimeBase/ticks-timebase"),
                dependencies.get("TickConnector/ticks-connector-cobx"));
        assertEquals(List.of("TickMeta/ticks-meta", "TimeBase/ticks-timebase"),
                dependencies.get("TickConnector/ticks-connector-ttnx"));
        assertEquals(List.of("TimeBase/ticks-timebase"), dependencies.get("TickAggregator/ticks-aggregator"));
        assertEquals(List.of("TimeBase/ticks-timebase"), dependencies.get("TickStream/ticks-stream"));
        assertEquals(List.of("TimeBase/ticks-timebase"), dependencies.get("TickQuery/ticks-query"));
        assertEquals(8, dependencies.size());
    }

    @Test
    void aMarketLeavingTheListTakesItsConnectorWithIt() {
        final Map<String, List<String>> dependencies =
                dependencies(TickPlatformComposition.compose(platform(List.of("COBX"), 20)));

        assertFalse(dependencies.containsKey("TickConnector/ticks-connector-ttnx"));
        assertEquals(7, dependencies.size());
    }

    @Test
    void aPlatformWithNoMarketsIsInvalid() {
        assertThrows(InvalidResourceException.class,
                () -> TickPlatformComposition.compose(platform(List.of(), 20)));
        assertThrows(InvalidResourceException.class,
                () -> TickPlatformComposition.compose(platform(List.of("COBX"), 0)));
    }

    @Test
    void theRateGoesDownToTheConnector() {
        final TickPlatform.Spec spec = platform(List.of("COBX"), 50).getSpec();
        final TickConnector connector = TickPlatformComposition.connector(
                new ObjectMetaBuilder().withName("ticks-connector-cobx").build(), spec, "COBX",
                "http://ticks-meta:8080", "dxtick://ticks-timebase:8011", DISCAS_NODES);

        assertEquals(50, connector.getSpec().rate);
        assertEquals("COBX", connector.getSpec().market);
        assertEquals("dxtick://ticks-timebase:8011", connector.getSpec().timebase);
        assertEquals(DISCAS_NODES, connector.getSpec().discas);
    }

    @Test
    void discasIsItsNodesByStableNamesAndAnAgentWaitingForThem() { // a resource of its own
        final Discas discas = new Discas();
        discas.setMetadata(new ObjectMetaBuilder().withName("discas").withNamespace("default").build());
        final Map<String, List<String>> dependencies = dependencies(DiscasComposition.compose(discas));

        assertEquals(List.of(), dependencies.get("StatefulSet/discas"));
        assertEquals(List.of(), dependencies.get("Service/discas"));
        assertEquals(List.of("StatefulSet/discas"), dependencies.get("Deployment/discas-agent"));
        assertEquals(4, dependencies.size());
        assertEquals(DISCAS_NODES, DiscasComposition.members("discas", 3, DiscasComposition.CLIENT_PORT));
        assertEquals("discases", HasMetadata.getPlural(Discas.class)); // as in the CRD
    }

    @Test
    void aConnectorIsItsRateAndADeploymentRollingOnIt() {
        final Map<String, List<String>> dependencies =
                dependencies(TickConnectorComposition.compose(connector("ticks-connector-cobx", 20)));

        assertEquals(List.of(), dependencies.get("ConfigMap/ticks-connector-cobx-config"));
        assertEquals(List.of("ConfigMap/ticks-connector-cobx-config"),
                dependencies.get("Deployment/ticks-connector-cobx"));
        assertEquals(2, dependencies.size());
        assertThrows(InvalidResourceException.class,
                () -> TickConnectorComposition.compose(connector("ticks-connector-cobx", 0)));
    }

    @Test
    void aConnectorReadsTheRateFromItsConfigMap() {
        final TickConnector connector = connector("ticks-connector-cobx", 20);
        final Deployment deployment = TickConnectorComposition.deployment(connector.getMetadata(),
                connector.getSpec(), "ticks-connector-cobx-config");

        final Container container = deployment.getSpec().getTemplate().getSpec().getContainers().get(0);
        assertEquals(List.of("/opt/green-tick/tick-connector/bin/tick-connector"), container.getCommand());
        assertEquals("green-tick:dev", container.getImage());
        assertEquals("ticks-connector-cobx-config", container.getEnvFrom().get(0).getConfigMapRef().getName());
        assertEquals("COBX", container.getEnv().get(0).getValue());
        assertEquals(DISCAS_NODES, container.getEnv().get(3).getValue());
        assertEquals("ticks-connector-cobx", deployment.getSpec().getSelector().getMatchLabels().get("app"));
    }

    private static TickPlatform platform(final List<String> markets, final int rate) {
        final TickPlatform platform = new TickPlatform();
        platform.setMetadata(new ObjectMetaBuilder().withName("ticks").withNamespace("default").build());
        final TickPlatform.Spec spec = new TickPlatform.Spec();
        spec.setMarkets(markets);
        spec.setRate(rate);
        spec.setDiscas(DISCAS_NODES);
        platform.setSpec(spec);
        return platform;
    }

    private static TickConnector connector(final String name, final int rate) {
        final TickConnector connector = TickPlatformComposition.connector(
                new ObjectMetaBuilder().withName(name).withNamespace("default").build(),
                new TickPlatform.Spec(), "COBX", "http://ticks-meta:8080", "dxtick://ticks-timebase:8011",
                DISCAS_NODES);
        connector.getSpec().rate = rate;
        return connector;
    }

    /**
     * @return Kind/name of every component and those of what it waits for, sorted
     */
    private static Map<String, List<String>> dependencies(final Composition<?> composition) {
        return composition.components().stream().collect(Collectors.toMap(
                TickPlatformCompositionTest::id,
                c -> c.dependencies().stream().map(TickPlatformCompositionTest::id).sorted().toList()));
    }

    private static String id(final Component<?, ?> component) {
        return component.type().getSimpleName() + "/" + component.name();
    }
}
