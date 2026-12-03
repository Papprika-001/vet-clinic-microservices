package ru.vetclinic.catalog.model;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "service_items")
public class ServiceItem {
    @Id
    private String id;
    private String name;
    private String category;
    private int durationMinutes;
    private double price;
    private String currency;
    private boolean prepaymentRequired;
    private String branchId;

    public ServiceItem() {}

    public ServiceItem(String id, String name, String category, int durationMinutes,
                       double price, String currency, boolean prepaymentRequired, String branchId) {
        this.id = id;
        this.name = name;
        this.category = category;
        this.durationMinutes = durationMinutes;
        this.price = price;
        this.currency = currency;
        this.prepaymentRequired = prepaymentRequired;
        this.branchId = branchId;
    }

    public String getId() { return id; }
    public String getName() { return name; }
    public String getCategory() { return category; }
    public int getDurationMinutes() { return durationMinutes; }
    public double getPrice() { return price; }
    public String getCurrency() { return currency; }
    public boolean isPrepaymentRequired() { return prepaymentRequired; }
    public String getBranchId() { return branchId; }
}
