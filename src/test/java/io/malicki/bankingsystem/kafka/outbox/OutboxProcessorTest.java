package io.malicki.bankingsystem.kafka.outbox;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.malicki.bankingsystem.domain.outbox.OutboxEvent;
import io.malicki.bankingsystem.domain.outbox.OutboxRepository;
import io.malicki.bankingsystem.domain.transfer.TransferEvent;
import io.malicki.bankingsystem.domain.transfer.TransferStatus;
import org.apache.kafka.clients.producer.RecordMetadata;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;

import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OutboxProcessorTest {

    @Mock
    private OutboxRepository outboxRepository;

    @Mock
    private KafkaTemplate<String, TransferEvent> kafkaTemplate;

    @Mock
    private ObjectMapper objectMapper;

    @InjectMocks
    private OutboxProcessor outboxProcessor;

    private ListAppender<ILoggingEvent> logAppender;
    private Logger monitorLogger;

    @BeforeEach
    void setUp() {
        monitorLogger = (Logger) LoggerFactory.getLogger(OutboxProcessor.class);
        logAppender = new ListAppender<>();
        logAppender.start();
        monitorLogger.addAppender(logAppender);
    }

    @AfterEach
    void tearDown() {
        monitorLogger.detachAppender(logAppender);
    }

    @Test
    void processOutbox_noPendingEvents_doesNotCallKafka() {
        when(outboxRepository.findTop100ByProcessedFalseOrderByCreatedAtAsc())
                .thenReturn(Collections.emptyList());

        outboxProcessor.processOutbox();

        verify(kafkaTemplate, never()).send(anyString(), anyString(), any(TransferEvent.class));
    }

    @Test
    void processOutbox_pendingEvents_sendsEachToKafka() throws Exception {
        OutboxEvent event1 = sampleEvent(1L);
        OutboxEvent event2 = sampleEvent(2L);
        when(outboxRepository.findTop100ByProcessedFalseOrderByCreatedAtAsc())
                .thenReturn(List.of(event1, event2));
        when(objectMapper.readValue(anyString(), eq(TransferEvent.class)))
                .thenReturn(new TransferEvent());
        when(kafkaTemplate.send(anyString(), anyString(), any(TransferEvent.class)))
                .thenReturn(completedSendFuture());

        outboxProcessor.processOutbox();

        verify(kafkaTemplate, org.mockito.Mockito.times(2))
                .send(anyString(), anyString(), any(TransferEvent.class));
    }

    @Test
    void processOutbox_successfulSend_marksEventProcessed() throws Exception {
        OutboxEvent event = sampleEvent(1L);
        when(outboxRepository.findTop100ByProcessedFalseOrderByCreatedAtAsc())
                .thenReturn(List.of(event));
        when(objectMapper.readValue(anyString(), eq(TransferEvent.class)))
                .thenReturn(new TransferEvent());
        when(kafkaTemplate.send(anyString(), anyString(), any(TransferEvent.class)))
                .thenReturn(completedSendFuture());

        outboxProcessor.processOutbox();

        ArgumentCaptor<OutboxEvent> captor = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outboxRepository).save(captor.capture());
        OutboxEvent saved = captor.getValue();
        assertThat(saved.isProcessed()).isTrue();
        assertThat(saved.getProcessedAt()).isNotNull();
    }

    @Test
    void processOutbox_kafkaSendFails_incrementsRetryCountAndNotMarkedProcessed() throws Exception {
        OutboxEvent event = sampleEvent(1L);
        event.setRetryCount(2);
        when(outboxRepository.findTop100ByProcessedFalseOrderByCreatedAtAsc())
                .thenReturn(List.of(event));
        when(objectMapper.readValue(anyString(), eq(TransferEvent.class)))
                .thenReturn(new TransferEvent());
        CompletableFuture<SendResult<String, TransferEvent>> failed = new CompletableFuture<>();
        failed.completeExceptionally(new RuntimeException("kafka down"));
        when(kafkaTemplate.send(anyString(), anyString(), any(TransferEvent.class)))
                .thenReturn(failed);

        outboxProcessor.processOutbox();

        ArgumentCaptor<OutboxEvent> captor = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outboxRepository).save(captor.capture());
        OutboxEvent saved = captor.getValue();
        assertThat(saved.getRetryCount()).isEqualTo(3);
        assertThat(saved.isProcessed()).isFalse();
    }

    @Test
    void processOutbox_deserializationFails_incrementsRetryCount() throws Exception {
        OutboxEvent event = sampleEvent(1L);
        event.setRetryCount(0);
        when(outboxRepository.findTop100ByProcessedFalseOrderByCreatedAtAsc())
                .thenReturn(List.of(event));
        when(objectMapper.readValue(anyString(), eq(TransferEvent.class)))
                .thenThrow(new JsonProcessingException("bad") {});

        outboxProcessor.processOutbox();

        verify(kafkaTemplate, never()).send(anyString(), anyString(), any(TransferEvent.class));
        ArgumentCaptor<OutboxEvent> captor = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outboxRepository).save(captor.capture());
        assertThat(captor.getValue().getRetryCount()).isEqualTo(1);
    }

    @Test
    void processOutbox_partialFailure_processesRemainingEvents() throws Exception {
        OutboxEvent event1 = sampleEvent(1L);
        OutboxEvent event2 = sampleEvent(2L);
        when(outboxRepository.findTop100ByProcessedFalseOrderByCreatedAtAsc())
                .thenReturn(List.of(event1, event2));
        when(objectMapper.readValue(anyString(), eq(TransferEvent.class)))
                .thenThrow(new JsonProcessingException("bad") {})
                .thenReturn(new TransferEvent());
        when(kafkaTemplate.send(anyString(), anyString(), any(TransferEvent.class)))
                .thenReturn(completedSendFuture());

        outboxProcessor.processOutbox();

        verify(kafkaTemplate, org.mockito.Mockito.times(1))
                .send(anyString(), anyString(), any(TransferEvent.class));
        verify(outboxRepository, org.mockito.Mockito.times(2)).save(any(OutboxEvent.class));
    }

    @Test
    void monitorOutbox_noPending_doesNotLog() {
        when(outboxRepository.countByProcessedFalse()).thenReturn(0L);

        outboxProcessor.monitorOutbox();

        assertThat(logAppender.list).isEmpty();
    }

    @Test
    void monitorOutbox_belowThreshold_logsInfo() {
        when(outboxRepository.countByProcessedFalse()).thenReturn(50L);

        outboxProcessor.monitorOutbox();

        assertThat(logAppender.list)
                .anyMatch(e -> e.getLevel() == Level.INFO
                        && e.getFormattedMessage().contains("50"));
        assertThat(logAppender.list)
                .noneMatch(e -> e.getLevel() == Level.WARN);
    }

    @Test
    void monitorOutbox_aboveHundred_logsWarning() {
        when(outboxRepository.countByProcessedFalse()).thenReturn(150L);

        outboxProcessor.monitorOutbox();

        assertThat(logAppender.list)
                .anyMatch(e -> e.getLevel() == Level.WARN
                        && e.getFormattedMessage().contains("HIGH OUTBOX LAG"));
    }

    private OutboxEvent sampleEvent(long id) {
        OutboxEvent event = new OutboxEvent();
        event.setId(id);
        event.setAggregateId("transfer-" + id);
        event.setEventType("TransferCreated");
        event.setDestinationTopic("transfer-validation");
        event.setRoutingKey("account-1");
        event.setPayload("{}");
        event.setProcessed(false);
        event.setCreatedAt(Instant.parse("2025-01-01T00:00:00Z"));
        event.setRetryCount(0);
        return event;
    }

    private CompletableFuture<SendResult<String, TransferEvent>> completedSendFuture() {
        SendResult<String, TransferEvent> sendResult = new SendResult<>(
                null,
                new RecordMetadata(new TopicPartition("t", 0), 0, 0, 0L, 0, 0)
        );
        return CompletableFuture.completedFuture(sendResult);
    }
}
