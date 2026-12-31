package io.paramix.jpqllab.dto;

import java.math.BigDecimal;

public record SalaryRank(String fullName, String department, BigDecimal salary,
                         long rankInDepartment, BigDecimal departmentAvg) {
}
