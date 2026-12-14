package com.tramchester.cloud;

import com.github.cliftonlabs.json_simple.JsonObject;
import com.github.cliftonlabs.json_simple.Jsoner;
import com.netflix.governator.guice.lazy.LazySingleton;
import com.tramchester.metrics.Timing;
import jakarta.inject.Inject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.awscore.exception.AwsServiceException;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.*;

import javax.annotation.PostConstruct;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;

import static java.lang.String.format;
import static java.time.format.DateTimeFormatter.ISO_INSTANT;
import static org.slf4j.event.Level.DEBUG;

@LazySingleton
public class SQSSubscriberFactory {
    private static final Logger logger = LoggerFactory.getLogger(SQSSubscriberFactory.class);

    private SqsClient sqsClient;
    private final SNSPublisherSubscriber snsPublisherSubscrinber;

    @Inject
    public SQSSubscriberFactory(SNSPublisherSubscriber snsPublisherSubscrinber) {
        this.snsPublisherSubscrinber = snsPublisherSubscrinber;
    }

    @PostConstruct
    public void start() {
        logger.info("starting");
        sqsClient = SqsClient.create();
        logger.info("started");
    }

    /***
     * create sqs queue subscriber for a SNS topic , note changing retention period might require delete of the queue
     * @param queueName name of the queue, created if needed
     * @param topicName name of the SNS topic
     * @param retentionPeriodSeconds lifetime of messages in the queue
     * @return the subscriber
     */
    public SQSSubscriber getFor(final String queueName, final String topicName, final long retentionPeriodSeconds) {
        logger.info(format("Get subscriber for queue %s and topic %s retention %s seconds", queueName, topicName, retentionPeriodSeconds));

        if (topicName==null) {
            throw new RuntimeException("Null topic");
        }
        if (topicName.isEmpty()) {
            throw new RuntimeException("Empty topic");
        }

        final String queueUrl = createQueueIfNeeded(queueName, retentionPeriodSeconds);

        if (queueUrl.isEmpty()) {
            logger.error("Unable to get queue URL for " + queueName);
            return null;
        }

        final String topicARN = snsPublisherSubscrinber.getTopicUrnFor(topicName);

        if (topicARN.isEmpty()) {
            logger.error("Unable to get topic");
            return null;
        }

        try {

            ConfiguredSQLSubscriber subscriber = new ConfiguredSQLSubscriber(sqsClient, queueUrl, topicARN);

            subscriber.updatePolicyFor();

            final String queueArn = subscriber.getARN();
            snsPublisherSubscrinber.subscribeQueueTo(topicARN, queueArn);

            return subscriber;
        }
        catch (AwsServiceException exception) {
            logger.error(format("Unable to create subscriber for queue %s and topic %s retention %s ",
                    queueName, topicName, retentionPeriodSeconds), exception);
            return null;
        }
    }

    private String createQueueIfNeeded(final String queueName, final long retentionPeriodSeconds) {
        // idempotent if request same each time

        final Map<QueueAttributeName, String> attributes = new HashMap<>();
        attributes.put(QueueAttributeName.MESSAGE_RETENTION_PERIOD, Long.toString(retentionPeriodSeconds));

        try (Timing _ = new Timing(logger, DEBUG, "Create queue " + queueName)) {
            CreateQueueRequest createQueueRequest = CreateQueueRequest.builder().queueName(queueName).
                    attributes(attributes).build();

            final CreateQueueResponse result = sqsClient.createQueue(createQueueRequest);

            String queueUrl = result.queueUrl();
            logger.info(format("Got/Create queue %s url: %s retention %s seconds", queueName, queueUrl, retentionPeriodSeconds));
            return queueUrl;
        }
        catch (SdkClientException | SqsException awsSdkException) {
            logger.error("Unable to create queue " + queueName, awsSdkException);
            return "";
        }

    }

    private static class ConfiguredSQLSubscriber implements SQSSubscriber {
        private static final Logger logger = LoggerFactory.getLogger(ConfiguredSQLSubscriber.class);

        private final SqsClient sqsClient;
        private final String queueUrl;
        private final String topicARN;

        public ConfiguredSQLSubscriber(SqsClient sqsClient, String queueUrl, String topicARN) {
            this.sqsClient = sqsClient;
            this.queueUrl = queueUrl;
            this.topicARN = topicARN;
        }

        private List<Message> receiveMessageBatch(final int maxNumber, final Duration timeout) {
            logger.debug(format("Receive messages max:%s timeout: %s", maxNumber, timeout));

            final List<Message> buffer = new LinkedList<>();
            final LocalDateTime stopTime = LocalDateTime.now().plus(timeout);
            final Integer timeoutLong = Math.toIntExact(timeout.getSeconds());

            int countDown = maxNumber;
            while(countDown>0 && LocalDateTime.now().isBefore(stopTime)) {
                final ReceiveMessageRequest receiveMsgReq = ReceiveMessageRequest.builder().
                        queueUrl(queueUrl).
                        waitTimeSeconds(timeoutLong).
                        maxNumberOfMessages(10). // 10 is the max
                        build();

                final ReceiveMessageResponse receiveResult = sqsClient.receiveMessage(receiveMsgReq);

                if (receiveResult.hasMessages()) {
                    final List<Message> messages = receiveResult.messages();
                    buffer.addAll(messages);
                    countDown = countDown - messages.size();
                }
            }

            return buffer;
        }

        @Override
        public String receiveMessage(final Duration timeout) {
            final List<Message> msgs;

            try (Timing _ = new Timing(logger, DEBUG,"receive with timeout " + timeout.toSeconds() + " seconds")) {
                msgs = receiveMessageBatch(100, timeout);
            }
            catch (SdkClientException | SqsException awsSdkException) {
                logger.error("Unable to receive messages from queue " + queueUrl, awsSdkException);
                return "";
            }

            if (msgs.isEmpty()) {
                logger.info("No messages received for " + queueUrl);
                return "";
            } else {
                final List<String> ids = msgs.stream().map(Message::messageId).toList();
                logger.info(format("queue %s received %s messages ids %s", queueUrl, msgs.size(), ids));
            }

            // only process and delete one message at a time due to way rest of live data works
            final String text = extractMostUpToDateMessageBody(msgs);

            if (!deleteMessages(msgs)) {
                // only warning here since message retention is set to 60 seconds for the live data feed
                logger.warn("Failed to delete all received messages");
            }
            msgs.clear();

            return text;
        }

        private String extractMostUpToDateMessageBody(final List<Message> msgs) {
            // discard if not SNS or if not expected topic
            List<JsonObject> parsedMessages = msgs.stream().
                    map(msg -> Jsoner.deserialize(msg.body(), new JsonObject())).
                    filter(json -> json.containsKey("TopicArn")).
                    filter(json -> topicARN.equals(json.get("TopicArn"))).
                    filter(json -> json.containsKey("Message")).
                    filter(json -> json.containsKey("Timestamp")).
                    toList();

            if (parsedMessages.isEmpty()) {
                logger.warn("No messages parsed successfully");
                return "";
            }

            List<JsonObject> sorted = parsedMessages.stream().sorted(this::compare).toList();
            if (sorted.isEmpty()) {
                logger.warn("No messages remaining after sorting");
            } else {
                logger.debug("Successful got target message");
            }
            // TODO Just used the first one here, so cope with mismatch in pub/sub cadence.....
            // but should we log this as might indicate an issue?
            return extractPayloadFrom(sorted.getFirst());
        }

        private int compare(JsonObject a, JsonObject b) {
            Instant timeA = Instant.from(ISO_INSTANT.parse((String) a.get("Timestamp")));
            Instant timeB = Instant.from(ISO_INSTANT.parse((String) b.get("Timestamp")));
            return timeB.compareTo(timeA);
        }

        private String getARN() {
            GetQueueAttributesRequest getQueueAttributesRequest = GetQueueAttributesRequest.builder().queueUrl(queueUrl).
                    attributeNames(QueueAttributeName.QUEUE_ARN).build();

            GetQueueAttributesResponse attributesResult = sqsClient.getQueueAttributes(getQueueAttributesRequest);

            return attributesResult.attributes().get(QueueAttributeName.QUEUE_ARN);
        }

        private boolean deleteMessages(final List<Message> messages) {

            boolean allDeleted = false;
            try {
                final List<DeleteMessageBatchRequestEntry> entries = messages.stream().
                        map(SQSSubscriberFactory::createDeleteRequest).
                        toList();
                final DeleteMessageBatchRequest batchRequest = DeleteMessageBatchRequest.builder().queueUrl(queueUrl).entries(entries).build();
                final DeleteMessageBatchResponse response = sqsClient.deleteMessageBatch(batchRequest);

                if (response.hasSuccessful()) {
                    final List<DeleteMessageBatchResultEntry> success = response.successful();
                    logger.info(format("Deleted (%s out of %s) messages", success.size(), messages.size()));
                    allDeleted = (success.size() == messages.size());
                }
                if (response.hasFailed()) {
                    final List<BatchResultErrorEntry> failed = response.failed();
                    // only warning here since message retention is set to 60 seconds for the live data feed
                    logger.warn(format("Failed to delete (%s out of %s) messages: %s", failed.size(), messages.size(), failed));
                }
            }
            catch (SdkClientException | SqsException awsSdkException) {
                logger.error(format("Unable to delete %s messages from queue %s", messages.size(), queueUrl), awsSdkException);
            }
            return allDeleted;
        }

        private String extractPayloadFrom(JsonObject jsonObject) {
            if (jsonObject.containsKey("Message")) {
                return (String) jsonObject.get("Message");
            } else {
                logger.error(format("Matched message did not contain Message %s", jsonObject));
                return "";
            }
        }

        public void updatePolicyFor() {
            String queueARN = getARN();
            logger.info(format("Update policy for queue url: %s ARN: %s sns topic ARN: %s",
                    queueUrl, queueARN, topicARN));

            String policyStatement = createPolicyStatement(queueARN, topicARN);

            Map<QueueAttributeName, String> snsPublishAttributes = new HashMap<>();
            snsPublishAttributes.put(QueueAttributeName.POLICY, policyStatement);
            SetQueueAttributesRequest setQueueAttributesRequest = SetQueueAttributesRequest.builder().queueUrl(queueUrl).
                    attributes(snsPublishAttributes).build();

            sqsClient.setQueueAttributes(setQueueAttributesRequest);
        }

        private static String createPolicyStatement(String queueArn, String topicArn) {
            return String.format("""
                    {
                      "Statement": [
                        {
                          "Effect": "Allow",
                          "Principal": {
                            "Service": "sns.amazonaws.com"
                          },
                          "Action": "sqs:SendMessage",
                          "Resource": "%s",
                          "Condition": {
                            "ArnEquals": {
                              "aws:SourceArn": "%s"
                            }
                          }
                        }
                      ]
                    }""", queueArn, topicArn);
        }
    }

    private static DeleteMessageBatchRequestEntry createDeleteRequest(Message msg) {
        return DeleteMessageBatchRequestEntry.builder().
                id(msg.messageId()).
                receiptHandle(msg.receiptHandle()).build();
    }
}
