package io.github.rnachoc.migra.rewrite;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * A small legacy application with two modules, as the build leaves it on disk: sources, class files, the files that
 * Maven writes for the analyzer, and a Maven repository with its libraries.
 *
 * @author Ignacio Rodriguez Caro
 */
public final class LegacyApp {

    /** Where the build says that the application was. */
    private static final String BUILD_ROOT = "/workspace";

    private final Path app;
    private final Path repository;

    /** Creates the application below a directory and builds it. */
    public LegacyApp(Path directory) throws IOException {
        this.app = directory.resolve("app");
        this.repository = directory.resolve("m2");
        Path libraries = directory.resolve("libraries");
        library(libraries, "log4j", "org/apache/log4j/Logger.java",
                "package org.apache.log4j; public class Logger { public static Logger getLogger(Class c) { return null; } }");
        library(libraries, "servlet", "javax/servlet/Filter.java", "package javax.servlet; public interface Filter { }");
        library(libraries, "jaxb", "javax/xml/bind/JAXBContext.java",
                "package javax.xml.bind; public class JAXBContext { }");
        library(libraries, "junit", "org/junit/Test.java", "package org.junit; public @interface Test { }");
        library(libraries, "sunstandin", "sun/misc/BASE64Encoder.java",
                "package sun.misc; public class BASE64Encoder { }");
        jar(libraries, "log4j", "log4j/log4j/1.2.17/log4j-1.2.17.jar");
        jar(libraries, "servlet", "javax/servlet/servlet-api/2.5/servlet-api-2.5.jar");
        jar(libraries, "junit", "junit/junit/4.13/junit-4.13.jar");
        jar(libraries, "jaxb", "x/jaxb-for-tests/1/jaxb-for-tests-1.jar");
        core(libraries);
        web(libraries);
        Sources.write(app, "pom.xml", "<project/>");
        Sources.write(app, "target/migra-tree.json", "{}");
        Sources.write(app, "target/migra-effective-pom.xml",
                "<projects>" + project("app", "", "pom") + project("core", "/core", "jar")
                        + project("web", "/web", "war") + "</projects>");
    }

    /** Returns the directory of the application. */
    public Path directory() {
        return app;
    }

    /** Returns the Maven repository. */
    public Path repository() {
        return repository;
    }

    /** Creates the module with one use of everything that changes with the JDK. */
    private void core(Path libraries) throws IOException {
        Path module = app.resolve("core");
        Sources.write(module, "src/main/java/com/example/Jobs.java", """
                package com.example;
                import org.apache.log4j.Logger;
                public class Jobs {
                    static final Logger LOG = Logger.getLogger(Jobs.class);
                    Object jaxb() throws Exception {
                        return javax.xml.bind.JAXBContext.newInstance(Jobs.class);
                    }
                    byte[] charset(String text) {
                        return text.getBytes();
                    }
                    Object locale() {
                        return new java.text.SimpleDateFormat("dd MMM");
                    }
                    Object engine() {
                        return new javax.script.ScriptEngineManager().getEngineByName("nashorn");
                    }
                    void open() throws Exception {
                        java.util.ArrayList.class.getDeclaredField("size").setAccessible(true);
                    }
                    void openByName() throws Exception {
                        Class.forName("java.util.HashMap").getDeclaredField("size").setAccessible(true);
                    }
                    void openOwn() throws Exception {
                        Jobs.class.getDeclaredField("LOG").setAccessible(true);
                    }
                    void openUnknown(java.lang.reflect.Method method) {
                        method.setAccessible(true);
                    }
                    Object internal() {
                        return new sun.misc.BASE64Encoder();
                    }
                    Object manager() {
                        return System.getSecurityManager();
                    }
                    void thread(Thread thread) {
                        thread.destroy();
                    }
                    public String name() {
                        return "org.apache.log4j.Priority";
                    }
                }
                """);
        Sources.write(module, "src/test/java/com/example/JobsTest.java", """
                package com.example;
                public class JobsTest {
                    @org.junit.Test
                    public void test() throws Exception {
                        javax.xml.bind.JAXBContext.newInstance("a");
                    }
                }
                """);
        Path classes = module.resolve("target/classes");
        Sources.compile(module.resolve("src/main/java"), classes, libraries.resolve("log4j"),
                libraries.resolve("sunstandin"));
        Sources.compile(module.resolve("src/test/java"), module.resolve("target/test-classes"), classes,
                libraries.resolve("junit"), libraries.resolve("jaxb"));
        Sources.write(module, "pom.xml", "<project/>");
        Sources.write(module, "target/migra-tree.json", tree(library("log4j", "log4j", "1.2.17", "compile", ""),
                library("junit", "junit", "4.13", "test", ""), library("x", "jaxb-for-tests", "1", "test", "")));
    }

    /** Creates the module with the configuration. It depends on the other one. */
    private void web(Path libraries) throws IOException {
        Path module = app.resolve("web");
        Sources.write(module, "src/main/java/com/example/web/LogFilter.java",
                "package com.example.web; public class LogFilter implements javax.servlet.Filter { "
                        + "String name() { return new com.example.Jobs().name(); } }");
        Sources.write(module, "src/main/resources/log4j.properties", "root=INFO\nlogger=org.apache.log4j.Logger\n");
        Sources.write(module, "src/main/webapp/WEB-INF/web.xml", """
                <web-app xmlns="http://java.sun.com/xml/ns/javaee" version="2.5">
                  <filter><filter-class>com.example.web.LogFilter</filter-class></filter>
                  <param>javax.servlet.jsp.jstl.fmt.locale</param>
                  <bean>javax.xml.bind.JAXBContext</bean>
                </web-app>
                """);
        Sources.write(module, "src/main/resources/application.properties", "size=10\n");
        Sources.write(module, "src/main/resources/large.xml", " ".repeat(1_048_577));
        Sources.compile(module.resolve("src/main/java"), module.resolve("target/classes"),
                libraries.resolve("servlet"), app.resolve("core/target/classes"));
        Sources.write(module, "pom.xml", "<project/>");
        Sources.write(module, "target/migra-tree.json", tree(
                library("g", "core", "1", "compile", library("log4j", "log4j", "1.2.17", "compile", "")),
                library("javax.servlet", "servlet-api", "2.5", "provided", ""),
                library("org.springframework", "spring-core", "4.3.30.RELEASE", "compile", "")));
    }

    /** Compiles the only class of a library. */
    private static void library(Path libraries, String name, String file, String source) throws IOException {
        Path sources = libraries.resolve(name + "-src");
        Sources.write(sources, file, source);
        Sources.compile(sources, libraries.resolve(name));
    }

    /** Puts a library into the Maven repository. */
    private void jar(Path libraries, String name, String path) throws IOException {
        Sources.jar(libraries.resolve(name), repository.resolve(path));
    }

    /** Returns the tree of a module as Maven writes it. */
    private static String tree(String... children) {
        return "{\"children\":[" + String.join(",", children) + "]}";
    }

    /** Returns one library of a tree with what it brings. */
    private static String library(String group, String artifact, String version, String scope, String children) {
        return """
                {"groupId":"%s","artifactId":"%s","version":"%s","type":"jar","scope":"%s","classifier":"",
                 "children":[%s]}""".formatted(group, artifact, version, scope, children);
    }

    /** Returns one project of the effective POM. */
    private static String project(String artifact, String path, String packaging) {
        String directory = BUILD_ROOT + path;
        return """
                <project><groupId>g</groupId><artifactId>%s</artifactId><packaging>%s</packaging><build>
                <sourceDirectory>%3$s/src/main/java</sourceDirectory>
                <testSourceDirectory>%3$s/src/test/java</testSourceDirectory>
                <outputDirectory>%3$s/target/classes</outputDirectory>
                <testOutputDirectory>%3$s/target/test-classes</testOutputDirectory>
                <directory>%3$s/target</directory>
                <plugins><plugin><artifactId>maven-surefire-plugin</artifactId><version>2.12.4</version></plugin></plugins>
                </build></project>""".formatted(artifact, packaging, directory);
    }

    /** Deletes the source of the filter, as if it had been generated during the build. */
    public void deleteFilterSource() throws IOException {
        Files.delete(app.resolve("web/src/main/java/com/example/web/LogFilter.java"));
    }
}
