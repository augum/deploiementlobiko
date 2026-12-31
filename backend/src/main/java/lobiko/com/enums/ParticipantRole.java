package lobiko.com.enums;

/**
 * Rôle d'un participant dans un appel. Son identité LiveKit est ce rôle et non
 * l'id utilisateur : aucune donnée personnelle n'est transmise à LiveKit.
 */
public enum ParticipantRole {
    CALLER("caller"),
    RECEIVER("receiver");

    private final String identity;

    ParticipantRole(String identity) {
        this.identity = identity;
    }

    public String identity() {
        return identity;
    }

    /** @return le rôle, ou null si l'identité est inconnue */
    public static ParticipantRole fromIdentity(String identity) {
        for (ParticipantRole role : values()) {
            if (role.identity.equals(identity)) {
                return role;
            }
        }
        return null;
    }
}
