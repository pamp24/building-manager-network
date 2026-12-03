package com.buildingmanager.payment;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import com.buildingmanager.user.User;
import java.math.BigDecimal;
import java.util.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
class PaymentPreviewControllerTest {
 @Test void previewRouteReturnsCurrentBalanceWithoutCaching()throws Exception{
  var service=mock(PaymentPreviewService.class);var user=new User();user.setId(6);var auth=new UsernamePasswordAuthenticationToken(user,null,List.of());
  var preview=new PaymentPreviewService.Preview(23,10,"NOV-26","2026-11","Athena","A1",null,null,new BigDecimal("100.00"),new BigDecimal("83.00"),new BigDecimal("17.00"),true,false,null,null,null,List.of());
  when(service.get(23,10,auth)).thenReturn(preview);
  var mvc=MockMvcBuilders.standaloneSetup(new PaymentPreviewController(service)).setCustomHandlerMapping(()->{var mapping=new org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping();mapping.setPathPrefixes(Map.of("/api/v1",clazz->clazz.isAnnotationPresent(org.springframework.web.bind.annotation.RestController.class)));return mapping;}).build();
  mvc.perform(get("/api/v1/payments/preview").param("statementId","23").param("apartmentId","10").principal(auth)).andExpect(status().isOk()).andExpect(jsonPath("$.remainingAmount").value(17)).andExpect(jsonPath("$.onlineAvailable").value(false)).andExpect(header().string("Cache-Control","no-store"));
  verify(service).get(23,10,auth);
 }
}
