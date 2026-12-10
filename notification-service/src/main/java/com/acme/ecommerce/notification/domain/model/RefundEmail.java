package com.acme.ecommerce.notification.domain.model;

import com.acme.ecommerce.notification.domain.exception.InvalidNotificationException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Currency;
import java.util.Objects;

/**
 * La PLANTILLA del correo de reembolso: con una noticia y una dirección, redacta el correo.
 * También COMPRUEBA los datos (el papel comprueba): un dato imposible no se "arregla", se rechaza
 * con InvalidNotificationException (fallo PERMANENTE -> sin reintentos -> DLQ).
 */
public final class RefundEmail {

    /** Lo que cabe en la bandeja de enviados: sent_notifications.subject es VARCHAR(200). */
    static final int MAX_SUBJECT_LENGTH = 200;

    private RefundEmail() {
    }

    /** @param subjectTemplate el asunto, con huecos: {importe} y {pedido}. Lo pone la configuración, no el dominio. */
    public static Email compose(RefundedPayment refund, String recipient, String subjectTemplate) {
        Objects.requireNonNull(refund, "refund must not be null");
        String money = formatMoney(refund);
        String subject = subjectTemplate.replace("{importe}", money).replace("{pedido}", refund.orderId().toString());
        // Se comprueba ANTES de enviar: si no cupiera en la bandeja, el INSERT fallaría DESPUÉS de que el correo
        // saliera, y cada reintento mandaría otro.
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

    /**
     * "99.8000" + "PEN" -> "99.80 PEN"; "1500.0000" + "JPY" -> "1500 JPY".
     * Los decimales los pone la MONEDA (PEN 2, JPY 0). Si sobran decimales de verdad (99.8050 PEN),
     * NO se redondea: el dinero nunca se redondea en silencio -> dato imposible.
     */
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
