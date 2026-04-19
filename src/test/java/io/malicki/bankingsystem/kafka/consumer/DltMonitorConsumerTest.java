package io.malicki.bankingsystem.kafka.consumer;

import io.malicki.bankingsystem.kafka.errorhandling.ErrorCategory;
import io.malicki.bankingsystem.kafka.errorhandling.FailedMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.support.Acknowledgment;

import java.time.Instant;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class DltMonitorConsumerTest {

    @Mock
    private Acknowledgment ack;

    private DltMonitorConsumer consumer;

    @BeforeEach
    void setUp() {
        consumer = new DltMonitorConsumer();
    }

    @Test
    void consumeDlt_validMessage_incrementsTopicCounter() {
        FailedMessage msg = sampleMessage("transfer-validation", ErrorCategory.BUSINESS_VALIDATION);

        consumer.consumeDlt(msg, ack);

        Map<String, AtomicLong> byTopic = consumer.getDltCountByTopic();
        assertThat(byTopic).containsKey("transfer-validation");
        assertThat(byTopic.get("transfer-validation").get()).isEqualTo(1);
    }

    @Test
    void consumeDlt_validMessage_incrementsCategoryCounter() {
        FailedMessage msg = sampleMessage("transfer-validation", ErrorCategory.BUSINESS_VALIDATION);

        consumer.consumeDlt(msg, ack);

        Map<ErrorCategory, AtomicLong> byCategory = consumer.getDltCountByCategory();
        assertThat(byCategory.get(ErrorCategory.BUSINESS_VALIDATION).get()).isEqualTo(1);
    }

    @Test
    void consumeDlt_validMessage_acknowledges() {
        FailedMessage msg = sampleMessage("transfer-validation", ErrorCategory.BUSINESS_VALIDATION);

        consumer.consumeDlt(msg, ack);

        verify(ack).acknowledge();
    }

    @Test
    void consumeDlt_multipleMessagesSameTopic_accumulatesCount() {
        consumer.consumeDlt(sampleMessage("transfer-validation", ErrorCategory.UNKNOWN), ack);
        consumer.consumeDlt(sampleMessage("transfer-validation", ErrorCategory.UNKNOWN), ack);
        consumer.consumeDlt(sampleMessage("transfer-validation", ErrorCategory.UNKNOWN), ack);

        assertThat(consumer.getDltCountByTopic().get("transfer-validation").get()).isEqualTo(3);
        assertThat(consumer.getDltCountByCategory().get(ErrorCategory.UNKNOWN).get()).isEqualTo(3);
    }

    @Test
    void consumeDlt_differentTopics_trackedSeparately() {
        consumer.consumeDlt(sampleMessage("transfer-validation", ErrorCategory.UNKNOWN), ack);
        consumer.consumeDlt(sampleMessage("transfer-execution", ErrorCategory.TECHNICAL_TRANSIENT), ack);

        Map<String, AtomicLong> byTopic = consumer.getDltCountByTopic();
        assertThat(byTopic.get("transfer-validation").get()).isEqualTo(1);
        assertThat(byTopic.get("transfer-execution").get()).isEqualTo(1);
    }

    @Test
    void getDltCountByTopic_returnsDefensiveCopy() {
        consumer.consumeDlt(sampleMessage("transfer-validation", ErrorCategory.UNKNOWN), ack);

        Map<String, AtomicLong> firstCopy = consumer.getDltCountByTopic();
        firstCopy.clear();
        Map<String, AtomicLong> secondCopy = consumer.getDltCountByTopic();

        assertThat(secondCopy).containsKey("transfer-validation");
    }

    @Test
    void getDltCountByCategory_returnsDefensiveCopy() {
        consumer.consumeDlt(sampleMessage("transfer-validation", ErrorCategory.UNKNOWN), ack);

        Map<ErrorCategory, AtomicLong> firstCopy = consumer.getDltCountByCategory();
        firstCopy.clear();
        Map<ErrorCategory, AtomicLong> secondCopy = consumer.getDltCountByCategory();

        assertThat(secondCopy).containsKey(ErrorCategory.UNKNOWN);
    }

    private FailedMessage sampleMessage(String originalTopic, ErrorCategory category) {
        FailedMessage msg = new FailedMessage();
        msg.setOriginalTopic(originalTopic);
        msg.setOriginalPartition(0);
        msg.setOriginalOffset(1L);
        msg.setOriginalKey("k");
        msg.setOriginalValue("{}");
        msg.setExceptionType("java.lang.RuntimeException");
        msg.setExceptionMessage("boom");
        msg.setStackTrace("stack");
        msg.setAttemptCount(1);
        msg.setFailedAt(Instant.parse("2025-01-01T00:00:00Z"));
        msg.setConsumerGroupId("banking-system");
        msg.setErrorCategory(category);
        msg.setRetryable(category.isAutoRetryFromDlt());
        return msg;
    }
}
