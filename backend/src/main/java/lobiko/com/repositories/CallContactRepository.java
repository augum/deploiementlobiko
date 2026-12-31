package lobiko.com.repositories;

import lobiko.com.entities.CallContact;
import lobiko.com.enums.CallContactType;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface CallContactRepository extends JpaRepository<CallContact, Long> {
    Optional<CallContact> findByContactTypeAndContactId(CallContactType contactType, Long contactId);

    long deleteByContactTypeAndContactId(CallContactType contactType, Long contactId);
}
