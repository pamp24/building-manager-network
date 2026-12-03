package com.buildingmanager.subscription;
import com.buildingmanager.user.User;
import com.buildingmanager.building.Building;
import com.buildingmanager.pricing.PricingCatalogService;
import jakarta.persistence.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import java.time.*;

@Service @RequiredArgsConstructor @Transactional
public class SubscriptionEntitlementService {
 private final EntityManager em;
 private final PricingCatalogService pricing;
 private final Clock clock;
 public record Limits(String planId,int buildings,int apartments) {}
 public void assertBuildingCapacity(User customer,boolean business,int added){
  if(!business && (customer.getCompany()!=null || customer.getRole()!=null && "PropertyManager".equals(customer.getRole().getName())))throw new ResponseStatusException(HttpStatus.CONFLICT,"Create company buildings through your business subscription.");
  check(customer,business,added,0);
 }
 public void assertReactivationCapacity(Building building){
  long apartments=em.createQuery("select count(a) from Apartment a where a.building.id=:id and a.active=true",Long.class).setParameter("id",building.getId()).getSingleResult();
  check(owner(building),building.getCompany()!=null,1,Math.toIntExact(apartments));
 }
 public void assertApartmentCapacity(Integer buildingId,int added){
  var building=em.find(Building.class,buildingId);if(building==null)throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Building not found");
  check(owner(building),building.getCompany()!=null,0,added);
 }
 private User owner(Building b){
  User customer=b.getCompany()!=null?b.getCompany().getPropertyManager():b.getManager();
  if(customer==null && b.getCompany()!=null)customer=b.getPropertyManager();
  if(customer==null)throw new ResponseStatusException(HttpStatus.CONFLICT,"Assign a subscription owner before adding buildings or apartments.");
  return customer;
 }
 private void check(User customer,boolean business,int addedBuildings,int addedApartments){
  em.find(User.class,customer.getId(),LockModeType.PESSIMISTIC_WRITE);
  var limits=limits(customer,business);
  String scope=business?"b.company.id = :scope":"b.company is null and b.manager.id = :scope";
  Integer scopeId=business?(customer.getCompany()==null?null:customer.getCompany().getId()):customer.getId();
  if(scopeId==null)throw new ResponseStatusException(HttpStatus.CONFLICT,"A company is required for a business subscription.");
  long buildings=em.createQuery("select count(b) from Building b where b.active=true and "+scope,Long.class).setParameter("scope",scopeId).getSingleResult();
  long apartments=em.createQuery("select count(a) from Apartment a join a.building b where a.active=true and b.active=true and "+scope,Long.class).setParameter("scope",scopeId).getSingleResult();
  if(addedBuildings>0 && buildings+addedBuildings>limits.buildings())throw new ResponseStatusException(HttpStatus.CONFLICT,"Your subscription building limit has been reached. Upgrade your plan before adding more buildings.");
  if(addedApartments>0 && apartments+addedApartments>limits.apartments())throw new ResponseStatusException(HttpStatus.CONFLICT,"Your subscription apartment limit has been reached. Upgrade your plan before adding more apartments.");
 }
 public Limits limits(User customer,boolean business){
  LocalDate today=LocalDate.now(clock);
  var active=em.createQuery("select s from PlatformSubscription s where s.customer.id=:customer and s.cancelled=false and s.startDate<=:today and s.endDate>:today and s.paidCents>=s.grossCents and s.planId like :audience order by s.startDate desc,s.id desc",PlatformSubscription.class)
   .setParameter("customer",customer.getId()).setParameter("today",today).setParameter("audience",business?"BUSINESS_%":"INDIVIDUAL_%").setMaxResults(1).getResultList();
  if(active.isEmpty()){
   if(business)throw new ResponseStatusException(HttpStatus.CONFLICT,"An active business subscription is required to add buildings or apartments.");
   return new Limits("INDIVIDUAL_FREE",1,5);
  }
  var period=active.getFirst();var plan=pricing.catalog().plans().stream().filter(p->p.id().equals(period.getPlanId())).findFirst().orElseThrow(()->new ResponseStatusException(HttpStatus.CONFLICT,"The subscription plan could not be verified."));
  // Earlier negotiated business periods already stored a gross-only price.
  boolean custom=period.isCustomized() || period.getPlanId().startsWith("BUSINESS_") && period.getNetCents()==null
   || plan.maxBuildings()!=null && period.getBuildings()>plan.maxBuildings()
   || plan.maxApartments()!=null && period.getApartments()>plan.maxApartments();
  return new Limits(period.getPlanId(),custom||plan.maxBuildings()==null?period.getBuildings():plan.maxBuildings(),custom||plan.maxApartments()==null?period.getApartments():plan.maxApartments());
 }
}
