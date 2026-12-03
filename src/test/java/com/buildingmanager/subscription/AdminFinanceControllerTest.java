package com.buildingmanager.subscription;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import com.buildingmanager.user.User;
import java.util.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
class AdminFinanceControllerTest {
 private org.springframework.test.web.servlet.MockMvc mvc(){
  return MockMvcBuilders.standaloneSetup(new AdminFinanceController(new AdminFinanceService(null,null,null,null)))
   .setCustomHandlerMapping(()->{var mapping=new org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping();mapping.setPathPrefixes(Map.of("/api/v1",clazz->clazz.isAnnotationPresent(org.springframework.web.bind.annotation.RestController.class)));return mapping;}).build();
 }
 @Test void validatesFinancialInputsBeforeCallingService()throws Exception{
  mvc().perform(post("/api/v1/admin/finance/subscriptions/1/receipts").contentType(MediaType.APPLICATION_JSON).content("{\"amountCents\":0,\"method\":\"BANK\",\"paidOn\":\"2026-11-01\",\"reference\":\"R1\",\"requestKey\":\"6d8fdd1c-c776-4917-ae14-850e591a2bcd\"}")).andExpect(status().isBadRequest());
  mvc().perform(post("/api/v1/admin/finance/subscriptions").contentType(MediaType.APPLICATION_JSON).content("{\"customerId\":1,\"planId\":\"INDIVIDUAL_PLUS\",\"cycle\":\"INVALID\",\"buildings\":1,\"apartments\":1,\"startDate\":\"2026-11-01\",\"requestKey\":\"6d8fdd1c-c776-4917-ae14-850e591a2bcd\"}")).andExpect(status().isBadRequest());
 }
 @Test void protectedReportingRouteRejectsAnonymousAndOrdinaryUsers()throws Exception{
  mvc().perform(get("/api/v1/admin/finance/overview")).andExpect(status().isUnauthorized());
  var user=new User();user.setId(6);var auth=new UsernamePasswordAuthenticationToken(user,null,List.of());
  mvc().perform(get("/api/v1/admin/finance/overview").principal(auth)).andExpect(status().isForbidden());
 }
}
