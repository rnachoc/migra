package io.github.rnachoc.migra.verifier.endpoint;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.rnachoc.migra.verifier.VerifierException;
import io.github.rnachoc.migra.verifier.endpoint.Endpoint.Parameter;
import java.io.IOException;
import java.io.InputStream;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.ClassTransform;
import java.lang.classfile.MethodTransform;
import java.lang.classfile.attribute.MethodParameterInfo;
import java.lang.classfile.attribute.MethodParametersAttribute;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * Tests the reading of the operations in compiled controllers.
 *
 * @author Ignacio Rodriguez Caro
 */
class EndpointReaderTest {

    @TempDir
    private Path classes;

    /** A controller with a common path, in the style of Spring 4. */
    @RequestMapping("/orders")
    static class OrdersController {

        /** Has no path of its own. */
        @RequestMapping(method = RequestMethod.GET)
        String list() {
            return "";
        }

        /** Has an optional parameter, one with a default value and one without a name. */
        @RequestMapping(value = "/search", method = RequestMethod.GET)
        String search(@RequestParam("name") String name, @RequestParam(value = "page", defaultValue = "0") int page,
                      @RequestParam(value = "all", required = false) Boolean all, String ignored, @RequestParam long size) {
            return "";
        }

        /** Takes a body of one type. */
        @RequestMapping(value = "import", method = {RequestMethod.POST, RequestMethod.PUT}, consumes = "text/csv")
        String load(@RequestBody String body) {
            return body;
        }
    }

    /** A controller without a common path, in the style of Spring 4.3 and later. */
    static class ItemsController {

        /** Has two paths. */
        @GetMapping({"/items/{id}", "/things/{id:[0-9]+}"})
        String one(@PathVariable("id") Long id) {
            return "";
        }

        /** Uses the other name of the path. */
        @PostMapping(path = "/items")
        String create() {
            return "";
        }

        /** Says that a parameter has to be there. */
        @GetMapping("/items/find")
        String find(@RequestParam(value = "code", required = true) String code) {
            return "";
        }

        /** Has an empty mapping. */
        @DeleteMapping
        String clear() {
            return "";
        }

        /** Is not an operation. */
        @Deprecated
        String helper() {
            return "";
        }
    }

    /** A controller whose path ends with a slash. */
    @RequestMapping("/api/")
    static class SlashController {

        /** Starts with a slash too. */
        @GetMapping("/orders")
        String list() {
            return "";
        }

        /** Has no path of its own. */
        @PostMapping
        String create() {
            return "";
        }
    }

    /** A controller whose parameters have no name in the annotation. */
    static class DebugController {

        /** Has parameters of two slots before the last one. */
        @GetMapping("/debug")
        String search(@RequestParam long from, @RequestParam double rate, @RequestParam String last) {
            return last;
        }
    }

    /** Copies the class file of a class to the directory that is read. */
    private void add(Class<?> type) throws IOException {
        String name = type.getName().replace('.', '/') + ".class";
        try (InputStream in = type.getClassLoader().getResourceAsStream(name)) {
            Files.copy(in, classes.resolve(type.getSimpleName() + ".class"));
        }
    }

    /** Returns the operation with a method and a path. */
    private Endpoint find(String key) {
        return new EndpointReader().read(List.of(classes)).stream().filter(it -> it.key().equals(key)).findFirst()
                .orElseThrow();
    }

    /** Joins the path of the class with the one of each method. */
    @Test
    void readsMappingsInTheStyleOfSpring4() throws IOException {
        add(OrdersController.class);

        assertEquals(List.of("GET /orders", "POST /orders/import", "PUT /orders/import", "GET /orders/search"),
                new EndpointReader().read(List.of(classes)).stream().map(Endpoint::key).toList());
    }

    /** Takes the method from the annotation and one operation for each path. */
    @Test
    void readsMappingsWithTheMethodInTheAnnotation() throws IOException {
        add(ItemsController.class);

        assertEquals(List.of("DELETE /", "POST /items", "GET /items/find", "GET /items/{id}", "GET /things/{id:[0-9]+}"),
                new EndpointReader().read(List.of(classes)).stream().map(Endpoint::key).toList());
    }

    /** Knows the name, the type and the need of each parameter, and leaves out the ones that are not from the request. */
    @Test
    void readsTheParameters() throws IOException {
        add(OrdersController.class);
        add(ItemsController.class);

        assertEquals(List.of(new Parameter("name", false, "java.lang.String", true),
                new Parameter("page", false, "int", false), new Parameter("all", false, "java.lang.Boolean", false),
                new Parameter("size", false, "long", true)), find("GET /orders/search").parameters());
        assertEquals(List.of(new Parameter("id", true, "java.lang.Long", true)), find("GET /items/{id}").parameters());
    }

    /** Takes {@code required = true} for what it says. */
    @Test
    void readsAParameterThatIsRequiredExplicitly() throws IOException {
        add(ItemsController.class);

        assertEquals(true, find("GET /items/find").parameters().getFirst().required());
    }

    /** Uses the names of the option {@code -parameters} when there is no debug information. */
    @Test
    void readsTheNamesOfTheParameters() throws IOException {
        ClassFile format = ClassFile.of(ClassFile.DebugElementsOption.DROP_DEBUG);
        ClassModel model = format.parse(OrdersController.class.getResourceAsStream(
                "EndpointReaderTest$OrdersController.class").readAllBytes());
        List<MethodParameterInfo> names = Stream.of("name", "page", "all", "ignored", "limit")
                .map(name -> MethodParameterInfo.of(Optional.of(name))).toList();
        Files.write(classes.resolve("Orders.class"), format.transformClass(model, ClassTransform.transformingMethods(
                method -> method.methodName().equalsString("search"),
                MethodTransform.endHandler(builder -> builder.with(MethodParametersAttribute.of(names))))));

        assertEquals("limit", find("GET /orders/search").parameters().getLast().name());
    }

    /** Uses the debug information when the option {@code -parameters} was not used. A long takes two slots. */
    @Test
    void readsTheNamesOfTheDebugInformation() throws IOException {
        ClassFile format = ClassFile.of();
        ClassModel model = format.parse(DebugController.class.getResourceAsStream(
                "EndpointReaderTest$DebugController.class").readAllBytes());
        Files.write(classes.resolve("Debug.class"), format.transformClass(model, ClassTransform.transformingMethods(
                MethodTransform.dropping(element -> element instanceof MethodParametersAttribute))));

        assertEquals(List.of("from", "rate", "last"),
                find("GET /debug").parameters().stream().map(Parameter::name).toList());
    }

    /** Joins two paths with one slash. */
    @Test
    void joinsPathsWithOneSlash() throws IOException {
        add(SlashController.class);

        assertEquals(List.of("POST /api", "GET /api/orders"),
                new EndpointReader().read(List.of(classes)).stream().map(Endpoint::key).toList());
    }

    /** Knows which operations read a body and of which type. */
    @Test
    void readsTheBody() throws IOException {
        add(OrdersController.class);

        assertEquals("text/csv", find("POST /orders/import").consumes());
        assertEquals(true, find("POST /orders/import").readsBody());
        assertEquals(false, find("GET /orders").readsBody());
    }

    /** Does not go on with a file that is not a class. */
    @Test
    void refusesABrokenClassFile() throws IOException {
        Files.writeString(classes.resolve("Broken.class"), "not a class");

        assertThrows(VerifierException.class, () -> new EndpointReader().read(List.of(classes)));
    }
}
