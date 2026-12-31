package lobiko.com.repositories;

import lobiko.com.entities.CallDevice;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface CallDeviceRepository extends JpaRepository<CallDevice, Long> {
    List<CallDevice> findByUtilisateurId(Long utilisateurId);

    Optional<CallDevice> findByToken(String token);

    long deleteByToken(String token);

    long deleteByTokenAndUtilisateurId(String token, Long utilisateurId);
}
