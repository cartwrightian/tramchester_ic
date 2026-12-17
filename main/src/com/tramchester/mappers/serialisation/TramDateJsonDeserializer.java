package com.tramchester.mappers.serialisation;

import com.fasterxml.jackson.core.JsonParseException;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.ObjectCodec;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.jsontype.TypeDeserializer;
import com.tramchester.domain.dates.TramDate;

import java.io.IOException;

public class TramDateJsonDeserializer extends JsonDeserializer<TramDate> {
    @Override
    public TramDate deserialize(final JsonParser jsonParser, final DeserializationContext ctxt) throws IOException {
        final ObjectCodec oc = jsonParser.getCodec();
        final JsonNode node = oc.readTree(jsonParser);

        return TramDate.parse(node.asText());
    }

    @Override
    public TramDate deserializeWithType(final JsonParser jsonParser, final DeserializationContext context,
                                        final TypeDeserializer typeDeserializer) throws IOException {
        final ObjectCodec oc = jsonParser.getCodec();
        final JsonNode node = oc.readTree(jsonParser);

        if (node.isObject()) {
            final JsonNode contained = node.get("TramDate");
            final String txt = contained.asText();
            return TramDate.parse(txt);
        } else {
            throw new JsonParseException(jsonParser, "Expected an object but got " + node);
        }

    }
}
