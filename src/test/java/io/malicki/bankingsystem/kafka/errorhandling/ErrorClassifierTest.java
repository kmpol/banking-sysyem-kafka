package io.malicki.bankingsystem.kafka.errorhandling;

import io.malicki.bankingsystem.exception.AccountNotFoundException;
import io.malicki.bankingsystem.exception.InsufficientFundsException;
import io.malicki.bankingsystem.exception.InvalidAccountException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.math.BigDecimal;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.sql.SQLException;
import java.sql.SQLTransientException;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.arguments;

class ErrorClassifierTest {

    private ErrorClassifier classifier;

    @BeforeEach
    void setUp() {
        classifier = new ErrorClassifier();
    }

    static Stream<org.junit.jupiter.params.provider.Arguments> businessExceptions() {
        return Stream.of(
                arguments(new AccountNotFoundException("acc-1")),
                arguments(new InsufficientFundsException("acc-1", BigDecimal.ONE, BigDecimal.TEN)),
                arguments(new InvalidAccountException("acc-1", "inactive")),
                arguments(new IllegalArgumentException("bad arg")),
                arguments(new IllegalStateException("bad state"))
        );
    }

    @ParameterizedTest
    @MethodSource("businessExceptions")
    void classify_businessException_returnsBusinessValidation(Exception exception) {
        assertThat(classifier.classify(exception))
                .isEqualTo(ErrorCategory.BUSINESS_VALIDATION);
    }

    @Test
    void classify_jsonParseException_returnsDeserialization() {
        Exception ex = new RuntimeException("failed to parse JSON");

        assertThat(classifier.classify(ex)).isEqualTo(ErrorCategory.DESERIALIZATION);
    }

    @Test
    void classify_deserializeKeyword_returnsDeserialization() {
        Exception ex = new RuntimeException("cannot deserialize payload");

        assertThat(classifier.classify(ex)).isEqualTo(ErrorCategory.DESERIALIZATION);
    }

    static Stream<org.junit.jupiter.params.provider.Arguments> technicalExceptions() {
        return Stream.of(
                arguments(new SQLException("db error")),
                arguments(new SQLTransientException("transient")),
                arguments(new SocketTimeoutException("timeout")),
                arguments(new ConnectException("refused")),
                arguments(new RuntimeException("timeout exceeded")),
                arguments(new RuntimeException("connection reset")),
                arguments(new RuntimeException("lock wait timeout"))
        );
    }

    @ParameterizedTest
    @MethodSource("technicalExceptions")
    void classify_technicalException_returnsTechnicalTransient(Exception exception) {
        assertThat(classifier.classify(exception))
                .isEqualTo(ErrorCategory.TECHNICAL_TRANSIENT);
    }

    @Test
    void classify_unknownException_returnsUnknown() {
        Exception ex = new RuntimeException("some weird error");

        assertThat(classifier.classify(ex)).isEqualTo(ErrorCategory.UNKNOWN);
    }

    @Test
    void classify_exceptionWithNullMessage_returnsUnknownWithoutNpe() {
        Exception ex = new RuntimeException((String) null);

        assertThat(classifier.classify(ex)).isEqualTo(ErrorCategory.UNKNOWN);
    }

    @Test
    void shouldRetry_technicalAttemptBelowMax_returnsTrue() {
        assertThat(classifier.shouldRetry(new SQLException("db"), 0)).isTrue();
        assertThat(classifier.shouldRetry(new SQLException("db"), 4)).isTrue();
    }

    @Test
    void shouldRetry_technicalAttemptAtMax_returnsFalse() {
        assertThat(classifier.shouldRetry(new SQLException("db"), 5)).isFalse();
    }

    @Test
    void shouldRetry_businessValidation_returnsFalseAlways() {
        assertThat(classifier.shouldRetry(new AccountNotFoundException("acc"), 0)).isFalse();
    }

    @Test
    void shouldRetry_unknown_retriesOnce() {
        Exception unknown = new RuntimeException("weird");

        assertThat(classifier.shouldRetry(unknown, 0)).isTrue();
        assertThat(classifier.shouldRetry(unknown, 1)).isFalse();
    }

    @Test
    void getRetryDelay_technicalTransient_exponentialBackoff() {
        SQLException ex = new SQLException("db");

        assertThat(classifier.getRetryDelay(ex, 0)).isEqualTo(1000L);
        assertThat(classifier.getRetryDelay(ex, 1)).isEqualTo(2000L);
        assertThat(classifier.getRetryDelay(ex, 2)).isEqualTo(4000L);
        assertThat(classifier.getRetryDelay(ex, 3)).isEqualTo(8000L);
    }

    @Test
    void getRetryDelay_businessValidation_returnsZero() {
        assertThat(classifier.getRetryDelay(new AccountNotFoundException("acc"), 0))
                .isZero();
    }
}
