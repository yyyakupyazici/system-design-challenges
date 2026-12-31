package io.paramix.jpqllab.domain;

import jakarta.persistence.*;

/**
 * Ek kolonu olan many-to-many. @ManyToMany yerine ara entity kullanmanın sebebi:
 * rol ve saat bilgisini taşıyabilmek ve sorgularda iki tarafa da join edebilmek.
 */
@Entity
@Table(name = "assignments",
        uniqueConstraints = @UniqueConstraint(columnNames = {"employee_id", "project_id"}))
public class Assignment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "employee_id")
    private Employee employee;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "project_id")
    private Project project;

    @Enumerated(EnumType.STRING)
    @Column(name = "role", nullable = false, length = 20)
    private AssignmentRole role;

    @Column(name = "hours", nullable = false)
    private int hours;

    protected Assignment() {
    }

    public Assignment(Employee employee, Project project, AssignmentRole role, int hours) {
        this.employee = employee;
        this.project = project;
        this.role = role;
        this.hours = hours;
        employee.getAssignments().add(this);
        project.getAssignments().add(this);
    }

    public Long getId() { return id; }
    public Employee getEmployee() { return employee; }
    public Project getProject() { return project; }
    public AssignmentRole getRole() { return role; }
    public int getHours() { return hours; }

    @Override
    public String toString() {
        return "Assignment[" + role + ", " + hours + "h]";
    }
}
