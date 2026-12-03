package com.buildingmanager.pricing;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@RestController
@RequestMapping("/pricing")
@EnableConfigurationProperties(PricingProperties.class)
public class PricingController {
    private final PricingCatalogService catalog;
    public PricingController(PricingProperties properties) { this.catalog = new PricingCatalogService(properties); }
    @GetMapping
    public Catalog catalog() { return catalog.catalog(); }
    @PostMapping("/quote")
    public Quote quote(@Valid @RequestBody QuoteRequest request) { return catalog.quote(request); }

    public record Catalog(String currency, int annualDiscountBasisPoints, int businessVatBasisPoints, List<Plan> plans) {}
    public record Plan(String id, String taxTreatment, boolean quoteOnly, Integer maxBuildings,
                       Integer maxApartments, Integer includedApartments, Long monthlyBaseCents,
                       Long extraApartmentMonthlyCents) {}
    public record QuoteRequest(@NotNull String planId, @NotNull @Min(1) @Max(100000) Integer buildings,
                               @NotNull @Min(1) @Max(100000) Integer apartments) {}
    public record Quote(String planId, int buildings, int apartments, boolean quoteOnly, String currency,
                        Price monthly, Price annual) {}
    public record Price(Long netCents, Long vatCents, Long grossCents) {}
}
