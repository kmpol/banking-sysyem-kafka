package io.malicki.bankingsystem.domain.transfer;

import io.malicki.bankingsystem.api.dto.TransferRequest;
import io.malicki.bankingsystem.kafka.outbox.OutboxService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TransferServiceTest {

    @Mock
    private TransferRepository transferRepository;

    @Mock
    private OutboxService outboxService;

    @InjectMocks
    private TransferService transferService;

    private TransferRequest request;

    @BeforeEach
    void setUp() {
        request = new TransferRequest();
        request.setFromAccountNumber("PL00111122223333");
        request.setToAccountNumber("PL00444455556666");
        request.setAmount(new BigDecimal("100.00"));
        request.setDescription("Test transfer");
    }

    @Test
    void createTransfer_validRequest_returnsTransferWithPendingStatus() {
        when(transferRepository.save(any(Transfer.class))).thenAnswer(inv -> inv.getArgument(0));

        Transfer result = transferService.createTransfer(request);

        assertThat(result).isNotNull();
        assertThat(result.getStatus()).isEqualTo(TransferStatus.PENDING);
    }

    @Test
    void createTransfer_validRequest_copiesAllFieldsFromRequest() {
        when(transferRepository.save(any(Transfer.class))).thenAnswer(inv -> inv.getArgument(0));

        Transfer result = transferService.createTransfer(request);

        assertThat(result.getFromAccountNumber()).isEqualTo("PL00111122223333");
        assertThat(result.getToAccountNumber()).isEqualTo("PL00444455556666");
        assertThat(result.getAmount()).isEqualByComparingTo("100.00");
        assertThat(result.getDescription()).isEqualTo("Test transfer");
    }

    @Test
    void createTransfer_validRequest_generatesUniqueTransferId() {
        when(transferRepository.save(any(Transfer.class))).thenAnswer(inv -> inv.getArgument(0));

        Transfer first = transferService.createTransfer(request);
        Transfer second = transferService.createTransfer(request);

        assertThat(first.getTransferId()).isNotBlank();
        assertThat(second.getTransferId()).isNotBlank();
        assertThat(first.getTransferId()).isNotEqualTo(second.getTransferId());
    }

    @Test
    void createTransfer_validRequest_savesTransferToRepository() {
        when(transferRepository.save(any(Transfer.class))).thenAnswer(inv -> inv.getArgument(0));

        transferService.createTransfer(request);

        ArgumentCaptor<Transfer> captor = ArgumentCaptor.forClass(Transfer.class);
        verify(transferRepository).save(captor.capture());
        Transfer saved = captor.getValue();
        assertThat(saved.getStatus()).isEqualTo(TransferStatus.PENDING);
        assertThat(saved.getTransferId()).isNotBlank();
    }

    @Test
    void createTransfer_validRequest_savesEventToOutboxWithValidationTopic() {
        when(transferRepository.save(any(Transfer.class))).thenAnswer(inv -> inv.getArgument(0));

        Transfer result = transferService.createTransfer(request);

        ArgumentCaptor<TransferEvent> eventCaptor = ArgumentCaptor.forClass(TransferEvent.class);
        verify(outboxService).saveOutboxEvent(
                eq(result.getTransferId()),
                eq("TransferCreated"),
                eq("transfer-validation"),
                eq("PL00111122223333"),
                eventCaptor.capture()
        );
        TransferEvent event = eventCaptor.getValue();
        assertThat(event.getTransferId()).isEqualTo(result.getTransferId());
        assertThat(event.getStatus()).isEqualTo(TransferStatus.PENDING);
    }

    @Test
    void createTransfer_outboxSaveFails_propagatesExceptionForRollback() {
        when(transferRepository.save(any(Transfer.class))).thenAnswer(inv -> inv.getArgument(0));
        doThrow(new RuntimeException("outbox down"))
                .when(outboxService)
                .saveOutboxEvent(anyString(), anyString(), anyString(), anyString(), any());

        assertThatThrownBy(() -> transferService.createTransfer(request))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("outbox down");
    }

    @Test
    void createTransfer_repositoryFails_doesNotCallOutbox() {
        when(transferRepository.save(any(Transfer.class)))
                .thenThrow(new RuntimeException("db down"));

        assertThatThrownBy(() -> transferService.createTransfer(request))
                .isInstanceOf(RuntimeException.class);

        verify(outboxService, never())
                .saveOutboxEvent(anyString(), anyString(), anyString(), anyString(), any());
    }
}
