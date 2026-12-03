package com.buildingmanager.subscription;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import com.buildingmanager.user.User;
import java.util.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
class MemberSubscriptionControllerTest {
 private org.springframework.test.web.servlet.MockMvc mvc(){return MockMvcBuilders.standaloneSetup(new MemberSubscriptionController(new AdminFinanceService(null,null,null,null)))
 .setCustomHandlerMapping(()->{var mapping=new org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping();mapping.setPathPrefixes(Map.of("/api/v1",clazz->clazz.isAnnotationPresent(org.springframework.web.bind.annotation.RestController.class)));return mapping;}).build();}
 @Test void ownRoutesRejectAnonymousAndResidentAccess()throws Exception{
  var user=new User();user.setId(6);var auth=new UsernamePasswordAuthenticationToken(user,null,List.of());
  for(var path:List.of("/api/v1/subscriptions/me","/api/v1/subscriptions/me/periods","/api/v1/subscriptions/me/receipts")){
   mvc().perform(get(path)).andExpect(status().isUnauthorized());mvc().perform(get(path).principal(auth)).andExpect(status().isForbidden());
  }
 }
 @Test void malformedOrdersAreRejectedBeforeAnySubscriptionIsCreated()throws Exception{
  mvc().perform(post("/api/v1/subscriptions/me/orders").contentType(MediaType.APPLICATION_JSON).content("{\"planId\":\"INDIVIDUAL_PLUS\",\"cycle\":\"DAILY\",\"buildings\":0,\"apartments\":5,\"requestKey\":\"6d8fdd1c-c776-4917-ae14-850e591a2bcd\"}")).andExpect(status().isBadRequest());
 }
}
