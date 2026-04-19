package io.malicki.bankingsystem.kafka.consumer;

import io.malicki.bankingsystem.domain.transfer.TransferEvent;
import io.malicki.bankingsystem.domain.transfer.TransferStatus;
import io.malicki.bankingsystem.kafka.errorhandling.ErrorHandler;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.support.Acknowledgment;

import java.math.BigDecimal;
import java.time.Instant;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class NotificationConsumerTest {

    @Mock
    private ErrorHandler errorHandler;

    @Mock
    private Acknowledgment ack;

    @InjectMocks
    private NotificationConsumer consumer;

    private ConsumerRecord<String, TransferEvent> record;

    @BeforeEach
    void setUp() {
        TransferEvent event = new TransferEvent(
                "transfer-1",
                "PL00111122223333",
                "PL00444455556666",
                new BigDecimal("100.00"),
                "Test",
                TransferStatus.COMPLETED,
                Instant.parse("2025-01-01T00:00:00Z")
        );
        record = new ConsumerRecord<>("transfer-completed", 0, 10L, "transfer-1", event);
    }

    @Test
    void consume_completedEvent_acknowledgesMessage() {
        consumer.consume(record, ack);

        verify(ack).acknowledge();
    }

    @Test
    void consume_completedEvent_neverCallsErrorHandler() {
        consumer.consume(record, ack);

        verify(errorHandler, never()).handleError(any(), any(), any(), anyString(), anyInt());
    }
}
