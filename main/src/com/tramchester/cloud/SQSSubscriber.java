package com.tramchester.cloud;

import java.time.Duration;

public interface SQSSubscriber {
    String receiveMessage(Duration timeout);
}
