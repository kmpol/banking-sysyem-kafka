package io.malicki.bankingsystem.domain.transfer;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class TransferLifecycleTest {

    @Test
    void prePersist_nullCreatedAt_setsCurrentTimestamp() throws Exception {
        Transfer transfer = new Transfer();
        Instant before = Instant.now();

        invokeOnCreate(transfer);

        Instant after = Instant.now();
        assertThat(transfer.getCreatedAt()).isNotNull();
        assertThat(transfer.getCreatedAt()).isBetween(before, after);
    }

    @Test
    void prePersist_nullStatus_setsPendingAsDefault() throws Exception {
        Transfer transfer = new Transfer();

        invokeOnCreate(transfer);

        assertThat(transfer.getStatus()).isEqualTo(TransferStatus.PENDING);
    }

    @Test
    void prePersist_existingCreatedAt_preservesValue() throws Exception {
        Transfer transfer = new Transfer();
        Instant fixed = Instant.parse("2025-01-01T00:00:00Z");
        transfer.setCreatedAt(fixed);

        invokeOnCreate(transfer);

        assertThat(transfer.getCreatedAt()).isEqualTo(fixed);
    }

    @Test
    void prePersist_existingStatus_preservesValue() throws Exception {
        Transfer transfer = new Transfer();
        transfer.setStatus(TransferStatus.VALIDATED);

        invokeOnCreate(transfer);

        assertThat(transfer.getStatus()).isEqualTo(TransferStatus.VALIDATED);
    }

    private void invokeOnCreate(Transfer transfer) throws Exception {
        Method onCreate = Transfer.class.getDeclaredMethod("onCreate");
        onCreate.setAccessible(true);
        onCreate.invoke(transfer);
    }
}
