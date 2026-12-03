package com.buildingmanager.pricing;

import org.springframework.stereotype.Service;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import java.util.List;
import static com.buildingmanager.pricing.PricingController.*;

@Service
public class PricingCatalogService {
    private final PricingProperties properties;
    public PricingCatalogService(PricingProperties properties) { this.properties = properties; }
    public Catalog catalog() { return new Catalog("EUR", properties.annualDiscountBasisPoints(), properties.businessVatBasisPoints(), plans()); }
    private List<Plan> plans() {
        return List.of(
                new Plan("INDIVIDUAL_FREE", "INCLUSIVE", false, 1, 5, 5, 0L, 0L),
                new Plan("INDIVIDUAL_PLUS", "INCLUSIVE", false, 1, null, 5, properties.individualPlusMonthlyCents(), properties.individualPlusExtraApartmentCents()),
                new Plan("INDIVIDUAL_EXTENDED", "INCLUSIVE", true, null, null, null, null, null),
                new Plan("BUSINESS_STARTER", "EXCLUSIVE", false, 5, 50, 50, properties.businessStarterMonthlyCents(), 0L),
                new Plan("BUSINESS_GROWTH", "EXCLUSIVE", false, 20, 250, 250, properties.businessGrowthMonthlyCents(), 0L),
                new Plan("BUSINESS_ENTERPRISE", "EXCLUSIVE", true, null, null, null, null, null));
    }

    public Quote quote(QuoteRequest request) {
        Plan plan = plans().stream().filter(p -> p.id().equals(request.planId())).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown plan ID"));
        if ((plan.maxBuildings() != null && request.buildings() > plan.maxBuildings()) ||
                (plan.maxApartments() != null && request.apartments() > plan.maxApartments())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Selected counts exceed plan limits");
        }
        if (plan.quoteOnly()) {
            return new Quote(plan.id(), request.buildings(), request.apartments(), true, "EUR", null, null);
        }
        long extras = Math.max(0, request.apartments() - plan.includedApartments());
        long monthly = plan.monthlyBaseCents() + extras * plan.extraApartmentMonthlyCents();
        long annual = round(monthly * 12, 10000 - properties.annualDiscountBasisPoints(), 10000);
        return new Quote(plan.id(), request.buildings(), request.apartments(), false, "EUR",
                price(monthly, plan.taxTreatment()), price(annual, plan.taxTreatment()));
    }

    private Price price(long amount, String taxTreatment) {
        if (taxTreatment.equals("INCLUSIVE")) {
            // The individual VAT rate is not specified; never invent a net/tax split.
            return new Price(null, null, amount);
        }
        long vat = round(amount, properties.businessVatBasisPoints(), 10000);
        return new Price(amount, vat, amount + vat);
    }

    private static long round(long amount, long numerator, long denominator) {
        return (amount * numerator + denominator / 2) / denominator;
    }

}
