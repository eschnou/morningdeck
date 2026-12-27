package be.transcode.morningdeck.server.mcp.oauth;

import lombok.Getter;

/** An app cannot be registered. The code is one of the errors of RFC 7591. */
@Getter
public class InvalidClientMetadataException extends RuntimeException {

    private final String errorCode;

    public InvalidClientMetadataException(String errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }
}
