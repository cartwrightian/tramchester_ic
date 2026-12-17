package com.tramchester.mappers.serialisation;

import com.fasterxml.jackson.core.JsonParseException;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.ObjectCodec;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.jsontype.TypeDeserializer;
import com.tramchester.domain.time.TramDuration;
import org.jetbrains.annotations.NotNull;
import org.jspecify.annotations.NonNull;

import java.io.IOException;

public class TramDurationDeserializer extends JsonDeserializer<TramDuration> {

    public static final String NODE_NAME = "duration";

    @Override
    public TramDuration deserialize(final JsonParser jsonParser, final DeserializationContext ctxt) throws IOException {
        final ObjectCodec oc = jsonParser.getCodec();
        final JsonNode node = oc.readTree(jsonParser);

        return deserialize(jsonParser, node);
    }

    @Override
    public TramDuration deserializeWithType(final JsonParser jsonParser, final DeserializationContext ctxt,
                                            final TypeDeserializer typeDeserializer) throws IOException {
        final ObjectCodec objectCodec = jsonParser.getCodec();
        final JsonNode node = objectCodec.readTree(jsonParser);

        return deserializeJsonNode(jsonParser, node);
    }

    public @NonNull TramDuration deserializeJsonNode(JsonParser jsonParser, JsonNode node) throws JsonParseException {
        if (node.isObject()) {
            final JsonNode contained = node.get(NODE_NAME);
            if (contained==null) {
                throw new JsonParseException(jsonParser, "Expected an node with name duration but got " + node);
            }
            return deserialize(jsonParser, contained);
        } else {
            throw new JsonParseException(jsonParser, "Expected an object but got " + node);
        }
    }

    private static @NotNull TramDuration deserialize(final JsonParser jsonParser, final JsonNode node) throws JsonParseException {
        final JsonNode secondsNode = node.get(TramDurationSerializer.FIELD_NAME_SECONDS);
        if (secondsNode.isInt()) {
            final Long seconds = secondsNode.asLong();
            return TramDuration.ofSeconds(seconds);
        } else {
            throw new JsonParseException(jsonParser, "Could not extract duration from " + node);
        }
    }
}
