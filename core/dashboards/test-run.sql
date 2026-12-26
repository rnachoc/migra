-- A run for core/dashboards-test.sh. The numbers are made up.
-- Author: Ignacio Rodriguez Caro
INSERT INTO run (id, target, status, started_by, created_at)
VALUES ('00000000-0000-0000-0000-000000000001', 'test-app', 'RUNNING', 'somebody', '2026-01-01T10:00:00Z');
INSERT INTO run_step (run_id, step_id, position, java_before, java_after, depends_on, status)
SELECT '00000000-0000-0000-0000-000000000001', step, position, 8, 8, '', status
FROM (VALUES ('first', 0, 'READY'), ('second', 1, 'ESCALATED'), ('third', 2, 'BLOCKED')) AS s (step, position, status);
INSERT INTO gate_decision (run_id, step_id, attempt, outcome, facts, findings, rules_sha256, decided_at)
SELECT '00000000-0000-0000-0000-000000000001', step, attempt, outcome, facts::jsonb, findings::jsonb, '0', decided::timestamptz
FROM (VALUES
    ('first', 1, 'RETRY', '{"tests.run": 1}', '[{"rule": "builds", "measured": true}, {"rule": "tests-pass", "measured": false}]', '2026-01-01T10:01:00Z'),
    ('first', 2, 'OPEN_PR', '{"agent.tokens": 1000, "agent.micro_usd": 250000}', '[]', '2026-01-01T10:03:00Z'),
    ('second', 1, 'ESCALATE', '{"agent.tokens": 500, "cheats.blocked": 2}', '[{"rule": "builds", "measured": true}]',
        '2026-01-01T10:04:00Z')) AS d (step, attempt, outcome, facts, findings, decided);
INSERT INTO pull_request (run_id, step_id, number) VALUES ('00000000-0000-0000-0000-000000000001', 'first', 7);
