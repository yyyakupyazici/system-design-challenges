package io.paramix.jpqllab.domain;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "projects")
public class Project {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "code", nullable = false, unique = true, length = 20)
    private String code;

    @Column(name = "name", nullable = false)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private ProjectStatus status;

    @Column(name = "budget", precision = 12, scale = 2)
    private BigDecimal budget;

    @Column(name = "start_date")
    private LocalDate startDate;

    @Column(name = "end_date")
    private LocalDate endDate;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "department_id")
    private Department department;

    @OneToMany(mappedBy = "project")
    private List<Assignment> assignments = new ArrayList<>();

    // Optimistic locking. Bulk UPDATE bunu kendiliğinden artırmaz: 'update versioned' gerekir.
    @Version
    private long version;

    protected Project() {
    }

    public Project(String code, String name, ProjectStatus status, BigDecimal budget,
                   LocalDate startDate, LocalDate endDate, Department department) {
        this.code = code;
        this.name = name;
        this.status = status;
        this.budget = budget;
        this.startDate = startDate;
        this.endDate = endDate;
        this.department = department;
    }

    public Long getId() { return id; }
    public String getCode() { return code; }
    public String getName() { return name; }
    public ProjectStatus getStatus() { return status; }
    public BigDecimal getBudget() { return budget; }
    public LocalDate getStartDate() { return startDate; }
    public LocalDate getEndDate() { return endDate; }
    public Department getDepartment() { return department; }
    public List<Assignment> getAssignments() { return assignments; }
    public long getVersion() { return version; }

    public void setStatus(ProjectStatus status) { this.status = status; }

    @Override
    public String toString() {
        return "Project[" + code + "]";
    }
}
