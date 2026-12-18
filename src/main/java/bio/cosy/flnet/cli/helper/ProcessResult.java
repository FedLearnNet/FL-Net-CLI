package bio.cosy.flnet.cli.helper;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class ProcessResult {
    private int code;
    private String error;

    public boolean failed() {
        return code != 0;
    }

    // what: e.g. "Dumping keycloak of keycloak-db"
    public void requireSuccess(String what) {
        if (failed()) {
            throw new CliException(what + " failed: " + reason(), code);
        }
    }

    // last line of the error output, usually the reason
    public String reason() {
        return error.lines().map(String::strip).filter(line -> !line.isEmpty()).reduce((first, second) -> second)
                .orElse("exit code " + code);
    }
}
