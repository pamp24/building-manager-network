package com.buildingmanager.subscription.billing;

import com.fasterxml.jackson.databind.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.*;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.*;
import org.springframework.web.server.ResponseStatusException;
import java.math.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;

@Component @RequiredArgsConstructor
public class HttpBillingProvider implements BillingProvider {
 private final BillingProperties config;
 private final ObjectMapper mapper;
 private final RestTemplate http=client();
 private static RestTemplate client(){var f=new SimpleClientHttpRequestFactory();f.setConnectTimeout(10000);f.setReadTimeout(20000);return new RestTemplate(f);}
 @Override public boolean available(String provider){return "VIVA".equals(provider)?config.vivaReady():"PAYPAL".equals(provider)&&config.paypalReady();}
 private String id(UUID id,String operation){return UUID.nameUUIDFromBytes((id+operation).getBytes(StandardCharsets.UTF_8)).toString();}
 private HttpHeaders basic(String username,String password){var h=new HttpHeaders();h.setBasicAuth(username,password);return h;}
 private String token(boolean viva){
  var headers=basic(viva?config.getVivaClientId():config.getPaypalClientId(),viva?config.getVivaClientSecret():config.getPaypalClientSecret());
  headers.setContentType(MediaType.APPLICATION_FORM_URLENCODED);
  var response=http.exchange((viva?config.getVivaAccounts()+"/connect/token":config.getPaypalApi()+"/v1/oauth2/token"),HttpMethod.POST,new HttpEntity<>("grant_type=client_credentials",headers),JsonNode.class).getBody();
  if(response==null||response.path("access_token").asText().isBlank())throw new IllegalStateException("No provider access token");
  return response.path("access_token").asText();
 }
 private JsonNode json(String url,HttpMethod method,Object body,HttpHeaders headers){
  headers.setContentType(MediaType.APPLICATION_JSON);var value=http.exchange(url,method,new HttpEntity<>(body,headers),JsonNode.class).getBody();return value==null?mapper.createObjectNode():value;
 }
 private HttpHeaders oauth(boolean viva){var h=new HttpHeaders();h.setBearerAuth(token(viva));return h;}
 private JsonNode paypal(String path,HttpMethod method,Object body,UUID key,String operation){var h=oauth(false);if(key!=null)h.set("PayPal-Request-Id",id(key,operation));return json(config.getPaypalApi()+path,method,body,h);}
 @Override public Approval create(BillingAgreement a){
  if(!available(a.getProvider()))throw unavailable();
  var period=a.getFirstPeriod();String returnUrl=config.getFrontendUrl()+"/user/user-profile?payments=1&billingReturn="+a.getId();
  if("VIVA".equals(a.getProvider())){
   var body=new LinkedHashMap<String,Object>();body.put("amount",period.getGrossCents()-period.getPaidCents());if(period.getPaidCents()>=period.getGrossCents())body.put("isCardVerification",true);body.put("allowRecurring",true);body.put("sourceCode",config.getVivaSourceCode());body.put("merchantTrns","sub:"+a.getId());body.put("customerTrns","Oikio "+period.getPlanId());
   body.put("customer",Map.of("email",a.getCustomer().getEmail(),"fullName",a.getCustomer().fullName(),"requestLang","el-GR"));
   var result=json(config.getVivaApi()+"/checkout/v2/orders",HttpMethod.POST,body,oauth(true));String code=result.path("orderCode").asText();if(code.isBlank())throw new IllegalStateException("No checkout order");
   return new Approval(null,code,config.getVivaCheckout()+"?ref="+code);
  }
  var product=paypal("/v1/catalogs/products",HttpMethod.POST,Map.of("name","Oikio "+period.getPlanId(),"type","SERVICE","category","SOFTWARE"),a.getId(),"product").path("id").asText();
  if(product.isBlank())throw new IllegalStateException("No PayPal product");
  var cycle=Map.of("frequency",Map.of("interval_unit",period.getCycle().equals("ANNUAL")?"YEAR":"MONTH","interval_count",1),"tenure_type","REGULAR","sequence",1,"total_cycles",0,"pricing_scheme",Map.of("fixed_price",Map.of("value",BigDecimal.valueOf(period.getGrossCents(),2).toPlainString(),"currency_code","EUR")));
  var plan=paypal("/v1/billing/plans",HttpMethod.POST,Map.of("product_id",product,"name","Oikio subscription","status","ACTIVE","billing_cycles",List.of(cycle),"payment_preferences",Map.of("auto_bill_outstanding",false,"payment_failure_threshold",3)),a.getId(),"plan").path("id").asText();
  if(plan.isBlank())throw new IllegalStateException("No PayPal plan");
  var body=new LinkedHashMap<String,Object>();body.put("plan_id",plan);body.put("custom_id",a.getId().toString());body.put("application_context",Map.of("brand_name","Oikio","return_url",returnUrl,"cancel_url",config.getFrontendUrl()+"/user/user-profile?payments=1&billingCancelled=1","user_action","SUBSCRIBE_NOW","shipping_preference","NO_SHIPPING"));
  var billingStart=period.getPaidCents()>=period.getGrossCents()?period.getEndDate():period.getStartDate();
  if(billingStart.isAfter(LocalDate.now(ZoneId.of("Europe/Athens"))))body.put("start_time",billingStart.atTime(12,0).atZone(ZoneId.of("Europe/Athens")).toInstant().toString());
  var subscription=paypal("/v1/billing/subscriptions",HttpMethod.POST,body,a.getId(),"subscription");String externalId=subscription.path("id").asText(),url="";
  for(var link:subscription.path("links"))if("approve".equals(link.path("rel").asText()))url=link.path("href").asText();
  if(externalId.isBlank()||url.isBlank())throw new IllegalStateException("No PayPal approval URL");
  if(!url.startsWith("https://www.paypal.com/")&&!url.startsWith("https://www.sandbox.paypal.com/"))throw new IllegalStateException("Unexpected PayPal approval host");
  return new Approval(externalId,null,url);
 }
 @Override public VerifiedPayment vivaTransaction(String transactionId){
  if(!config.vivaReady())throw unavailable();UUID.fromString(transactionId);
  var n=json(config.getVivaApi()+"/checkout/v2/transactions/"+transactionId,HttpMethod.GET,null,oauth(true));
  String digits=n.path("cardNumber").asText().replaceAll("[^0-9]","");String last4=digits.length()>=4?digits.substring(digits.length()-4):null;
  var date=n.path("insDate").asText();Instant occurred=OffsetDateTime.parse(date).toInstant();
  boolean card=n.path("digitalWalletId").isMissingNode()||n.path("digitalWalletId").isNull()||n.path("digitalWalletId").asInt()==0;
  return new VerifiedPayment("VIVA",transactionId,null,n.path("orderCode").asText(),n.path("merchantTrns").asText(),
    n.path("amount").decimalValue().movePointRight(2).longValueExact(),n.path("currencyCode").asText(),occurred,"F".equals(n.path("statusId").asText())&&(n.path("transactionTypeId").asInt()==5||n.path("amount").decimalValue().signum()==0),
    n.path("recurringSupport").asBoolean()&&card,last4,n.path("cardType").asText("card"),null,null,n.path("email").asText());
 }
 @Override public String chargeViva(BillingAttempt attempt){
  if(!config.vivaReady())throw unavailable();var a=attempt.getAgreement();UUID.fromString(a.getExternalId());
  var result=json(config.getVivaLegacy()+"/api/transactions/"+a.getExternalId(),HttpMethod.POST,
    Map.of("amount",attempt.getPeriod().getGrossCents(),"sourceCode",config.getVivaSourceCode(),"merchantTrns","renew:"+attempt.getId(),"customerTrns","Oikio subscription renewal"),basic(config.getVivaMerchantId(),config.getVivaApiKey()));
  if(result.path("ErrorCode").asInt()!=0)throw new IllegalStateException("Recurring charge declined");
  String transaction=result.path("TransactionId").asText();UUID.fromString(transaction);return transaction;
 }
 @Override public boolean verifyPaypal(JsonNode event,Map<String,String> headers){
  if(!config.paypalReady())return false;
  var data=new LinkedHashMap<String,Object>();
  for(var pair:Map.of("auth_algo","paypal-auth-algo","cert_url","paypal-cert-url","transmission_id","paypal-transmission-id","transmission_sig","paypal-transmission-sig","transmission_time","paypal-transmission-time").entrySet()){
   String value=headers.entrySet().stream().filter(e->e.getKey().equalsIgnoreCase(pair.getValue())).map(Map.Entry::getValue).findFirst().orElse("");if(value.isBlank())return false;data.put(pair.getKey(),value);
  }
  data.put("webhook_id",config.getPaypalWebhookId());data.put("webhook_event",event);
  return "SUCCESS".equals(paypal("/v1/notifications/verify-webhook-signature",HttpMethod.POST,data,null,"").path("verification_status").asText());
 }
 @Override public JsonNode paypalSubscription(String id){if(!config.paypalReady()||!id.matches("I-[A-Za-z0-9]+"))throw unavailable();return paypal("/v1/billing/subscriptions/"+id,HttpMethod.GET,null,null,"");}
 @Override public void cancelPaypal(String id){if(!config.paypalReady()||!id.matches("I-[A-Za-z0-9]+"))throw unavailable();paypal("/v1/billing/subscriptions/"+id+"/cancel",HttpMethod.POST,Map.of("reason","Customer cancelled automatic renewal"),null,"");}
 public Approval createMethodSetup(SavedPaymentMethod m){
  String returnUrl=config.getFrontendUrl()+"/user/user-profile?payments=1&walletReturn="+m.getId();
  if("VIVA".equals(m.getProvider())){
   if(!config.vivaReady())throw unavailable();
   var body=new LinkedHashMap<String,Object>();body.put("amount",0);body.put("isCardVerification",true);body.put("allowRecurring",true);body.put("sourceCode",config.getVivaSourceCode());body.put("merchantTrns","method:"+m.getId());body.put("customerTrns","Save payment card");body.put("customer",Map.of("email",m.getCustomer().getEmail(),"fullName",m.getCustomer().fullName(),"requestLang","el-GR"));
   var result=json(config.getVivaApi()+"/checkout/v2/orders",HttpMethod.POST,body,oauth(true));String code=result.path("orderCode").asText();if(code.isBlank())throw new IllegalStateException("Missing card verification order");
   return new Approval(null,code,config.getVivaCheckout()+"?ref="+code);
  }
  if(!config.paypalVaultReady())throw unavailable();
  var result=paypal("/v3/vault/setup-tokens",HttpMethod.POST,Map.of("customer",Map.of("merchant_customer_id","oikio-"+m.getCustomer().getId()),"payment_source",Map.of("paypal",Map.of("description","Save PayPal for future payments","usage_type","MERCHANT","experience_context",Map.of("brand_name","Oikio","return_url",returnUrl,"cancel_url",config.getFrontendUrl()+"/user/user-profile?payments=1")))),m.getId(),"vault-setup");
  String id=result.path("id").asText(),url="";for(var link:result.path("links"))if("approve".equals(link.path("rel").asText()))url=link.path("href").asText();if(id.isBlank()||url.isBlank())throw new IllegalStateException("Missing PayPal approval");return new Approval(id,null,url);
 }
 public JsonNode confirmPaypalMethod(SavedPaymentMethod m){
  if(!config.paypalVaultReady()||!m.getSetupId().matches("[A-Za-z0-9_-]+"))throw unavailable();
  var setup=paypal("/v3/vault/setup-tokens/"+m.getSetupId(),HttpMethod.GET,null,null,"");
  if(!"APPROVED".equals(setup.path("status").asText()))throw new ResponseStatusException(HttpStatus.CONFLICT,"PayPal approval has not been confirmed yet.");
  var token=paypal("/v3/vault/payment-tokens",HttpMethod.POST,Map.of("payment_source",Map.of("token",Map.of("id",m.getSetupId(),"type","SETUP_TOKEN"))),m.getId(),"vault-token");if(token.path("id").asText().isBlank())throw new IllegalStateException("Missing PayPal vault token");return token;
 }
 public void removePaypalMethod(String token){if(!config.paypalVaultReady()||!token.matches("[A-Za-z0-9_-]+"))throw unavailable();try{paypal("/v3/vault/payment-tokens/"+token,HttpMethod.DELETE,null,null,"");}catch(HttpClientErrorException.NotFound alreadyRemoved){}}
 private ResponseStatusException unavailable(){return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"The payment provider is not configured yet.");}
}
