# SteadyState — DAG Job Orchestrator (Java 25CSE0202)

A multithreaded Directed Acyclic Graph (DAG) workflow runner built in pure Core Java for **Programming in Java (`25CSE0202`)**, 3rd Semester B.E. CSE, Chitkara University.

---

## 1. Problem Statement

Data and backend pipelines rarely consist of one linear script — tasks depend on upstream tasks, independent branches should execute in parallel, transient faults need retries with backoff, slow steps must time out without hanging the whole job, and circular dependencies must be rejected before execution begins.

**SteadyState** solves this as a clean, local console-based Java workflow orchestrator for developers and students who want to define multi-step DAG jobs, validate them safely, execute independent steps concurrently across worker threads, track live lifecycle events, and inspect run reports.

---

## 2. Project Objectives & Scope

### Phase 1 Objectives (CE-3 — Completed)
- Model jobs, immutable step blueprints (`StepDefinition`), and live execution records (`JobRun`, `StepRun`).
- Validate every job before execution: reject empty jobs, duplicate IDs, self-loops, missing prerequisites, and circular dependencies via **Kahn's $O(V + E)$ topological sort**.
- Execute independent DAG branches concurrently across worker threads using a thread-safe **Producer–Consumer `ReadyQueue`** (`PriorityQueue` + `synchronized` + `wait()`/`notifyAll()`).
- Enforce per-step timeouts using dedicated daemon threads (`join(timeoutMillis)` + `isAlive()` + `interrupt()` + `StepTimeoutException`), configurable retry policies (`FixedDelay`, `ExponentialBackoff`), and graph-aware failure policies (`SkipDependents` via BFS, `FailFast`).
- Persist run history through a clean `RunDAO` interface (`InMemoryRunDAO` in Phase 1) and render aligned reports via `ReportFormatter`.

### Phase 2 Planned Scope (CE-4 — Upcoming)
- **JDBC Persistence (`io/DBConnection.java`, `io/JdbcRunDAO.java`):** Swap in MySQL CRUD + `PreparedStatement` + transactions implementing `core.RunDAO`.
- **CSV File Handling & Generics (`io/CsvJobLoader.java`, `io/CsvReportExporter.java`, `core/Repository<T>`):** Import DAG definitions and export run history via `BufferedReader`/`BufferedWriter` with try-with-resources.
- **Stream API Analytics (`app/StreamAnalyticsFormatter.java`):** Implement `app.ReportFormatter` using lambdas, `filter`/`map`/`sorted`, and `Collectors.groupingBy` / `summarizingLong`.
- **Crash Recovery (`JobEngine.resume()`):** Startup-only rehydration resetting persisted `RUNNING` rows back to `PENDING` before workers start.

---

## 3. Architecture & Data Flow

The codebase is organized into **29 production `.java` files** (**46 named Java types**) across **6 strictly acyclic packages**, plus **2 automated test files** kept cleanly under `test/`:

```text
main/ (1 file) ──► app/ (5 files) ──► engine/ (4 files) ──► steps/ (7 files) ──► core/ (11 files, 0 outbound deps)
                                  └──► io/     (1 file)  ───────────────────────► core/
```

### Runtime Execution Flow
1. `main.SteadyStateApplication` wires `InMemoryRunDAO`, `RetryPolicy`, `FailurePolicy`, `SchedulingStrategy`, `ConsoleRunListener`, and `PlainTextReportFormatter`.
2. `engine.JobEngine.execute(Job)` calls `DependencyGraph.from(job)` to validate structure and run Kahn's cycle check.
3. `JobEngine` starts `workerCount` plain `Thread` workers consuming from `ReadyQueue` (`PriorityQueue` + `wait()`/`notifyAll()`) and pushes root steps (`unmetCount == 0`).
4. Each worker claims a step via `RunState.tryMarkRunning()`, runs each attempt in a dedicated daemon `Thread` bounded by `attemptThread.join(timeoutMillis)`, retries on failure/timeout inside the worker, and transitions the step cleanly along the 1-way FSM:
   - `PENDING → RUNNING → SUCCEEDED | FAILED`
   - `PENDING → SKIPPED`
5. `RunState` never calls `ReadyQueue` or `RunListener` while holding its `synchronized` monitor lock (preventing circular lock-wait deadlocks).
6. Once all steps reach a terminal state, `JobEngine` closes `ReadyQueue`, joins all worker threads in `finally`, saves the final `JobRun` via `RunDAO`, and prints the formatted report.

---

## 4. Major Modules & Team Ownership

| Package | Owner | Files | Key Classes & Responsibilities |
| :--- | :--- | :---: | :--- |
| `src/core/` | **Bhavishya** | 11 | `SteadyStateException` (5 checked exceptions), `Step`, `RunDAO`, `RunListener`, `StepDefinition`, `Job`, `StepStatus`, `StepRun`, `JobRun`, `RunEvent`, `DependencyGraph` (validation, Kahn's check, BFS). |
| `src/steps/` | **Mayank** | 7 | `AbstractStep` (Template Method), `SleepStep`, `ComputeStep`, `FaultyStep`, `RetryPolicy` (`FixedDelay`, `ExponentialBackoff`), `FailurePolicy` (`SkipDependents`, `FailFast`), `SchedulingStrategy` (`Alphabetical`, `ShortestTimeoutFirst`). |
| `src/engine/` | **Pranav** | 4 | `ReadyQueue` (Producer–Consumer), `RunState` (single monitor lock), `JobEngine` (`Thread` workers + daemon `AttemptRunner` timeout + retries), `RaceConditionDemo` (`UnsafeCounter` vs `SafeCounter`). |
| `src/io/`, `src/app/`, `src/main/` | **Kritraj** | 7 | `InMemoryRunDAO`, `ConsoleRunListener`, `ReportFormatter`, `PlainTextReportFormatter`, `SampleJobs`, `ConsoleMenu`, `SteadyStateApplication`. |
| `test/` | **All** | 2 | `PolicyCheck` (policy & comparator assertions), `EngineTest` (6 end-to-end suites + `EventLogListener` test spy + 10-run stress test). |

---

## 5. Course Concepts Demonstrated (`25CSE0202`)

- **OOP Foundations:** Encapsulation, immutable blueprints, `AbstractStep` Template Method, runtime polymorphism, `Step`/`RunDAO`/`RunListener`/`ReportFormatter` interfaces, `toString()` overrides, `StringBuilder` table formatting, wrapper conversion (`Integer.parseInt`).
- **Exception Handling:** Custom checked exception hierarchy (`SteadyStateException` → `InvalidJobException` → `CycleDetectedException`; `StepExecutionException`; `StepTimeoutException`) + defensive `IllegalArgumentException` checks.
- **Collections Framework:** `LinkedHashMap` (ordered step/run storage), `ArrayList` (defensive copies), `HashMap` + `Queue`/`LinkedList` (Kahn's topological sort), `LinkedHashSet` (deduplication & BFS diamond-DAG safety), `PriorityQueue` + `Comparator` (`SchedulingStrategy`).
- **Multithreading & Concurrency:** `Thread` & `Runnable`, `start()`, `sleep()`, `join()` & `join(timeoutMillis)`, `isAlive()`, `interrupt()`, `setDaemon(true)`, `synchronized` methods/blocks, `volatile` visibility, `wait()`/`notifyAll()` Producer–Consumer, deadlock-free single-lock discipline, and live `RaceConditionDemo`.

---

## 6. Setup, Build & Execution (JDK 21 — Windows PowerShell)

### Prerequisites
- JDK 17+ (verified on **JDK 21.0.10 LTS**)

### Compile Everything (Production + Tests)
```powershell
Remove-Item -Recurse -Force out -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force -Path out | Out-Null
$sources = Get-ChildItem -Path src, test -Recurse -Filter *.java | Select-Object -ExpandProperty FullName
javac -Xlint:all -Xlint:-serial -d out $sources
```

### Run Automated Verification Tests
```powershell
java -cp out PolicyCheck
java -cp out EngineTest
```

### Run the Interactive Console Application
```powershell
java -cp out main.SteadyStateApplication
```

Menu options:
1. Run Cold-Chain Pipeline (Parallel DAG)
2. Run Flaky Pipeline (Retries)
3. Run Hanging Pipeline (Timeout & Skip)
4. Test Cyclic Job Rejection (Kahn's Check)
5. List Past Runs
6. View Run Report
7. Run Race Condition Demo
8. Exit

---

## 7. Test Evidence

Verified on JDK 21 (`javac -Xlint:all -Xlint:-serial` — **0 errors, 0 warnings**):
- `PolicyCheck`: Verified `FixedDelay`, `ExponentialBackoff` (`500 → 1000 → 2000 → 4000 → 4000 ms`), `SkipDependents` vs `FailFast`, and `Alphabetical` vs `ShortestTimeoutFirst` sorting.
- `EngineTest`: Passed all 6 automated suites — cycle/empty/self-loop/missing validation, parallel `cold-chain-pipeline` execution (`SUCCEEDED`), deterministic 3-attempt retry recovery, `hanging-pipeline` 2 s timeout (`StepTimeoutException`) + `notify` skipped (`PARTIALLY_FAILED`), `FailFast` cross-branch skipping, and a 10-run parallel stress test with clean JVM exit.
- Interactive CLI smoke test verified Options 1, 4, 5, 6, invalid non-numeric input rejection, Option 7 (`UnsafeCounter` lost updates vs `SafeCounter = 100000`), and clean exit on Option 8.

---

## 8. Known Limitations (Phase 1)

- Run history is stored in memory (`InMemoryRunDAO`) and resets when the JVM exits (resolved by Phase 2 JDBC + CSV export).
- In-worker retry backoff (`Thread.sleep(delay)`) holds one worker thread during the retry pause — chosen deliberately in Phase 1 to keep the `StepStatus` state machine strictly 1-way and race-free.
- No mid-run crash resume yet (planned for Phase 2 via startup-only DB rehydration in `JobEngine.resume()`).
