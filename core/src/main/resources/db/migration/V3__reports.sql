-- What a dashboard may read (ADR 0020). The reader of core/dashboards/reader.sql gets these views and no table, so it
-- never sees keys, the audit log or who started a run.

CREATE SCHEMA report;

CREATE VIEW report.run AS
SELECT id::text AS run, target, status, created_at, finished_at FROM run;

CREATE VIEW report.attempt AS
SELECT d.run_id::text AS run, s.position, d.step_id AS step, d.attempt, d.outcome, d.decided_at,
       -- Migra works on one attempt at a time, so an attempt takes the time since the decision before it.
       d.decided_at - COALESCE(lag(d.decided_at) OVER (PARTITION BY d.run_id ORDER BY d.decided_at), r.created_at)
           AS duration,
       (d.facts ->> 'agent.tokens')::bigint AS tokens,
       -- Only a conversation with a model that came to its end has a price.
       (d.facts ->> 'agent.micro_usd')::bigint / 1000000.0 AS usd,
       (d.facts ->> 'agent.tool_calls')::bigint AS tool_calls,
       COALESCE((d.facts ->> 'cheats.blocked')::bigint, 0) AS cheats_blocked
FROM gate_decision d
JOIN run r ON r.id = d.run_id
JOIN run_step s ON s.run_id = d.run_id AND s.step_id = d.step_id;

-- Only what was measured. After a build that fails, most rules cannot be checked, and they did not break.
CREATE VIEW report.broken_rule AS
SELECT d.run_id::text AS run, d.step_id AS step, d.attempt, finding ->> 'rule' AS rule
FROM gate_decision d CROSS JOIN LATERAL jsonb_array_elements(d.findings) AS finding
WHERE (finding ->> 'measured')::boolean;

CREATE VIEW report.step AS
SELECT s.run_id::text AS run, s.position, s.step_id AS step, s.status, p.number AS pull_request,
       (SELECT count(*) FROM gate_decision d WHERE d.run_id = s.run_id AND d.step_id = s.step_id) AS attempts
FROM run_step s LEFT JOIN pull_request p ON p.run_id = s.run_id AND p.step_id = s.step_id;
