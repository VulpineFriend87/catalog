package top.vulpine.catalog.network;

/**
 * Thrown when another server cannot be reached.
 */
public class NetworkException extends RuntimeException {

    public NetworkException(String message) {
        super(message);
    }

}
