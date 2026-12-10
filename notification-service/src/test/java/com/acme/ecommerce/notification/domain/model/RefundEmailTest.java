package com.acme.ecommerce.notification.domain.model;

import com.acme.ecommerce.notification.domain.exception.InvalidNotificationException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** La plantilla del correo: qué dice, cómo escribe el dinero y qué datos rechaza. Sin Quarkus, sin Kafka. */
class RefundEmailTest {

    private static final UUID ORDER = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID PAYMENT = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final String ROSA = "cliente-rosa@example.com";
    private static final String SUBJECT = "Te hemos devuelto {importe}";

    @Test
    void composesTheEmail_withTheMoneyWrittenAsItsCurrencyWritesIt() {
        Email email = RefundEmail.compose(aRefund("99.8000", "PEN"), ROSA, SUBJECT);

        assertEquals(ROSA, email.to());
        assertEquals("Te hemos devuelto 99.80 PEN", email.subject());
        assertTrue(email.text().contains("Te hemos devuelto 99.80 PEN del pedido " + ORDER + "."), email.text());
        assertTrue(email.text().contains("Referencia de la devolución: " + PAYMENT), email.text());
    }

    @Test
    void aCurrencyWithoutDecimals_showsNoDecimals() {
        Email email = RefundEmail.compose(aRefund("1500.0000", "JPY"), ROSA, SUBJECT);

        assertEquals("Te hemos devuelto 1500 JPY", email.subject());
    }

    @Test
    void theSubject_isATemplate_withGapsForTheMoneyAndTheOrder() {
        Email email = RefundEmail.compose(aRefund("99.8000", "PEN"), ROSA, "Reembolso de {importe} del pedido {pedido}");

        assertEquals("Reembolso de 99.80 PEN del pedido " + ORDER, email.subject());
    }

    @Test
    void aSubjectThatDoesNotFitInTheSentTray_isRejected_beforeAnythingIsSent() {
        InvalidNotificationException e = assertThrows(InvalidNotificationException.class,
                () -> RefundEmail.compose(aRefund("99.8000", "PEN"), ROSA, "x".repeat(201)));

        assertTrue(e.getMessage().contains("longer than 200"), e.getMessage());
    }

    @Test
    void anUnknownCurrency_isImpossibleData() {
        InvalidNotificationException e = assertThrows(InvalidNotificationException.class,
                () -> RefundEmail.compose(aRefund("99.8000", "XYZ"), ROSA, SUBJECT));

        assertEquals("Refund email for order " + ORDER + ": unknown currency XYZ", e.getMessage());
    }

    @Test
    void aRefundOfZero_isImpossibleData() {
        InvalidNotificationException e = assertThrows(InvalidNotificationException.class,
                () -> RefundEmail.compose(aRefund("0.0000", "PEN"), ROSA, SUBJECT));

        assertTrue(e.getMessage().contains("must be positive"), e.getMessage());
    }

    @Test
    void moreDecimalsThanTheCurrencyAllows_isRejected_neverRounded() {
        InvalidNotificationException e = assertThrows(InvalidNotificationException.class,
                () -> RefundEmail.compose(aRefund("99.8050", "PEN"), ROSA, SUBJECT));

        assertTrue(e.getMessage().contains("99.8050 has more decimals than PEN allows"), e.getMessage());
    }

    private static RefundedPayment aRefund(String amount, String currency) {
        return new RefundedPayment(UUID.randomUUID(), ORDER, PAYMENT, UUID.randomUUID(), new BigDecimal(amount), currency);
    }
}
