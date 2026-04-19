package io.malicki.bankingsystem.kafka.errorhandling;

import io.malicki.bankingsystem.exception.AccountNotFoundException;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.support.Acknowledgment;

import java.sql.SQLException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ErrorHandlerTest {

    @Mock
    private DeadLetterTopicService dltService;

    @Mock
    private ErrorClassifier errorClassifier;

    @Mock
    private Acknowledgment ack;

    @InjectMocks
    private ErrorHandler errorHandler;

    private ConsumerRecord<String, String> record;

    @BeforeEach
    void setUp() {
        record = new ConsumerRecord<>("topic", 0, 42L, "key", "value");
    }

    @Test
    void handleError_retriableException_doesNotAcknowledge() {
        SQLException ex = new SQLException("db");
        when(errorClassifier.classify(ex)).thenReturn(ErrorCategory.TECHNICAL_TRANSIENT);
        when(errorClassifier.shouldRetry(ex, 0)).thenReturn(true);
        when(errorClassifier.getRetryDelay(ex, 0)).thenReturn(0L);

        errorHandler.handleError(record, ex, ack, "banking-system", 0);

        verify(ack, never()).acknowledge();
    }

    @Test
    void handleError_retriableException_doesNotSendToDlt() {
        SQLException ex = new SQLException("db");
        when(errorClassifier.classify(ex)).thenReturn(ErrorCategory.TECHNICAL_TRANSIENT);
        when(errorClassifier.shouldRetry(ex, 0)).thenReturn(true);
        when(errorClassifier.getRetryDelay(ex, 0)).thenReturn(0L);

        errorHandler.handleError(record, ex, ack, "banking-system", 0);

        verify(dltService, never())
                .sendToDeadLetterTopic(any(), any(), anyString(), anyInt(), any());
    }

    @Test
    void handleError_retriableWithDelay_sleepsBeforeReturning() {
        SQLException ex = new SQLException("db");
        when(errorClassifier.classify(ex)).thenReturn(ErrorCategory.TECHNICAL_TRANSIENT);
        when(errorClassifier.shouldRetry(ex, 0)).thenReturn(true);
        when(errorClassifier.getRetryDelay(ex, 0)).thenReturn(50L);

        long start = System.currentTimeMillis();
        errorHandler.handleError(record, ex, ack, "banking-system", 0);
        long elapsed = System.currentTimeMillis() - start;

        assertThat(elapsed).isGreaterThanOrEqualTo(45L);
    }

    @Test
    void handleError_nonRetriableException_sendsToDlt() {
        AccountNotFoundException ex = new AccountNotFoundException("acc-1");
        when(errorClassifier.classify(ex)).thenReturn(ErrorCategory.BUSINESS_VALIDATION);
        when(errorClassifier.shouldRetry(ex, 0)).thenReturn(false);

        errorHandler.handleError(record, ex, ack, "banking-system", 0);

        verify(dltService).sendToDeadLetterTopic(
                eq(record), eq(ex), eq("banking-system"), eq(1), eq(ErrorCategory.BUSINESS_VALIDATION));
    }

    @Test
    void handleError_nonRetriableException_acknowledgesMessage() {
        AccountNotFoundException ex = new AccountNotFoundException("acc-1");
        when(errorClassifier.classify(ex)).thenReturn(ErrorCategory.BUSINESS_VALIDATION);
        when(errorClassifier.shouldRetry(ex, 0)).thenReturn(false);

        errorHandler.handleError(record, ex, ack, "banking-system", 0);

        verify(ack).acknowledge();
    }

    @Test
    void handleError_maxRetriesExceeded_sendsToDlt() {
        SQLException ex = new SQLException("db");
        when(errorClassifier.classify(ex)).thenReturn(ErrorCategory.TECHNICAL_TRANSIENT);
        when(errorClassifier.shouldRetry(ex, 5)).thenReturn(false);

        errorHandler.handleError(record, ex, ack, "banking-system", 5);

        verify(dltService).sendToDeadLetterTopic(
                eq(record), eq(ex), eq("banking-system"), eq(6), eq(ErrorCategory.TECHNICAL_TRANSIENT));
        verify(ack).acknowledge();
    }

    @Test
    void handleError_threadInterruptedDuringSleep_restoresInterruptFlag() throws InterruptedException {
        SQLException ex = new SQLException("db");
        when(errorClassifier.classify(ex)).thenReturn(ErrorCategory.TECHNICAL_TRANSIENT);
        when(errorClassifier.shouldRetry(ex, 0)).thenReturn(true);
        when(errorClassifier.getRetryDelay(ex, 0)).thenReturn(10_000L);

        Thread worker = new Thread(() -> errorHandler.handleError(record, ex, ack, "banking-system", 0));
        worker.start();
        Thread.sleep(50);
        worker.interrupt();
        worker.join(1_000);

        assertThat(worker.isAlive()).isFalse();
    }
}
