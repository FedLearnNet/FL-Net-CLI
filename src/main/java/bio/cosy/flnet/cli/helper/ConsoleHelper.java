package bio.cosy.flnet.cli.helper;

import picocli.CommandLine.Help.Ansi;

import java.util.List;

public final class ConsoleHelper {

    private ConsoleHelper() {
    }

    public static boolean isTerminal() {
        return System.console() != null && System.console().isTerminal();
    }

    public static void heading(String text) {
        System.out.println();
        System.out.println(Ansi.AUTO.string("@|bold,underline " + escape(text) + "|@"));
    }

    public static void info(String text) {
        System.out.println(text);
    }

    public static void infof(String format, Object... args) {
        info(String.format(format, args));
    }

    public static void blank() {
        System.out.println();
    }

    public static String successThick() {
        return style("✓", ConsoleColor.GREEN);
    }

    public static String failureX() {
        return style("✗", ConsoleColor.RED);
    }

    public static void success(String text) {
        info(successThick() + " " + text);
    }

    public static String grayText(String text) {
        return ConsoleHelper.style("(" + text + ")", ConsoleColor.GRAY);
    }

    public static void warn(String text) {
        System.err.println(style("WARNING:", ConsoleColor.YELLOW, true) + " " + text);
    }

    public static void error(String text) {
        System.err.println(style("ERROR:", ConsoleColor.RED, true) + " " + text);
    }

    // plain, on stderr, e.g. a hint after an error
    public static void errorInfo(String text) {
        System.err.println(text);
    }

    // stderr of a program, passed on as it is
    public static void programError(String text) {
        System.err.print(text);
    }

    public static void command(String text) {
        info("  " + style(text, ConsoleColor.CYAN));
    }

    public static void lines(List<String> lines) {
        lines.forEach(line -> {
            if (line.startsWith("  ")) {
                command(line.strip());
            } else {
                info(line);
            }
        });
    }

    public static void print(String text, ConsoleColor color) {
        print(text, color, false);
    }

    public static void print(String text, ConsoleColor color, boolean bold) {
        info(style(text, color, bold));
    }

    // colored text to combine with other text, e.g. in info(...)
    public static String style(String text, ConsoleColor color) {
        return style(text, color, false);
    }

    public static String style(String text, ConsoleColor color, boolean bold) {
        return Ansi.AUTO.string("@|" + color.style() + (bold ? ",bold " : " ") + escape(text) + "|@");
    }

    // a question; the answer is typed on the same line
    public static void prompt(String text) {
        System.out.print(text);
        System.out.flush();
    }

    // text shown as it is inside picocli markup
    private static String escape(String text) {
        return text.replace("@|", "@ |").replace("|@", "| @");
    }
}
