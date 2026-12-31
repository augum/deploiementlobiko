package lobiko.com.repositories;

import jakarta.persistence.LockModeType;
import lobiko.com.entities.Call;
import lobiko.com.enums.CallStatus;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface CallRepository extends JpaRepository<Call, Long>, JpaSpecificationExecutor<Call> {
    Optional<Call> findByCallReference(String callReference);

    /** Verrouille la ligne : toute transition d'état passe par ici, même entre plusieurs instances. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Call c where c.callReference = :reference")
    Optional<Call> lockByReference(@Param("reference") String reference);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Call c where c.livekitRoomName = :room")
    Optional<Call> lockByRoom(@Param("room") String room);

    @Query("select c from Call c where (c.callerId = :userId or c.receiverId = :userId) "
            + "and c.callStatus in :statuses order by c.initiatedAt desc")
    List<Call> findForUser(@Param("userId") Long userId, @Param("statuses") Collection<CallStatus> statuses);

    @Query("select count(c) > 0 from Call c where (c.callerId = :userId or c.receiverId = :userId) "
            + "and c.callStatus in :statuses")
    boolean existsForUser(@Param("userId") Long userId, @Param("statuses") Collection<CallStatus> statuses);

    long countByCallerIdAndInitiatedAtAfter(Long callerId, Instant after);

    @Query("select c.callReference from Call c where c.callStatus = :status and c.initiatedAt < :limit")
    List<String> initiatedBefore(@Param("status") CallStatus status, @Param("limit") Instant limit);

    @Query("select c.callReference from Call c where c.callStatus = :status and c.ringingAt < :limit")
    List<String> ringingBefore(@Param("status") CallStatus status, @Param("limit") Instant limit);

    @Query("select c.callReference from Call c where c.callStatus = :status and c.acceptedAt < :limit")
    List<String> acceptedBefore(@Param("status") CallStatus status, @Param("limit") Instant limit);

    @Query("select c.callReference from Call c where c.callStatus in :statuses and c.acceptedAt < :limit "
            + "and (c.callerLeftAt < :limit or c.receiverLeftAt < :limit)")
    List<String> abandonedBefore(@Param("statuses") Collection<CallStatus> statuses, @Param("limit") Instant limit);

    List<Call> findByCallStatus(CallStatus status);

    @Query("select c from Call c where c.roomClosed = false and c.callStatus not in :active")
    List<Call> findRoomsToClose(@Param("active") Collection<CallStatus> active, Pageable limit);

    @Modifying
    @Query("update Call c set c.roomClosed = true where c.id = :id")
    void markRoomClosed(@Param("id") Long id);
}
