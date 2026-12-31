package io.paramix.jpqllab.dto;

import io.paramix.jpqllab.domain.EmployeeStatus;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Set;

/** Dinamik arama formu: her alan opsiyonel, null olan filtre uygulanmaz. */
public record EmployeeSearchCriteria(
        String nameContains,
        String departmentCode,
        Set<EmployeeStatus> statuses,
        BigDecimal minSalary,
        BigDecimal maxSalary,
        LocalDate hiredAfter,
        String skill,
        Boolean onActiveProject) {

    public static EmployeeSearchCriteria empty() {
        return new EmployeeSearchCriteria(null, null, null, null, null, null, null, null);
    }
}
