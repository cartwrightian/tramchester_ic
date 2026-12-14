package com.tramchester.integration.graph.inMemory;

import com.tramchester.ComponentsBuilder;
import com.tramchester.GuiceContainerDependencies;
import com.tramchester.config.TramchesterConfig;
import com.tramchester.domain.collections.ImmutableEnumSet;
import com.tramchester.domain.time.TramDuration;
import com.tramchester.graph.core.GraphDatabase;
import com.tramchester.graph.core.GraphRelationship;
import com.tramchester.graph.core.GraphTransaction;
import com.tramchester.graph.core.inMemory.GraphCore;
import com.tramchester.graph.core.inMemory.GraphIdFactory;
import com.tramchester.graph.core.inMemory.GraphInMemoryServiceManager;
import com.tramchester.graph.core.inMemory.NodesAndEdges;
import com.tramchester.graph.core.inMemory.persist.GraphPersistence;
import com.tramchester.graph.graphbuild.StagedTransportGraphBuilder;
import com.tramchester.graph.reference.TransportRelationshipTypes;
import com.tramchester.integration.testSupport.tram.IntegrationTramTestConfig;
import com.tramchester.testSupport.TestEnv;
import org.junit.jupiter.api.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Disabled("Causes OOO with gradle")
public class GraphSaveAndLoadSimpleTest {
    private static final Path GRAPH_PATH = Path.of("testData/GraphSaveAndLoadTest/graph");
    private static GuiceContainerDependencies componentContainer;
    private GraphPersistence graphPersistence;
    private static Path relationshipsFilename;
    private static Path nodesFilename;

    @BeforeAll
    static void onceBeforeAnyTestsRun() {
        TramchesterConfig config = new IntegrationTramTestConfig();
        componentContainer = new ComponentsBuilder().create(config, TestEnv.NoopRegisterMetrics());
        componentContainer.initialise();

        StagedTransportGraphBuilder builder = componentContainer.get(StagedTransportGraphBuilder.class);
        builder.getReady();

        relationshipsFilename = GRAPH_PATH.resolve(GraphPersistence.RELATIONSHIPS_FILENAME);
        nodesFilename = GRAPH_PATH.resolve(GraphPersistence.NODES_FILENAME);
    }

    @AfterAll
    static void OnceAfterAllTestsAreFinished() throws IOException {
        componentContainer.close();
        Files.deleteIfExists(relationshipsFilename);
        Files.deleteIfExists(nodesFilename);
        Files.deleteIfExists(GRAPH_PATH);
    }

    @BeforeEach
    void beforeEachTestRuns() throws IOException {
        graphPersistence = componentContainer.get(GraphPersistence.class);

        Files.deleteIfExists(relationshipsFilename);
        Files.deleteIfExists(nodesFilename);
        Files.deleteIfExists(GRAPH_PATH);
    }

    @AfterEach
    void onceAfterEachTestRuns() throws IOException {
        Files.deleteIfExists(relationshipsFilename);
        Files.deleteIfExists(nodesFilename);
        Files.deleteIfExists(GRAPH_PATH);
    }

    @Test
    void shouldSerialiseToFileWithoutError() {
        GraphInMemoryServiceManager serviceManager = componentContainer.get(GraphInMemoryServiceManager.class);

        GraphPersistence.SaveStatus result = graphPersistence.save(GRAPH_PATH, serviceManager);
        assertEquals(GraphPersistence.SaveStatus.Saved, result);

        assertTrue(Files.exists(relationshipsFilename));
        assertTrue(Files.exists(nodesFilename));

        GraphCore graph = serviceManager.getGraphCore();
        NodesAndEdges expected = graph.getNodesAndEdges();

        GraphIdFactory idFactory = new GraphIdFactory();
//        GraphLabelsFactory graphLabelsFactory = new GraphLabelsFactory();
        GraphCore loaded = graphPersistence.loadDBFrom(GRAPH_PATH, idFactory);

        assertEquals(expected, loaded.getNodesAndEdges());
    }

    @Disabled("performance testing only")
    @Test
    void shouldLoadPerformanceTestOnly() {
        GraphInMemoryServiceManager serviceManager = componentContainer.get(GraphInMemoryServiceManager.class);

        GraphPersistence.SaveStatus result = graphPersistence.save(GRAPH_PATH, serviceManager);
        assertEquals(GraphPersistence.SaveStatus.Saved, result);

        assertTrue(Files.exists(relationshipsFilename));
        assertTrue(Files.exists(nodesFilename));

        GraphIdFactory idFactory = new GraphIdFactory();
//        GraphLabelsFactory graphLabelsFactory = new GraphLabelsFactory();

        for (int i = 0; i < 100; i++) {
            graphPersistence.loadDBFrom(GRAPH_PATH, idFactory);
        }
    }

    @Disabled("Find number of unique durations for sizing cache")
    @Test
    void shouldSeeHowManyUniqueDurations() {
        GraphDatabase graphDatabase = componentContainer.get(GraphDatabase.class);

        ImmutableEnumSet<TransportRelationshipTypes> hasCost = ImmutableEnumSet.allOf(TransportRelationshipTypes.class).
                without(TransportRelationshipTypes.NoCost);

        try (GraphTransaction tx = graphDatabase.beginTx()) {
            Stream<GraphRelationship> relationshipsWithCost = tx.findRelationships(hasCost);
            Set<TramDuration> uniqueCosts = relationshipsWithCost.map(GraphRelationship::getCost).collect(Collectors.toSet());
            assertEquals(52, uniqueCosts.size());
        }
    }


}
