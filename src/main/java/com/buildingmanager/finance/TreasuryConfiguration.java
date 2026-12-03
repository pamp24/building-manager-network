package com.buildingmanager.finance;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import java.time.Clock;
import java.time.ZoneId;

@Configuration
public class TreasuryConfiguration {
    @Bean
    public Clock treasuryClock() { return Clock.system(ZoneId.of("Europe/Athens")); }
}
