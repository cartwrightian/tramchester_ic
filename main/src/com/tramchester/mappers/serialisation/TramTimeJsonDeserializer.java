package com.tramchester.mappers.serialisation;

import com.fasterxml.jackson.core.JsonParseException;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.ObjectCodec;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.jsontype.TypeDeserializer;
import com.tramchester.domain.time.TramTime;

import java.io.IOException;

public class TramTimeJsonDeserializer extends JsonDeserializer<TramTime> {
    @Override
    public TramTime deserialize(final JsonParser jsonParser, final DeserializationContext ctxt) throws IOException {
        final ObjectCodec oc = jsonParser.getCodec();
        final JsonNode node = oc.readTree(jsonParser);

        final TramTime result = TramTime.parse(node.asText());
        if (result.isValid()) {
            return result;
        }
        throw new IOException("Failed to parse " + node.asText());
    }

    @Override
    public TramTime deserializeWithType(final JsonParser jsonParser, final DeserializationContext context,
                                        final TypeDeserializer typeDeserializer) throws IOException {
        final ObjectCodec oc = jsonParser.getCodec();
        final JsonNode node = oc.readTree(jsonParser);

        if (node.isObject()) {
            final JsonNode contained = node.get("TramTime");
            final String txt = contained.asText();
            return TramTime.parse(txt);
        } else {
            throw new JsonParseException(jsonParser, "Expected an object but got " + node);
        }

    }
}
