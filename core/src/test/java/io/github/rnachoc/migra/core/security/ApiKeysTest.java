package io.github.rnachoc.migra.core.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import io.github.rnachoc.migra.core.audit.Sha256;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Reads the list of keys and looks for one.
 *
 * @author Ignacio Rodriguez Caro
 */
class ApiKeysTest {

    private static final String HASH = Sha256.hex("one");

    /** A key gives the name and the role of its owner. */
    @Test
    void findsTheOwner() {
        ApiKeys keys = ApiKeys.parse(List.of("console:VIEWER:" + HASH, " ops:OPERATOR:" + Sha256.hex("two")));

        assertThat(keys.find("one")).get().extracting(ApiKeys.Owner::name, ApiKeys.Owner::role)
                .containsExactly("console", Role.VIEWER);
        assertThat(keys.find("two")).get().extracting(ApiKeys.Owner::role).isEqualTo(Role.OPERATOR);
        assertThat(keys.find("three")).isEmpty();
        assertThat(keys.find(HASH)).isEmpty();
    }

    /** Without keys nobody gets in. */
    @Test
    void anEmptyListHasNoOwners() {
        assertThat(ApiKeys.parse(List.of("")).find("")).isEmpty();
    }

    /** A wrong entry is an error at the start and not a key that never works. */
    @ParameterizedTest
    @ValueSource(strings = {"console", "console:ADMIN:", "console:VIEWER:secret", "a b:VIEWER:"})
    void refusesWrongEntries(String entry) {
        String complete = entry.endsWith(":") ? entry + HASH : entry;

        assertThatIllegalArgumentException().isThrownBy(() -> ApiKeys.parse(List.of(complete)));
    }

    /** With the same name twice, the audit log would not say who it was. */
    @Test
    void refusesARepeatedName() {
        assertThatIllegalArgumentException().isThrownBy(
                () -> ApiKeys.parse(List.of("ops:VIEWER:" + HASH, "ops:OPERATOR:" + Sha256.hex("two"))));
    }
}
