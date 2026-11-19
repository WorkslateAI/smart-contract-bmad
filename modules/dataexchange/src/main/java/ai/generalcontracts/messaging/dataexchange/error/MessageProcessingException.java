package ai.generalcontracts.messaging.dataexchange.error;

/**
 * Wraps a transient failure that occurred while processing a contract initialization
 * message. Such failures are retried according to the configured exponential backoff
 * policy and only routed to the dead-letter topic after attempts are exhausted.
 */
public class MessageProcessingException extends RuntimeException {

    public MessageProcessingException(String message) {
        super(message);
    }

    public MessageProcessingException(String message, Throwable cause) {
        super(message, cause);
    }
}
