CREATE DATABASE IF NOT EXISTS steadystate;
USE steadystate;

CREATE TABLE IF NOT EXISTS job_runs (
    run_id     VARCHAR(32) PRIMARY KEY,
    job_name   VARCHAR(100) NOT NULL,
    status     VARCHAR(20) NOT NULL,
    started_at BIGINT,
    ended_at   BIGINT
);

CREATE TABLE IF NOT EXISTS step_runs (
    run_id     VARCHAR(32),
    step_id    VARCHAR(100),
    status     VARCHAR(20) NOT NULL,
    attempts   INT,
    started_at BIGINT,
    ended_at   BIGINT,
    last_error VARCHAR(500),
    PRIMARY KEY (run_id, step_id),
    FOREIGN KEY (run_id) REFERENCES job_runs(run_id) ON DELETE CASCADE
);
