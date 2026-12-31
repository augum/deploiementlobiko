package lobiko.com.repositories;

import jakarta.persistence.LockModeType;
import lobiko.com.entities.Utilisateur;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.List;

public interface UtilisateurRepository extends JpaRepository<Utilisateur, Long> {
    List<Utilisateur> findByLoginIgnoreCase(String login);

    /** Verrouille les utilisateurs dans l'ordre des id (évite les interblocages). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from Utilisateur u where u.id in :ids order by u.id")
    List<Utilisateur> lockByIds(@Param("ids") Collection<Long> ids);

    /** @return 0 si le mot de passe n'est plus celui attendu */
    @Modifying
    @Transactional
    @Query("update Utilisateur u set u.password = :next where u.id = :id and u.password = :expected")
    int replacePassword(@Param("id") Long id, @Param("expected") String expected, @Param("next") String next);
}
