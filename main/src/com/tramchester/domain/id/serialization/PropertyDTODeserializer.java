package com.tramchester.domain.id.serialization;

import com.fasterxml.jackson.core.JsonParseException;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.ObjectCodec;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.jsontype.TypeDeserializer;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.google.common.collect.Streams;
import com.tramchester.domain.CoreDomain;
import com.tramchester.domain.dates.TramDate;
import com.tramchester.domain.id.ImmutableIdSet;
import com.tramchester.domain.id.TripIdSet;
import com.tramchester.domain.presentation.DTO.graph.PropertyDTO;
import com.tramchester.domain.reference.TransportMode;
import com.tramchester.domain.time.TramDuration;
import com.tramchester.domain.time.TramTime;
import com.tramchester.mappers.serialisation.TramDateJsonDeserializer;
import com.tramchester.mappers.serialisation.TramDurationDeserializer;
import com.tramchester.mappers.serialisation.TramTimeJsonDeserializer;
import org.reflections.Reflections;

import java.io.IOException;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static com.tramchester.domain.id.serialization.IdSetSerializer.ID_SET;
import static com.tramchester.domain.id.serialization.PropertyDTOSerializer.*;

//  TODO use handleUnexpectedToken etc instead of throwing JsonParseException

public class PropertyDTODeserializer extends JsonDeserializer<PropertyDTO.PropertyDTOValue>  {

    private static final Reflections reflections = new Reflections(CoreDomain.class.getPackageName());

    public static final String TRAM_TIME_SIMPLE_NAME = TramTime.class.getSimpleName();
    public static final String TRAM_DATE_SIMPLE_NAME = TramDate.class.getSimpleName();
    public static final String TRIP_ID_SET_SIMPLE_NAME = TripIdSet.class.getSimpleName();
    public static final String IDS_FIELD_NAME = "ids";

    private final IdSetDeserializer idSetDeserializer;
    private final TramTimeJsonDeserializer tramTimeJsonDeserializer;
    private final TramDateJsonDeserializer tramDateJsonDeserializer ;
    private final TramDurationDeserializer tramDurationDeserializer;
    private final Cache<JsonNode, TramDuration> durationCache;

    public PropertyDTODeserializer() {
        idSetDeserializer = new IdSetDeserializer();
        tramTimeJsonDeserializer = new TramTimeJsonDeserializer();
        tramDateJsonDeserializer = new TramDateJsonDeserializer();
        tramDurationDeserializer = new TramDurationDeserializer();

        durationCache = Caffeine.newBuilder().
                maximumSize(100).
                expireAfterWrite(1, TimeUnit.MINUTES).
                recordStats().build();
    }

    @Override
    public boolean isCachable() {
        return true;
    }

    @Override
    public PropertyDTO.PropertyDTOValue deserialize(JsonParser p, DeserializationContext ctxt) throws IOException {
        throw new RuntimeException("Not defined, always need types");
    }

    @Override
    public PropertyDTO.PropertyDTOValue deserializeWithType(final JsonParser jsonParser, final DeserializationContext context,
                                                            final TypeDeserializer typeDeserializer) throws IOException {
        final ObjectCodec objectCodec = jsonParser.getCodec();
        final JsonNode valueNode = objectCodec.readTree(jsonParser);

        final Object value;
        if (valueNode.isObject()) {
            // TODO feels like should be way to look these up from attributes etc but jackson seems to enforce these
            // having to be subtypes of PropertyDTO.PropertyDTOValue which doesn't work for this use case

            if (valueNode.has(ENUM_SET)) {
                value = deserializeEnumSet(jsonParser, valueNode.get(ENUM_SET));
            } else if (valueNode.has(TRAM_TIME_SIMPLE_NAME)) {
                value = deserializeTramTime(context, typeDeserializer, valueNode, objectCodec);
            } else if (valueNode.has(TRAM_DATE_SIMPLE_NAME)) {
                value = deserializeTramDate(context, typeDeserializer, valueNode, objectCodec);
            } else if (valueNode.has(ID_SET)) {
                value = deserializeIdSet(context, valueNode.get(ID_SET), objectCodec);
            } else if (valueNode.has(DURATION_FIELD_NAME)) {
                value = deserializeTramDuration(context, typeDeserializer, valueNode, objectCodec);
            } else if (valueNode.has(TRANSPORT_MODE_FIELD_NAME)) {
                final JsonNode textNode = valueNode.get(TRANSPORT_MODE_FIELD_NAME);
                final String txt = textNode.asText();
                value = TransportMode.valueOf(txt);
            } else if (valueNode.has(TRIP_ID_SET_SIMPLE_NAME)) {
                value = deserializeTripIdSet(jsonParser, valueNode.get(TRIP_ID_SET_SIMPLE_NAME));
            } else {
                final JsonParser valueNodeParser = valueNode.traverse();
                valueNodeParser.setCodec(objectCodec);
                valueNodeParser.nextToken();
                value = typeDeserializer.deserializeTypedFromObject(valueNodeParser, context);
            }
        } else if (valueNode.isTextual()) {
            value = valueNode.textValue();
        } else if (valueNode.isDouble()) {
            value = valueNode.doubleValue();
        } else if (valueNode.isInt()) {
            value =  valueNode.intValue();
        }
        else {
            throw new JsonParseException(jsonParser, "PropertyDTODeserializer could not handle node '" + valueNode +
                    "' of type " + valueNode.getNodeType());
        }

        return new PropertyDTO.PropertyDTOValue(value);
    }

    private ImmutableIdSet<? extends CoreDomain> deserializeIdSet(final DeserializationContext context, final JsonNode valueNode,
                                                                  final ObjectCodec objectCodec) throws IOException {
        final JsonParser parser = valueNode.traverse(objectCodec);
        parser.nextToken();
        return idSetDeserializer.deserialize(parser, context);
    }

    private TramTime deserializeTramTime(final DeserializationContext context, final TypeDeserializer typeDeserializer,
                                         final JsonNode valueNode, final ObjectCodec objectCodec) throws IOException {
        final JsonParser parser = valueNode.traverse(objectCodec);
        parser.nextToken();
        return tramTimeJsonDeserializer.deserializeWithType(parser, context, typeDeserializer);
    }

    private TramDate deserializeTramDate(final DeserializationContext context, final TypeDeserializer typeDeserializer,
                                         final JsonNode valueNode, final ObjectCodec objectCodec) throws IOException {
        final JsonParser parser = valueNode.traverse(objectCodec);
        parser.nextToken();
        return tramDateJsonDeserializer.deserializeWithType(parser, context, typeDeserializer);
    }

    private TramDuration deserializeTramDuration(final DeserializationContext context, final TypeDeserializer typeDeserializer,
                                                 final JsonNode valueNode, final ObjectCodec objectCodec) throws IOException {
        return durationCache.get(valueNode, jsonNode -> {
            try {
                final JsonParser parser = valueNode.traverse(objectCodec);
                parser.nextToken();
                return tramDurationDeserializer.deserializeWithType(parser, context, typeDeserializer);
            } catch (IOException exception) {
                throw new RuntimeException("Could not parse " + jsonNode, exception);
            }
        });
    }

    private TripIdSet deserializeTripIdSet(final JsonParser jsonParser, final JsonNode listNode) throws JsonParseException {
        if (!listNode.isObject()) {
            throw new JsonParseException(jsonParser, "Expected object for TripIdList " + listNode);
        }

        if (!listNode.has(IDS_FIELD_NAME)) {
            throw new JsonParseException(jsonParser, "Missings ids field for TripIdList " + listNode);
        }

        final Stream<JsonNode> contents = listNode.get(IDS_FIELD_NAME).valueStream();

        final Set<String> ids = contents.filter(JsonNode::isTextual).
                map(JsonNode::asText).
                collect(Collectors.toSet());

        return TripIdSet.Factory.deserialize(ids);
    }

    private EnumSet<?> deserializeEnumSet(final JsonParser jsonParser, final JsonNode enumSetNode) throws JsonParseException {
        if (!enumSetNode.isObject()) {
            throw new JsonParseException(jsonParser, "Expected object for EnumSet " + enumSetNode);
        }
        // find out the type, should be one field containing the type simple name
        final List<String> fieldNames = Streams.stream(enumSetNode.fieldNames()).toList();
        if (fieldNames.size()!=1) {
            throw new JsonParseException(jsonParser, "Expected 1 field name for EnumSet node " + enumSetNode);
        }
        final String fieldName = fieldNames.getFirst();
        Class<? extends Enum> containedType = getContentsTypeFor(fieldName, jsonParser);

        // load in the text values for the enum
        final JsonNode contentsNode = enumSetNode.get(fieldName);
        if (!contentsNode.isArray()) {
            throw new JsonParseException(jsonParser, "Expected contents as an array for EnumSet node " + enumSetNode);
        }
        final Set<Enum> theSet = contentsNode.valueStream().
                filter(JsonNode::isTextual).
                map(JsonNode::asText).
                map(txt -> Enum.valueOf(containedType, txt)).
                collect(Collectors.toSet());
        if (theSet.size() != contentsNode.size()) {
            throw new JsonParseException(jsonParser, "mismatch on items size, got " + theSet.size() + " but needed " + contentsNode.size());
        }

        return EnumSet.copyOf(theSet);
    }

    private Class<? extends Enum> getContentsTypeFor(final String name, final JsonParser forDiag) throws JsonParseException {
        Set<Class<? extends Enum>> candidates = reflections.getSubTypesOf(Enum.class);

        Optional<Class<? extends Enum>> matched = candidates.stream().
                filter(Class::isEnum).
                filter(candidate -> candidate.getSimpleName().equals(name)).
                findFirst();

        if (matched.isPresent()) {
            return matched.get();
        }

        throw new JsonParseException(forDiag, "Cannot find CoreDomain Enum type matching " + name);
    }


}
