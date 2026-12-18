package com.tramchester.dataimport.loader.files;

import com.fasterxml.jackson.databind.MappingIterator;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.*;
import java.nio.file.Path;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;


public class TransportDataFromJSONFile<T> implements TransportDataFromFile<T> {
    private static final Logger logger = LoggerFactory.getLogger(TransportDataFromJSONFile.class);

    private final Path filePath;
    private final ObjectReader objectReader;

    public TransportDataFromJSONFile(final Path filePath, final Class<T> type, final ObjectMapper mapper) {
        this.filePath = filePath.toAbsolutePath();

        // create a reader ahead of time, helps with performance
        this.objectReader = mapper.readerFor(type);
    }

    @Override
    public Stream<T> load() {
        try {
            final Reader reader = new FileReader(filePath.toString());
            return load(reader);
        } catch (FileNotFoundException e) {
            String msg = "Unable to load from file " + filePath;
            logger.error(msg, e);
            throw new RuntimeException(msg, e);
        }
    }

    // public, test support inject of reader
    @Override
    public Stream<T> load(final Reader in) {

        try {
            // TODO buffered reader or not? Performance test....
            final BufferedReader bufferedReader = new BufferedReader(in);

            // need to close, resource leak
            final MappingIterator<T> readerIter = objectReader.readValues(bufferedReader);

            final Iterable<T> iterable = () -> readerIter;
            Stream<T> result = StreamSupport.stream(iterable.spliterator(), false);
            result.onClose(() -> {
                try {
                    logger.info("Closing for " + filePath.toAbsolutePath());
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

}
