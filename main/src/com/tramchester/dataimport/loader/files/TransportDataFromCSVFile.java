package com.tramchester.dataimport.loader.files;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.MappingIterator;
import com.fasterxml.jackson.databind.ObjectReader;
import com.fasterxml.jackson.dataformat.csv.CsvMapper;
import com.fasterxml.jackson.dataformat.csv.CsvParser;
import com.fasterxml.jackson.dataformat.csv.CsvSchema;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.FileNotFoundException;
import java.io.FileReader;
import java.io.IOException;
import java.io.Reader;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;


public class TransportDataFromCSVFile<T,R extends T> implements TransportDataFromFile<T> {
    private static final Logger logger = LoggerFactory.getLogger(TransportDataFromCSVFile.class);

    protected final Path filePath;
    private final ObjectReader objectReader;

    /***
     * For files that have a header line, names of columns must match fields for provided readerType
     * @param filePath file to read from
     * @param readerType target class to populate from the file
     * @param mapper csv mapper
     */
    public TransportDataFromCSVFile(final Path filePath, final Class<R> readerType, final CsvMapper mapper) {
        // TODO Set file encoding explicitly here?
        this.filePath = filePath.toAbsolutePath();

        // withHeader here means the file has a header
        final CsvSchema schema = mapper.typedSchemaFor(readerType).withColumnReordering(true).withHeader();
        objectReader = createReaderWithSchema(readerType, mapper, schema);
    }

    /***
     * For files that have NO heder line, names of columns in cvsHeader must match fields for provided readerType
     * @param filePath file to read from
     * @param readerType target class to populate from the file
     * @param cvsHeader the header line for the file to be loaded, the file should not have a reader row
     * @param mapper csv mapper
     */
    public TransportDataFromCSVFile(final Path filePath, final Class<R> readerType, final String cvsHeader, final CsvMapper mapper) {
        final List<String> columns = Arrays.asList(cvsHeader.split(","));

        // TODO Set file encoding explicitly here?
        this.filePath = filePath.toAbsolutePath();

        if (columns.isEmpty()) {
            throw new RuntimeException("Requires csvHeader, to load file %s (that does not have a header line) for type %s".
                    formatted(filePath.toAbsolutePath(), readerType.getSimpleName()));
        }
        final CsvSchema.Builder builder = CsvSchema.builder();
        columns.forEach(builder::addColumn);
        final CsvSchema schema = builder.build();

        objectReader = createReaderWithSchema(readerType, mapper, schema);
    }

    private ObjectReader createReaderWithSchema(final Class<R> readerType, final CsvMapper mapper, final CsvSchema schema) {
        // create a reader ahead of time, helps with performance
        return mapper.readerFor(readerType).
                with(schema).
                with(CsvParser.Feature.IGNORE_TRAILING_UNMAPPABLE).
                without(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
    }

    public Stream<T> load(final ReaderFactory readerFactory) {
        try {
            final Reader reader = readerFactory.getReaderFor(filePath);
            return load(reader);
        } catch (IOException e) {
            String msg = "Unable to load from file " + filePath;
            logger.error(msg, e);
            throw new RuntimeException(msg, e);
        }
    }

    @Override
    public Stream<T> load() {
        try {
            final Reader reader = new FileReader(filePath.toString());
            return load(reader);
        } catch (IOException e) {
            String msg = "Unable to load from file " + filePath;
            logger.error(msg, e);
            throw new RuntimeException(msg, e);
        }
    }

    @Override
    public Stream<T> load(final Reader in) {
        try {
            // there is a text buffer inside CsvDecoder

            final MappingIterator<T> readerIter = objectReader.readValues(in);
            final Iterable<T> iterable = () -> readerIter;
            Stream<T> result = StreamSupport.stream(iterable.spliterator(), false);
            result.onClose(() -> {
                try {
                    logger.info("Closing underlying iter for " + filePath.toAbsolutePath());
                    readerIter.close();
                } catch (IOException e) {
                    logger.error("Problem closing the underlying iterable", e);
                }
            });
            return result;

        } catch (FileNotFoundException e) {
            String msg = "Unable to load from file " + filePath;
            logger.error(msg, e);
            throw new RuntimeException(msg, e);
        } catch (IOException e) {
            logger.error("Unable to parse file " + filePath, e);
            return Stream.empty();
        }

    }

    public interface ReaderFactory {
        Reader getReaderFor(Path filePath) throws IOException;
    }

}
