package io.paramix.jpqllab.dto;

/**
 * Spring Data "closed" interface projection: getter adları entity alanlarıyla eşleşir,
 * Spring Data sadece bu kolonları seçen bir sorgu üretir.
 */
public interface EmployeeNameView {
    String getFirstName();

    String getLastName();
}
