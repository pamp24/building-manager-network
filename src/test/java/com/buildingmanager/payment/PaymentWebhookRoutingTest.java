package com.buildingmanager.payment;
import com.buildingmanager.subscription.billing.BillingWebhookController;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class PaymentWebhookRoutingTest {
 @Test void legacyVivaUsesCanonicalValidation() throws Exception {var canonical=mock(BillingWebhookController.class);var controller=new PaymentWebhookController(mock(StripePaymentService.class),canonical);var event=new ObjectMapper().readTree("{\"transactionId\":\"invalid\"}");controller.handleVivaWebhook(event);verify(canonical).viva(event);when(canonical.verify()).thenReturn(Map.of("Key","verification-key"));assertEquals("verification-key",controller.verifyVivaWebhook().get("Key"));}
 @Test void paypalForwardsSignatureHeaders() throws Exception {var canonical=mock(BillingWebhookController.class);var controller=new PaymentWebhookController(mock(StripePaymentService.class),canonical);var event=new ObjectMapper().readTree("{}");var headers=Map.of("paypal-transmission-id","id");controller.handlePaypalWebhook(event,headers);verify(canonical).paypal(event,headers);}
 @Test void rejectedProviderNotificationIsNotAcknowledged() throws Exception {var canonical=mock(BillingWebhookController.class);var controller=new PaymentWebhookController(mock(StripePaymentService.class),canonical);var event=new ObjectMapper().readTree("{}");doThrow(new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST)).when(canonical).viva(event);assertThrows(org.springframework.web.server.ResponseStatusException.class,()->controller.handleVivaWebhook(event));}
}
