package com.example.viewdemo.repository;

import com.example.viewdemo.entity.UrunSatisOzet;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface UrunSatisOzetRepository extends JpaRepository<UrunSatisOzet, String> {

    List<UrunSatisOzet> findAllByOrderByToplamCiroDesc();
}
