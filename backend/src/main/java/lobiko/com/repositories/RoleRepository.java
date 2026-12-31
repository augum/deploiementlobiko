package lobiko.com.repositories;

import jakarta.persistence.LockModeType;
import lobiko.com.entities.Role;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface RoleRepository extends JpaRepository<Role,Long> {
    List<Role> findByLibelleIgnoreCaseOrderById(String libelle);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from Role r where r.id = :id")
    Role lockById(@Param("id") Long id);
}
