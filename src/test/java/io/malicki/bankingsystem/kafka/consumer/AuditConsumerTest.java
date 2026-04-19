package io.malicki.bankingsystem.kafka.consumer;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.malicki.bankingsystem.domain.transfer.TransferEvent;
import io.malicki.bankingsystem.domain.transfer.TransferStatus;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class AuditConsumerTest {

    private AuditConsumer consumer;
    private ListAppender<ILoggingEvent> logAppender;
    private Logger logger;

    @BeforeEach
    void setUp() {
        consumer = new AuditConsumer();
        logger = (Logger) LoggerFactory.getLogger(AuditConsumer.class);
        logAppender = new ListAppender<>();
        logAppender.start();
        logger.addAppender(logAppender);
    }

    @AfterEach
    void tearDown() {
        logger.detachAppender(logAppender);
    }

    @Test
    void auditEvent_validEvent_logsEventDetails() {
        TransferEvent event = new TransferEvent(
                "transfer-1",
                "PL00111122223333",
                "PL00444455556666",
                new BigDecimal("100.00"),
                "Test",
                TransferStatus.VALIDATED,
                Instant.parse("2025-01-01T00:00:00Z")
        );
        ConsumerRecord<String, TransferEvent> record =
                new ConsumerRecord<>("transfer-validation", 2, 42L, "PL00111122223333", event);

        consumer.auditEvent(record);

        assertThat(logAppender.list)
                .anyMatch(e -> e.getLevel() == Level.INFO
                        && e.getFormattedMessage().contains("transfer-1")
                        && e.getFormattedMessage().contains("transfer-validation")
                        && e.getFormattedMessage().contains("VALIDATED"));
    }
}
