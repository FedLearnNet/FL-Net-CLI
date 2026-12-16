package bio.cosy.flnet.cli.helper;

// colors of console text, shown only on a terminal
public enum ConsoleColor {
    RED("red"),
    GREEN("green"),
    YELLOW("yellow"),
    CYAN("cyan"),
    // dimmed, for side notes
    GRAY("faint");

    // picocli style name
    private final String style;

    ConsoleColor(String style) {
        this.style = style;
    }

    public String style() {
        return style;
    }
}
