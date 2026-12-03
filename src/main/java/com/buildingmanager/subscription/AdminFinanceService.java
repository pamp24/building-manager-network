package com.buildingmanager.subscription;

import com.buildingmanager.pricing.PricingCatalogService;
import com.buildingmanager.pricing.PricingController.QuoteRequest;
import com.buildingmanager.user.User;
import jakarta.persistence.*;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.*;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.math.*;
import java.time.*;
import java.util.*;
import static com.buildingmanager.subscription.SubscriptionDtos.*;

@Service @RequiredArgsConstructor @Transactional(readOnly=true)
public class AdminFinanceService {
    private final PlatformSubscriptionRepository subscriptions;
    private final SubscriptionReceiptRepository receipts;
    private final PricingCatalogService pricing;
    private final EntityManager entityManager;
    private LocalDate today() { return LocalDate.now(ZoneId.of("Europe/Athens")); }

    public Overview overview(int year, Authentication auth) {
        admin(auth);
        if(year<2000 || year>2100) throw problem(HttpStatus.BAD_REQUEST,"Invalid reporting year.");
        LocalDate now=today(),from=LocalDate.of(year,1,1),to=from.plusYears(1);
        var current=subscriptions.findByCancelledFalseAndStartDateLessThanEqualAndEndDateGreaterThan(now,now);
        var active=current.stream().filter(s->s.getPaidCents()>=s.getGrossCents()).toList();
        var payments=receipts.findByPaidOnGreaterThanEqualAndPaidOnLessThan(from,to);
        var created=subscriptions.findByStartDateGreaterThanEqualAndStartDateLessThan(from,to);
        long thisMonth=receipts.findByPaidOnGreaterThanEqualAndPaidOnLessThan(now.withDayOfMonth(1),now.withDayOfMonth(1).plusMonths(1))
            .stream().mapToLong(SubscriptionReceipt::getAmountCents).sum();
        var months=new ArrayList<SubscriptionDtos.Month>();
        for(int m=1;m<=12;m++) {
            final int month=m;
            months.add(new SubscriptionDtos.Month(YearMonth.of(year,m).toString(),payments.stream().filter(r->r.getPaidOn().getMonthValue()==month).mapToLong(SubscriptionReceipt::getAmountCents).sum(),
                created.stream().filter(s->s.getStartDate().getMonthValue()==month).count()));
        }
        var plans=pricing.catalog().plans().stream().map(plan->{
            var matching=active.stream().filter(s->s.getPlanId().equals(plan.id())).toList();
            return new Plan(plan.id(),matching.size(),matching.stream().filter(s->s.getGrossCents()>0).count(),matching.stream().mapToLong(this::monthly).sum());
        }).toList();
        return new Overview(now,year,"EUR",subscriptions.count(),active.size(),active.stream().filter(s->s.getGrossCents()>0).count(),
            active.stream().filter(s->s.getGrossCents()==0).count(),current.size()-active.size(),subscriptions.countByCancelledFalseAndStartDateGreaterThan(now),
            subscriptions.countByCancelledFalseAndEndDateLessThanEqual(now),subscriptions.countByCancelledTrue(),
            active.stream().filter(s->!s.getEndDate().isAfter(now.plusDays(30))).count(),active.stream().mapToLong(this::monthly).sum(),
            thisMonth,payments.stream().mapToLong(SubscriptionReceipt::getAmountCents).sum(),months,plans);
    }

    public Page<SubscriptionRow> list(String search,String status,String plan,int page,int size,Authentication auth) {
        admin(auth);
        if(status!=null && !Set.of("ACTIVE","PENDING","SCHEDULED","EXPIRED","CANCELLED").contains(status)) throw problem(HttpStatus.BAD_REQUEST,"Invalid subscription status.");
        var now=today();
        return subscriptions.findAll((root,query,cb)->{
            var predicates=new ArrayList<Predicate>();
            if(search!=null&&!search.isBlank()) {
                var customer=root.join("customer");
                String pattern="%"+search.trim().toLowerCase(Locale.ROOT).replace("\\","\\\\").replace("%","\\%").replace("_","\\_")+"%";
                predicates.add(cb.or(cb.like(cb.lower(customer.get("email")),pattern,'\\'),
                    cb.like(cb.lower(cb.concat(cb.concat(customer.get("firstName")," "),customer.get("lastName"))),pattern,'\\')));
            }
            if(plan!=null&&!plan.isBlank())predicates.add(cb.equal(root.get("planId"),plan));
            if(status!=null) {
                var cancelled=cb.isTrue(root.get("cancelled"));
                var started=cb.lessThanOrEqualTo(root.get("startDate"),now);
                var unexpired=cb.greaterThan(root.get("endDate"),now);
                var paid=cb.ge(root.get("paidCents"),root.get("grossCents"));
                predicates.add(switch(status) {
                    case "CANCELLED" -> cancelled;
                    case "EXPIRED" -> cb.and(cb.not(cancelled),cb.not(unexpired));
                    case "SCHEDULED" -> cb.and(cb.not(cancelled),cb.not(started));
                    case "PENDING" -> cb.and(cb.not(cancelled),started,unexpired,cb.not(paid));
                    default -> cb.and(cb.not(cancelled),started,unexpired,paid);
                });
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        },PageRequest.of(Math.max(0,page),Math.clamp(size,1,100),Sort.by(Sort.Direction.DESC,"startDate","id"))).map(this::row);
    }
    public Page<ReceiptRow> receipts(int page,int size,Authentication auth) {
        admin(auth); return receipts.findAllByOrderByPaidOnDescIdDesc(PageRequest.of(Math.max(0,page),Math.clamp(size,1,100))).map(this::receiptRow);
    }
    @Transactional
    public SubscriptionRow create(Create request,Authentication auth) {
        return createPeriod(request, admin(auth));
    }
    private SubscriptionRow createPeriod(Create request, User actor) {
        var customer=entityManager.find(User.class,request.customerId(),LockModeType.PESSIMISTIC_WRITE);
        if(customer==null || customer.isDeleted())throw problem(HttpStatus.NOT_FOUND,"The customer was not found.");
        var prior=subscriptions.findByRequestKey(request.requestKey().toString());
        if(prior.isPresent()) {
            var s=prior.get();
            if(!s.getCustomer().getId().equals(request.customerId())||!s.getPlanId().equals(request.planId())||!s.getCycle().equals(request.cycle())||!s.getStartDate().equals(request.startDate())||s.getBuildings()!=request.buildings()||s.getApartments()!=request.apartments()||!Objects.equals(s.getNotes(),request.notes())||(request.customGrossCents()!=null&&request.customGrossCents()!=s.getGrossCents()))
                throw problem(HttpStatus.CONFLICT,"This request was already used with different details.");
            return row(s);
        }
        if(hasAutomaticRenewal(request.customerId()))throw problem(HttpStatus.CONFLICT,"Manage or cancel automatic renewal before choosing another billing period.");
        var quote=pricing.quote(new QuoteRequest(request.planId(),request.buildings(),request.apartments()));
        long gross; Long net,vat;
        if(quote.quoteOnly()) {
            if(request.customGrossCents()==null)throw problem(HttpStatus.BAD_REQUEST,"Enter the agreed price for this plan.");
            gross=request.customGrossCents();net=null;vat=null;
        } else {
            if(request.customGrossCents()!=null)throw problem(HttpStatus.BAD_REQUEST,"This plan uses the published price.");
            var price=request.cycle().equals("ANNUAL")?quote.annual():quote.monthly();
            gross=price.grossCents();net=price.netCents();vat=price.vatCents();
        }
        var end=request.cycle().equals("ANNUAL")?request.startDate().plusYears(1):request.startDate().plusMonths(1);
        if(subscriptions.existsByCustomerIdAndCancelledFalseAndStartDateLessThanAndEndDateGreaterThan(request.customerId(),end,request.startDate()))
            throw problem(HttpStatus.CONFLICT,"This customer already has a subscription for that period.");
        var s=new PlatformSubscription();s.setCustomer(customer);s.setPlanId(request.planId());s.setCycle(request.cycle());s.setBuildings(request.buildings());s.setApartments(request.apartments());
        s.setStartDate(request.startDate());s.setEndDate(end);s.setGrossCents(gross);s.setNetCents(net);s.setVatCents(vat);s.setNotes(request.notes());s.setCreatedAt(Instant.now());s.setCreatedBy(actor.getId());s.setRequestKey(request.requestKey().toString());
        return row(subscriptions.saveAndFlush(s));
    }
    @Transactional
    public ReceiptRow receive(Long id,Receipt request,Authentication auth) {
        var actor=admin(auth);
        var s=subscriptions.lockById(id).orElseThrow(()->problem(HttpStatus.NOT_FOUND,"The subscription was not found."));
        var prior=receipts.findByRequestKey(request.requestKey().toString());
        if(prior.isPresent()) {
            var r=prior.get();
            if(!r.getSubscription().getId().equals(id)||r.getAmountCents()!=request.amountCents()||!r.getPaidOn().equals(request.paidOn())||!r.getMethod().equals(request.method())||!r.getReference().equals(request.reference().trim()))
                throw problem(HttpStatus.CONFLICT,"This request was already used with different details.");
            return receiptRow(r);
        }
        if(s.isCancelled())throw problem(HttpStatus.CONFLICT,"This subscription is cancelled.");
        if(request.paidOn().isAfter(today())||request.amountCents()<=0||request.amountCents()>s.getGrossCents()-s.getPaidCents())
            throw problem(HttpStatus.BAD_REQUEST,"The receipt exceeds the outstanding subscription balance or has an invalid date.");
        if(receipts.existsByReference(request.reference().trim()))throw problem(HttpStatus.CONFLICT,"This payment reference has already been recorded.");
        var r=new SubscriptionReceipt();r.setSubscription(s);r.setAmountCents(request.amountCents());r.setPaidOn(request.paidOn());r.setMethod(request.method());r.setReference(request.reference().trim());r.setRequestKey(request.requestKey().toString());r.setRecordedAt(Instant.now());r.setRecordedBy(actor.getId());
        s.setPaidCents(Math.addExact(s.getPaidCents(),request.amountCents()));
        return receiptRow(receipts.saveAndFlush(r));
    }
    @Transactional
    public SubscriptionRow cancel(Long id,Authentication auth) {
        var actor=admin(auth);requireManualPeriod(id);var s=subscriptions.lockById(id).orElseThrow(()->problem(HttpStatus.NOT_FOUND,"The subscription was not found."));
        if(!s.isCancelled()){s.setCancelled(true);s.setCancelledAt(Instant.now());s.setCancelledBy(actor.getId());}return row(s);
    }

    public MemberSubscriptionDtos.Summary mySubscription(Authentication auth) {
        var user=manager(auth);
        var ongoing=subscriptions.findByCustomerIdAndCancelledFalseAndEndDateGreaterThanOrderByStartDateAsc(user.getId(),today());
        var current=ongoing.stream().filter(s->!s.getStartDate().isAfter(today())).findFirst().map(this::memberPeriod).orElse(null);
        var upcoming=ongoing.stream().filter(s->s.getStartDate().isAfter(today())).findFirst().map(this::memberPeriod).orElse(null);
        return new MemberSubscriptionDtos.Summary(today(),"PropertyManager".equals(user.getRole().getName())?"business":"individual",false,current,upcoming,hasAutomaticRenewal(user.getId()));
    }
    public Page<MemberSubscriptionDtos.Period> myPeriods(int page,int size,Authentication auth) {
        var user=manager(auth);
        return subscriptions.findByCustomerIdOrderByStartDateDescIdDesc(user.getId(),PageRequest.of(Math.max(0,page),Math.clamp(size,1,100))).map(this::memberPeriod);
    }
    public Page<MemberSubscriptionDtos.Receipt> myReceipts(int page,int size,Authentication auth) {
        var user=manager(auth);
        return receipts.findBySubscriptionCustomerIdOrderByPaidOnDescIdDesc(user.getId(),PageRequest.of(Math.max(0,page),Math.clamp(size,1,100)))
            .map(r->new MemberSubscriptionDtos.Receipt(r.getId(),r.getSubscription().getId(),r.getSubscription().getPlanId(),r.getAmountCents(),r.getPaidOn(),r.getMethod(),r.getReference()));
    }
    @Transactional
    public MemberSubscriptionDtos.Period order(MemberSubscriptionDtos.Order request, Authentication auth) {
        var user=manager(auth);
        entityManager.find(User.class,user.getId(),LockModeType.PESSIMISTIC_WRITE);
        String prefix="PropertyManager".equals(user.getRole().getName())?"BUSINESS_":"INDIVIDUAL_";
        if(!request.planId().startsWith(prefix))throw problem(HttpStatus.BAD_REQUEST,"Choose a plan for your account type.");
        var plan=pricing.catalog().plans().stream().filter(p->p.id().equals(request.planId())).findFirst()
            .orElseThrow(()->problem(HttpStatus.BAD_REQUEST,"Unknown plan ID"));
        if(plan.quoteOnly())throw problem(HttpStatus.BAD_REQUEST,"Contact Oikio for a custom quote.");
        var prior=subscriptions.findByRequestKey(request.requestKey().toString());
        if(prior.isPresent()) {
            var p=prior.get();
            if(!p.getCustomer().getId().equals(user.getId())||!p.getPlanId().equals(request.planId())||!p.getCycle().equals(request.cycle())||p.getBuildings()!=request.buildings()||p.getApartments()!=request.apartments())
                throw problem(HttpStatus.CONFLICT,"This request was already used with different details.");
            return memberPeriod(p);
        }
        var ongoing=subscriptions.findByCustomerIdAndCancelledFalseAndEndDateGreaterThanOrderByStartDateAsc(user.getId(),today());
        if(ongoing.stream().anyMatch(s->s.getStartDate().isAfter(today())||s.getPaidCents()<s.getGrossCents()))
            throw problem(HttpStatus.CONFLICT,"You already have an unpaid or scheduled subscription. Review it before choosing another plan.");
        LocalDate start=ongoing.stream().map(PlatformSubscription::getEndDate).max(LocalDate::compareTo).orElse(today());
        var created=createPeriod(new Create(user.getId(),request.planId(),request.cycle(),request.buildings(),request.apartments(),start,null,"",request.requestKey()),user);
        return memberPeriod(subscriptions.findById(created.id()).orElseThrow());
    }
    @Transactional
    public MemberSubscriptionDtos.Period cancelMyRequest(Long id, Authentication auth) {
        var user=manager(auth);
        var s=subscriptions.lockById(id).orElseThrow(()->problem(HttpStatus.NOT_FOUND,"The subscription was not found."));
        if(!s.getCustomer().getId().equals(user.getId()))throw problem(HttpStatus.NOT_FOUND,"The subscription was not found.");
        if(s.isCancelled())return memberPeriod(s);
        requireManualPeriod(id);
        if(!cancellable(s))throw problem(HttpStatus.CONFLICT,"Only unpaid subscription requests can be cancelled here. Contact Oikio for other changes.");
        s.setCancelled(true);s.setCancelledAt(Instant.now());s.setCancelledBy(user.getId());
        return memberPeriod(s);
    }
    private boolean hasAutomaticRenewal(Integer customerId) {
        return entityManager.createQuery("select count(a) from BillingAgreement a where a.customer.id=:customer and a.state<>'CANCELLED'",Long.class).setParameter("customer",customerId).getSingleResult()>0;
    }
    private void requireManualPeriod(Long periodId) {
        if(entityManager.createQuery("select count(a) from BillingAgreement a where (a.firstPeriod.id=:period or a.latestPeriod.id=:period) and a.state<>'CANCELLED'",Long.class).setParameter("period",periodId).getSingleResult()>0)
            throw problem(HttpStatus.CONFLICT,"Cancel automatic renewal in payment settings before changing this billing period.");
    }
    private boolean cancellable(PlatformSubscription s) {
        return !s.isCancelled()&&s.getPaidCents()==0&&(s.getGrossCents()>0||s.getStartDate().isAfter(today()));
    }
    private MemberSubscriptionDtos.Period memberPeriod(PlatformSubscription s) {
        return new MemberSubscriptionDtos.Period(s.getId(),s.getPlanId(),s.getCycle(),s.getBuildings(),s.getApartments(),s.getStartDate(),s.getEndDate(),
            s.getGrossCents(),s.getPaidCents(),Math.max(0,s.getGrossCents()-s.getPaidCents()),status(s),s.getCurrency(),cancellable(s));
    }
    private User manager(Authentication auth) {
        if(auth==null||!auth.isAuthenticated()||!(auth.getPrincipal() instanceof User u)||u.getId()==null||u.isDeleted())
            throw problem(HttpStatus.UNAUTHORIZED,"Please sign in again.");
        if(u.getRole()==null||!Set.of("BuildingManager","PropertyManager").contains(u.getRole().getName()))
            throw problem(HttpStatus.FORBIDDEN,"Subscriptions are managed by the building or property manager.");
        return u;
    }

    private long monthly(PlatformSubscription s) {
        return s.getCycle().equals("ANNUAL")?BigDecimal.valueOf(s.getGrossCents()).divide(BigDecimal.valueOf(12),0,RoundingMode.HALF_UP).longValueExact():s.getGrossCents();
    }
    private String status(PlatformSubscription s) {
        if(s.isCancelled())return "CANCELLED";
        if(!s.getEndDate().isAfter(today()))return "EXPIRED";
        if(s.getStartDate().isAfter(today()))return "SCHEDULED";
        return s.getPaidCents()>=s.getGrossCents()?"ACTIVE":"PENDING";
    }
    private SubscriptionRow row(PlatformSubscription s) {
        return new SubscriptionRow(s.getId(),s.getCustomer().getId(),s.getCustomer().fullName(),s.getCustomer().getEmail(),s.getPlanId(),s.getCycle(),s.getBuildings(),s.getApartments(),s.getStartDate(),s.getEndDate(),s.getGrossCents(),s.getPaidCents(),Math.max(0,s.getGrossCents()-s.getPaidCents()),status(s),s.getCurrency(),s.getNotes());
    }
    private ReceiptRow receiptRow(SubscriptionReceipt r) {
        var s=r.getSubscription();return new ReceiptRow(r.getId(),s.getId(),s.getCustomer().fullName(),s.getCustomer().getEmail(),s.getPlanId(),r.getAmountCents(),r.getPaidOn(),r.getMethod(),r.getReference(),r.getRecordedAt());
    }
    private User admin(Authentication auth) {
        if(auth==null||!auth.isAuthenticated()||!(auth.getPrincipal() instanceof User u)||u.getId()==null)
            throw problem(HttpStatus.UNAUTHORIZED,"Please sign in again.");
        if(u.getRole()==null||!"Admin".equals(u.getRole().getName()))throw problem(HttpStatus.FORBIDDEN,"Only administrators can manage subscriptions.");
        return u;
    }
    private ResponseStatusException problem(HttpStatus status,String message) {return new ResponseStatusException(status,message);}
}

