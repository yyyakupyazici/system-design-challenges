package io.paramix.jpqllab.domain;

import jakarta.persistence.Column;
import jakarta.persistence.DiscriminatorValue;
import jakarta.persistence.Entity;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * SINGLE_TABLE kalıtım: Contractor da employees tablosunda yaşar, emp_type = 'CONTRACTOR'.
 * "select e from Employee e" contractor'ları da getirir (polimorfik sorgu).
 * "select c from Contractor c" sadece onları getirir. TYPE() ve TREAT() ile ayırt edilir.
 */
@Entity
@DiscriminatorValue("CONTRACTOR")
public class Contractor extends Employee {

    @Column(name = "hourly_rate", precision = 10, scale = 2)
    private BigDecimal hourlyRate;

    @Column(name = "agency")
    private String agency;

    protected Contractor() {
    }

    public Contractor(String firstName, String lastName, String email, LocalDate hireDate,
                      Address address, BigDecimal hourlyRate, String agency) {
        super(firstName, lastName, email, null, hireDate, EmployeeStatus.ACTIVE, address);
        this.hourlyRate = hourlyRate;
        this.agency = agency;
    }

    public BigDecimal getHourlyRate() { return hourlyRate; }
    public String getAgency() { return agency; }
}
