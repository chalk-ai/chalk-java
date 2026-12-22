package ai.chalk.internal.request.models;

import ai.chalk.exceptions.ServerError;
import com.fasterxml.jackson.annotation.JsonAlias;
import lombok.Data;

@Data
public class ChalkHttpException {
    @JsonAlias("message")
    private String detail;
    private ServerError[] errors;
    private String trace;

    public String toString() {
        String message = "Please contact Chalk Support with the Trace ID";
        if (this.trace == null || this.trace.isBlank() || this.detail == null || this.detail.contains(message)) {
            return this.detail;
        }
        return this.detail +
                String.format(" - %s: %s", message, this.trace);
    }
}
