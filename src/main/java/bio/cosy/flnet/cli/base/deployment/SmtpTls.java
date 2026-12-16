package bio.cosy.flnet.cli.base.deployment;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

import java.util.Locale;

@Getter
@RequiredArgsConstructor
public enum SmtpTls {
    STARTTLS(587), SSL(465), NONE(25);

    private final int defaultPort;

    public String cliName() {
        return name().toLowerCase(Locale.ROOT);
    }
}
