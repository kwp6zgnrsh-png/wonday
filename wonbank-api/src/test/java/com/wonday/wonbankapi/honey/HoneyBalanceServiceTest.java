package com.wonday.wonbankapi.honey;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.Optional;
import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerStatus;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerType;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

class HoneyBalanceServiceTest {
    private final BankCustomerRepository customers = mock(BankCustomerRepository.class);
    private final HoneyWalletRepository wallets = mock(HoneyWalletRepository.class);
    private final HoneyBalanceService service = new HoneyBalanceService(customers, wallets);

    private void activeCustomer() {
        var customer = mock(BankCustomer.class);
        when(customer.getStatus()).thenReturn(CustomerStatus.ACTIVE);
        when(customer.getCustomerRef()).thenReturn("10000000-0000-4000-8000-000000000001");
        when(customer.getCustomerType()).thenReturn(CustomerType.INDIVIDUAL);
        when(customers.findById(1L)).thenReturn(Optional.of(customer));
    }

    @Test
    void emptyWalletIsZeroAndDoesNotWrite() {
        activeCustomer();
        when(wallets.findById(1L)).thenReturn(Optional.empty());
        assertThat(service.findOwned(1L).balance()).isZero();
        verify(wallets).findById(1L);
        verifyNoMoreInteractions(wallets);
    }

    @Test
    void readsOnlyTheAuthenticatedCustomerWallet() {
        activeCustomer();
        var wallet = new HoneyWallet(1L);
        wallet.credit(5000);
        when(wallets.findById(1L)).thenReturn(Optional.of(wallet));
        assertThat(service.findOwned(1L).balance()).isEqualTo(5000);
        assertThat(service.findOwned(1L).customerRef()).isEqualTo("10000000-0000-4000-8000-000000000001");
        verify(wallets, times(2)).findById(1L);
        verifyNoMoreInteractions(wallets);
    }

    @Test
    void missingSessionAndInactiveCustomerCannotReadPoints() {
        assertThatThrownBy(() -> service.findOwned(null)).isInstanceOf(ResponseStatusException.class);
        var customer = mock(BankCustomer.class);
        when(customer.getStatus()).thenReturn(CustomerStatus.SUSPENDED);
        when(customers.findById(1L)).thenReturn(Optional.of(customer));
        assertThatThrownBy(() -> service.findOwned(1L)).isInstanceOf(ResponseStatusException.class);
        verifyNoInteractions(wallets);
    }

    @Test
    void invalidDebitAndOverflowLeaveBalanceUntouched() {
        var wallet = new HoneyWallet(1L);
        wallet.credit(5000);
        assertThatThrownBy(() -> wallet.debit(5001)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> wallet.debit(-1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> wallet.credit(Long.MAX_VALUE)).isInstanceOf(ArithmeticException.class);
        assertThat(wallet.getBalance()).isEqualTo(5000);
        wallet.debit(5000);
        assertThat(wallet.getBalance()).isZero();
    }
}
