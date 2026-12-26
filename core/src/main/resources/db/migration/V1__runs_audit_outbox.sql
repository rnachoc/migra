-- Runs, steps and gate decisions, the audit log and the outbox (ADR 0015).

CREATE TABLE run (
    id          uuid PRIMARY KEY,
    target      text NOT NULL,
    status      text NOT NULL,
    started_by  text NOT NULL,
    created_at  timestamptz NOT NULL DEFAULT now(),
    finished_at timestamptz
);

CREATE TABLE run_step (
    run_id      uuid NOT NULL REFERENCES run (id),
    step_id     text NOT NULL,
    position    int  NOT NULL,
    java_before int  NOT NULL,
    java_after  int  NOT NULL,
    depends_on  text NOT NULL,
    status      text NOT NULL,
    PRIMARY KEY (run_id, step_id),
    UNIQUE (run_id, position)
);

CREATE TABLE gate_decision (
    run_id       uuid NOT NULL,
    step_id      text NOT NULL,
    attempt      int  NOT NULL,
    outcome      text NOT NULL,
    facts        jsonb NOT NULL,
    findings     jsonb NOT NULL,
    rules_sha256 text NOT NULL,
    decided_at   timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (run_id, step_id, attempt),
    FOREIGN KEY (run_id, step_id) REFERENCES run_step (run_id, step_id)
);

-- Every column that the hash covers is text, so that another program can compute it without knowing about types.
CREATE TABLE audit_log (
    seq         bigint PRIMARY KEY,
    recorded_at text NOT NULL,
    actor       text NOT NULL,
    type        text NOT NULL,
    subject     text NOT NULL,
    payload     text NOT NULL,
    prev_hash   text NOT NULL,
    hash        text NOT NULL UNIQUE
);
CREATE INDEX audit_log_subject ON audit_log (subject, seq);

CREATE FUNCTION refuse_audit_change() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'the audit log is append-only';
END
$$;
CREATE TRIGGER audit_log_append_only BEFORE UPDATE OR DELETE OR TRUNCATE ON audit_log
    FOR EACH STATEMENT EXECUTE FUNCTION refuse_audit_change();

CREATE TABLE outbox (
    id           uuid PRIMARY KEY,
    position     bigint GENERATED ALWAYS AS IDENTITY,
    topic        text NOT NULL,
    message_key  text NOT NULL,
    payload      text NOT NULL,
    created_at   timestamptz NOT NULL DEFAULT now(),
    published_at timestamptz
);
CREATE INDEX outbox_waiting ON outbox (position) WHERE published_at IS NULL;
