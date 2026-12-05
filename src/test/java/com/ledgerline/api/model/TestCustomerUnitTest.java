package com.ledgerline.api.model;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("unit")
class TestCustomerUnitTest {

    private static final Account CHECKING = new Account("acc_1", "checking", "Everyday Checking", "••••1234", 100, "$1.00");
    private static final Account SAVINGS = new Account("acc_2", "savings", "High-Yield Savings", "••••5678", 200, "$2.00");

    @Test
    void findsAccountsByType() {
        TestCustomer customer = new TestCustomer("t_1", "pw", "Test", List.of(SAVINGS, CHECKING));

        assertThat(customer.checking()).isSameAs(CHECKING);
        assertThat(customer.savings()).isSameAs(SAVINGS);
    }

    @Test
    void namesTheMissingAccountType() {
        TestCustomer customer = new TestCustomer("t_1", "pw", "Test", List.of(CHECKING));

        assertThatThrownBy(customer::savings)
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("No savings account for t_1");
    }
}
