package io.paramix.jpqllab.repository;

import io.paramix.jpqllab.domain.Project;
import io.paramix.jpqllab.domain.ProjectStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface ProjectRepository extends JpaRepository<Project, Long> {

    Optional<Project> findByCode(String code);

    // Düz bulk update @Version'ı ARTIRMAZ: açık bir optimistic lock'u sessizce ezebilir.
    @Modifying(clearAutomatically = true)
    @Query("update Project p set p.status = :status where p.code = :code")
    int changeStatus(@Param("code") String code, @Param("status") ProjectStatus status);

    // HQL'e özel 'versioned': version kolonunu da artırır.
    @Modifying(clearAutomatically = true)
    @Query("update versioned Project p set p.status = :status where p.code = :code")
    int changeStatusVersioned(@Param("code") String code, @Param("status") ProjectStatus status);
}
