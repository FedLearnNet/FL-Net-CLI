package bio.cosy.flnet.cli.helper;

import java.util.List;
import java.util.stream.Stream;

public final class ListHelper {

    public static <T> List<T> concat(List<? extends T> first, List<? extends T> rest) {
        return Stream.<T>concat(first.stream(), rest.stream()).toList();
    }
}
