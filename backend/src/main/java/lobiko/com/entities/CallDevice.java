package lobiko.com.entities;

import jakarta.persistence.*;
import lobiko.com.enums.DevicePlatform;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/** Appareil mobile à prévenir par notification push lors d'un appel. */
@Entity
@Table(name = "call_device", indexes = @Index(name = "idx_call_device_user", columnList = "utilisateur_id"))
@Getter
@Setter
@NoArgsConstructor
public class CallDevice {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "utilisateur_id", nullable = false)
    private Long utilisateurId;
    @Column(nullable = false, unique = true, length = 512)
    private String token;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private DevicePlatform platform;
    @Column(nullable = false)
    private Instant updatedAt;
}
