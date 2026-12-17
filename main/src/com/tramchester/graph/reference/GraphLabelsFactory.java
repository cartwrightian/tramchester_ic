package com.tramchester.graph.reference;

import com.fasterxml.jackson.core.*;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.fasterxml.jackson.module.blackbird.BlackbirdModule;
import com.netflix.governator.guice.lazy.LazySingleton;
import com.tramchester.domain.collections.ImmutableEnumSet;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.annotation.PreDestroy;
import java.io.IOException;
import java.util.EnumSet;
import java.util.Iterator;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

import static java.lang.String.format;

@LazySingleton
public class GraphLabelsFactory {
    private static final Logger logger = LoggerFactory.getLogger(GraphLabelsFactory.class);

    private final ConcurrentMap<ImmutableEnumSet<GraphLabel>, GraphLabels> cache;
    private final JsonMapper jsonMapper;

    public GraphLabelsFactory() {
        cache = new ConcurrentHashMap<>();
        jsonMapper = createMapper();
    }

    private JsonMapper createMapper() {
        // pre-created for perf reasons
        final SimpleModule module = new SimpleModule();
        module.addDeserializer(GraphLabels.class, new GraphLabelsDeserializer(this));

        return JsonMapper.builder().
                enable(StreamReadFeature.INCLUDE_SOURCE_IN_LOCATION).
                // we need to make sure flush called before close
                disable(SerializationFeature.CLOSE_CLOSEABLE).
                disable(JsonGenerator.Feature.AUTO_CLOSE_TARGET).
                addModule(module).
                addModule(new BlackbirdModule()).
                build();
    }

    @PreDestroy
    private void stop() {
        logger.info("Cached contains " + cache.size() + " entries");
        cache.clear();
    }

    public GraphLabels getFor(final ImmutableEnumSet<GraphLabel> labels) {
        return cache.computeIfAbsent(labels, _ -> GraphLabels.from(labels));
    }

    public GraphLabels appendTo(final GraphLabels original, final GraphLabel addition) {
        final ImmutableEnumSet<GraphLabel> contained = original.contained();
        if (!cache.containsKey(contained)) {
            throw new RuntimeException(format("original %s is not present, cannot append %s", original, addition));
        }
        // NOTE not clearing out possibly now unreferenced initial from cache
//        final ImmutableEnumSet<GraphLabel> originalEnum = original.contained();
//        final ImmutableEnumSet<GraphLabel> updatedEnum = addition.addTo(originalEnum);
        return getFor(contained.with(addition));
    }

    public JsonMapper getConfiguredJsonMapper() {
        return jsonMapper;
    }

    private static class GraphLabelsDeserializer extends JsonDeserializer<GraphLabels> {
        private final GraphLabelsFactory factory;

        private GraphLabelsDeserializer(final GraphLabelsFactory factory) {
            this.factory = factory;
        }

        @Override
        public GraphLabels deserialize(final JsonParser jsonParser, final DeserializationContext context) throws IOException {
            final EnumSet<GraphLabel> labels = EnumSet.noneOf(GraphLabel.class);

            final ObjectCodec oc = jsonParser.getCodec();
            final JsonNode arrayNode = oc.readTree(jsonParser);

            if (!arrayNode.isArray()) {
                throw new JsonParseException(jsonParser, "Was expecting an array, got " + arrayNode);
            }

            for (Iterator<JsonNode> it = arrayNode.values(); it.hasNext(); ) {
                final JsonNode node = it.next();
                final GraphLabel label = GraphLabel.from(node.asText());
                labels.add(label);
            }

            return factory.getFor(ImmutableEnumSet.copyOf(labels));

        }

    }
}
