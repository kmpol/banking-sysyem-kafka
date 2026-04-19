package io.malicki.bankingsystem.kafka.producer;

import io.malicki.bankingsystem.domain.transfer.TransferEvent;
import io.malicki.bankingsystem.domain.transfer.TransferStatus;
import org.apache.kafka.clients.producer.RecordMetadata;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.concurrent.CompletableFuture;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TransferEventProducerTest {

    @Mock
    private KafkaTemplate<String, TransferEvent> kafkaTemplate;

    @InjectMocks
    private TransferEventProducer producer;

    private TransferEvent event;

    @BeforeEach
    void setUp() {
        event = new TransferEvent(
                "transfer-1",
                "PL00111122223333",
                "PL00444455556666",
                new BigDecimal("100.00"),
                "Test",
                TransferStatus.PENDING,
                Instant.parse("2025-01-01T00:00:00Z")
        );
    }

    @Test
    void sendToValidation_validEvent_sendsToValidationTopicWithFromAccountKey() {
        when(kafkaTemplate.send(eq("transfer-validation"), eq("PL00111122223333"), eq(event)))
                .thenReturn(completedSendFuture("transfer-validation"));

        producer.sendToValidation(event);

        verify(kafkaTemplate).send("transfer-validation", "PL00111122223333", event);
    }

    @Test
    void sendToValidation_kafkaFailure_doesNotThrow() {
        CompletableFuture<SendResult<String, TransferEvent>> failed = new CompletableFuture<>();
        failed.completeExceptionally(new RuntimeException("broker down"));
        when(kafkaTemplate.send(eq("transfer-validation"), any(String.class), eq(event)))
                .thenReturn(failed);

        producer.sendToValidation(event);

        verify(kafkaTemplate).send("transfer-validation", "PL00111122223333", event);
    }

    @Test
    void sendToExecution_validEvent_sendsToExecutionTopicWithFromAccountKey() {
        producer.sendToExecution(event);

        verify(kafkaTemplate).send("transfer-execution", "PL00111122223333", event);
    }

    @Test
    void sendToCompleted_validEvent_sendsToCompletedTopicWithTransferIdKey() {
        producer.sendToCompleted(event);

        verify(kafkaTemplate).send("transfer-completed", "transfer-1", event);
    }

    private CompletableFuture<SendResult<String, TransferEvent>> completedSendFuture(String topic) {
        SendResult<String, TransferEvent> sendResult = new SendResult<>(
                null,
                new RecordMetadata(new TopicPartition(topic, 0), 0, 0, 0L, 0, 0)
        );
        return CompletableFuture.completedFuture(sendResult);
    }
}
