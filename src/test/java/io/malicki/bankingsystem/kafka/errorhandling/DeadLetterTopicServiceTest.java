package io.malicki.bankingsystem.kafka.errorhandling;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.RecordMetadata;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.header.internals.RecordHeader;
import org.apache.kafka.common.header.internals.RecordHeaders;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DeadLetterTopicServiceTest {

    @Mock
    private KafkaTemplate<String, FailedMessage> dltKafkaTemplate;

    @Mock
    private ObjectMapper objectMapper;

    @InjectMocks
    private DeadLetterTopicService dltService;

    private ConsumerRecord<String, String> record;

    @BeforeEach
    void setUp() {
        RecordHeaders headers = new RecordHeaders();
        headers.add(new RecordHeader("trace-id", "abc".getBytes(StandardCharsets.UTF_8)));
        record = new ConsumerRecord<>(
                "transfer-validation",
                2,
                42L,
                0L,
                null,
                0,
                0,
                "original-key",
                "original-value",
                headers,
                java.util.Optional.empty()
        );
    }

    @Test
    void sendToDeadLetterTopic_validRecord_sendsToDltSuffixedTopic() throws Exception {
        when(objectMapper.writeValueAsString(any())).thenReturn("\"original-value\"");
        when(dltKafkaTemplate.send(anyString(), anyString(), any(FailedMessage.class)))
                .thenReturn(completedFuture());

        dltService.sendToDeadLetterTopic(
                record, new RuntimeException("boom"), "banking-system", 1, ErrorCategory.UNKNOWN);

        verify(dltKafkaTemplate).send(eq("transfer-validation-dlt"), eq("original-key"), any(FailedMessage.class));
    }

    @Test
    void sendToDeadLetterTopic_buildsFailedMessageWithAllFields() throws Exception {
        when(objectMapper.writeValueAsString(any())).thenReturn("\"original-value\"");
        when(dltKafkaTemplate.send(anyString(), anyString(), any(FailedMessage.class)))
                .thenReturn(completedFuture());
        RuntimeException ex = new RuntimeException("boom");

        dltService.sendToDeadLetterTopic(record, ex, "banking-system", 3, ErrorCategory.UNKNOWN);

        ArgumentCaptor<FailedMessage> captor = ArgumentCaptor.forClass(FailedMessage.class);
        verify(dltKafkaTemplate).send(anyString(), anyString(), captor.capture());
        FailedMessage msg = captor.getValue();
        assertThat(msg.getOriginalTopic()).isEqualTo("transfer-validation");
        assertThat(msg.getOriginalPartition()).isEqualTo(2);
        assertThat(msg.getOriginalOffset()).isEqualTo(42L);
        assertThat(msg.getOriginalKey()).isEqualTo("original-key");
        assertThat(msg.getOriginalValue()).isEqualTo("\"original-value\"");
        assertThat(msg.getExceptionType()).isEqualTo("java.lang.RuntimeException");
        assertThat(msg.getExceptionMessage()).isEqualTo("boom");
        assertThat(msg.getStackTrace()).contains("RuntimeException");
        assertThat(msg.getAttemptCount()).isEqualTo(3);
        assertThat(msg.getConsumerGroupId()).isEqualTo("banking-system");
        assertThat(msg.getErrorCategory()).isEqualTo(ErrorCategory.UNKNOWN);
        assertThat(msg.isRetryable()).isEqualTo(ErrorCategory.UNKNOWN.isAutoRetryFromDlt());
        assertThat(msg.getHeaders()).containsEntry("trace-id", "abc");
    }

    @Test
    void sendToDeadLetterTopic_serializationFails_fallsBackToToString() throws Exception {
        when(objectMapper.writeValueAsString(any()))
                .thenThrow(new JsonProcessingException("bad") {});
        when(dltKafkaTemplate.send(anyString(), anyString(), any(FailedMessage.class)))
                .thenReturn(completedFuture());

        dltService.sendToDeadLetterTopic(
                record, new RuntimeException("boom"), "banking-system", 1, ErrorCategory.UNKNOWN);

        ArgumentCaptor<FailedMessage> captor = ArgumentCaptor.forClass(FailedMessage.class);
        verify(dltKafkaTemplate).send(anyString(), anyString(), captor.capture());
        assertThat(captor.getValue().getOriginalValue()).isEqualTo("original-value");
    }

    @Test
    void sendToDeadLetterTopic_nullRecordKey_handlesGracefully() throws Exception {
        ConsumerRecord<String, String> nullKeyRecord = new ConsumerRecord<>(
                "transfer-validation", 0, 0L, null, "value");
        when(objectMapper.writeValueAsString(any())).thenReturn("\"value\"");
        when(dltKafkaTemplate.send(anyString(), any(), any(FailedMessage.class)))
                .thenReturn(completedFuture());

        dltService.sendToDeadLetterTopic(
                nullKeyRecord, new RuntimeException("boom"), "banking-system", 1, ErrorCategory.UNKNOWN);

        ArgumentCaptor<FailedMessage> captor = ArgumentCaptor.forClass(FailedMessage.class);
        verify(dltKafkaTemplate).send(anyString(), any(), captor.capture());
        assertThat(captor.getValue().getOriginalKey()).isNull();
    }

    @Test
    void sendToDeadLetterTopic_successfulSend_incrementsCounter() throws Exception {
        when(objectMapper.writeValueAsString(any())).thenReturn("\"value\"");
        when(dltKafkaTemplate.send(anyString(), anyString(), any(FailedMessage.class)))
                .thenReturn(completedFuture());
        long before = dltService.getDltMessageCount();

        dltService.sendToDeadLetterTopic(
                record, new RuntimeException("boom"), "banking-system", 1, ErrorCategory.UNKNOWN);

        assertThat(dltService.getDltMessageCount()).isEqualTo(before + 1);
    }

    @Test
    void sendToDeadLetterTopic_kafkaSendFails_doesNotThrow() throws Exception {
        when(objectMapper.writeValueAsString(any())).thenReturn("\"value\"");
        CompletableFuture<SendResult<String, FailedMessage>> failed = new CompletableFuture<>();
        failed.completeExceptionally(new RuntimeException("broker down"));
        when(dltKafkaTemplate.send(anyString(), anyString(), any(FailedMessage.class)))
                .thenReturn(failed);

        dltService.sendToDeadLetterTopic(
                record, new RuntimeException("boom"), "banking-system", 1, ErrorCategory.UNKNOWN);
    }

    @Test
    void getDltMessageCount_initiallyZero() {
        DeadLetterTopicService freshService = new DeadLetterTopicService(dltKafkaTemplate, objectMapper);

        assertThat(freshService.getDltMessageCount()).isZero();
    }

    private CompletableFuture<SendResult<String, FailedMessage>> completedFuture() {
        SendResult<String, FailedMessage> result = new SendResult<>(
                null,
                new RecordMetadata(new TopicPartition("dlt", 0), 0, 0, 0L, 0, 0)
        );
        return CompletableFuture.completedFuture(result);
    }
}
