package top.vulpine.catalog;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CompletionException;

import static org.junit.jupiter.api.Assertions.assertEquals;

@DisplayName("Errors")
class ErrorsTest {

    @Test
    @DisplayName("the class of a failed future's cause is not shown")
    void wrapped() {

        Throwable failed = new CompletionException(new IllegalStateException("Modrinth answered 503"));

        assertEquals("Modrinth answered 503", Errors.rootMessage(failed));
        assertEquals("Could not start", Errors.rootMessage(new IllegalStateException("Could not start", failed)));
        assertEquals("IllegalStateException", Errors.rootMessage(new CompletionException(new IllegalStateException())));
    }

}
