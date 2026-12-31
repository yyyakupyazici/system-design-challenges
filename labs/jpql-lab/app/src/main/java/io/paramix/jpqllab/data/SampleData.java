package io.paramix.jpqllab.data;

import io.paramix.jpqllab.domain.*;
import jakarta.persistence.EntityManager;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

import static io.paramix.jpqllab.domain.AssignmentRole.*;
import static io.paramix.jpqllab.domain.EmployeeStatus.*;

/**
 * Lab'ın tek veri seti. Testler buradaki sayılara dayanıyor; değiştirirsen testler de değişir.
 * Bilerek konmuş kenar durumlar:
 *  - HUKUK departmanının hiç çalışanı ve projesi yok       → INNER vs LEFT JOIN
 *  - Kerem Çelik'in departmanı yok                         → nullable ilişki, implicit join tuzağı
 *  - Contractor'ların maaşı null                           → AVG/SUM/COALESCE
 *  - Selin Koç'un hiç skill'i yok                           → IS EMPTY / SIZE
 *  - ghost@corp.io bir audit kaydı var ama çalışan değil   → entity join
 *  - Ece, Selin, Kerem hiçbir projede değil                → NOT EXISTS
 */
public final class SampleData {

    private SampleData() {
    }

    public static void load(EntityManager em) {
        Department it = dept(em, "IT", "Bilgi Teknolojileri", 500_000, "İstanbul", "Maslak");
        Department fin = dept(em, "FIN", "Finans", 300_000, "Ankara", "Çankaya");
        Department mkt = dept(em, "MKT", "Pazarlama", 200_000, "İzmir", "Alsancak");
        dept(em, "LEG", "Hukuk", 100_000, "İstanbul", "Levent");

        Employee ayse = emp(em, "Ayşe", "Yılmaz", 120_000, "2018-03-01", ACTIVE, it, null, "İstanbul", "java", "kubernetes", "sql");
        Employee mehmet = emp(em, "Mehmet", "Kaya", 95_000, "2020-06-15", ACTIVE, it, ayse, "İstanbul", "java", "spring");
        Employee zeynep = emp(em, "Zeynep", "Demir", 88_000, "2021-01-10", ACTIVE, it, ayse, "Kocaeli", "java", "react");
        Employee can = emp(em, "Can", "Öztürk", 70_000, "2023-09-01", ON_LEAVE, it, mehmet, "İstanbul", "python");

        Employee elif = emp(em, "Elif", "Şahin", 110_000, "2017-11-20", ACTIVE, fin, null, "Ankara", "excel", "sql");
        Employee burak = emp(em, "Burak", "Arslan", 75_000, "2022-02-01", ACTIVE, fin, elif, "Ankara", "sql");
        emp(em, "Selin", "Koç", 72_000, "2022-08-15", TERMINATED, fin, elif, "Ankara");

        Employee deniz = emp(em, "Deniz", "Aydın", 90_000, "2019-05-05", ACTIVE, mkt, null, "İzmir", "seo", "content");
        emp(em, "Ece", "Polat", 60_000, "2024-01-15", ACTIVE, mkt, deniz, "İzmir", "content");

        emp(em, "Kerem", "Çelik", 65_000, "2024-06-01", ACTIVE, null, null, "Bursa", "go");

        Contractor murat = contractor(em, "Murat", "Yıldız", "2025-02-01", it, 900, "TechStaff", "java", "kubernetes");
        Contractor gizem = contractor(em, "Gizem", "Acar", "2025-04-01", mkt, 750, "CodeForce", "seo");

        Project pay = project(em, "PAY", "Ödeme Altyapısı", ProjectStatus.ACTIVE, 250_000, "2025-01-01", null, it);
        Project k8s = project(em, "K8S", "Kubernetes Göçü", ProjectStatus.ACTIVE, 150_000, "2025-06-01", null, it);
        Project crm = project(em, "CRM", "CRM Yenileme", ProjectStatus.COMPLETED, 80_000, "2024-01-01", "2024-12-31", it);
        Project risk = project(em, "RISK", "Risk Raporlama", ProjectStatus.ACTIVE, 120_000, "2025-03-01", null, fin);
        Project audit = project(em, "AUDIT", "Denetim 2026", ProjectStatus.PLANNED, 40_000, "2026-01-01", null, fin);
        Project brand = project(em, "BRAND", "Marka Kampanyası", ProjectStatus.ON_HOLD, 60_000, "2025-09-01", null, mkt);

        assign(em, ayse, pay, LEAD, 120);
        assign(em, ayse, k8s, LEAD, 80);
        assign(em, mehmet, pay, DEV, 160);
        assign(em, mehmet, crm, DEV, 100);
        assign(em, zeynep, pay, DEV, 140);
        assign(em, zeynep, k8s, DEV, 60);
        assign(em, can, crm, DEV, 40);
        assign(em, murat, k8s, DEV, 200);
        assign(em, elif, risk, LEAD, 90);
        assign(em, burak, risk, ANALYST, 150);
        assign(em, burak, audit, ANALYST, 30);
        assign(em, deniz, brand, LEAD, 70);
        assign(em, gizem, brand, DEV, 110);

        log(em, ayse.getEmail(), "LOGIN", "2026-12-01T09:00:00");
        log(em, ayse.getEmail(), "LOGIN", "2026-12-02T09:05:00");
        log(em, ayse.getEmail(), "EXPORT", "2026-12-02T10:00:00");
        log(em, mehmet.getEmail(), "LOGIN", "2026-12-01T08:55:00");
        log(em, "ghost@corp.io", "LOGIN", "2026-12-03T03:12:00");
    }

    private static Department dept(EntityManager em, String code, String name, long budget, String city, String district) {
        Department d = new Department(code, name, BigDecimal.valueOf(budget), new Address(city, district));
        em.persist(d);
        return d;
    }

    private static Employee emp(EntityManager em, String first, String last, long salary, String hired,
                                EmployeeStatus status, Department dept, Employee manager, String city, String... skills) {
        Employee e = new Employee(first, last, email(first, last), BigDecimal.valueOf(salary),
                LocalDate.parse(hired), status, new Address(city, null));
        e.setDepartment(dept);
        e.setManager(manager);
        e.getSkills().addAll(java.util.List.of(skills));
        em.persist(e);
        return e;
    }

    private static Contractor contractor(EntityManager em, String first, String last, String hired, Department dept,
                                         long rate, String agency, String... skills) {
        Contractor c = new Contractor(first, last, email(first, last), LocalDate.parse(hired),
                new Address("İstanbul", null), BigDecimal.valueOf(rate), agency);
        c.setDepartment(dept);
        c.getSkills().addAll(java.util.List.of(skills));
        em.persist(c);
        return c;
    }

    private static Project project(EntityManager em, String code, String name, ProjectStatus status, long budget,
                                   String start, String end, Department dept) {
        Project p = new Project(code, name, status, BigDecimal.valueOf(budget), LocalDate.parse(start),
                end == null ? null : LocalDate.parse(end), dept);
        em.persist(p);
        return p;
    }

    private static void assign(EntityManager em, Employee e, Project p, AssignmentRole role, int hours) {
        em.persist(new Assignment(e, p, role, hours));
    }

    private static void log(EntityManager em, String email, String action, String at) {
        em.persist(new AuditLog(email, action, LocalDateTime.parse(at)));
    }

    /** "Ayşe Yılmaz" → "ayse.yilmaz@corp.io" */
    static String email(String first, String last) {
        return (ascii(first) + "." + ascii(last) + "@corp.io");
    }

    private static String ascii(String s) {
        return s.toLowerCase(java.util.Locale.ROOT)
                .replace('ş', 's').replace('ı', 'i').replace('ğ', 'g')
                .replace('ü', 'u').replace('ö', 'o').replace('ç', 'c');
    }
}
