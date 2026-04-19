package io.malicki.bankingsystem.kafka.consumer;

import io.malicki.bankingsystem.domain.account.Account;
import io.malicki.bankingsystem.domain.account.AccountRepository;
import io.malicki.bankingsystem.domain.transfer.Transfer;
import io.malicki.bankingsystem.domain.transfer.TransferEvent;
import io.malicki.bankingsystem.domain.transfer.TransferRepository;
import io.malicki.bankingsystem.domain.transfer.TransferStatus;
import io.malicki.bankingsystem.exception.AccountNotFoundException;
import io.malicki.bankingsystem.exception.InsufficientFundsException;
import io.malicki.bankingsystem.kafka.errorhandling.ErrorHandler;
import io.malicki.bankingsystem.kafka.outbox.OutboxService;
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
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ExecutionConsumerTest {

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
    private ExecutionConsumer consumer;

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
                TransferStatus.VALIDATED,
                Instant.parse("2025-01-01T00:00:00Z")
        );
        record = new ConsumerRecord<>("transfer-execution", 0, 10L, "PL00111122223333", event);

        transfer = new Transfer();
        transfer.setTransferId("transfer-1");
        transfer.setFromAccountNumber("PL00111122223333");
        transfer.setToAccountNumber("PL00444455556666");
        transfer.setAmount(new BigDecimal("100.00"));
        transfer.setStatus(TransferStatus.VALIDATED);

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
    void consume_validTransfer_setsCompletedStatusAndProcessedAt() {
        when(transferRepository.findByTransferId("transfer-1")).thenReturn(Optional.of(transfer));
        when(accountRepository.findByAccountNumberWithLock("PL00111122223333"))
                .thenReturn(Optional.of(fromAccount));
        when(accountRepository.findByAccountNumberWithLock("PL00444455556666"))
                .thenReturn(Optional.of(toAccount));

        consumer.consume(record, ack);

        assertThat(transfer.getStatus()).isEqualTo(TransferStatus.COMPLETED);
        assertThat(transfer.getProcessedAt()).isNotNull();
    }

    @Test
    void consume_validTransfer_withdrawsFromSourceAndDepositsToTarget() {
        when(transferRepository.findByTransferId("transfer-1")).thenReturn(Optional.of(transfer));
        when(accountRepository.findByAccountNumberWithLock("PL00111122223333"))
                .thenReturn(Optional.of(fromAccount));
        when(accountRepository.findByAccountNumberWithLock("PL00444455556666"))
                .thenReturn(Optional.of(toAccount));

        consumer.consume(record, ack);

        assertThat(fromAccount.getBalance()).isEqualByComparingTo("900.00");
        assertThat(toAccount.getBalance()).isEqualByComparingTo("600.00");
        verify(accountRepository).save(fromAccount);
        verify(accountRepository).save(toAccount);
    }

    @Test
    void consume_validTransfer_acquiresLocksOnBothAccounts() {
        when(transferRepository.findByTransferId("transfer-1")).thenReturn(Optional.of(transfer));
        when(accountRepository.findByAccountNumberWithLock("PL00111122223333"))
                .thenReturn(Optional.of(fromAccount));
        when(accountRepository.findByAccountNumberWithLock("PL00444455556666"))
                .thenReturn(Optional.of(toAccount));

        consumer.consume(record, ack);

        verify(accountRepository).findByAccountNumberWithLock("PL00111122223333");
        verify(accountRepository).findByAccountNumberWithLock("PL00444455556666");
        verify(accountRepository, never()).findByAccountNumber(anyString());
    }

    @Test
    void consume_validTransfer_savesCompletedEventToOutbox() {
        when(transferRepository.findByTransferId("transfer-1")).thenReturn(Optional.of(transfer));
        when(accountRepository.findByAccountNumberWithLock("PL00111122223333"))
                .thenReturn(Optional.of(fromAccount));
        when(accountRepository.findByAccountNumberWithLock("PL00444455556666"))
                .thenReturn(Optional.of(toAccount));

        consumer.consume(record, ack);

        verify(outboxService).saveOutboxEvent(
                eq("transfer-1"),
                eq("TransferCompleted"),
                eq("transfer-completed"),
                eq("PL00111122223333"),
                any(TransferEvent.class)
        );
        verify(ack).acknowledge();
    }

    @Test
    void consume_alreadyCompleted_resendsOutboxAndAcknowledgesWithoutExecuting() {
        transfer.setStatus(TransferStatus.COMPLETED);
        when(transferRepository.findByTransferId("transfer-1")).thenReturn(Optional.of(transfer));

        consumer.consume(record, ack);

        verify(outboxService).saveOutboxEvent(
                eq("transfer-1"), eq("TransferCompleted"),
                eq("transfer-completed"), eq("PL00111122223333"), any(TransferEvent.class));
        verify(ack).acknowledge();
        verify(accountRepository, never()).findByAccountNumberWithLock(anyString());
    }

    @Test
    void consume_transferNotFound_delegatesToErrorHandler() {
        when(transferRepository.findByTransferId("transfer-1")).thenReturn(Optional.empty());

        consumer.consume(record, ack);

        verify(errorHandler).handleError(eq(record), any(RuntimeException.class), eq(ack),
                eq("banking-system"), eq(0));
    }

    @Test
    void consume_insufficientFundsAtExecution_delegatesToErrorHandler() {
        fromAccount.setBalance(new BigDecimal("10.00"));
        when(transferRepository.findByTransferId("transfer-1")).thenReturn(Optional.of(transfer));
        when(accountRepository.findByAccountNumberWithLock("PL00111122223333"))
                .thenReturn(Optional.of(fromAccount));
        when(accountRepository.findByAccountNumberWithLock("PL00444455556666"))
                .thenReturn(Optional.of(toAccount));

        consumer.consume(record, ack);

        verify(errorHandler).handleError(eq(record), any(InsufficientFundsException.class),
                eq(ack), eq("banking-system"), eq(0));
    }

    @Test
    void consume_sourceAccountLockFails_delegatesToErrorHandler() {
        when(transferRepository.findByTransferId("transfer-1")).thenReturn(Optional.of(transfer));
        when(accountRepository.findByAccountNumberWithLock("PL00111122223333"))
                .thenReturn(Optional.empty());

        consumer.consume(record, ack);

        verify(errorHandler).handleError(eq(record), any(AccountNotFoundException.class),
                eq(ack), eq("banking-system"), eq(0));
    }

    @Test
    void consume_happyPath_neverCallsErrorHandler() {
        when(transferRepository.findByTransferId("transfer-1")).thenReturn(Optional.of(transfer));
        when(accountRepository.findByAccountNumberWithLock("PL00111122223333"))
                .thenReturn(Optional.of(fromAccount));
        when(accountRepository.findByAccountNumberWithLock("PL00444455556666"))
                .thenReturn(Optional.of(toAccount));

        consumer.consume(record, ack);

        verify(errorHandler, never()).handleError(any(), any(), any(), anyString(), anyInt());
    }
}
