<h1 align="center">SteadyState</h1>

<p align="center">
  <b>A dependency-aware job orchestrator for the JVM, with parallel execution, bounded retries, enforced timeouts and resumable runs.</b>
</p>

<p align="center">
  <img alt="Java SE 8+" src="https://img.shields.io/badge/Java-SE%208%2B-ED8B00?style=flat-square&logo=openjdk&logoColor=white">
  <img alt="MySQL 8+" src="https://img.shields.io/badge/MySQL-8%2B-4479A1?style=flat-square&logo=mysql&logoColor=white">
</p>

---

## Overview

SteadyState executes multi-step jobs in which each step declares the steps it depends on. The set of steps forms a directed acyclic graph, and the engine uses that graph to decide what can run now, what has to wait, and what can no longer run at all. Independent branches execute concurrently on a pool of worker threads, while the steps that join them wait for every prerequisite to finish.

What distinguishes it from a script that simply calls tasks in sequence is how it behaves when something goes wrong. Each attempt has a deadline and is interrupted when the deadline passes. A failed attempt is retried according to a configurable policy. When a step fails for good, a failure policy decides whether only its downstream steps are skipped or the whole run is wound down. Every state change is recorded, either in MySQL through JDBC or in memory if no database is configured, and a run that was interrupted can be resumed without repeating the work that had already succeeded.

The project is written in plain Java with no framework. The only external dependency is the MySQL JDBC driver, and it is needed only when you choose to persist runs to MySQL.

---

## A worked example

Consider a small telemetry pipeline of five steps. It is described in a plain CSV file, `data/sample_pipeline.csv`, with one step per line and the prerequisites listed in the last column:

```csv
# step_id,type,param,retries,timeout_sec,depends_on
ingest_sensors,SLEEP,200,1,5,
clean_metrics,SLEEP,250,1,5,ingest_sensors
calc_factorial,COMPUTE,12,1,5,ingest_sensors
verify_node,FAULTY,0.0,2,5,clean_metrics;calc_factorial
publish_summary,SLEEP,150,1,5,verify_node
```

From that file SteadyState builds the following graph:

```mermaid
flowchart LR
    A["ingest_sensors<br/>SLEEP 200 ms"] --> B["clean_metrics<br/>SLEEP 250 ms"]
    A --> C["calc_factorial<br/>COMPUTE 12!"]
    B --> D["verify_node<br/>FAULTY, 2 retries"]
    C --> D
    D --> E["publish_summary<br/>SLEEP 150 ms"]

    classDef root fill:#dbeafe,stroke:#2563eb,color:#0f172a,stroke-width:2px
    classDef parallel fill:#ede9fe,stroke:#7c3aed,color:#0f172a,stroke-width:2px
    classDef guard fill:#fef3c7,stroke:#d97706,color:#0f172a,stroke-width:2px
    classDef done fill:#dcfce7,stroke:#16a34a,color:#0f172a,stroke-width:2px

    class A root
    class B,C parallel
    class D guard
    class E done
```

Before any step runs, the graph is validated: it must contain at least one step, step ids must be unique, every prerequisite must refer to a step that exists, no step may depend on itself, and there must be no cycle. A job that fails any of these checks is rejected with a message that names the problem.

Execution then proceeds as the graph allows. `ingest_sensors` has no prerequisites, so it starts first. When it completes, both `clean_metrics` and `calc_factorial` become eligible at the same moment and are picked up by different workers. `verify_node` depends on both, so it is released only when the second of them finishes. If `verify_node` fails, it is retried up to twice. If an attempt runs past its five-second limit, it is interrupted and counted as a failure like any other.

A complete run produces a live event log followed by a summary table. The timings below are from one execution and will vary slightly on your machine:

```text
[+    0ms] RUN_STARTED           -                  Starting sample_pipeline (RUN-2)
[+    0ms] STEP_STARTED          ingest_sensors     started on Worker-1
[+  201ms] STEP_SUCCEEDED        ingest_sensors     ingest_sensors completed (200 ms)
[+  201ms] STEP_STARTED          calc_factorial     started on Worker-1
[+  202ms] STEP_STARTED          clean_metrics      started on Worker-2
[+  202ms] STEP_SUCCEEDED        calc_factorial     factorial(12) = 479001600 (0 ms)
[+  452ms] STEP_SUCCEEDED        clean_metrics      clean_metrics completed (250 ms)
[+  453ms] STEP_STARTED          verify_node        started on Worker-3
[+  454ms] STEP_SUCCEEDED        verify_node        verify_node succeeded (1 ms)
[+  454ms] STEP_STARTED          publish_summary    started on Worker-3
[+  604ms] STEP_SUCCEEDED        publish_summary    publish_summary completed (150 ms)
[+  605ms] RUN_FINISHED          -                  Finished RUN-2 with status SUCCEEDED

==== REPORT: sample_pipeline (RUN-2) ====
STEP                STATUS      ATTEMPTS  LAST ERROR
ingest_sensors      SUCCEEDED   1         -
clean_metrics       SUCCEEDED   1         -
calc_factorial      SUCCEEDED   1         -
verify_node         SUCCEEDED   1         -
publish_summary     SUCCEEDED   1         -
Result: SUCCEEDED | succeeded 5, failed 0, skipped 0 | attempts 5 | 605 ms
```

The two lines at `+201ms` and `+202ms` are the point of the example: `calc_factorial` and `clean_metrics` started within a millisecond of each other, on separate worker threads.

---

## Capabilities

### Validation before execution

Graph validation runs once, up front, using Kahn's topological sort, which takes time proportional to the number of steps plus the number of dependencies. Because it runs before the first thread starts, a malformed job never produces a partial run, and a circular dependency is reported with the steps that form it, for example `circular dependency among: [a, b]`.

### Parallel execution

Steps whose prerequisites have all succeeded are placed in a thread-safe priority queue, and a pool of worker threads takes them from it. When the queue is empty the workers sleep and are woken as soon as a step becomes ready, so there is no polling. The order in which simultaneously ready steps are started is a pluggable strategy: alphabetical by step id, or shortest timeout first.

### Retries and timeouts

Each attempt of a step runs on its own daemon thread, and the worker waits for that thread for at most the step's timeout. If the deadline passes, the attempt is interrupted and recorded as a timeout failure. A failed attempt is then retried until the step's retry limit is reached, using one of two policies: a fixed delay between attempts, or an exponential backoff in which the delay grows with each failure.

### Containing failures

When a step has used up its retries, a failure policy decides what happens to the rest of the run. `SkipDependents` marks only the steps that depend, directly or indirectly, on the failed step as skipped, so unrelated branches continue and finish. `FailFast` marks every step that has not yet started as skipped and lets the steps that are already running complete.

### Persistence with an automatic fallback

Runs and step records are stored behind a single `RunDAO` interface. When a MySQL connection is configured and reachable, `JdbcRunDAO` writes through `PreparedStatement`s inside transactions, so a run is never left half saved. When it is not, the application starts with `InMemoryRunDAO` instead, and the menu header shows which of the two is active. The rest of the program does not know or care which one it is talking to.

### Resuming an interrupted run

Progress is checkpointed while a run is in flight. If the process stops partway through, the run can be resumed from the menu by its id. Steps that already succeeded are not executed again, steps that were marked as running when the process stopped are returned to the waiting state, and the engine carries on with what remains.

### Pipelines as data

Jobs can be defined in CSV files instead of Java code. The loader validates the file before anything executes. Structural mistakes in a row, such as the wrong number of columns, a malformed number or an unknown step type, are reported with the line they occur on, and dependency problems are reported by naming the steps involved. A typo in a pipeline file therefore produces a precise message and never a half-executed run.

### Reports and analytics

Any run can be printed as an aligned table and exported to CSV, as a single run's steps or as the whole run history. A separate analytics view, built with the Streams API, summarises the history: totals and pass rates, the distinct pipelines seen, the slowest runs, and a filter for failed or partially failed runs.

---

## Architecture

### Layers

```mermaid
flowchart TB
    main["main<br/>starts the application and wires storage"] --> app["app<br/>menu, reports and demo pipelines"]
    main --> engine["engine<br/>schedules and runs jobs"]
    main --> io["io<br/>CSV files and the database"]
    app --> engine
    app --> io
    app --> steps["steps<br/>tasks and the retry, failure and ordering rules"]
    engine --> steps
    io --> steps
    engine --> core["core<br/>jobs, steps, runs and the dependency graph"]
    steps --> core
    io --> core

    classDef entry fill:#e0e7ff,stroke:#4338ca,color:#0f172a,stroke-width:2px
    classDef ui fill:#e0f2fe,stroke:#0284c7,color:#0f172a,stroke-width:2px
    classDef eng fill:#dcfce7,stroke:#16a34a,color:#0f172a,stroke-width:2px
    classDef ioCls fill:#fef3c7,stroke:#d97706,color:#0f172a,stroke-width:2px
    classDef stepsCls fill:#ede9fe,stroke:#7c3aed,color:#0f172a,stroke-width:2px
    classDef coreCls fill:#f1f5f9,stroke:#334155,color:#0f172a,stroke-width:2px

    class main entry
    class app ui
    class engine eng
    class io ioCls
    class steps stepsCls
    class core coreCls
```

Each layer depends only on the layers beneath it, and `core` depends on nothing. The engine is written against interfaces (`Step`, `RetryPolicy`, `FailurePolicy`, `SchedulingStrategy`, `RunDAO`, `RunListener`) and never against the concrete classes that implement them. That separation is what allows in-memory and MySQL storage to be interchangeable, and it is why a new retry rule is a new class and not a change to the engine.

### How a run executes

```mermaid
flowchart TD
    A([Select a pipeline]) --> B{Is the graph valid?}
    B -- No --> X[Reject it with a descriptive error]
    B -- Yes --> C[Queue every step that has no prerequisites]
    C --> D[Workers take ready steps and run them in parallel]
    D --> E{Finished before its timeout?}
    E -- Yes --> F[Mark it succeeded and release the steps waiting on it]
    E -- No --> G{Retries remaining?}
    G -- Yes --> H[Apply the retry delay]
    H --> D
    G -- No --> I[Mark it failed and apply the failure policy]
    F --> J{Is every step in a final state?}
    I --> J
    J -- No --> D
    J -- Yes --> K([Report, save and optionally export the run])

    classDef term fill:#dcfce7,stroke:#16a34a,color:#0f172a,stroke-width:2px
    classDef decision fill:#fef3c7,stroke:#d97706,color:#0f172a,stroke-width:2px
    classDef work fill:#dbeafe,stroke:#2563eb,color:#0f172a,stroke-width:2px
    classDef ok fill:#dcfce7,stroke:#15803d,color:#0f172a,stroke-width:2px
    classDef retry fill:#ede9fe,stroke:#7c3aed,color:#0f172a,stroke-width:2px
    classDef fail fill:#fee2e2,stroke:#dc2626,color:#0f172a,stroke-width:2px

    class A,K term
    class B,E,G,J decision
    class C,D work
    class F ok
    class H retry
    class X,I fail
```

### Concurrency model

All step transitions and unfinished-prerequisite counts go through a single class, `RunState`, whose methods are synchronized on one monitor lock. Because `StepRun` and `JobRun` accessors are also synchronized for safe cross-thread checkpointing, `RunState` updates `StepRun` strictly in one consistent lock order (`RunState` → `StepRun`, never reversed) and never acquires `ReadyQueue`, `RunDAO`, or `RunListener` locks while holding its own monitor, so lock ordering cannot cause a deadlock.

Slow work is deliberately kept outside that lock. Writing a checkpoint to the database can take milliseconds, and a worker that did so while holding the lock would stall every other worker. Checkpoints are therefore written after the state change has been applied and the lock released.

`ReadyQueue` is a monitor built on `wait()` and `notifyAll()`. Workers block on it when there is nothing to do and are signalled when a step becomes ready.

### The life of a step

Every step is in exactly one of five states, and the transitions between them are fixed. A transition outside this diagram is treated as a programming error and raises an exception, which means a step can never silently end up in an inconsistent state.

```mermaid
stateDiagram-v2
    classDef pending fill:#f1f5f9,stroke:#475569,color:#0f172a,stroke-width:2px
    classDef running fill:#dbeafe,stroke:#2563eb,color:#0f172a,stroke-width:2px
    classDef ok fill:#dcfce7,stroke:#16a34a,color:#0f172a,stroke-width:2px
    classDef fail fill:#fee2e2,stroke:#dc2626,color:#0f172a,stroke-width:2px
    classDef skip fill:#fef3c7,stroke:#d97706,color:#0f172a,stroke-width:2px

    [*] --> PENDING
    PENDING --> RUNNING : a worker claims it
    PENDING --> SKIPPED : a prerequisite failed
    RUNNING --> SUCCEEDED : finished before the timeout
    RUNNING --> FAILED : retries used up
    RUNNING --> PENDING : crash recovery only
    SUCCEEDED --> [*]
    FAILED --> [*]
    SKIPPED --> [*]

    class PENDING pending
    class RUNNING running
    class SUCCEEDED ok
    class FAILED fail
    class SKIPPED skip
```

### Choosing the storage

```mermaid
flowchart LR
    S([Start the application]) --> P{MySQL configured and reachable?}
    P -- Yes --> M[(MySQL<br/>job_runs and step_runs)]
    P -- No --> N[(In memory)]
    M --> O["Menu header: MySQL ONLINE"]
    N --> Q["Menu header: OFFLINE FALLBACK"]

    classDef base fill:#f1f5f9,stroke:#475569,color:#0f172a,stroke-width:2px
    classDef decision fill:#fef3c7,stroke:#d97706,color:#0f172a,stroke-width:2px
    classDef online fill:#dcfce7,stroke:#16a34a,color:#0f172a,stroke-width:2px
    classDef offline fill:#dbeafe,stroke:#2563eb,color:#0f172a,stroke-width:2px

    class S base
    class P decision
    class M,O online
    class N,Q offline
```

---

## Project structure

```text
steady-state/
├── config/
│   └── .env.example                 Template for the MySQL settings
├── data/
│   └── sample_pipeline.csv          The five-step example pipeline
├── lib/
│   └── mysql-connector-j-9.7.0.jar  MySQL driver, required only for MySQL mode
├── sql/
│   └── schema.sql                   Creates the database and its two tables
├── src/
│   ├── core/                        Domain model, with no dependencies on other packages
│   │   ├── DependencyGraph.java     Prerequisite and dependent maps, cycle detection, traversal
│   │   ├── Job.java                 A named, ordered collection of step definitions
│   │   ├── JobRun.java              The record of one execution of a job
│   │   ├── Repository.java          Generic create, read, update and delete contract
│   │   ├── RunDAO.java              Persistence contract for runs
│   │   ├── RunEvent.java            An immutable record of something that happened in a run
│   │   ├── RunListener.java         Callback interface for run events
│   │   ├── SteadyStateException.java  The project's checked exceptions
│   │   ├── Step.java                The contract every executable task implements
│   │   ├── StepDefinition.java      A step as authored: id, task, prerequisites, retries, timeout
│   │   ├── StepRun.java             The record of one step within one run
│   │   └── StepStatus.java          The five states and the legal transitions between them
│   ├── steps/                       Task implementations and the rules around them
│   │   ├── AbstractStep.java        Shared timing and result handling around doWork()
│   │   ├── SleepStep.java           Simulates I/O and responds cleanly to interruption
│   │   ├── ComputeStep.java         A CPU-bound factorial calculation
│   │   ├── FaultyStep.java          Fails with a configurable probability, for exercising retries
│   │   ├── RetryPolicy.java         Fixed delay and exponential backoff
│   │   ├── FailurePolicy.java       SkipDependents and FailFast
│   │   └── SchedulingStrategy.java  Ordering of simultaneously ready steps
│   ├── engine/                      Scheduling, execution and recovery
│   │   ├── JobEngine.java           Worker pool, attempt timeouts, retries, checkpoints and resume
│   │   ├── RunState.java            The single lock-protected owner of step state
│   │   ├── ReadyQueue.java          Producer-consumer queue of steps that are ready to run
│   │   └── RaceConditionDemo.java   A live comparison of an unsynchronized and a synchronized counter
│   ├── io/                          Files and databases
│   │   ├── CsvJobLoader.java        Parses and validates pipelines from CSV
│   │   ├── CsvReportExporter.java   Exports run histories and step tables to CSV
│   │   ├── DBConnection.java        Reads connection settings, opens connections, initialises the schema
│   │   ├── JdbcRunDAO.java          MySQL persistence with prepared statements and transactions
│   │   └── InMemoryRunDAO.java      Thread-safe in-memory persistence
│   ├── app/                         User-facing code
│   │   ├── ConsoleMenu.java         The interactive menu
│   │   ├── ConsoleRunListener.java  Prints timestamped event lines as a run progresses
│   │   ├── ReportFormatter.java     Contract for turning a run into text
│   │   ├── PlainTextReportFormatter.java    The aligned report table
│   │   ├── StreamAnalyticsFormatter.java    Cross-run analytics built with streams
│   │   └── SampleJobs.java          Built-in demonstration pipelines
│   └── main/
│       └── SteadyStateApplication.java      Startup wiring and storage selection
└── test/
    ├── PolicyCheck.java             Retry, failure and scheduling rules
    ├── EngineTest.java              End-to-end runs: parallelism, timeouts, retries and resume
    └── Phase2Test.java              CSV loading and export, analytics, resume and storage
```

The packages follow the dependency direction shown in the architecture diagram. `core` holds the vocabulary of the system and nothing else. `steps` adds the actual work and the policies that govern it. `engine` is the only place where threads are created and coordinated. `io` is where the program meets the outside world, whether that is a CSV file or a database, and `app` is the only place that talks to the person at the keyboard.

---

## Getting started

### Requirements

- Java SE 8 or newer (tested on Java 21 LTS). You can check what you have with `java -version` and `javac -version`.
- MySQL 8 or newer, if you want runs persisted to a database. This is optional. Without it the application runs entirely in memory.

### Build, test and run

All commands are run from the project root, the folder that contains `src`, `data` and `lib`.

**macOS and Linux**

```bash
# Compile the application and the tests
rm -rf out && mkdir -p out
javac -Xlint:all -Xlint:-serial -cp "lib/*" -d out src/*/*.java test/*.java

# Run the three test suites
java -cp "out:lib/*" PolicyCheck
java -cp "out:lib/*" EngineTest
java -cp "out:lib/*" Phase2Test

# Start the application
java -cp "out:lib/*" main.SteadyStateApplication
```

**Windows (PowerShell)**

```powershell
# Compile the application and the tests
Remove-Item -Recurse -Force out -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force -Path out | Out-Null
$sources = Get-ChildItem -Path src, test -Recurse -Filter *.java | Select-Object -ExpandProperty FullName
javac -Xlint:all -Xlint:-serial -cp "lib/*" -d out $sources

# Run the three test suites
java -cp "out;lib/*" PolicyCheck
java -cp "out;lib/*" EngineTest
java -cp "out;lib/*" Phase2Test

# Start the application
java -cp "out;lib/*" main.SteadyStateApplication
```

The build writes compiled classes to `out/`, and CSV exports are written to `reports/`. Both folders are generated locally and are excluded from version control.

### Enabling MySQL persistence

This step is optional. If you skip it, the application starts in offline mode and keeps its history in memory.

First create the database and its tables from the provided script:

```sql
SOURCE sql/schema.sql;
```

Then copy `config/.env.example` to `config/database.properties` and enter your own connection details. The properties file is excluded from version control, so your credentials stay on your machine.

```properties
db.url=jdbc:mysql://localhost:3306/steadystate
db.user=root
db.password=your_mysql_password
```

On the next start the application tries to connect. If it succeeds, the menu header reads `[MySQL ONLINE]`. If it does not, you will see a short notice and the header reads `[OFFLINE FALLBACK]`. Both are supported modes of operation.

---

## Using the application

The application is driven by a numbered menu. Enter a number and press Return.

| # | Option | Description |
|---|---|---|
| 1 | Run Cold-Chain Pipeline | A five-step job in which two steps run side by side before a joining step |
| 2 | Run Flaky Pipeline | Steps that fail at random, which makes the retry behaviour visible |
| 3 | Run Hanging Pipeline | A step that exceeds its timeout, is interrupted, and has its dependents skipped |
| 4 | Test Cyclic Job Rejection | A job containing a dependency loop, rejected during validation |
| 5 | Load & Run Pipeline from CSV | Runs `data/sample_pipeline.csv`, or any CSV file whose path you enter |
| 6 | List / Search / Resume / Delete Past Runs | Browse the stored history, and resume an interrupted run by its id |
| 7 | View Run Report & Export CSV | Prints a run's table and writes step and history CSV files to `reports/` |
| 8 | View Stream Analytics Dashboard | Totals, distinct pipelines, slowest runs and a filter for failed runs |
| 9 | Run Race Condition Demo & DB Metadata | An unsafe and a safe counter side by side, plus database metadata |
| 10 | Exit | Leaves the application |

A rejected job (option 4) looks like this:

```text
Job rejected: circular dependency among: [a, b]
```

---

## Defining your own pipelines

A pipeline file has six comma-separated columns. Blank lines and lines beginning with `#` are ignored.

```text
step_id,type,param,retries,timeout_sec,depends_on
```

| Column | Description | Example |
|---|---|---|
| `step_id` | A unique name for the step | `ingest_sensors` |
| `type` | The kind of work: `SLEEP`, `COMPUTE` or `FAULTY` | `COMPUTE` |
| `param` | For `SLEEP`, the delay in milliseconds. For `COMPUTE`, the number `n` whose factorial is calculated. For `FAULTY`, the probability of failure between `0.0` and `1.0` | `12` |
| `retries` | The number of retries allowed after a failure, zero or more | `2` |
| `timeout_sec` | The deadline for a single attempt, in seconds, greater than zero | `5` |
| `depends_on` | Prerequisite step ids separated by semicolons. Leave empty, or use `-`, for a step with none | `clean_metrics;calc_factorial` |

To run a file, choose option 5 in the menu and enter its path. The loader checks the whole file before anything executes, and no part of the pipeline is started if a check fails. A row with the wrong number of columns, a malformed number or an unknown step type is reported together with its line number, for example `Line 1: invalid step parameter 'xx'`. A dependency on a step that does not exist is reported as `a depends on missing step zzz`, and a cycle is reported with the steps that form it.

---

## Operational notes

**Timeouts rely on interruption.** When an attempt exceeds its deadline, SteadyState interrupts the thread running it. A step that is sleeping, waiting or blocked on I/O responds immediately. A step that is spinning in a tight loop and never checks for interruption cannot be stopped by the JVM. Each attempt runs on a daemon thread, so such a step is abandoned and can never prevent the program from exiting, but it will continue to use CPU until it finishes by itself.

**Retries are counted per step.** A step configured with `retries` of 2 can run at most three times: the initial attempt and two retries. The attempt count appears in every report.

**`FAULTY` steps are random by design.** Two runs of the same pipeline can end differently. Use a probability of `0.0` or `1.0` when you need a deterministic result, for example in a test.

**Run identifiers.** With MySQL, new run ids continue from the highest id already stored. In memory mode the numbering starts again from `RUN-1` each time the application starts, because the history itself does not survive the process.

---

## Troubleshooting

**`javac: command not found`**
The Java compiler is not on your path. This usually means that only a Java runtime is installed, not the full JDK. Install a JDK (Java SE 8 or newer; tested on Java 21), open a new terminal so that the path is refreshed, and run `javac -version` to confirm.

**`Could not find or load main class main.SteadyStateApplication`**
The command was either run from the wrong directory or the build did not complete. Change into the project root, run the compile step again and check that it finishes without errors, then start the application with the same command.

**`MySQL not configured/reachable ... using InMemoryRunDAO fallback`**
This is not an error. It tells you that `config/database.properties` is missing, still contains the placeholder password, or points at a server that cannot be reached, and that the application has switched to in-memory storage. If you intended to use MySQL, check the connection details and that the server is running, then restart.

**`Line X: expected 6 CSV columns, found N`**
A line in your pipeline file does not have exactly six comma-separated fields. The message includes the line number. Look for a missing or extra comma, and remember that a step with no prerequisites still needs its trailing comma, so that the last column exists and is empty.

---

## Team contributions

| Member | Focus Area | Files Owned | Final Contributions |
|---|---|---|---|
| **Bhavishya Grover** | Core Domain Model, DAG Validation, Generics & CSV I/O | `src/core/` (all 12 files: `DependencyGraph.java`, `Job.java`, `JobRun.java`, `Repository.java`, `RunDAO.java`, `RunEvent.java`, `RunListener.java`, `SteadyStateException.java`, `Step.java`, `StepDefinition.java`, `StepRun.java`, `StepStatus.java`), `src/io/CsvJobLoader.java`, `src/io/CsvReportExporter.java`, `data/sample_pipeline.csv`, `config/.env.example`, `README.md` | Built zero-dependency domain models and one-way step state machine (`StepStatus`, `StepRun`, `JobRun` with DB rehydration and ID counter sync), Kahn's cycle check and BFS traversal (`DependencyGraph`), checked exception hierarchy, generic `Repository<T>` + `RunDAO`, validated CSV pipeline loader, RFC-4180 CSV report exporter, and project documentation. |
| **Pranav** | Execution Engine, Concurrency & Crash Recovery | `src/engine/` (all 4 files: `JobEngine.java`, `RunState.java`, `ReadyQueue.java`, `RaceConditionDemo.java`), `test/EngineTest.java` | Built the producer-consumer `ReadyQueue` (`PriorityQueue` with `wait()`/`notifyAll()`), single-lock `RunState` coordinator with live `isAllTerminal()`, `JobEngine` worker pool with per-attempt daemon timeout threads, retry backoff, lock-free mid-run persistence checkpoints, startup `resume()` crash recovery with blueprint guard, `RaceConditionDemo`, and `EngineTest` (7 end-to-end suites). |
| **Kritraj Sachdeva** | MySQL JDBC Persistence, Reports, CLI & Wiring | `sql/schema.sql`, `lib/mysql-connector-j-9.7.0.jar`, `.vscode/settings.json`, `src/io/DBConnection.java`, `src/io/JdbcRunDAO.java`, `src/io/InMemoryRunDAO.java`, `src/app/ConsoleMenu.java`, `src/app/ConsoleRunListener.java`, `src/app/PlainTextReportFormatter.java`, `src/app/ReportFormatter.java`, `src/app/SampleJobs.java`, `src/main/SteadyStateApplication.java` | Designed the normalized MySQL schema (`job_runs` and `step_runs` with `ON DELETE CASCADE`), `DBConnection` config loader with `DatabaseMetaData`, transactional `JdbcRunDAO` (`PreparedStatement`, `ResultSetMetaData`, 500-char error guard, rollback logging), thread-safe `InMemoryRunDAO` CRUD fallback, live `ConsoleRunListener`, aligned `PlainTextReportFormatter`, built-in `SampleJobs`, 10-option `ConsoleMenu`, and automatic MySQL/in-memory startup wiring. |
| **Mayank Chawla** | Tasks, Policy Strategies, Stream Analytics & Verification | `src/steps/` (all 7 files: `AbstractStep.java`, `ComputeStep.java`, `FaultyStep.java`, `SleepStep.java`, `FailurePolicy.java`, `RetryPolicy.java`, `SchedulingStrategy.java`), `src/app/StreamAnalyticsFormatter.java`, `test/PolicyCheck.java`, `test/Phase2Test.java` | Built the `AbstractStep` template method hierarchy and concrete tasks (`SleepStep`, `ComputeStep`, `FaultyStep`), pluggable retry (`FixedDelay`, `ExponentialBackoff`), failure (`SkipDependents`, `FailFast`), and priority ordering (`Alphabetical`, `ShortestTimeoutFirst`) strategy interfaces, Stream API dashboard and `Predicate` filtering (`StreamAnalyticsFormatter`), `PolicyCheck`, and `Phase2Test`. |
