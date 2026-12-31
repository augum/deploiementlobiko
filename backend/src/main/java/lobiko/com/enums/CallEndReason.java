package lobiko.com.enums;

public enum CallEndReason {
    /** Un participant a raccroché. */
    HANGUP,
    REJECTED,
    CANCELLED,
    NO_ANSWER,
    /** Un participant a disparu au-delà du délai de reconnexion. */
    PARTICIPANT_LEFT,
    /** Appel accepté mais la connexion média n'a jamais été établie. */
    CONNECTION_FAILED,
    /** La salle a été fermée côté LiveKit. */
    ROOM_FINISHED,
    MAX_DURATION,
    /** Salle ou jeton impossible à créer. */
    SERVER_ERROR
}
