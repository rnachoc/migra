-- The pull request of each step that passed the gate (ADR 0017).

CREATE TABLE pull_request (
    run_id    uuid NOT NULL,
    step_id   text NOT NULL,
    number    bigint NOT NULL,
    opened_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (run_id, step_id),
    FOREIGN KEY (run_id, step_id) REFERENCES run_step (run_id, step_id)
);
