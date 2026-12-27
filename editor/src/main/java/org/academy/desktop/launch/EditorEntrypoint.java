package org.academy.desktop.launch;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

public final class EditorEntrypoint {
    private static final String DEFAULT_MAIN =
            System.getProperty("academy.desktop.main", "org.academy.desktop.grapheditor.GraphEditorMainKt");

    private EditorEntrypoint() {
    }

    public static void main(String[] args) throws Throwable {
        var entry = Class.forName(DEFAULT_MAIN);
        var main = MethodHandles.publicLookup().findStatic(entry, "main", MethodType.methodType(void.class, String[].class));
        main.invokeExact(args);
    }
}
