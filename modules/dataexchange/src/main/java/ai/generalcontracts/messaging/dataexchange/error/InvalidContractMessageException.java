package ai.generalcontracts.messaging.dataexchange.error;

/**
 * Thrown when a contract initialization message fails schema or field validation.
 *
 * <p>This exception is non-retryable: a malformed payload will never become valid through
 * redelivery, so it is routed straight to the dead-letter topic.
 */
public class InvalidContractMessageException extends RuntimeException {

    public InvalidContractMessageException(String message) {
        super(message);
    }

    public InvalidContractMessageException(String message, Throwable cause) {
        super(message, cause);
    }
}
