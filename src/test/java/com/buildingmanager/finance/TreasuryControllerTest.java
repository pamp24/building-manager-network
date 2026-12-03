package com.buildingmanager.finance;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import com.buildingmanager.user.User;
import java.util.List;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class TreasuryControllerTest {
    @Test void buildingsEndpointIsRegisteredAndReturnsOptions() throws Exception {
        var service=mock(TreasuryService.class);
        var user=new User(); user.setId(1);
        var auth=new UsernamePasswordAuthenticationToken(user,null,List.of());
        when(service.buildings(auth)).thenReturn(List.of(new TreasuryModels.BuildingOption(7,"Athena","OIK-7")));
        var mvc=MockMvcBuilders.standaloneSetup(new TreasuryController(service)).setControllerAdvice(new TreasuryExceptionHandler())
            .setCustomHandlerMapping(() -> {
                var mapping = new org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping();
                mapping.setPathPrefixes(java.util.Map.of("/api/v1", clazz -> clazz.isAnnotationPresent(org.springframework.web.bind.annotation.RestController.class)));
                return mapping;
            }).build();
        mvc.perform(get("/api/v1/finance/buildings").principal(auth)).andExpect(status().isOk())
            .andExpect(jsonPath("$[0].id").value(7)).andExpect(jsonPath("$[0].buildingCode").value("OIK-7"));
    }
    @Test void missingResourcesReturn404InsteadOf500() {
        var handler=new MissingResourceExceptionHandler();
        org.junit.jupiter.api.Assertions.assertEquals(404, handler.missing(new org.springframework.web.servlet.resource.NoResourceFoundException(org.springframework.http.HttpMethod.GET,"finance/missing")).getStatusCode().value());
    }
}
