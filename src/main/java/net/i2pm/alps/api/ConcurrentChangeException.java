package net.i2pm.alps.api;

import java.io.IOException;

/**
 * The stored model was changed (or deleted) by someone else since the document was opened or last saved, so
 * {@link PassDocument#save()} wrote nothing. {@link PassDocument#mergeWithStored()} combines both versions;
 * {@link PassDocument#saveAs(ModelLocation)} overwrites the stored one or saves elsewhere.
 */
public class ConcurrentChangeException extends IOException {

    private static final long serialVersionUID = 1L;

    public ConcurrentChangeException(String locationName) {
        super("Not saved: " + locationName + " was changed by someone else since it was opened or last saved");
    }
}
