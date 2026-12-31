package lobiko.com.services;

import lobiko.com.config.ConditionalOnCalls;
import lobiko.com.dtos.CallContactDto;
import lobiko.com.entities.*;
import lobiko.com.enums.CallContactType;
import lobiko.com.exceptions.CallErrorCode;
import lobiko.com.exceptions.CallException;
import lobiko.com.repositories.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Relie les fiches de l'annuaire aux comptes utilisateurs qui répondent à leurs appels. */
@Slf4j
@Service
@ConditionalOnCalls
@RequiredArgsConstructor
public class CallContactService {
    private final CallContactRepository contacts;
    private final MedecinRepository medecins;
    private final HopitalRepository hopitaux;
    private final BanqueRepository banques;
    private final UtilisateurRepository users;
    private final Clock clock;

    /** Fiches reliées à un compte existant. L'identité du compte n'est pas révélée. */
    @Transactional(readOnly = true)
    public List<CallContactDto> reachable() {
        List<CallContact> links = contacts.findAll();
        Set<Long> accounts = users.findAllById(links.stream().map(CallContact::getUtilisateurId).distinct().toList())
                .stream().map(Utilisateur::getId).collect(Collectors.toSet());
        return links.stream()
                .filter(link -> accounts.contains(link.getUtilisateurId()))
                .map(link -> new CallContactDto(link.getContactType(), link.getContactId(), null))
                .toList();
    }

    /** @return le compte à faire sonner */
    @Transactional(readOnly = true)
    public Long receiverOf(CallContactType type, Long contactId) {
        requireContact(type, contactId);
        return contacts.findByContactTypeAndContactId(type, contactId)
                .map(CallContact::getUtilisateurId)
                .orElseThrow(() -> new CallException(CallErrorCode.RECEIVER_UNAVAILABLE));
    }

    @Transactional(readOnly = true)
    public CallContactDto get(CallContactType type, Long contactId) {
        return contacts.findByContactTypeAndContactId(type, contactId).map(CallContactService::toDto)
                .orElseThrow(() -> new CallException(CallErrorCode.RECEIVER_NOT_FOUND));
    }

    @Transactional
    public CallContactDto link(CallContactType type, Long contactId, Long utilisateurId, Long adminId) {
        requireContact(type, contactId);
        if (!users.existsById(utilisateurId)) {
            throw new CallException(CallErrorCode.RECEIVER_NOT_FOUND);
        }
        CallContact link = contacts.findByContactTypeAndContactId(type, contactId).orElseGet(CallContact::new);
        link.setContactType(type);
        link.setContactId(contactId);
        link.setUtilisateurId(utilisateurId);
        link.setUpdatedAt(clock.instant());
        CallContactDto saved = toDto(contacts.save(link));
        log.info("Fiche {} {} reliée au compte {} par {}", type, contactId, utilisateurId, adminId);
        return saved;
    }

    @Transactional
    public void unlink(CallContactType type, Long contactId, Long adminId) {
        if (contacts.deleteByContactTypeAndContactId(type, contactId) > 0) {
            log.info("Fiche {} {} détachée de son compte par {}", type, contactId, adminId);
        }
    }

    /** Noms actuels des fiches appelées, lus en une requête par type. */
    @Transactional(readOnly = true)
    public Map<CallContactType, Map<Long, String>> names(Collection<Call> calls) {
        Map<CallContactType, Map<Long, String>> names = new EnumMap<>(CallContactType.class);
        calls.stream().filter(c -> c.getContactType() != null)
                .collect(Collectors.groupingBy(Call::getContactType,
                        Collectors.mapping(Call::getContactId, Collectors.toSet())))
                .forEach((type, ids) -> names.put(type, namesOf(type, ids)));
        return names;
    }

    private Map<Long, String> namesOf(CallContactType type, Set<Long> ids) {
        Map<Long, String> names = new HashMap<>();
        switch (type) {
            case MEDECIN -> medecins.findAllById(ids).forEach(m -> names.put(m.getId(),
                    join("Dr", m.getPrenom(), m.getNom())));
            case HOPITAL -> hopitaux.findAllById(ids).forEach(h -> names.put(h.getId(), join(h.getNom())));
            case BANQUE -> banques.findAllById(ids).forEach(b -> names.put(b.getId(), join(b.getNom())));
        }
        return names;
    }

    private void requireContact(CallContactType type, Long contactId) {
        boolean exists = switch (type) {
            case MEDECIN -> medecins.existsById(contactId);
            case HOPITAL -> hopitaux.existsById(contactId);
            case BANQUE -> banques.existsById(contactId);
        };
        if (!exists) {
            throw new CallException(CallErrorCode.RECEIVER_NOT_FOUND);
        }
    }

    private static CallContactDto toDto(CallContact link) {
        return new CallContactDto(link.getContactType(), link.getContactId(), link.getUtilisateurId());
    }

    private static String join(String... parts) {
        return Stream.of(parts).filter(p -> p != null && !p.isBlank()).map(String::trim)
                .collect(Collectors.joining(" "));
    }
}
