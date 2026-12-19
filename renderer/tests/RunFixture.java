package dev.voxyquest.tests;

import java.net.URLClassLoader;
import java.net.URL;
import java.nio.file.Path;

public final class RunFixture {
    public static void main(String[] args) throws Exception {
        // The signed game's default package stays in the parent loader.
        System.load(args[0]);
        URL[] path = {Path.of("fixture").toUri().toURL()};
        try (URLClassLoader loader = new URLClassLoader(path,RunFixture.class.getClassLoader())) {
            loader.loadClass("Vanilla").getMethod("main",String[].class).invoke(null,(Object)args);
        }
    }
}
