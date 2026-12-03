package com.buildingmanager.payment;

import com.buildingmanager.apartment.*;
import com.buildingmanager.commonExpenseAllocation.*;
import com.buildingmanager.commonExpenseItem.ExpenseCategory;
import com.buildingmanager.commonExpenseStatement.*;
import com.buildingmanager.user.User;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

@Service @RequiredArgsConstructor @Transactional(readOnly=true)
public class PaymentPreviewService {
    private final CommonExpenseStatementRepository statements;
    private final CommonExpenseAllocationRepository allocations;
    private final ApartmentRepository apartments;
    public record Line(Integer id,String category,String description,BigDecimal amount,BigDecimal paid,BigDecimal remaining) {}
    public record Preview(Integer statementId,Integer apartmentId,String code,String month,String buildingName,String apartment,
        LocalDate issueDate,LocalDate dueDate,BigDecimal totalAmount,BigDecimal paidAmount,BigDecimal remainingAmount,
        boolean payable,boolean onlineAvailable,String managerName,String managerPhone,String managerEmail,List<Line> charges) {}
    public Preview get(Integer statementId,Integer apartmentId,Authentication authentication){
        if(authentication==null || !authentication.isAuthenticated() || !(authentication.getPrincipal() instanceof User user) || user.getId()==null)
            throw problem(HttpStatus.UNAUTHORIZED,"Please sign in again.");
        var statement=statements.findById(statementId).orElseThrow(()->problem(HttpStatus.NOT_FOUND,"The statement was not found."));
        if(!statement.isActive() || statement.getStatus()==StatementStatus.DRAFT)throw problem(HttpStatus.NOT_FOUND,"The statement was not found.");
        Apartment apartment;
        if(apartmentId!=null){apartment=apartments.findById(apartmentId).orElseThrow(()->problem(HttpStatus.NOT_FOUND,"The apartment was not found."));}
        else{
            var candidates=apartments.findByOwnerOrResident(user,user).stream().filter(a->a.getBuilding()!=null && Objects.equals(a.getBuilding().getId(),statement.getBuilding().getId())).toList();
            if(candidates.size()!=1)throw problem(HttpStatus.CONFLICT,"Please select an apartment before paying.");
            apartment=candidates.getFirst();
        }
        boolean owner=same(apartment.getOwner(),user),resident=same(apartment.getResident(),user),hasResident=apartment.getResident()!=null;
        if((!owner&&!resident) || !Objects.equals(apartment.getBuilding().getId(),statement.getBuilding().getId()))
            throw problem(HttpStatus.FORBIDDEN,"You do not have access to this payment.");
        var lines=allocations.findByStatementAndApartment(statement,apartment).stream().filter(a->{
            var category=a.getItem()==null ? ExpenseCategory.COMMON : a.getItem().getCategory();
            return hasResident ? resident&&category!=ExpenseCategory.OWNERS || owner&&category==ExpenseCategory.OWNERS : owner;
        }).map(a->{
            var amount=zero(a.getAmount()).max(BigDecimal.ZERO);
            var paid=a.getPaidAmount()!=null ? a.getPaidAmount().max(BigDecimal.ZERO) : Boolean.TRUE.equals(a.getIsPaid()) ? amount : BigDecimal.ZERO;
            return new Line(a.getId(),a.getItem()==null || a.getItem().getCategory()==null?"COMMON":a.getItem().getCategory().name(),
                a.getItem()==null?statement.getCode():a.getItem().getDescriptionItem(),amount,paid,amount.subtract(paid).max(BigDecimal.ZERO));
        }).toList();
        BigDecimal total=lines.stream().map(Line::amount).reduce(new BigDecimal("0.00"),BigDecimal::add);
        BigDecimal paid=lines.stream().map(Line::paid).reduce(new BigDecimal("0.00"),BigDecimal::add);
        BigDecimal remaining=lines.stream().map(Line::remaining).reduce(new BigDecimal("0.00"),BigDecimal::add);
        var building=statement.getBuilding();var manager=building.getManager()!=null?building.getManager():building.getPropertyManager();
        boolean payable=remaining.signum()>0 && statement.isActive() && statement.getStatus()!=StatementStatus.DRAFT && statement.getStatus()!=StatementStatus.CLOSED;
        return new Preview(statementId,apartment.getId(),statement.getCode(),statement.getMonth(),building.getName(),apartment.fullApartmentName(),
            statement.getStartDate()==null?null:statement.getStartDate().toLocalDate(),statement.getEndDate()==null?null:statement.getEndDate().toLocalDate(),
            total,paid,remaining,payable,false,manager==null?null:name(manager),manager==null?null:manager.getPhoneNumber(),manager==null?null:manager.getEmail(),lines);
    }
    private String name(User user){return ((user.getFirstName()==null?"":user.getFirstName())+" "+(user.getLastName()==null?"":user.getLastName())).trim();}
    private boolean same(User a,User b){return a!=null && Objects.equals(a.getId(),b.getId());}
    private BigDecimal zero(BigDecimal amount){return amount==null?new BigDecimal("0.00"):amount;}
    private ResponseStatusException problem(HttpStatus status,String message){return new ResponseStatusException(status,message);}
}
