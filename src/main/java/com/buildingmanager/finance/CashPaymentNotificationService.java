package com.buildingmanager.finance;

import com.buildingmanager.commonExpenseAllocation.CommonExpenseAllocation;
import com.buildingmanager.notification.NotificationService;
import com.buildingmanager.payment.Payment;
import com.buildingmanager.user.User;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import java.math.BigDecimal;
import java.util.*;

/** Receipt confirmation is stored in the same transaction as the cash settlement. */
@Service
@RequiredArgsConstructor
public class CashPaymentNotificationService {
    private final NotificationService notifications;
    private final ObjectMapper mapper;

    public void confirm(Payment payment, User actor, Map<CommonExpenseAllocation, BigDecimal> applied, List<CommonExpenseAllocation> selected) {
        var receivers = new LinkedHashMap<Integer, User>();
        var amounts = new LinkedHashMap<Integer, BigDecimal>();
        applied.forEach((debt, amount) -> {
            User receiver = receiver(debt);
            if (receiver == null || receiver.getId() == null || receiver.isDeleted()) return;
            receivers.put(receiver.getId(), receiver);
            amounts.merge(receiver.getId(), amount, BigDecimal::add);
        });
        receivers.forEach((id, receiver) -> {
            BigDecimal remaining = selected.stream().filter(a -> receiver(a) != null && Objects.equals(receiver(a).getId(), id))
                .map(a -> zero(a.getAmount()).subtract(a.getPaidAmount() != null ? a.getPaidAmount() : Boolean.TRUE.equals(a.getIsPaid()) ? zero(a.getAmount()) : BigDecimal.ZERO).max(BigDecimal.ZERO))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
            var payload = new LinkedHashMap<String, Object>();
            payload.put("paymentId", payment.getId()); payload.put("statementId", payment.getStatement().getId());
            payload.put("buildingId", payment.getStatement().getBuilding().getId());
            payload.put("apartmentId", payment.getApartment().getId()); payload.put("apartment", payment.getApartment().fullApartmentName());
            payload.put("code", payment.getStatement().getCode()); payload.put("amount", amounts.get(id)); payload.put("currency", "EUR");
            payload.put("paymentDate", payment.getPaymentDate().toLocalDate().toString()); payload.put("paymentMethod", "CASH");
            payload.put("recordedBy", actor.getFullName()); payload.put("reference", payment.getReferenceNumber()); payload.put("remaining", remaining);
            try {
                String message = "Cash payment of " + amounts.get(id).toPlainString() + " EUR recorded for " + payment.getStatement().getCode() + ".";
                notifications.create(receiver, "CASH_PAYMENT_RECORDED", message.substring(0, Math.min(500, message.length())), mapper.writeValueAsString(payload));
            } catch (JsonProcessingException exception) {
                throw new IllegalStateException("Unable to serialize cash payment confirmation", exception);
            }
        });
    }

    private User receiver(CommonExpenseAllocation debt) {
        if (debt.getUser() != null) return debt.getUser();
        return debt.getApartment().getResident() != null ? debt.getApartment().getResident() : debt.getApartment().getOwner();
    }
    private BigDecimal zero(BigDecimal amount) { return amount == null ? BigDecimal.ZERO : amount; }
}
