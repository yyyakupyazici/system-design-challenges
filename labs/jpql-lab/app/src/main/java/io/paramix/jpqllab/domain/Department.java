package io.paramix.jpqllab.domain;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "departments")
public class Department {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "dept_code", nullable = false, unique = true, length = 10)
    private String code;

    @Column(name = "dept_name", nullable = false)
    private String name;

    @Column(name = "budget", precision = 12, scale = 2)
    private BigDecimal budget;

    @Embedded
    private Address location;

    // İlişkinin sahibi Employee.department (FK employees tablosunda). Burası sadece "ters" taraf.
    @OneToMany(mappedBy = "department")
    @OrderBy("lastName")
    private List<Employee> employees = new ArrayList<>();

    @OneToMany(mappedBy = "department")
    private List<Project> projects = new ArrayList<>();

    protected Department() {
    }

    public Department(String code, String name, BigDecimal budget, Address location) {
        this.code = code;
        this.name = name;
        this.budget = budget;
        this.location = location;
    }

    public Long getId() { return id; }
    public String getCode() { return code; }
    public String getName() { return name; }
    public BigDecimal getBudget() { return budget; }
    public Address getLocation() { return location; }
    public List<Employee> getEmployees() { return employees; }
    public List<Project> getProjects() { return projects; }

    public void setBudget(BigDecimal budget) { this.budget = budget; }

    @Override
    public String toString() {
        return "Department[" + code + "]";
    }
}
