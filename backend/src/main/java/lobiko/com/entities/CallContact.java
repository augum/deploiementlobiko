package lobiko.com.entities;

import jakarta.persistence.*;
import lobiko.com.enums.CallContactType;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/**
 * Compte utilisateur qui répond aux appels d'une fiche (médecin, hôpital, banque de sang).
 * Table séparée : la modification des fiches est publique, ce lien est réservé aux administrateurs.
 */
@Entity
@Table(name = "call_contact", uniqueConstraints = @UniqueConstraint(
        name = "uk_call_contact", columnNames = {"contact_type", "contact_id"}))
@Getter
@Setter
@NoArgsConstructor
public class CallContact {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Enumerated(EnumType.STRING)
    @Column(name = "contact_type", nullable = false, updatable = false, length = 20)
    private CallContactType contactType;
    @Column(name = "contact_id", nullable = false, updatable = false)
    private Long contactId;
    @Column(name = "utilisateur_id", nullable = false)
    private Long utilisateurId;
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}
