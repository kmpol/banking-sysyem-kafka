package io.malicki.bankingsystem.kafka.consumer;

import io.malicki.bankingsystem.domain.account.Account;
import io.malicki.bankingsystem.domain.account.AccountRepository;
import io.malicki.bankingsystem.domain.transfer.Transfer;
import io.malicki.bankingsystem.domain.transfer.TransferEvent;
import io.malicki.bankingsystem.domain.transfer.TransferRepository;
import io.malicki.bankingsystem.domain.transfer.TransferStatus;
import io.malicki.bankingsystem.exception.AccountNotFoundException;
import io.malicki.bankingsystem.exception.InsufficientFundsException;
import io.malicki.bankingsystem.exception.InvalidAccountException;
import io.malicki.bankingsystem.kafka.errorhandling.ErrorHandler;
import io.malicki.bankingsystem.kafka.outbox.OutboxService;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.support.Acknowledgment;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ValidationConsumerTest {

    @Mock
    private TransferRepository transferRepository;

    @Mock
    private AccountRepository accountRepository;

    @Mock
    private OutboxService outboxService;

    @Mock
    private ErrorHandler errorHandler;

    @Mock
    private Acknowledgment ack;

    @InjectMocks
    private ValidationConsumer consumer;

    private TransferEvent event;
    private ConsumerRecord<String, TransferEvent> record;
    private Transfer transfer;
    private Account fromAccount;
    private Account toAccount;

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
        record = new ConsumerRecord<>("transfer-validation", 0, 10L, "PL00111122223333", event);

        transfer = new Transfer();
        transfer.setTransferId("transfer-1");
        transfer.setFromAccountNumber("PL00111122223333");
        transfer.setToAccountNumber("PL00444455556666");
        transfer.setAmount(new BigDecimal("100.00"));
        transfer.setStatus(TransferStatus.PENDING);

        fromAccount = new Account();
        fromAccount.setAccountNumber("PL00111122223333");
        fromAccount.setBalance(new BigDecimal("1000.00"));
        fromAccount.setActive(true);

        toAccount = new Account();
        toAccount.setAccountNumber("PL00444455556666");
        toAccount.setBalance(new BigDecimal("500.00"));
        toAccount.setActive(true);
    }

    @Test
    void consume_validTransfer_setsValidatedStatusAndAcknowledges() {
        when(transferRepository.findByTransferId("transfer-1")).thenReturn(Optional.of(transfer));
        when(accountRepository.findByAccountNumber("PL00111122223333")).thenReturn(Optional.of(fromAccount));
        when(accountRepository.findByAccountNumber("PL00444455556666")).thenReturn(Optional.of(toAccount));

        consumer.consume(record, ack);

        assertThat(transfer.getStatus()).isEqualTo(TransferStatus.VALIDATED);
        verify(transferRepository, times(2)).save(transfer);
        verify(ack).acknowledge();
        verify(errorHandler, never()).handleError(any(), any(), any(), anyString(), anyInt());
    }

    @Test
    void consume_validTransfer_savesValidatedEventToOutbox() {
        when(transferRepository.findByTransferId("transfer-1")).thenReturn(Optional.of(transfer));
        when(accountRepository.findByAccountNumber("PL00111122223333")).thenReturn(Optional.of(fromAccount));
        when(accountRepository.findByAccountNumber("PL00444455556666")).thenReturn(Optional.of(toAccount));

        consumer.consume(record, ack);

        ArgumentCaptor<TransferEvent> eventCaptor = ArgumentCaptor.forClass(TransferEvent.class);
        verify(outboxService).saveOutboxEvent(
                eq("transfer-1"),
                eq("TransferValidated"),
                eq("transfer-execution"),
                eq("PL00111122223333"),
                eventCaptor.capture()
        );
        assertThat(eventCaptor.getValue().getStatus()).isEqualTo(TransferStatus.VALIDATED);
    }

    @Test
    void consume_transferNotFound_delegatesToErrorHandler() {
        when(transferRepository.findByTransferId("transfer-1")).thenReturn(Optional.empty());

        consumer.consume(record, ack);

        verify(errorHandler).handleError(eq(record), any(RuntimeException.class), eq(ack), eq("banking-system"), eq(0));
    }

    @Test
    void consume_sourceAccountNotFound_delegatesToErrorHandlerWithAccountNotFound() {
        when(transferRepository.findByTransferId("transfer-1")).thenReturn(Optional.of(transfer));
        when(accountRepository.findByAccountNumber("PL00111122223333")).thenReturn(Optional.empty());

        consumer.consume(record, ack);

        verify(errorHandler).handleError(eq(record), any(AccountNotFoundException.class),
                eq(ack), eq("banking-system"), eq(0));
    }

    @Test
    void consume_targetAccountNotFound_delegatesToErrorHandler() {
        when(transferRepository.findByTransferId("transfer-1")).thenReturn(Optional.of(transfer));
        when(accountRepository.findByAccountNumber("PL00111122223333")).thenReturn(Optional.of(fromAccount));
        when(accountRepository.findByAccountNumber("PL00444455556666")).thenReturn(Optional.empty());

        consumer.consume(record, ack);

        verify(errorHandler).handleError(eq(record), any(AccountNotFoundException.class),
                eq(ack), eq("banking-system"), eq(0));
    }

    @Test
    void consume_sourceAccountInactive_delegatesToErrorHandlerWithInvalidAccount() {
        fromAccount.setActive(false);
        when(transferRepository.findByTransferId("transfer-1")).thenReturn(Optional.of(transfer));
        when(accountRepository.findByAccountNumber("PL00111122223333")).thenReturn(Optional.of(fromAccount));
        when(accountRepository.findByAccountNumber("PL00444455556666")).thenReturn(Optional.of(toAccount));

        consumer.consume(record, ack);

        verify(errorHandler).handleError(eq(record), any(InvalidAccountException.class),
                eq(ack), eq("banking-system"), eq(0));
    }

    @Test
    void consume_targetAccountInactive_delegatesToErrorHandler() {
        toAccount.setActive(false);
        when(transferRepository.findByTransferId("transfer-1")).thenReturn(Optional.of(transfer));
        when(accountRepository.findByAccountNumber("PL00111122223333")).thenReturn(Optional.of(fromAccount));
        when(accountRepository.findByAccountNumber("PL00444455556666")).thenReturn(Optional.of(toAccount));

        consumer.consume(record, ack);

        verify(errorHandler).handleError(eq(record), any(InvalidAccountException.class),
                eq(ack), eq("banking-system"), eq(0));
    }

    @Test
    void consume_insufficientFunds_delegatesToErrorHandler() {
        fromAccount.setBalance(new BigDecimal("50.00"));
        when(transferRepository.findByTransferId("transfer-1")).thenReturn(Optional.of(transfer));
        when(accountRepository.findByAccountNumber("PL00111122223333")).thenReturn(Optional.of(fromAccount));
        when(accountRepository.findByAccountNumber("PL00444455556666")).thenReturn(Optional.of(toAccount));

        consumer.consume(record, ack);

        verify(errorHandler).handleError(eq(record), any(InsufficientFundsException.class),
                eq(ack), eq("banking-system"), eq(0));
    }

    @Test
    void consume_sameSourceAndTarget_delegatesToErrorHandler() {
        toAccount.setAccountNumber("PL00111122223333");
        transfer.setToAccountNumber("PL00111122223333");
        when(transferRepository.findByTransferId("transfer-1")).thenReturn(Optional.of(transfer));
        when(accountRepository.findByAccountNumber("PL00111122223333"))
                .thenReturn(Optional.of(fromAccount))
                .thenReturn(Optional.of(toAccount));

        consumer.consume(record, ack);

        verify(errorHandler).handleError(eq(record), any(InvalidAccountException.class),
                eq(ack), eq("banking-system"), eq(0));
    }

    @Test
    void consume_nonPositiveAmount_delegatesToErrorHandler() {
        transfer.setAmount(BigDecimal.ZERO);
        when(transferRepository.findByTransferId("transfer-1")).thenReturn(Optional.of(transfer));
        when(accountRepository.findByAccountNumber("PL00111122223333")).thenReturn(Optional.of(fromAccount));
        when(accountRepository.findByAccountNumber("PL00444455556666")).thenReturn(Optional.of(toAccount));

        consumer.consume(record, ack);

        verify(errorHandler).handleError(eq(record), any(IllegalArgumentException.class),
                eq(ack), eq("banking-system"), eq(0));
    }

    @Test
    void consume_alreadyValidated_resendsOutboxAndAcknowledges() {
        transfer.setStatus(TransferStatus.VALIDATED);
        when(transferRepository.findByTransferId("transfer-1")).thenReturn(Optional.of(transfer));

        consumer.consume(record, ack);

        verify(outboxService).saveOutboxEvent(
                eq("transfer-1"), eq("TransferValidated"),
                eq("transfer-execution"), eq("PL00111122223333"), any(TransferEvent.class));
        verify(ack).acknowledge();
        verify(transferRepository, never()).save(any());
        verify(accountRepository, never()).findByAccountNumber(anyString());
    }

    @Test
    void consume_alreadyCompleted_resendsOutboxAndAcknowledges() {
        transfer.setStatus(TransferStatus.COMPLETED);
        when(transferRepository.findByTransferId("transfer-1")).thenReturn(Optional.of(transfer));

        consumer.consume(record, ack);

        verify(outboxService).saveOutboxEvent(
                eq("transfer-1"), eq("TransferValidated"),
                eq("transfer-execution"), eq("PL00111122223333"), any(TransferEvent.class));
        verify(ack).acknowledge();
    }

    @Test
    void consume_alreadyExecuting_resendsOutboxAndAcknowledges() {
        transfer.setStatus(TransferStatus.EXECUTING);
        when(transferRepository.findByTransferId("transfer-1")).thenReturn(Optional.of(transfer));

        consumer.consume(record, ack);

        verify(outboxService).saveOutboxEvent(
                eq("transfer-1"), eq("TransferValidated"),
                eq("transfer-execution"), eq("PL00111122223333"), any(TransferEvent.class));
        verify(ack).acknowledge();
    }
}
