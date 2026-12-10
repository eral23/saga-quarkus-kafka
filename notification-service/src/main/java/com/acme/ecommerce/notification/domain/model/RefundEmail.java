package com.acme.ecommerce.notification.domain.model;

import com.acme.ecommerce.notification.domain.exception.InvalidNotificationException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Currency;
import java.util.Objects;

/** Compone el correo de reembolso y valida sus datos. */
public final class RefundEmail {

    /** Longitud máxima de la columna {@code sent_notifications.subject}. */
    static final int MAX_SUBJECT_LENGTH = 200;

    private RefundEmail() {
    }

    /** @param subjectTemplate asunto con los marcadores {importe} y {pedido} */
    public static Email compose(RefundedPayment refund, String recipient, String subjectTemplate) {
        Objects.requireNonNull(refund, "refund must not be null");
        String money = formatMoney(refund);
        String subject = subjectTemplate.replace("{importe}", money).replace("{pedido}", refund.orderId().toString());
        // Se valida antes de enviar: un fallo posterior provocaría correos repetidos.
        if (subject.length() > MAX_SUBJECT_LENGTH) {
            throw new InvalidNotificationException(refund.orderId(),
                    "the subject is longer than " + MAX_SUBJECT_LENGTH + " characters");
        }
        String text = """
                Hola:

                Te hemos devuelto %s del pedido %s.
                El dinero vuelve al mismo medio de pago que usaste.

                Referencia de la devolución: %s

                Gracias por tu paciencia.
                """.formatted(money, refund.orderId(), refund.paymentId());
        return new Email(recipient, subject, text);
    }

    /** Aplica los decimales de la moneda sin redondear: "99.8000" PEN pasa a "99.80 PEN". */
    static String formatMoney(RefundedPayment refund) {
        Currency currency = currencyOf(refund);
        BigDecimal amount = refund.amount();
        if (amount.signum() <= 0) {
            throw new InvalidNotificationException(refund.orderId(),
                    "the refunded amount must be positive, but was " + amount.toPlainString());
        }
        try {
            BigDecimal shown = amount.setScale(currency.getDefaultFractionDigits(), RoundingMode.UNNECESSARY);
            return shown.toPlainString() + " " + currency.getCurrencyCode();
        } catch (ArithmeticException e) {
            throw new InvalidNotificationException(refund.orderId(), amount.toPlainString()
                    + " has more decimals than " + currency.getCurrencyCode() + " allows (money is never rounded)");
        }
    }

    private static Currency currencyOf(RefundedPayment refund) {
        try {
            return Currency.getInstance(refund.currency());
        } catch (IllegalArgumentException e) {
            throw new InvalidNotificationException(refund.orderId(), "unknown currency " + refund.currency());
        }
    }
}
