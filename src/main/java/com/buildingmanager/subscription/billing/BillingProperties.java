package com.buildingmanager.subscription.billing;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
@Data @Component @ConfigurationProperties(prefix="subscription-billing")
public class BillingProperties {
 private boolean vivaEnabled=false,paypalEnabled=false,paypalVaultEnabled=false;
 private String frontendUrl="http://localhost:4200";
 private String vivaApi="https://demo-api.vivapayments.com",vivaAccounts="https://demo-accounts.vivapayments.com",vivaLegacy="https://demo.vivapayments.com",vivaCheckout="https://demo.vivapayments.com/web/checkout";
 private String vivaClientId="",vivaClientSecret="",vivaMerchantId="",vivaApiKey="",vivaSourceCode="",vivaWebhookKey="";
 private String paypalApi="https://api-m.sandbox.paypal.com",paypalClientId="",paypalClientSecret="",paypalWebhookId="";
 public boolean vivaReady(){return vivaEnabled&&!vivaClientId.isBlank()&&!vivaClientSecret.isBlank()&&!vivaMerchantId.isBlank()&&!vivaApiKey.isBlank()&&!vivaSourceCode.isBlank()&&!vivaWebhookKey.isBlank();}
 public boolean paypalVaultReady(){return paypalVaultEnabled&&!paypalClientId.isBlank()&&!paypalClientSecret.isBlank();}
 public boolean paypalReady(){return paypalEnabled&&!paypalClientId.isBlank()&&!paypalClientSecret.isBlank()&&!paypalWebhookId.isBlank();}
}
