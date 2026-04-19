package io.malicki.bankingsystem.domain.account;

import io.malicki.bankingsystem.exception.InsufficientFundsException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AccountTest {

    private Account account;

    @BeforeEach
    void setUp() {
        account = new Account();
        account.setAccountNumber("PL00111122223333");
        account.setOwnerName("Jan Kowalski");
        account.setBalance(new BigDecimal("100.00"));
        account.setActive(true);
    }

    @Test
    void withdraw_sufficientFunds_decreasesBalance() {
        account.withdraw(new BigDecimal("40.00"));

        assertThat(account.getBalance()).isEqualByComparingTo("60.00");
    }

    @Test
    void withdraw_exactBalance_leavesZeroBalance() {
        account.withdraw(new BigDecimal("100.00"));

        assertThat(account.getBalance()).isEqualByComparingTo("0.00");
    }

    @Test
    void withdraw_insufficientFunds_throwsInsufficientFundsException() {
        assertThatThrownBy(() -> account.withdraw(new BigDecimal("150.00")))
                .isInstanceOf(InsufficientFundsException.class)
                .hasMessageContaining("PL00111122223333");
    }

    @Test
    void withdraw_insufficientFunds_doesNotModifyBalance() {
        try {
            account.withdraw(new BigDecimal("150.00"));
        } catch (InsufficientFundsException ignored) {
        }

        assertThat(account.getBalance()).isEqualByComparingTo("100.00");
    }

    @Test
    void withdraw_insufficientFunds_exceptionCarriesAccountData() {
        assertThatThrownBy(() -> account.withdraw(new BigDecimal("150.00")))
                .isInstanceOfSatisfying(InsufficientFundsException.class, ex -> {
                    assertThat(ex.getAccountNumber()).isEqualTo("PL00111122223333");
                    assertThat(ex.getCurrentBalance()).isEqualByComparingTo("100.00");
                    assertThat(ex.getRequestedAmount()).isEqualByComparingTo("150.00");
                });
    }

    @Test
    void withdraw_zeroAmount_leavesBalanceUnchanged() {
        account.withdraw(BigDecimal.ZERO);

        assertThat(account.getBalance()).isEqualByComparingTo("100.00");
    }

    @Test
    void deposit_positiveAmount_increasesBalance() {
        account.deposit(new BigDecimal("50.00"));

        assertThat(account.getBalance()).isEqualByComparingTo("150.00");
    }

    @Test
    void deposit_zeroAmount_leavesBalanceUnchanged() {
        account.deposit(BigDecimal.ZERO);

        assertThat(account.getBalance()).isEqualByComparingTo("100.00");
    }

    @Test
    void deposit_multipleDeposits_accumulateBalance() {
        account.deposit(new BigDecimal("10.00"));
        account.deposit(new BigDecimal("20.00"));
        account.deposit(new BigDecimal("5.50"));

        assertThat(account.getBalance()).isEqualByComparingTo("135.50");
    }
}
