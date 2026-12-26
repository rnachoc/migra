/**
 * Turns the answers of a run that ended into the moments that led there.
 *
 * @author Ignacio Rodriguez Caro
 */
import { Attempt, AuditEntry, RunDetails, RunStep } from '../app/core/model';
import { outcomeLabel } from '../app/core/words';

/** What core answered, by path (core/lib/recording.py). */
export interface Recording {
  readonly answers: Readonly<Record<string, unknown>>;
}

/** The run right after an entry of its audit log. */
export interface Moment {
  readonly title: string;
  /** The step that the entry is about, if there is one. */
  readonly step: string | null;
  readonly details: RunDetails;
  readonly audit: readonly AuditEntry[];
}

const RUNS = '/api/v1/runs';

/** Returns the moments of the only run of a recording, the start first. */
export function momentsOf(recording: Recording): Moment[] {
  const [run] = recording.answers[RUNS] as RunDetails['run'][];
  const end = recording.answers[`${RUNS}/${run.id}`] as RunDetails;
  const audit = recording.answers[`${RUNS}/${run.id}/audit`] as AuditEntry[];
  // Core works on one step at a time, in the order of the plan, and writes one entry for each thing that it does.
  const decided = end.steps.flatMap((step) => step.decisions.map((decision) => ({ step, decision })));
  const blocked = end.steps.filter((step) => step.status === 'BLOCKED');
  let steps: RunStep[] = end.steps.map((step) => ({ ...step, status: 'WAITING', decisions: [], pullRequest: null }));
  let current: RunStep | undefined;

  /** Puts the next state of a step in its place. */
  const change = (id: string, next: Partial<RunStep>) => {
    steps = steps.map((step) => (step.plan.id === id ? { ...step, ...next } : step));
  };

  return audit.map((entry, index) => {
    let title = 'The run starts';
    if (entry.type === 'GATE_DECISION') {
      const next = decided.shift();
      if (!next) {
        throw new Error('the recording has more decisions in its audit log than in its steps');
      }
      const { step, decision } = next;
      current = step;
      const last = decision === step.decisions.at(-1);
      change(step.plan.id, {
        // A pull request has an entry of its own.
        status: !last ? 'RETRYING' : step.pullRequest === null ? step.status : 'WAITING',
        decisions: step.decisions.slice(0, decision.attempt) as Attempt[],
      });
      title = `${step.plan.id}, attempt ${decision.attempt}: ${outcomeLabel(decision.outcome).text.toLowerCase()}`;
    } else if (entry.type === 'STEP_BLOCKED') {
      current = blocked.shift();
      change(current?.plan.id ?? '', { status: 'BLOCKED' });
      title = `${current?.plan.id} cannot start`;
    } else if (entry.type === 'PULL_REQUEST_OPENED' && current) {
      change(current.plan.id, { status: current.status, pullRequest: current.pullRequest });
      title = `${current.plan.id}: pull request ${current.pullRequest} is open`;
    } else if (entry.type === 'PULL_REQUEST_FAILED' && current) {
      change(current.plan.id, { status: current.status });
      title = `${current.plan.id}: nobody could open the pull request`;
    } else if (entry.type.startsWith('RUN_') && index > 0) {
      current = undefined;
      title = 'The run ends';
    }
    const over = index === audit.length - 1;
    return {
      title,
      step: current?.plan.id ?? null,
      details: { run: over ? end.run : { ...run, status: 'RUNNING', finishedAt: null }, steps },
      audit: audit.slice(0, index + 1),
    };
  });
}

/** Returns what core would have answered at a moment, or undefined if there is no such page. */
export function answerAt(recording: Recording, moment: Moment, path: string): unknown {
  const { run } = moment.details;
  switch (path) {
    case RUNS:
      return [run];
    case `${RUNS}/${run.id}`:
      return moment.details;
    case `${RUNS}/${run.id}/audit`:
      return moment.audit;
    case '/api/v1/settings':
      // The git host of the recording is gone.
      return { forgeUrl: null };
    default:
      return recording.answers[path];
  }
}
