package com.buildingmanager.subscription;
import com.buildingmanager.user.User;
import com.buildingmanager.pricing.PricingCatalogService;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.security.core.Authentication;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import java.time.*;
import java.math.*;
import java.util.*;
@Service @RequiredArgsConstructor @Transactional(readOnly=true)
public class SubscriptionAnalyticsService {
 private final EntityManager em;
 private final PricingCatalogService pricing;
 public record Plan(String planId,long activeCustomers,double share,long pendingPeriods,long upgradedCustomers){}
 public record Month(String month,long firstPaidCustomers,long freeUpgrades){}
 public record Report(LocalDate asOf,int year,long recordedCustomers,long activeCustomers,long activeFreeCustomers,long activePaidCustomers,
   double paidShare,long startedFreeCustomers,long upgradedCustomers,double freeConversion,long stillFreeCustomers,long inactiveFreeCustomers,
   long directPaidCustomers,long monthlyCustomers,long annualCustomers,long averageMonthlyValueCents,List<Plan> plans,List<Month> months){}
 private record Period(Long id,Integer customer,String plan,long gross,long paid,LocalDate start,LocalDate end,boolean cancelled,Instant created,String cycle){}
 public Report report(int year,Authentication auth){
  if(auth==null||!auth.isAuthenticated()||!(auth.getPrincipal() instanceof User user)||user.getRole()==null||!"Admin".equals(user.getRole().getName()))throw new ResponseStatusException(HttpStatus.FORBIDDEN);
  if(year<2000||year>2100)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid reporting year.");
  var rows=em.createQuery("select s.id,s.customer.id,s.planId,s.grossCents,s.paidCents,s.startDate,s.endDate,s.cancelled,s.createdAt,s.cycle from PlatformSubscription s",Object[].class).getResultList();
  var periods=rows.stream().map(r->new Period((Long)r[0],(Integer)r[1],(String)r[2],(Long)r[3],(Long)r[4],(LocalDate)r[5],(LocalDate)r[6],(Boolean)r[7],(Instant)r[8],(String)r[9]))
   .sorted(Comparator.comparing(Period::start).thenComparing(Period::created).thenComparing(Period::id)).toList();
  var now=LocalDate.now(ZoneId.of("Europe/Athens"));
  Map<Integer,Period> first=new HashMap<>(),firstPaid=new HashMap<>(),active=new HashMap<>();Set<Integer> recorded=new HashSet<>(),startedFree=new HashSet<>(),upgraded=new HashSet<>();Map<Integer,Period> upgrade=new HashMap<>();
  for(var p:periods){
   recorded.add(p.customer());if(p.start().isAfter(now)||p.paid()<p.gross())continue;
   first.putIfAbsent(p.customer(),p);
   if(first.get(p.customer()).plan().equals("INDIVIDUAL_FREE"))startedFree.add(p.customer());
   if(p.gross()>0){firstPaid.putIfAbsent(p.customer(),p);if(startedFree.contains(p.customer())){upgraded.add(p.customer());upgrade.putIfAbsent(p.customer(),p);}}
   if(!p.cancelled()&&p.end().isAfter(now))active.put(p.customer(),p);
  }
  long paid=active.values().stream().filter(p->p.gross()>0).count(),free=active.values().stream().filter(p->p.plan().equals("INDIVIDUAL_FREE")).count();
  long stillFree=startedFree.stream().filter(id->!upgraded.contains(id)&&active.containsKey(id)&&active.get(id).plan().equals("INDIVIDUAL_FREE")).count();
  long inactive=startedFree.stream().filter(id->!upgraded.contains(id)&&!active.containsKey(id)).count();
  var plans=pricing.catalog().plans().stream().map(plan->new Plan(plan.id(),active.values().stream().filter(p->p.plan().equals(plan.id())).count(),pct(active.values().stream().filter(p->p.plan().equals(plan.id())).count(),active.size()),periods.stream().filter(p->p.plan().equals(plan.id())&&!p.cancelled()&&!p.start().isAfter(now)&&p.end().isAfter(now)&&p.paid()<p.gross()).count(),upgrade.values().stream().filter(p->p.plan().equals(plan.id())).count())).toList();
  var months=new ArrayList<Month>();for(int i=1;i<=12;i++){final int month=i;months.add(new Month(YearMonth.of(year,i).toString(),firstPaid.values().stream().filter(p->p.start().getYear()==year&&p.start().getMonthValue()==month).count(),upgrade.values().stream().filter(p->p.start().getYear()==year&&p.start().getMonthValue()==month).count()));}
  long normalized=active.values().stream().filter(p->p.gross()>0).mapToLong(p->p.cycle().equals("ANNUAL")?BigDecimal.valueOf(p.gross()).divide(BigDecimal.valueOf(12),0,RoundingMode.HALF_UP).longValue():p.gross()).sum();
  return new Report(now,year,recorded.size(),active.size(),free,paid,pct(paid,active.size()),startedFree.size(),upgraded.size(),pct(upgraded.size(),startedFree.size()),stillFree,inactive,firstPaid.keySet().stream().filter(id->!startedFree.contains(id)).count(),active.values().stream().filter(p->p.gross()>0&&p.cycle().equals("MONTHLY")).count(),active.values().stream().filter(p->p.gross()>0&&p.cycle().equals("ANNUAL")).count(),paid==0?0:Math.round((double)normalized/paid),plans,months);
 }
 private double pct(long count,long total){return total==0?0:Math.round(10000.0*count/total)/100.0;}
}
