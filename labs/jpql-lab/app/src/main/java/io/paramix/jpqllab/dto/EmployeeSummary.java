package io.paramix.jpqllab.dto;

import java.math.BigDecimal;

/** Constructor expression hedefi: select new io.paramix.jpqllab.dto.EmployeeSummary(...) */
public record EmployeeSummary(String fullName, String department, BigDecimal salary) {
}
