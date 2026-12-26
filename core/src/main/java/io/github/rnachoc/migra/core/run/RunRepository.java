package io.github.rnachoc.migra.core.run;

import io.github.rnachoc.migra.core.gate.Decision;
import io.github.rnachoc.migra.core.gate.Facts;
import io.github.rnachoc.migra.core.gate.Finding;
import io.github.rnachoc.migra.core.gate.Outcome;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads and writes runs, their steps and the decisions of the gate.
 *
 * @author Ignacio Rodriguez Caro
 */
@Repository
class RunRepository {

    private static final String RUN_COLUMNS = "id, target, status, started_by, created_at, finished_at";

    private final JdbcClient jdbc;
    private final JsonMapper json;

    /** Spring passes the parts. */
    RunRepository(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    /** Stores a new run with its steps. */
    void insert(UUID id, String target, String startedBy, List<PlannedStep> steps) {
        jdbc.sql("INSERT INTO run (id, target, status, started_by) VALUES (?, ?, ?, ?)")
                .params(id, target, RunStatus.RUNNING.name(), startedBy).update();
        for (int position = 0; position < steps.size(); position++) {
            PlannedStep step = steps.get(position);
            jdbc.sql("""
                    INSERT INTO run_step (run_id, step_id, position, java_before, java_after, depends_on, status)
                    VALUES (?, ?, ?, ?, ?, ?, ?)""")
                    .params(id, step.id(), position, step.javaBefore(), step.javaAfter(),
                            String.join(",", step.dependsOn()), StepStatus.WAITING.name())
                    .update();
        }
    }

    /** Ends a run that is still on its way. Returns false if it had already ended. */
    boolean finish(UUID id, RunStatus status) {
        return jdbc.sql("UPDATE run SET status = ?, finished_at = now() WHERE id = ? AND status = ?")
                .params(status.name(), id, RunStatus.RUNNING.name()).update() == 1;
    }

    /** Changes the status of a step. Returns false if it had that status. */
    boolean updateStep(UUID run, String step, StepStatus status) {
        return jdbc.sql("UPDATE run_step SET status = ? WHERE run_id = ? AND step_id = ? AND status <> ?")
                .params(status.name(), run, step, status.name()).update() == 1;
    }

    /** Stores a decision. */
    void insertDecision(UUID run, String step, int attempt, Facts facts, Decision decision) {
        jdbc.sql("""
                INSERT INTO gate_decision (run_id, step_id, attempt, outcome, facts, findings, rules_sha256)
                VALUES (?, ?, ?, ?, ?::jsonb, ?::jsonb, ?)""")
                .params(run, step, attempt, decision.outcome().name(), json.writeValueAsString(facts.values()),
                        json.writeValueAsString(decision.findings()), decision.rulesSha256())
                .update();
    }

    /** Stores the pull request of a step. Returns false if it has one. */
    boolean insertPullRequest(UUID run, String step, long number) {
        return jdbc.sql("INSERT INTO pull_request (run_id, step_id, number) VALUES (?, ?, ?) ON CONFLICT DO NOTHING")
                .params(run, step, number).update() == 1;
    }

    /** Returns the decision about an attempt, if the gate has decided. */
    Optional<Decision> findDecision(UUID run, String step, int attempt) {
        return jdbc.sql("SELECT * FROM gate_decision WHERE run_id = ? AND step_id = ? AND attempt = ?")
                .params(run, step, attempt).query((row, number) -> attempt(row)).optional()
                .map(found -> new Decision(found.outcome(), found.findings(), found.rulesSha256()));
    }

    /** Returns the newest runs. */
    List<Run> findRuns(int limit) {
        return jdbc.sql("SELECT " + RUN_COLUMNS + " FROM run ORDER BY created_at DESC, id LIMIT ?").param(limit)
                .query(RunRepository::run).list();
    }

    /** Returns a run. */
    Optional<Run> findRun(UUID id) {
        return jdbc.sql("SELECT " + RUN_COLUMNS + " FROM run WHERE id = ?").param(id)
                .query(RunRepository::run).optional();
    }

    /** Returns the steps of a run with their decisions, in the order of the plan. */
    List<RunStep> findSteps(UUID run) {
        Map<String, List<RunStep.Attempt>> decisions = jdbc
                .sql("SELECT * FROM gate_decision WHERE run_id = ? ORDER BY attempt").param(run)
                .query((row, number) -> Map.entry(row.getString("step_id"), attempt(row))).list().stream()
                .collect(Collectors.groupingBy(Map.Entry::getKey,
                        Collectors.mapping(Map.Entry::getValue,
                                Collectors.toList())));
        return jdbc.sql("""
                SELECT run_step.*, pull_request.number FROM run_step LEFT JOIN pull_request USING (run_id, step_id)
                WHERE run_id = ? ORDER BY position""").param(run)
                .query((row, number) -> new RunStep(plan(row), StepStatus.valueOf(row.getString("status")),
                        decisions.getOrDefault(row.getString("step_id"), List.of()),
                        row.getObject("number", Long.class)))
                .list();
    }

    /** Reads a row of {@code run}. */
    private static Run run(ResultSet row, int number) throws SQLException {
        OffsetDateTime finished = row.getObject("finished_at", OffsetDateTime.class);
        return new Run(row.getObject("id", UUID.class), row.getString("target"),
                RunStatus.valueOf(row.getString("status")), row.getString("started_by"),
                row.getObject("created_at", OffsetDateTime.class).toInstant(),
                finished == null ? null : finished.toInstant());
    }

    /** Reads what the plan says from a row of {@code run_step}. */
    private static PlannedStep plan(ResultSet row) throws SQLException {
        String before = row.getString("depends_on");
        return new PlannedStep(row.getString("step_id"), row.getInt("java_before"), row.getInt("java_after"),
                before.isEmpty() ? List.of() : List.of(before.split(",")));
    }

    /** Reads a row of {@code gate_decision}. */
    private RunStep.Attempt attempt(ResultSet row) throws SQLException {
        return new RunStep.Attempt(row.getInt("attempt"), Outcome.valueOf(row.getString("outcome")),
                json.readValue(row.getString("facts"), new TypeReference<Map<String, Long>>() { }),
                json.readValue(row.getString("findings"), new TypeReference<List<Finding>>() { }),
                row.getString("rules_sha256"));
    }
}
