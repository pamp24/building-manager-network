package com.buildingmanager.commonExpenseStatement;

import com.buildingmanager.building.Building;
import com.buildingmanager.commonExpenseAllocation.CommonExpenseAllocationMapper;
import com.buildingmanager.commonExpenseItem.CommonExpenseItem;
import com.buildingmanager.commonExpenseItem.CommonExpenseItemDTO;
import com.buildingmanager.commonExpenseItem.ExpenseCategory;

import java.util.stream.Collectors;
import java.util.ArrayList;

public class CommonExpenseStatementMapper {

    public static CommonExpenseStatementDTO toDTO(CommonExpenseStatement entity) {
        return CommonExpenseStatementDTO.builder()
                .id(entity.getId())
                .code(entity.getCode())
                .expenseAccount(entity.getExpenseAccount())
                .issueRequestKey(entity.getIssueRequestKey())
                .type(entity.getType())
                .month(entity.getMonth())
                .startDate(entity.getStartDate())
                .endDate(entity.getEndDate())

                .discountPercent(entity.getDiscountPercent())
                .taxPercent(entity.getTaxPercent())
                .subTotal(entity.getSubTotal())
                .total(entity.getTotal())
                .description(entity.getDescription())
                .sequenceNumber(entity.getSequenceNumber())
                .status(entity.getStatus())
                .isPaid(entity.getIsPaid())
                .hasPayments(entity.isHasPayments())

                .buildingId(entity.getBuilding().getId())
                .items(entity.getItems().stream().map(CommonExpenseStatementMapper::toItemDTO).collect(Collectors.toList()))
                .active(entity.isActive())
                .allocations(entity.getAllocations()
                        .stream()
                        .map(CommonExpenseAllocationMapper::toDTO)
                        .collect(Collectors.toList()))

                .build();
    }

    public static CommonExpenseStatement toEntity(CommonExpenseStatementDTO dto, Integer buildingId) {
        CommonExpenseStatement entity = new CommonExpenseStatement();
        entity.setId(dto.getId());
        entity.setCode(dto.getCode());
        entity.setExpenseAccount(dto.getExpenseAccount());entity.setIssueRequestKey(dto.getIssueRequestKey());
        entity.setType(dto.getType());
        entity.setMonth(dto.getMonth());
        entity.setStartDate(dto.getStartDate());
        entity.setEndDate(dto.getEndDate());
        entity.setDiscountPercent(dto.getDiscountPercent());
        entity.setTaxPercent(dto.getTaxPercent());
        entity.setSubTotal(dto.getSubTotal());
        entity.setTotal(dto.getTotal());
        entity.setDescription(dto.getDescription());
        entity.setSequenceNumber(dto.getSequenceNumber());
        entity.setStatus(dto.getStatus());
        entity.setIsPaid(dto.getIsPaid());

        Building building = new Building();
        building.setId(buildingId);
        entity.setBuilding(building);

        if (dto.getItems() != null) {
            entity.setItems(dto.getItems().stream()
                    .map(i -> toItemEntity(i, entity))
                    .collect(Collectors.toList()));
        }

        return entity;
    }

    private static CommonExpenseItemDTO toItemDTO(CommonExpenseItem item) {
        return CommonExpenseItemDTO.builder()
                .id(item.getId())
                .expenseAccount(item.getExpenseAccount()!=null ? item.getExpenseAccount() : item.getStatement()!=null && item.getStatement().getExpenseAccount()!=null ? item.getStatement().getExpenseAccount() : com.buildingmanager.finance.TreasuryModels.Account.CASH)
                .receiptId(item.getReceipt()==null ? null : item.getReceipt().getId())
                .receiptName(item.getReceipt()==null ? null : item.getReceipt().getOriginalName())
                .category(item.getCategory() != null ? item.getCategory().name() : null) // Enum -> String
                .descriptionItem(item.getDescriptionItem())
                .price(item.getPrice())
                .selectedApartmentIds(item.getSelectedApartmentIds() == null ? new ArrayList<>() : new ArrayList<>(item.getSelectedApartmentIds()))
                .build();
    }

    private static CommonExpenseItem toItemEntity(CommonExpenseItemDTO dto, CommonExpenseStatement statement) {
        return CommonExpenseItem.builder()
                .id(dto.getId())
                .expenseAccount(dto.getExpenseAccount()!=null ? dto.getExpenseAccount() : statement.getExpenseAccount()!=null ? statement.getExpenseAccount() : com.buildingmanager.finance.TreasuryModels.Account.CASH)
                .category(dto.getCategory() != null ? ExpenseCategory.valueOf(dto.getCategory()) : null) // String -> Enum
                .descriptionItem(dto.getDescriptionItem())
                .price(dto.getPrice())
                .selectedApartmentIds(dto.getSelectedApartmentIds() == null ? new ArrayList<>() : new ArrayList<>(dto.getSelectedApartmentIds()))
                .receipt(receipt(dto.getReceiptId()))
                .statement(statement)
                .build();
    }
    static com.buildingmanager.expenseReceipt.ExpenseReceipt receipt(java.util.UUID id){
        if(id==null)return null;var receipt=new com.buildingmanager.expenseReceipt.ExpenseReceipt();receipt.setId(id);return receipt;
    }

}
