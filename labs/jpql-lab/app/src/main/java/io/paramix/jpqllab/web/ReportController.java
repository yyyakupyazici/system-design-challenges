package io.paramix.jpqllab.web;

import io.paramix.jpqllab.domain.Employee;
import io.paramix.jpqllab.domain.EmployeeStatus;
import io.paramix.jpqllab.dto.DepartmentStats;
import io.paramix.jpqllab.dto.EmployeeSearchCriteria;
import io.paramix.jpqllab.dto.SalaryRank;
import io.paramix.jpqllab.query.EmployeeSearchService;
import io.paramix.jpqllab.query.ReportQueries;
import jakarta.persistence.Tuple;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@RestController
@RequestMapping("/api")
public class ReportController {

    private final ReportQueries reports;
    private final EmployeeSearchService search;

    public ReportController(ReportQueries reports, EmployeeSearchService search) {
        this.reports = reports;
        this.search = search;
    }

    @GetMapping("/reports/departments")
    public List<DepartmentStats> departments(@RequestParam(defaultValue = "0") long minHeadcount) {
        return reports.departmentStats(minHeadcount);
    }

    @GetMapping("/reports/salary-ranks")
    public List<SalaryRank> salaryRanks() {
        return reports.salaryRanks();
    }

    @GetMapping("/reports/top-earners")
    public List<Map<String, Object>> topEarners(@RequestParam(defaultValue = "2") int n) {
        return reports.topEarnersPerDepartment(n).stream().map(ReportController::toMap).toList();
    }

    @GetMapping("/reports/org-chart")
    public List<Map<String, Object>> orgChart(@RequestParam String managerEmail) {
        return reports.orgChartUnder(managerEmail).stream().map(ReportController::toMap).toList();
    }

    /** Örn: /api/employees/search?dept=IT&minSalary=80000&skill=java&sort=salary,desc */
    @GetMapping("/employees/search")
    public Page<Map<String, Object>> search(@RequestParam(required = false) String name,
                                            @RequestParam(required = false) String dept,
                                            @RequestParam(required = false) Set<EmployeeStatus> status,
                                            @RequestParam(required = false) BigDecimal minSalary,
                                            @RequestParam(required = false) BigDecimal maxSalary,
                                            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hiredAfter,
                                            @RequestParam(required = false) String skill,
                                            @RequestParam(required = false) Boolean onActiveProject,
                                            @PageableDefault(size = 10) Pageable pageable) {
        Page<Employee> page = search.search(new EmployeeSearchCriteria(
                name, dept, status, minSalary, maxSalary, hiredAfter, skill, onActiveProject), pageable);
        return page.map(e -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("name", e.getFullName());
            m.put("email", e.getEmail());
            m.put("salary", e.getSalary());
            m.put("status", e.getStatus());
            return m;
        });
    }

    private static Map<String, Object> toMap(Tuple t) {
        Map<String, Object> m = new LinkedHashMap<>();
        t.getElements().forEach(el -> m.put(el.getAlias(), t.get(el)));
        return m;
    }
}
