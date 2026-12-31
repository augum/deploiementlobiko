package lobiko.com.exceptions;

public class CallException extends RuntimeException {
    private final CallErrorCode code;

    public CallException(CallErrorCode code) {
        this(code, null);
    }

    public CallException(CallErrorCode code, Throwable cause) {
        super(code.message(), cause);
        this.code = code;
    }

    public CallErrorCode getCode() {
        return code;
    }
}
