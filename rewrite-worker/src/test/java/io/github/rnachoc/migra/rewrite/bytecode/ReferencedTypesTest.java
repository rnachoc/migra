package io.github.rnachoc.migra.rewrite.bytecode;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.lang.classfile.ClassFile;
import java.lang.constant.ClassDesc;
import java.time.Duration;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Checks how names of classes are found in the texts of a constant pool.
 *
 * @author Ignacio Rodriguez Caro
 */
class ReferencedTypesTest {

    /** Returns the types of a class whose constant pool holds one text. */
    private static Set<String> typesWith(String text) {
        byte[] bytes = ClassFile.of().build(ClassDesc.of("a.A"),
                builder -> builder.constantPool().utf8Entry(text));
        Set<String> types = new TreeSet<>(ReferencedTypes.of(ClassFile.of().parse(bytes)));
        types.removeAll(Set.of("a.A", "java.lang.Object"));
        return types;
    }

    /** Descriptors and signatures give their classes, and other texts give none. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            (ILb/B;[[Lc/d/C$D;J)V      | b.B,c.d.C$D
            Lb/B<TT;Lc/C;>;            | b.B,c.C
            <L:Lb/B;>(TL;)V            | b.B
            Lb/B                       |
            LONG;                      |
            L/;                        |
            Lb/;                       |
            some/path/Like;            |
            """)
    void findsTheClassesOfADescriptor(String text, String expected) {
        assertEquals(expected == null ? Set.of() : new TreeSet<>(Set.of(expected.split(","))), typesWith(text));
    }

    /** A text made to be slow is read in one pass. */
    @Test
    void readsALongTextOnce() {
        assertTimeoutPreemptively(Duration.ofSeconds(10), () -> {
            assertEquals(Set.of(), typesWith("L".repeat(65_000)));
            assertEquals(Set.of(), typesWith("La/".repeat(21_000)));
        });
    }
}
