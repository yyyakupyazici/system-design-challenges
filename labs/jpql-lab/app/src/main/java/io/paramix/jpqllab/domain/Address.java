package io.paramix.jpqllab.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

/**
 * Embeddable: kendi tablosu yok, sahibinin tablosuna kolon olarak gömülür.
 * JPQL'de yol ifadesiyle gezilir: {@code e.address.city}.
 */
@Embeddable
public class Address {

    @Column(name = "city")
    private String city;

    @Column(name = "district")
    private String district;

    protected Address() {
    }

    public Address(String city, String district) {
        this.city = city;
        this.district = district;
    }

    public String getCity() { return city; }
    public String getDistrict() { return district; }
}
