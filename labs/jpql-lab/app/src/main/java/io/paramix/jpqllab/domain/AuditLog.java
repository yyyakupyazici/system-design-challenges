package io.paramix.jpqllab.domain;

import jakarta.persistence.*;

import java.time.LocalDateTime;

/**
 * Hiçbir entity ile mapping'i YOK. Employee ile sadece e-posta üzerinden eşleşir.
 * İlişkisiz entity join'i (entity join / ad hoc join) göstermek için.
 */
@Entity
@Table(name = "audit_logs")
public class AuditLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "actor_email", nullable = false)
    private String actorEmail;

    @Column(name = "action", nullable = false, length = 30)
    private String action;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    protected AuditLog() {
    }

    public AuditLog(String actorEmail, String action, LocalDateTime createdAt) {
        this.actorEmail = actorEmail;
        this.action = action;
        this.createdAt = createdAt;
    }

    public Long getId() { return id; }
    public String getActorEmail() { return actorEmail; }
    public String getAction() { return action; }
    public LocalDateTime getCreatedAt() { return createdAt; }
}
