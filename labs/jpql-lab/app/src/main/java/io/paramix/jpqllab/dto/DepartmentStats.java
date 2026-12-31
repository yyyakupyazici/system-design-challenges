package io.paramix.jpqllab.dto;

import java.math.BigDecimal;

public record DepartmentStats(String department, long headcount, BigDecimal totalSalary,
                              Double avgSalary, BigDecimal maxSalary) {
}
