package com.tramchester.mappers.serialisation;

import com.fasterxml.jackson.core.JsonParseException;
import com.fasterxml.jackson.databind.JsonNode;
import com.tramchester.domain.time.TramDuration;
import org.jetbrains.annotations.NotNull;
import org.jspecify.annotations.NonNull;

/***
 * Not a full Deserializer, just here to assist with handling PropertyDTODeserializer and issues
 * with property lists and PropertyDTO.PropertyDTOValue constraints
 */
public class TramDurationDeserializer {
    public static final String NODE_NAME = "duration";
    public static final String FIELD_NAME_SECONDS = "seconds";

    public @NonNull TramDuration deserializeJsonNode(final JsonNode node) throws JsonParseException {
        if (node.isObject()) {
            final JsonNode contained = node.get(NODE_NAME);
            if (contained==null) {
                throw new JsonParseException("Expected an node with name duration but got " + node);
            }
            return deserialize(contained);
        } else {
            throw new JsonParseException("Expected an object but got " + node);
        }
    }

    private static @NotNull TramDuration deserialize(final JsonNode node) throws JsonParseException {
        final JsonNode secondsNode = node.get(FIELD_NAME_SECONDS);
        if (secondsNode.isInt()) {
            final Long seconds = secondsNode.asLong();
            return TramDuration.ofSeconds(seconds);
        } else {
            throw new JsonParseException("Could not extract duration from " + node);
        }
    }
}
