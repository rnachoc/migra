/**
 * Small objects for the tests.
 *
 * @author Ignacio Rodriguez Caro
 */
import { Attempt, Evidence, Run, RunStep, StepStatus } from './model';

/** Returns a run that is going on. */
export function aRun(change: Partial<Run> = {}): Run {
  return {
    id: '11111111-2222-4333-8444-555555555555',
    target: 'dev-0',
    status: 'RUNNING',
    startedBy: 'nacho',
    createdAt: '2026-12-26T10:00:00Z',
    finishedAt: null,
    ...change,
  };
}

/** Returns a step that depends on others. */
export function aStep(id: string, dependsOn: string[] = [], status: StepStatus = 'WAITING'): RunStep {
  return { plan: { id, javaBefore: 8, javaAfter: 8, dependsOn }, status, decisions: [], pullRequest: null };
}

/** Returns a decision without broken rules. */
export function anAttempt(change: Partial<Attempt> = {}): Attempt {
  return { attempt: 1, outcome: 'OPEN_PR', facts: {}, findings: [], rulesSha256: 'a'.repeat(64), ...change };
}

/** Returns evidence without anything in it. */
export function someEvidence(change: Partial<Evidence> = {}): Evidence {
  return {
    recipes: [],
    files: [],
    answers: [],
    testsFailed: [],
    testsLost: [],
    advisoriesAdded: [],
    advisoriesFixed: [],
    agent: [],
    diagnosis: [],
    ...change,
  };
}
