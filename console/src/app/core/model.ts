/**
 * What core answers. The names are the ones of its Java records.
 *
 * @author Ignacio Rodriguez Caro
 */

/** How a run is going. */
export type RunStatus = 'RUNNING' | 'FINISHED' | 'FAILED';

/** How a step is going. */
export type StepStatus = 'WAITING' | 'RETRYING' | 'READY' | 'READY_FLAGGED' | 'ESCALATED' | 'ABORTED' | 'BLOCKED';

/** What the gate said about an attempt. */
export type Outcome = 'OPEN_PR' | 'OPEN_PR_FLAGGED' | 'RETRY' | 'ESCALATE' | 'ABORT_STEP';

/** One migration of one application. */
export interface Run {
  readonly id: string;
  readonly target: string;
  readonly status: RunStatus;
  readonly startedBy: string;
  readonly createdAt: string;
  readonly finishedAt: string | null;
}

/** A step as the plan has it. */
export interface PlannedStep {
  readonly id: string;
  readonly javaBefore: number;
  readonly javaAfter: number;
  readonly dependsOn: readonly string[];
}

/** A rule of the gate that did not hold. */
export interface Finding {
  readonly rule: string;
  readonly severity: 'ABORT' | 'RETRY' | 'ESCALATE' | 'FLAG';
  readonly measured: boolean;
  readonly actual: number | null;
  readonly limit: number | null;
  readonly hint: string;
}

/** The decision about one attempt. */
export interface Attempt {
  readonly attempt: number;
  readonly outcome: Outcome;
  readonly facts: Readonly<Record<string, number>>;
  readonly findings: readonly Finding[];
  readonly rulesSha256: string;
}

/** A step with its decisions. */
export interface RunStep {
  readonly plan: PlannedStep;
  readonly status: StepStatus;
  readonly decisions: readonly Attempt[];
  readonly pullRequest: number | null;
}

/** A run with its steps, in the order of the plan. */
export interface RunDetails {
  readonly run: Run;
  readonly steps: readonly RunStep[];
}

/** One part of an answer before and after. A side is null when that version did not have it. */
export interface Difference {
  readonly where: string;
  readonly before: string | null;
  readonly after: string | null;
}

/** A recorded request that got another answer. */
export interface ChangedAnswer {
  readonly request: string;
  readonly differences: readonly Difference[];
}

/** One thing that the agent did. The other names depend on the type of the event. */
export interface AgentEvent {
  readonly time: number;
  readonly event: string;
  readonly [name: string]: string | number | boolean | null;
}

/** What is behind the numbers of an attempt. An empty part was not measured or has nothing to show. */
export interface Evidence {
  readonly recipes: readonly string[];
  readonly files: readonly string[];
  readonly answers: readonly ChangedAnswer[];
  readonly testsFailed: readonly string[];
  readonly testsLost: readonly string[];
  readonly advisoriesAdded: readonly string[];
  readonly advisoriesFixed: readonly string[];
  readonly agent: readonly AgentEvent[];
  readonly diagnosis: readonly string[];
}

/** An entry of the audit log. */
export interface AuditEntry {
  readonly seq: number;
  readonly recordedAt: string;
  readonly actor: string;
  readonly type: string;
  readonly subject: string;
  readonly hash: string;
}

/** What the console has to know about this installation. */
export interface Settings {
  readonly forgeUrl: string | null;
}
