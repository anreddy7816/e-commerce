package com.foodstore.notification.application;

import java.util.List;
import java.util.Map;

/**
 * Plain-text customer messages. Kept deliberately simple (no HTML, no health claims); wording is a
 * placeholder for the owner to review. Rendered at send time from the outbox payload.
 */
public final class MessageTemplates {

    private MessageTemplates() {
    }

    public enum Template { ORDER_CONFIRMED, ORDER_CANCELLED }

    public record Rendered(String subject, String body, String shortText) {
    }

    public static Rendered render(String template, Map<String, Object> p) {
        return switch (Template.valueOf(template)) {
            case ORDER_CONFIRMED -> orderConfirmed(p);
            case ORDER_CANCELLED -> orderCancelled(p);
        };
    }

    private static Rendered orderConfirmed(Map<String, Object> p) {
        String store = str(p, "storeName");
        String number = str(p, "orderNumber");
        StringBuilder body = new StringBuilder();
        body.append("Hello ").append(str(p, "customerName")).append(",\n\n")
                .append("Thank you for your order. We've received order ").append(number).append(".\n\n");
        Object items = p.get("items");
        if (items instanceof List<?> list) {
            for (Object line : list) {
                body.append("  • ").append(line).append('\n');
            }
            body.append('\n');
        }
        body.append("Total: ₹").append(str(p, "grandTotal"));
        body.append("COD".equals(p.get("paymentMethod")) ? " (cash on delivery)\n" : " (paid online)\n");
        body.append("Delivering to: ").append(str(p, "deliverTo")).append("\n\n");
        body.append("View your order: ").append(orderLink(p)).append("\n\n")
                .append("— ").append(store).append('\n');
        String shortText = store + ": order " + number + " confirmed. Total ₹" + str(p, "grandTotal") + ". "
                + orderLink(p);
        return new Rendered("Order " + number + " confirmed — " + store, body.toString(), shortText);
    }

    private static Rendered orderCancelled(Map<String, Object> p) {
        String store = str(p, "storeName");
        String number = str(p, "orderNumber");
        StringBuilder body = new StringBuilder();
        body.append("Hello ").append(str(p, "customerName")).append(",\n\n")
                .append("Order ").append(number).append(" has been cancelled");
        Object reason = p.get("reason");
        if (reason != null) {
            body.append(" (").append(reason).append(')');
        }
        body.append(".\n\n");
        Object refund = p.get("refundAmount");
        if (refund != null) {
            body.append("A refund of ₹").append(refund)
                    .append(" has been started to your original payment method.\n\n");
        }
        body.append("Order details: ").append(orderLink(p)).append("\n\n— ").append(store).append('\n');
        String shortText = store + ": order " + number + " cancelled."
                + (refund == null ? "" : " Refund of ₹" + refund + " started.");
        return new Rendered("Order " + number + " cancelled — " + store, body.toString(), shortText);
    }

    /** Guest links carry the access token in the URL fragment, which browsers never send to servers. */
    private static String orderLink(Map<String, Object> p) {
        String url = str(p, "orderUrl");
        Object token = p.get("secret.guestToken");
        return token == null ? url : url + "#token=" + token;
    }

    private static String str(Map<String, Object> p, String key) {
        Object v = p.get(key);
        return v == null ? "" : v.toString();
    }
}
