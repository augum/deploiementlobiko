package lobiko.com.services;

import lobiko.com.config.CallProperties;
import lobiko.com.config.ConditionalOnCalls;
import lobiko.com.config.LiveKitProperties;
import lobiko.com.dtos.*;
import lobiko.com.entities.Call;
import lobiko.com.entities.CallDevice;
import lobiko.com.entities.Role;
import lobiko.com.entities.Utilisateur;
import lobiko.com.enums.*;
import lobiko.com.exceptions.CallErrorCode;
import lobiko.com.exceptions.CallException;
import lobiko.com.repositories.CallDeviceRepository;
import lobiko.com.repositories.CallRepository;
import lobiko.com.repositories.RoleRepository;
import lobiko.com.repositories.UtilisateurRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Les échanges réseau (LiveKit, notifications) ont toujours lieu hors transaction :
 * aucun verrou de base n'est conservé pendant un appel distant.
 */
@Service
@ConditionalOnCalls
@RequiredArgsConstructor
public class CallServiceImpl implements CallService {
    private static final int MAX_DEVICES = 10;

    private final CallRepository calls;
    private final UtilisateurRepository users;
    private final RoleRepository roles;
    private final CallDeviceRepository devices;
    private final CallContactService contacts;
    private final LiveKitService liveKit;
    private final CallNotificationService notifications;
    private final CallLifecycleService lifecycle;
    private final CallProperties properties;
    private final LiveKitProperties liveKitProperties;
    private final Clock clock;

    @Override
    public CallTokenResponseDto initiate(Long userId, CallRequestDto requestDto) {
        // Fiche de l'annuaire : seul le serveur connaît le compte qui y répond.
        Long receiverId = requestDto.getContactType() == null ? requestDto.getReceiverId()
                : contacts.receiverOf(requestDto.getContactType(), requestDto.getContactId());
        if (userId.equals(receiverId)) {
            throw new CallException(CallErrorCode.CANNOT_CALL_SELF);
        }
        String[] callerName = new String[1];
        Call call = lifecycle.inTransaction(() -> {
            Utilisateur caller = reserve(userId, receiverId);
            callerName[0] = displayName(caller);
            return calls.save(newCall(userId, receiverId, requestDto));
        });
        lifecycle.audit("INITIATED", call, userId);

        LiveKitService.RoomToken token;
        try {
            liveKit.createRoom(call.getLivekitRoomName());
            token = liveKit.createToken(call.getLivekitRoomName(), ParticipantRole.CALLER, call.getCallType());
        } catch (CallException e) {
            fail(call.getCallReference());
            throw e;
        }

        Call ringing = lifecycle.updateIf(call.getCallReference(), c -> c.getCallStatus() == CallStatus.INITIATED,
                c -> c.advance(CallStatus.RINGING, clock.instant())).orElse(null);
        if (ringing == null) {
            // Annulé pendant la création de la salle : elle a pu être créée après sa suppression.
            lifecycle.closeRoom(call);
            throw new CallException(CallErrorCode.CALL_ALREADY_TERMINATED);
        }
        notifications.incoming(ringing, callerName[0], ringExpiresAt(ringing));
        return tokenResponse(ringing, token);
    }

    /**
     * Vérifie que l'appel est permis. Les deux utilisateurs sont verrouillés : deux appels
     * simultanés vers la même personne ne peuvent pas passer tous les deux.
     */
    private Utilisateur reserve(Long callerId, Long receiverId) {
        Map<Long, Utilisateur> locked = users.lockByIds(List.of(callerId, receiverId)).stream()
                .collect(Collectors.toMap(Utilisateur::getId, Function.identity()));
        Utilisateur caller = locked.get(callerId);
        Utilisateur receiver = locked.get(receiverId);
        if (caller == null) {
            throw new CallException(CallErrorCode.UNAUTHENTICATED);
        }
        Instant oneMinuteAgo = clock.instant().minus(Duration.ofMinutes(1));
        if (calls.countByCallerIdAndInitiatedAtAfter(callerId, oneMinuteAgo) >= properties.maxInitiationsPerMinute()) {
            throw new CallException(CallErrorCode.TOO_MANY_REQUESTS);
        }
        if (receiver == null) {
            throw new CallException(CallErrorCode.RECEIVER_NOT_FOUND);
        }
        if (!properties.patientToPatient() && isPatient(caller) && isPatient(receiver)) {
            throw new CallException(CallErrorCode.RECEIVER_UNAVAILABLE);
        }
        if (calls.existsForUser(callerId, CallStatus.ACTIVE)) {
            throw new CallException(CallErrorCode.CALLER_BUSY);
        }
        if (calls.existsForUser(receiverId, CallStatus.ACTIVE)) {
            throw new CallException(CallErrorCode.RECEIVER_BUSY);
        }
        return caller;
    }

    /** Un compte sans rôle valide est traité comme un patient (droits minimaux). */
    private boolean isPatient(Utilisateur user) {
        return Optional.ofNullable(user.getId_role())
                .flatMap(roles::findById)
                .map(Role::getLibelle)
                .map(libelle -> AuthService.ROLE_PATIENT.equalsIgnoreCase(libelle.replaceFirst("(?i)^ROLE_", "").trim()))
                .orElse(true);
    }

    private Call newCall(Long callerId, Long receiverId, CallRequestDto requestDto) {
        String reference = UUID.randomUUID().toString();
        Call call = new Call();
        call.setCallReference(reference);
        call.setLivekitRoomName("call-" + reference);
        call.setCallerId(callerId);
        call.setReceiverId(receiverId);
        call.setContactType(requestDto.getContactType());
        call.setContactId(requestDto.getContactId());
        call.setCallType(requestDto.getCallType());
        call.setInitiatedAt(clock.instant());
        return call;
    }

    @Override
    public CallTokenResponseDto accept(Long userId, String callReference) {
        Call call = act(callReference, userId, ParticipantRole.RECEIVER, c -> {
            requireRinging(c);
            if (clock.instant().isBefore(ringExpiresAt(c))) {
                c.advance(CallStatus.ACCEPTED, clock.instant());
            } else {
                c.finish(CallStatus.MISSED, CallEndReason.NO_ANSWER, clock.instant());
            }
        });
        if (call.getCallStatus() == CallStatus.MISSED) {
            throw new CallException(CallErrorCode.CALL_EXPIRED);
        }
        LiveKitService.RoomToken token;
        try {
            token = liveKit.createToken(call.getLivekitRoomName(), ParticipantRole.RECEIVER, call.getCallType());
        } catch (CallException e) {
            fail(callReference);
            throw e;
        }
        notifications.accepted(call);
        return tokenResponse(call, token);
    }

    @Override
    public CallTokenResponseDto renewToken(Long userId, String callReference) {
        Call call = findForParticipant(userId, callReference);
        ParticipantRole role = call.roleOf(userId);
        CallStatus status = call.getCallStatus();
        if (status.isTerminal()) {
            throw terminalError(status);
        }
        // Avant acceptation, seul l'appelant a accès à la salle.
        boolean allowed = status == CallStatus.ACCEPTED || status == CallStatus.IN_PROGRESS
                || (status == CallStatus.RINGING && role == ParticipantRole.CALLER);
        if (!allowed) {
            throw new CallException(CallErrorCode.CALL_INVALID_STATE);
        }
        return tokenResponse(call, liveKit.createToken(call.getLivekitRoomName(), role, call.getCallType()));
    }

    @Override
    public CallResponseDto reject(Long userId, String callReference) {
        return toDto(act(callReference, userId, ParticipantRole.RECEIVER, c -> {
            requireRinging(c);
            c.finish(CallStatus.REJECTED, CallEndReason.REJECTED, clock.instant());
        }), userId);
    }

    @Override
    public CallResponseDto cancel(Long userId, String callReference) {
        return toDto(act(callReference, userId, ParticipantRole.CALLER, c -> {
            if (c.getCallStatus() != CallStatus.INITIATED) {
                requireRinging(c);
            }
            c.finish(CallStatus.CANCELLED, CallEndReason.CANCELLED, clock.instant());
        }), userId);
    }

    @Override
    public CallResponseDto end(Long userId, String callReference) {
        return toDto(act(callReference, userId, null, c -> {
            if (c.getCallStatus() != CallStatus.ACCEPTED && c.getCallStatus() != CallStatus.IN_PROGRESS) {
                throw new CallException(CallErrorCode.CALL_INVALID_STATE);
            }
            c.finish(CallStatus.COMPLETED, CallEndReason.HANGUP, clock.instant());
        }), userId);
    }

    /**
     * Applique une action d'un participant sous verrou. Un tiers reçoit « introuvable »
     * pour ne pas révéler l'existence de l'appel.
     */
    private Call act(String callReference, Long userId, ParticipantRole required, Consumer<Call> action) {
        Call updated = lifecycle.inTransaction(() -> {
            Call call = calls.lockByReference(callReference)
                    .filter(c -> c.roleOf(userId) != null)
                    .orElseThrow(() -> new CallException(CallErrorCode.CALL_NOT_FOUND));
            if (required != null && call.roleOf(userId) != required) {
                throw new CallException(CallErrorCode.FORBIDDEN);
            }
            if (call.getCallStatus().isTerminal()) {
                throw terminalError(call.getCallStatus());
            }
            action.accept(call);
            return calls.save(call);
        });
        if (updated.getCallStatus().isTerminal()) {
            lifecycle.afterFinish(updated, userId);
        } else {
            lifecycle.audit(updated.getCallStatus().name(), updated, userId);
        }
        return updated;
    }

    private void requireRinging(Call call) {
        switch (call.getCallStatus()) {
            case RINGING -> { }
            case ACCEPTED, IN_PROGRESS -> throw new CallException(CallErrorCode.CALL_ALREADY_ACCEPTED);
            default -> throw new CallException(CallErrorCode.CALL_INVALID_STATE);
        }
    }

    private static CallException terminalError(CallStatus status) {
        return new CallException(switch (status) {
            case REJECTED -> CallErrorCode.CALL_ALREADY_REJECTED;
            case MISSED -> CallErrorCode.CALL_EXPIRED;
            default -> CallErrorCode.CALL_ALREADY_TERMINATED;
        });
    }

    private void fail(String callReference) {
        lifecycle.updateIf(callReference, c -> true,
                c -> c.finish(CallStatus.FAILED, CallEndReason.SERVER_ERROR, clock.instant()));
    }

    @Override
    public CallResponseDto getCall(Long userId, String callReference) {
        return toDto(findForParticipant(userId, callReference), userId);
    }

    @Override
    public List<CallResponseDto> active(Long userId) {
        return toDtos(calls.findForUser(userId, CallStatus.ACTIVE), userId);
    }

    @Override
    public CallHistoryDto history(Long userId, CallType type, CallStatus status, CallDirection direction,
                                  Sort.Direction sort, int page, int size) {
        Specification<Call> filter = (root, query, cb) -> {
            var mine = switch (direction == null ? "ALL" : direction.name()) {
                case "OUTGOING" -> cb.equal(root.get("callerId"), userId);
                case "INCOMING" -> cb.equal(root.get("receiverId"), userId);
                default -> cb.or(cb.equal(root.get("callerId"), userId), cb.equal(root.get("receiverId"), userId));
            };
            var ofType = type == null ? cb.conjunction() : cb.equal(root.get("callType"), type);
            var withStatus = status == null ? cb.conjunction() : cb.equal(root.get("callStatus"), status);
            return cb.and(mine, ofType, withStatus);
        };
        Page<Call> result = calls.findAll(filter, PageRequest.of(page, size, Sort.by(sort, "initiatedAt", "id")));
        return new CallHistoryDto(toDtos(result.getContent(), userId), page, size,
                result.getTotalElements(), result.getTotalPages());
    }

    @Override
    public void registerDevice(Long userId, CallDeviceRequestDto requestDto) {
        lifecycle.inTransaction(() -> {
            if (users.lockByIds(List.of(userId)).isEmpty()) {
                throw new CallException(CallErrorCode.UNAUTHENTICATED);
            }
            // Un téléphone qui change de compte ne doit plus sonner pour l'ancien.
            CallDevice device = devices.findByToken(requestDto.getToken()).orElseGet(CallDevice::new);
            device.setToken(requestDto.getToken());
            device.setUtilisateurId(userId);
            device.setPlatform(requestDto.getPlatform());
            device.setUpdatedAt(clock.instant());
            devices.saveAndFlush(device);
            devices.findByUtilisateurId(userId).stream()
                    .sorted(Comparator.comparing(CallDevice::getUpdatedAt).reversed())
                    .skip(MAX_DEVICES)
                    .forEach(devices::delete);
            return null;
        });
    }

    @Override
    public void removeDevice(Long userId, String token) {
        lifecycle.inTransaction(() -> devices.deleteByTokenAndUtilisateurId(token, userId));
    }

    private Call findForParticipant(Long userId, String callReference) {
        return calls.findByCallReference(callReference)
                .filter(c -> c.roleOf(userId) != null)
                .orElseThrow(() -> new CallException(CallErrorCode.CALL_NOT_FOUND));
    }

    private Instant ringExpiresAt(Call call) {
        return call.getRingingAt().plus(properties.ringTimeout());
    }

    private CallTokenResponseDto tokenResponse(Call call, LiveKitService.RoomToken token) {
        return CallTokenResponseDto.builder()
                .callReference(call.getCallReference())
                .callType(call.getCallType())
                .callStatus(call.getCallStatus())
                .roomName(call.getLivekitRoomName())
                .livekitUrl(liveKitProperties.url())
                .token(token.token())
                .tokenExpiresAt(token.expiresAt())
                .ringExpiresAt(call.getCallStatus() == CallStatus.RINGING ? ringExpiresAt(call) : null)
                .build();
    }

    private CallResponseDto toDto(Call call, Long userId) {
        return toDtos(List.of(call), userId).get(0);
    }

    private List<CallResponseDto> toDtos(List<Call> list, Long userId) {
        Set<Long> peerIds = list.stream().map(c -> c.otherThan(c.roleOf(userId))).collect(Collectors.toSet());
        Map<Long, String> names = users.findAllById(peerIds).stream()
                .collect(Collectors.toMap(Utilisateur::getId, CallServiceImpl::displayName));
        Map<CallContactType, Map<Long, String>> contactNames = contacts.names(list);
        return list.stream().map(c -> {
            ParticipantRole role = c.roleOf(userId);
            Long peerId = c.otherThan(role);
            String peerName = names.getOrDefault(peerId, "");
            if (role == ParticipantRole.CALLER && c.getContactType() != null) {
                // L'appelant a choisi une fiche : il ne voit pas qui tient le compte.
                peerName = contactNames.get(c.getContactType()).getOrDefault(c.getContactId(), peerName);
            }
            return CallResponseDto.builder()
                    .callReference(c.getCallReference())
                    .callType(c.getCallType())
                    .callStatus(c.getCallStatus())
                    .direction(role == ParticipantRole.CALLER ? CallDirection.OUTGOING : CallDirection.INCOMING)
                    .peerId(peerId)
                    .peerDisplayName(peerName)
                    .contactType(c.getContactType())
                    .contactId(c.getContactId())
                    .initiatedAt(c.getInitiatedAt())
                    .acceptedAt(c.getAcceptedAt())
                    .startedAt(c.getStartedAt())
                    .endedAt(c.getEndedAt())
                    .durationSeconds(c.getDurationSeconds())
                    .endReason(c.getEndReason())
                    .build();
        }).toList();
    }

    private static String displayName(Utilisateur user) {
        return Stream.of(user.getPrenom(), user.getNom())
                .filter(part -> part != null && !part.isBlank())
                .map(String::trim)
                .collect(Collectors.joining(" "));
    }
}
