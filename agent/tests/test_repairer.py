"""Tests of the rules and of the repairer that applies them.

Author: Ignacio Rodriguez Caro
"""

import io

import pytest
from tool_server import FakeServer, session

from migra_agent.events import EventLog
from migra_agent.repair import base64_import, joda_formatters, log4j_properties, plain_passwords, unused_library
from migra_agent.repair.repairer import Repairer
from migra_agent.repair.rules import ALL_RULES
from migra_agent.repair.workspace import unified_diff
from migra_agent.task import Finding, Outcome, Report, StepTask

LOG4J = """\
# comment
log4j.rootLogger=INFO, out
log4j.appender.out=org.apache.log4j.ConsoleAppender
log4j.appender.out.layout=org.apache.log4j.PatternLayout
log4j.appender.out.layout.ConversionPattern=%d %m%n
log4j.logger.org.example=WARN
"""

JODA = """\
package a;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import org.joda.time.format.ISODateTimeFormat;

class Weeks {
    private static final DateTimeFormatter WEEK = ISODateTimeFormat.weekyearWeek();

    String of(String date) {
        return WEEK.print(LocalDate.parse(date));
    }
}
"""


def _work(server: FakeServer, step: str, *findings: Finding) -> tuple[Report, str]:
    """Let the repairer work on a step. Returns its report and the telemetry."""
    out = io.StringIO()
    events = EventLog(out, step, 2)
    report = Repairer(ALL_RULES, events).work(StepTask(step, "title", 2, 8, findings), session(server, events))
    return report, out.getvalue()


def test_converts_the_configuration_of_log4j() -> None:
    """The new file has the same appender, pattern and levels, and the old one is gone."""
    server = FakeServer({"web/log4j.properties": LOG4J, "web/A.java": "class A {}\n"})

    report, telemetry = _work(server, "log4j-2")

    assert report.outcome is Outcome.PROPOSED
    assert sorted(server.files) == ["web/A.java", "web/log4j2.properties"]
    lines = server.files["web/log4j2.properties"].splitlines()
    assert "appender.out.type = Console" in lines
    assert "appender.out.layout.pattern = %d %m%n" in lines
    assert "rootLogger.level = info" in lines
    assert "rootLogger.appenderRef.out.ref = out" in lines
    assert lines[-2:] == ["logger.l1.name = org.example", "logger.l1.level = warn"]
    assert server.calls.count("run_build") == 1
    assert '"rule": "log4j-properties"' in telemetry


@pytest.mark.parametrize(
    "line",
    [
        "log4j.appender.out.Threshold=ERROR",
        "log4j.appender.file=org.apache.log4j.FileAppender",
        "log4j.additivity.org.example=false",
        "log4j.logger.org.example=WARN, out",
        "just text",
        "log4j.logger.a=\\",
    ],
)
def test_leaves_a_configuration_that_it_does_not_know(line: str) -> None:
    """Half a translation would lose logs without an error."""
    with pytest.raises(log4j_properties.NotKnown):
        log4j_properties.convert(LOG4J + line + "\n")


def test_writes_the_iso_week_without_a_locale() -> None:
    """The formatter uses the fields of ISO, and nothing of Joda-Time stays."""
    text = joda_formatters.convert(JODA)

    assert "joda" not in text
    assert "IsoFields.WEEK_BASED_YEAR" in text and "IsoFields.WEEK_OF_WEEK_BASED_YEAR" in text
    assert ".appendLiteral('-').appendLiteral('W')" in text
    assert "WEEK.format(LocalDate.parse(date))" in text
    assert "import java.time.temporal.IsoFields;\n" in text
    assert text.count("import java.time.format.DateTimeFormatter;") == 1
    assert joda_formatters.convert(text) == text


def test_repairs_a_class_where_only_the_factory_changed() -> None:
    """The recipe can leave `print` and the pattern of the week without any import of Joda-Time."""
    source = JODA.replace("import org.joda.time.format.ISODateTimeFormat;\n", "").replace(
        "ISODateTimeFormat.weekyearWeek()", "DateTimeFormatter.ofPattern(\"xxxx-'W'ww\").withLocale(Locale.US)"
    )
    server = FakeServer({"web/Weeks.java": source})

    report, _ = _work(server, "java-time")

    assert report.outcome is Outcome.PROPOSED
    assert "WEEK.format(LocalDate.parse(date))" in server.files["web/Weeks.java"]
    assert "ofPattern" not in server.files["web/Weeks.java"]


def test_leaves_the_offset_of_a_time_zone() -> None:
    """In java.time, `xxxx` is an offset. Without a week next to it, it is one here too."""
    source = 'DateTimeFormatter ZONE = DateTimeFormatter.ofPattern("HH:mm xxxx");\n'

    assert joda_formatters.convert(source) == source


def test_translates_only_patterns_that_it_knows() -> None:
    """A pattern with other letters stays, because its meaning can be different."""
    known = joda_formatters.convert("import x;\nvar f = DateTimeFormat.forPattern(\"xxxx-'W'ww\");\n")
    assert known.count("appendLiteral") == 2 and "forPattern" not in known
    for pattern in ("xxxx-ww-e", "yyyy-MM-dd", "xxxx 'open"):
        source = f'var f = DateTimeFormat.forPattern("{pattern}");\n'
        assert joda_formatters.convert(source) == source


POM = """\
<project>
    <dependencies>
        <dependency><groupId>joda-time</groupId><artifactId>joda-time</artifactId></dependency>
        <dependency>
            <groupId>a</groupId>
            <artifactId>b</artifactId>
            <exclusions><exclusion><groupId>joda-time</groupId><artifactId>joda-time</artifactId></exclusion></exclusions>
        </dependency>
    </dependencies>
</project>
"""


def test_removes_a_library_that_nobody_names() -> None:
    """Both rules run in one attempt. The dependency that excludes the library stays as it was."""
    server = FakeServer({"pom.xml": POM, "Weeks.java": JODA})

    report, telemetry = _work(server, "java-time")

    assert report.outcome is Outcome.PROPOSED
    assert server.files["pom.xml"] == "".join(
        line for number, line in enumerate(POM.splitlines(keepends=True)) if number != 2
    )
    assert telemetry.index("joda-formatters") < telemetry.index("unused-library-joda-time")


def test_keeps_a_library_that_somebody_names() -> None:
    """Without it, the code would not compile any more."""
    server = FakeServer({"pom.xml": POM, "A.java": "import org.joda.time.DateTime;\n"})

    report, _ = _work(server, "java-time")

    assert report.outcome is Outcome.GAVE_UP
    assert server.files["pom.xml"] == POM
    assert unused_library.remove(POM, "joda-time", "other") == POM


USERS = """\
class Security {
    void configure(AuthenticationManagerBuilder auth) {
        auth.inMemoryAuthentication().withUser("a").password(parts[0]).roles("X")
                .and().withUser("b").password(read("b)") + "c").roles("X")
                .and().withUser("c").password("{bcrypt}x").roles("X");
    }
}
"""


def test_says_that_a_password_is_not_encoded() -> None:
    """Only what has no prefix gets one, and the reviewer learns about it."""
    server = FakeServer({"Security.java": USERS})

    report, _ = _work(server, "spring-5.3")

    text = server.files["Security.java"]
    assert '.password("{noop}" + parts[0])' in text
    assert '.password("{noop}" + (read("b)") + "c"))' in text
    assert '.password("{bcrypt}x")' in text
    assert "still are not" in report.diagnosis


@pytest.mark.parametrize(
    "source",
    [
        'class A { void a() { user.password("x"); } }\n',
        "class A { void a() { auth.inMemoryAuthentication().withUser(n).password(p + ')').roles(r); } }\n",
        "class A { void a() { auth.inMemoryAuthentication().withUser(n).password(p",
    ],
)
def test_leaves_other_passwords(source: str) -> None:
    """Other methods with the name, and code that is too hard to read."""
    assert plain_passwords.convert(source) == source


def test_leaves_an_application_with_an_encoder() -> None:
    """There the stored passwords are encoded, and the prefix would break them."""
    server = FakeServer({"Security.java": USERS, "Beans.java": "@Bean PasswordEncoder encoder() {}\n"})

    report, _ = _work(server, "spring-5.3")

    assert report.outcome is Outcome.GAVE_UP


def test_gives_up_when_no_rule_changes_anything() -> None:
    """The person gets the findings, and no build runs for nothing."""
    server = FakeServer({"A.java": "class A {}\n"})

    report, _ = _work(server, "java-25", Finding("A.java", "java.lang.SecurityManager"))

    assert report.outcome is Outcome.GAVE_UP
    assert "java.lang.SecurityManager in A.java" in report.diagnosis
    assert server.calls == []


def test_a_refused_patch_is_not_a_proposal() -> None:
    """The fake server refuses a diff with an assertion, as the real one does for a weaker test."""
    server = FakeServer({"T.java": JODA.replace("class Weeks", "class Weeks /* assert */")})

    report, _ = _work(server, "java-time")

    assert report.outcome is Outcome.GAVE_UP


def test_writes_diffs_for_new_and_deleted_files() -> None:
    """The names are the ones that git uses."""
    diff = unified_diff({"a": "1\n"}, {"a": None, "b": "2\n"})

    assert "--- a/a\n+++ /dev/null\n" in diff
    assert "--- /dev/null\n+++ b/b\n" in diff


def test_adds_the_import_that_the_recipe_left_out() -> None:
    """The import goes to its alphabetical place, and the rest of the class stays the same."""
    use = "class A {\n    String a = Base64.getEncoder().encodeToString(new byte[0]);\n}\n"
    head = "package a;\n\nimport java.security.MessageDigest;\n"
    server = FakeServer({"A.java": f"{head}import org.b.C;\n\n{use}", "B.java": f"package a;\n\n{use}"})

    report, _ = _work(server, "java-11")

    assert report.outcome is Outcome.PROPOSED
    assert server.files["A.java"] == f"{head}import java.util.Base64;\nimport org.b.C;\n\n{use}"
    assert server.files["B.java"] == f"package a;\n\nimport java.util.Base64;\n\n{use}"


@pytest.mark.parametrize(
    "known",
    [
        "import java.util.Base64;",
        "import org.apache.commons.codec.binary.Base64;",
        "import java.util.*;",
        "class Base64 {}",
    ],
)
def test_leaves_a_name_that_can_come_from_somewhere_else(known: str) -> None:
    """With an import or a class of that name, a second import would be wrong."""
    source = f"package a;\n\n{known}\n\nclass A {{ Object a = Base64.getEncoder(); }}\n"
    assert base64_import.convert(source) == source
