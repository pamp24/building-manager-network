package com.buildingmanager.subscription;
import com.buildingmanager.user.User;
import com.buildingmanager.pricing.*;
import jakarta.persistence.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.security.core.Authentication;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import java.time.*;
import java.util.*;
@RestController @RequestMapping("/admin/finance/subscriptions") @RequiredArgsConstructor @PreAuthorize("hasRole('Admin')")
public class AdminSubscriptionCustomizationController {
 private final EntityManager em;
 private final PlatformSubscriptionRepository subscriptions;
 private final PricingCatalogService pricing;
 public record Customization(@NotNull Integer customerId,@NotBlank String planId,@NotNull @Pattern(regexp="MONTHLY|ANNUAL") String cycle,
  @Min(1) @Max(100000) int buildings,@Min(1) @Max(100000) int apartments,@NotNull LocalDate startDate,LocalDate endDate,
  boolean custom,@PositiveOrZero @Max(10000000000L) Long grossCents,@Size(max=500) String notes,@NotNull UUID requestKey){}
 @PostMapping("/customize") @ResponseStatus(HttpStatus.CREATED) @Transactional
 public Map<String,Long> create(@Valid @RequestBody Customization request,Authentication auth){return apply(null,request,auth);}
 @PutMapping("/{id}/customize") @Transactional
 public Map<String,Long> update(@PathVariable Long id,@Valid @RequestBody Customization request,Authentication auth){return apply(id,request,auth);}
 private Map<String,Long> apply(Long id,Customization r,Authentication auth){
  if(auth==null||!auth.isAuthenticated()||!(auth.getPrincipal() instanceof User actor)||actor.getRole()==null||!"Admin".equals(actor.getRole().getName()))throw new ResponseStatusException(HttpStatus.FORBIDDEN);
  var customer=em.find(User.class,r.customerId(),LockModeType.PESSIMISTIC_WRITE);if(customer==null||customer.isDeleted())throw bad("The customer was not found.");
  var plan=pricing.catalog().plans().stream().filter(p->p.id().equals(r.planId())).findFirst().orElseThrow(()->bad("Unknown plan ID"));
  long gross;Long net=null,vat=null;
  var defaultEnd=r.cycle().equals("ANNUAL")?r.startDate().plusYears(1):r.startDate().plusMonths(1);
  LocalDate end;
  if(r.custom()){
   if(r.grossCents()==null)throw bad("Enter the agreed price for this plan.");gross=r.grossCents();end=r.endDate()==null?defaultEnd:r.endDate();
  }else{
   var quote=pricing.quote(new PricingController.QuoteRequest(r.planId(),r.buildings(),r.apartments()));if(quote.quoteOnly())throw bad("Enter the agreed price for this plan.");var price=r.cycle().equals("ANNUAL")?quote.annual():quote.monthly();gross=price.grossCents();net=price.netCents();vat=price.vatCents();end=defaultEnd;
  }
  if(!end.isAfter(r.startDate()))throw bad("The end date must be after the start date.");
  // Free remains an actual free plan in conversion reports.
  if(plan.id().equals("INDIVIDUAL_FREE")&&gross>0)throw bad("Choose a paid plan as the template for a paid custom subscription.");
  var prior=subscriptions.findByRequestKey(r.requestKey().toString());
  if(id==null&&prior.isPresent()){
   var old=prior.get();if(old.isCustomized()!=r.custom()||!old.getCustomer().getId().equals(r.customerId())||!old.getPlanId().equals(r.planId())||!old.getCycle().equals(r.cycle())||old.getBuildings()!=r.buildings()||old.getApartments()!=r.apartments()||old.getGrossCents()!=gross||!old.getStartDate().equals(r.startDate())||!old.getEndDate().equals(end)||!Objects.equals(old.getNotes(),r.notes()))throw new ResponseStatusException(HttpStatus.CONFLICT,"This request was already used with different details.");return Map.of("id",old.getId());
  }
  PlatformSubscription s=id==null?new PlatformSubscription():subscriptions.lockById(id).orElseThrow(()->bad("The subscription was not found."));
  if(id!=null&&(s.isCancelled()||s.getPaidCents()>0))throw new ResponseStatusException(HttpStatus.CONFLICT,"Paid or cancelled billing periods cannot be rewritten. Create a new period instead.");
  if(id!=null&&!s.getCustomer().getId().equals(r.customerId()))throw bad("The customer of an existing subscription cannot be changed.");
  long agreements=em.createQuery("select count(a) from BillingAgreement a where a.customer.id=:customer and a.state<>'CANCELLED'",Long.class).setParameter("customer",r.customerId()).getSingleResult();
  if(agreements>0)throw new ResponseStatusException(HttpStatus.CONFLICT,"Cancel automatic renewal in payment settings before changing this billing period.");
  var overlaps=subscriptions.findByCustomerIdAndCancelledFalseAndEndDateGreaterThanOrderByStartDateAsc(r.customerId(),r.startDate());
  if(overlaps.stream().anyMatch(existing->!Objects.equals(existing.getId(),id)&&existing.getStartDate().isBefore(end)))throw new ResponseStatusException(HttpStatus.CONFLICT,"This customer already has a subscription for that period.");
  s.setCustomized(r.custom());s.setCustomer(customer);s.setPlanId(r.planId());s.setCycle(r.cycle());s.setBuildings(r.buildings());s.setApartments(r.apartments());s.setStartDate(r.startDate());s.setEndDate(end);s.setGrossCents(gross);s.setNetCents(net);s.setVatCents(vat);s.setNotes(r.notes());
  if(id==null){s.setCreatedAt(Instant.now());s.setCreatedBy(actor.getId());s.setRequestKey(r.requestKey().toString());}
  return Map.of("id",subscriptions.saveAndFlush(s).getId());
 }
 private ResponseStatusException bad(String message){return new ResponseStatusException(HttpStatus.BAD_REQUEST,message);}
}
