package com.tramchester.graph.core.inMemory.persist;

import com.fasterxml.jackson.databind.RuntimeJsonMappingException;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.netflix.governator.guice.lazy.LazySingleton;
import com.tramchester.dataimport.GetsFileModTime;
import com.tramchester.dataimport.loader.files.TransportDataFromJSONFile;
import com.tramchester.domain.time.ProvidesLocalNow;
import com.tramchester.graph.core.GraphNode;
import com.tramchester.graph.core.inMemory.*;
import com.tramchester.graph.databaseManagement.GraphDatabaseMetaInfo;
import com.tramchester.graph.reference.GraphLabel;
import com.tramchester.graph.reference.GraphLabelsFactory;
import jakarta.inject.Inject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.FileWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.stream.Stream;

import static java.lang.String.format;

@LazySingleton
public class GraphPersistence {
    public static final Path RELATIONSHIPS_FILENAME = Path.of("graph_relationships.json");
    public static final Path NODES_FILENAME = Path.of("graph_nodes.json");
    private static final Logger logger = LoggerFactory.getLogger(GraphPersistence.class);

    private final JsonMapper jsonMapper;
    private final GetsFileModTime getsFileModTimeModTime;
    private final ProvidesLocalNow providesLocalNow;
    private final GraphLabelsFactory graphLabelsFactory;

    public enum SaveStatus {
        Saved, Error, NotNeeded
    }

    @Inject
    public GraphPersistence(final GetsFileModTime getsFileModTimeModTime, final ProvidesLocalNow providesLocalNow,
                            final GraphLabelsFactory graphLabelsFactory) {
        this.getsFileModTimeModTime = getsFileModTimeModTime;
        this.providesLocalNow = providesLocalNow;
        this.graphLabelsFactory = graphLabelsFactory;
        this.jsonMapper = graphLabelsFactory.getConfiguredJsonMapper();
    }

    public GraphCore loadDBFrom(final Path graphFilename, final GraphIdFactory graphIdFactory) {
        logger.info("Load DB from folder " + graphFilename.toAbsolutePath());

        // TODO Into graphLabelsFactory
        //final JsonMapper jsonMapper = graphLabelsFactory.getConfiguredJsonMapper();

        final Path relationshipsFile = graphFilename.resolve(RELATIONSHIPS_FILENAME);
        final TransportDataFromJSONFile<GraphRelationshipInMemory> relationshipsLoader =
                new TransportDataFromJSONFile<>(relationshipsFile, GraphRelationshipInMemory.class, jsonMapper);

        final Path nodesFile = graphFilename.resolve(NODES_FILENAME);
        final TransportDataFromJSONFile<GraphNodeInMemory> nodesLoader =
                new TransportDataFromJSONFile<>(nodesFile, GraphNodeInMemory.class, jsonMapper);

        final Stream<GraphRelationshipInMemory> relationships = relationshipsLoader.load();
        final Stream<GraphNodeInMemory> nodes = nodesLoader.load();

        try {
            return GraphCore.createFrom(graphIdFactory, graphLabelsFactory, nodes, relationships);
        }
        catch (RuntimeJsonMappingException exception) {
            String msg = format("Failed to load from nodes:%s relationships:%s",
                nodesFile.toAbsolutePath(), relationshipsFile.toAbsolutePath());
            logger.error(msg, exception);
            throw new RuntimeException(msg);
        }
    }

    public boolean filesExistIn(final Path dbPath) {
        return Files.exists(dbPath.resolve(RELATIONSHIPS_FILENAME)) && Files.exists(dbPath.resolve(NODES_FILENAME));
    }

    // pass in GraphInMemoryServiceManager to avoid circular dependencies at create time
    public SaveStatus save(final Path graphPath, final GraphInMemoryServiceManager serviceManager) {
        if (!Files.exists(graphPath)) {
            try {
                logger.info("Create folder " + graphPath);
                // this creates a folder with an immediately up-to-date timestamp
                Files.createDirectories(graphPath);
                // make out of date
                final ZonedDateTime modTime = providesLocalNow.getZoneDateTimeUTC().minusYears(1);
                getsFileModTimeModTime.update(graphPath, modTime);
            } catch (IOException e) {
                logger.error("Could not create dir " + graphPath.toAbsolutePath(), e);
                return SaveStatus.Error;
            }
        }

        if (!Files.isDirectory(graphPath)) {
            logger.error("Is not a dir: " + graphPath.toAbsolutePath());
            return SaveStatus.Error;
        } else {
            logger.info("Found folder " + graphPath.toAbsolutePath());
        }

        final GraphCore core = serviceManager.getGraphCore();

        final Path relationshipsFile = graphPath.resolve(RELATIONSHIPS_FILENAME);
        final Path nodesFile = graphPath.resolve(NODES_FILENAME);
        final ZonedDateTime dbTimestamp = getTimestampFor(core);

        if (Files.exists(relationshipsFile) && Files.exists(nodesFile)) {
            logger.info("Files present, check if skip save");

            final ZonedDateTime dirModTime = getsFileModTimeModTime.getFor(graphPath);
            if (!dbTimestamp.isAfter(dirModTime)) {
                // warning as always want to know if save failed
                logger.error("No need to save DB, already up to date, DB timestamp " + dbTimestamp +
                        " after file mod " + dirModTime + " file " + graphPath.toAbsolutePath());
                return SaveStatus.NotNeeded;
            } else {
                logger.info("Need to save db:" + dbTimestamp + " folder:" + dirModTime);
            }
        } else {
            logger.info("File(s) not present, need to save");
        }

        final NodesAndEdges nodesAndEdges = core.getNodesAndEdges();

        if (nodesAndEdges.getNodes().isEmpty() || nodesAndEdges.getRelationships().isEmpty()) {
            logger.error("Empty graph?? " + nodesAndEdges);
            return SaveStatus.Error;
        }

        logger.info("Save graph to dir " + graphPath.toAbsolutePath());

        logger.info("Saving relationships to " + relationshipsFile.toAbsolutePath());
        try (final FileWriter output = new FileWriter(relationshipsFile.toFile())) {
            nodesAndEdges.saveRelationships(jsonMapper, output);
            //mapper.writeValue(output, nodesAndEdges.getRelationships());
            output.flush();
        } catch (IOException e) {
            logger.error("Unable to save relationships to " + relationshipsFile.toAbsolutePath(), e);
            // assume caller tidies up?
            return SaveStatus.Error;
        }

        logger.info("Saving nodes to " + nodesFile.toAbsolutePath());
        try (final FileWriter output = new FileWriter(nodesFile.toFile())) {
            nodesAndEdges.saveNodes(jsonMapper, output);
            //mapper.writeValue(output, nodesAndEdges.getNodes());
            output.flush();
        } catch (IOException e) {
            logger.error("Unable to save nodes to " + nodesFile.toAbsolutePath(), e);
            return SaveStatus.Error;
        }

        getsFileModTimeModTime.update(graphPath, dbTimestamp);

        logger.info("Saved Graph at " + graphPath.toAbsolutePath());

        return SaveStatus.Saved;
    }

    private ZonedDateTime getTimestampFor(final GraphCore core) {
        List<GraphNode> query = core.findNodesImmutable(GraphLabel.VERSION).toList();
        final GraphNode versionNode = GraphDatabaseMetaInfo.getSingleVersionNode(query);

        return GraphDatabaseMetaInfo.getTimestampFor(versionNode);
    }

//    public void correctFileModTime(final GraphCore graphCore, Path folder) {
//        final ZonedDateTime fromDB = getTimestampFor(graphCore);
//        logger.warn(format("Correcting file mod time for DB path %s to match DB time of %s",folder, fromDB));
//        getsFileModTimeModTime.update(folder, fromDB);
//    }

    public void removeFiles(final Path graphPath) {
        logger.warn("Deleting out of date files for " + graphPath.toAbsolutePath());
        final Path nodesFile = graphPath.resolve(NODES_FILENAME);
        final Path relationshipFile = graphPath.resolve(RELATIONSHIPS_FILENAME);

        try {
            Files.deleteIfExists(nodesFile);
            Files.deleteIfExists(relationshipFile);
        }
        catch (IOException ioException) {
            throw new RuntimeException("Cannot clean up files, manual intervention needed for "
                    + nodesFile + " and/or " + relationshipFile, ioException);
        }
        logger.warn("Deleted " + nodesFile.toAbsolutePath() + " and " + relationshipFile.toAbsolutePath());
    }


}
