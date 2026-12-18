package bio.cosy.flnet.cli.helper;

public final class NetworkHelper {

    // 0-255 without leading zeros, which some tools read as octal
    public static final String IPV4 = "((25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)\\.){3}(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)";

    private NetworkHelper() {
    }

    public static boolean isIpv4(String value) {
        return value.strip().matches(IPV4);
    }
}
