package io.paramix.jpqllab.domain;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Lab'ın merkezindeki entity. Bilerek pek çok JPA özelliği taşıyor:
 * ManyToOne (department), self-join (manager), OneToMany (assignments),
 * ElementCollection (skills), Embedded (address), enum, kalıtım (Contractor).
 */
@Entity
@Table(name = "employees")
@Inheritance(strategy = InheritanceType.SINGLE_TABLE)
@DiscriminatorColumn(name = "emp_type")
@DiscriminatorValue("EMPLOYEE")
@NamedQuery(
        name = "Employee.findHighEarners",
        query = """
                select e from Employee e
                where e.salary >= :minSalary
                order by e.salary desc
                """)
public class Employee {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "first_name", nullable = false)
    private String firstName;

    @Column(name = "last_name", nullable = false)
    private String lastName;

    @Column(name = "email", nullable = false, unique = true)
    private String email;

    // Contractor'larda null: AVG/SUM/COALESCE davranışını göstermek için bilerek.
    @Column(name = "salary", precision = 12, scale = 2)
    private BigDecimal salary;

    @Column(name = "hire_date", nullable = false)
    private LocalDate hireDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private EmployeeStatus status;

    @Embedded
    private Address address;

    // LAZY: varsayılan EAGER'dır ve N+1'in en sinsi kaynağıdır.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "department_id")
    private Department department;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "manager_id")
    private Employee manager;

    @OneToMany(mappedBy = "manager")
    private List<Employee> reports = new ArrayList<>();

    @OneToMany(mappedBy = "employee")
    private List<Assignment> assignments = new ArrayList<>();

    @ElementCollection
    @CollectionTable(name = "employee_skills", joinColumns = @JoinColumn(name = "employee_id"))
    @Column(name = "skill")
    private Set<String> skills = new LinkedHashSet<>();

    protected Employee() {
    }

    public Employee(String firstName, String lastName, String email, BigDecimal salary,
                    LocalDate hireDate, EmployeeStatus status, Address address) {
        this.firstName = firstName;
        this.lastName = lastName;
        this.email = email;
        this.salary = salary;
        this.hireDate = hireDate;
        this.status = status;
        this.address = address;
    }

    public Long getId() { return id; }
    public String getFirstName() { return firstName; }
    public String getLastName() { return lastName; }
    public String getFullName() { return firstName + " " + lastName; }
    public String getEmail() { return email; }
    public BigDecimal getSalary() { return salary; }
    public LocalDate getHireDate() { return hireDate; }
    public EmployeeStatus getStatus() { return status; }
    public Address getAddress() { return address; }
    public Department getDepartment() { return department; }
    public Employee getManager() { return manager; }
    public List<Employee> getReports() { return reports; }
    public List<Assignment> getAssignments() { return assignments; }
    public Set<String> getSkills() { return skills; }

    public void setSalary(BigDecimal salary) { this.salary = salary; }
    public void setStatus(EmployeeStatus status) { this.status = status; }
    public void setDepartment(Department department) { this.department = department; }
    public void setManager(Employee manager) { this.manager = manager; }

    @Override
    public String toString() {
        return getClass().getSimpleName() + "[" + getFullName() + "]";
    }
}
