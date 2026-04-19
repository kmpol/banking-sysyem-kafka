package io.malicki.bankingsystem.kafka.outbox;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.malicki.bankingsystem.domain.outbox.OutboxEvent;
import io.malicki.bankingsystem.domain.outbox.OutboxRepository;
import io.malicki.bankingsystem.domain.transfer.TransferEvent;
import io.malicki.bankingsystem.domain.transfer.TransferStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OutboxServiceTest {

    @Mock
    private OutboxRepository outboxRepository;

    @Mock
    private ObjectMapper objectMapper;

    @InjectMocks
    private OutboxService outboxService;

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
    void saveOutboxEvent_validEvent_persistsSerializedPayload() throws Exception {
        when(objectMapper.writeValueAsString(event)).thenReturn("{\"transferId\":\"transfer-1\"}");

        outboxService.saveOutboxEvent(
                "transfer-1",
                "TransferCreated",
                "transfer-validation",
                "PL00111122223333",
                event
        );

        ArgumentCaptor<OutboxEvent> captor = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outboxRepository).save(captor.capture());
        OutboxEvent saved = captor.getValue();
        assertThat(saved.getPayload()).isEqualTo("{\"transferId\":\"transfer-1\"}");
    }

    @Test
    void saveOutboxEvent_validEvent_setsAllMetadataFields() throws Exception {
        when(objectMapper.writeValueAsString(event)).thenReturn("{}");

        outboxService.saveOutboxEvent(
                "transfer-1",
                "TransferCreated",
                "transfer-validation",
                "PL00111122223333",
                event
        );

        ArgumentCaptor<OutboxEvent> captor = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outboxRepository).save(captor.capture());
        OutboxEvent saved = captor.getValue();
        assertThat(saved.getAggregateId()).isEqualTo("transfer-1");
        assertThat(saved.getEventType()).isEqualTo("TransferCreated");
        assertThat(saved.getDestinationTopic()).isEqualTo("transfer-validation");
        assertThat(saved.getRoutingKey()).isEqualTo("PL00111122223333");
        assertThat(saved.isProcessed()).isFalse();
    }

    @Test
    void saveOutboxEvent_serializationFails_throwsRuntimeException() throws Exception {
        when(objectMapper.writeValueAsString(event))
                .thenThrow(new JsonProcessingException("bad json") {});

        assertThatThrownBy(() -> outboxService.saveOutboxEvent(
                "transfer-1",
                "TransferCreated",
                "transfer-validation",
                "PL00111122223333",
                event
        ))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("Failed to save outbox event");

        verify(outboxRepository, never()).save(any(OutboxEvent.class));
    }

    @Test
    void saveOutboxEvent_repositoryFails_wrapsInRuntimeException() throws Exception {
        when(objectMapper.writeValueAsString(event)).thenReturn("{}");
        when(outboxRepository.save(any(OutboxEvent.class)))
                .thenThrow(new RuntimeException("db down"));

        assertThatThrownBy(() -> outboxService.saveOutboxEvent(
                "transfer-1",
                "TransferCreated",
                "transfer-validation",
                "PL00111122223333",
                event
        ))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("Failed to save outbox event");
    }
}
