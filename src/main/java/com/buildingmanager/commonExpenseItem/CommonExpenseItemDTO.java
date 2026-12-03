package com.buildingmanager.commonExpenseItem;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CommonExpenseItemDTO {

    private Integer id;
    private com.buildingmanager.finance.TreasuryModels.Account expenseAccount;
    private java.util.UUID receiptId;
    private String receiptName;
    private String category;
    private String descriptionItem;
    private BigDecimal price;
    private List<Integer> selectedApartmentIds;


    public CommonExpenseItemDTO(Integer id,String category,String descriptionItem,BigDecimal price,List<Integer> selectedApartmentIds){
        this.id=id;this.category=category;this.descriptionItem=descriptionItem;this.price=price;this.selectedApartmentIds=selectedApartmentIds;
    }

}
