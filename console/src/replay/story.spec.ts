/** Tests of the moments of a recorded run. Author: Ignacio Rodriguez Caro */
import { AuditEntry, RunStep } from '../app/core/model';
import { aRun, aStep, anAttempt } from '../app/core/testing';
import { Recording, answerAt, momentsOf } from './story';

const RUN = aRun({ status: 'FINISHED', finishedAt: '2026-12-26T10:10:00Z' });
const PATH = `/api/v1/runs/${RUN.id}`;

/** Returns a recording with the steps and one entry of the audit log for each type. */
function recorded(steps: RunStep[], types: string[]): Recording {
  const audit = types.map(
    (type, index): AuditEntry => ({ seq: index + 1, recordedAt: '', actor: 'migra', type, subject: RUN.id, hash: '' }),
  );
  return { answers: { '/api/v1/runs': [RUN], [PATH]: { run: RUN, steps }, [`${PATH}/audit`]: audit, other: 1 } };
}

describe('momentsOf', () => {
  const ready: RunStep = {
    ...aStep('a', [], 'READY'),
    decisions: [anAttempt({ outcome: 'RETRY' }), anAttempt({ attempt: 2 })],
    pullRequest: 7,
  };
  const person: RunStep = { ...aStep('b', [], 'ESCALATED'), decisions: [anAttempt({ outcome: 'ESCALATE' })] };
  const steps = [ready, person, aStep('c', ['b'], 'BLOCKED')];
  const types = ['RUN_STARTED', 'GATE_DECISION', 'GATE_DECISION', 'PULL_REQUEST_OPENED', 'GATE_DECISION'];
  const recording = recorded(steps, [...types, 'STEP_BLOCKED', 'RUN_FINISHED']);

  it('goes from a plan that waits to the run that core answered', () => {
    const moments = momentsOf(recording);

    expect(moments.map((moment) => moment.title)).toEqual([
      'The run starts',
      'a, attempt 1: try again',
      'a, attempt 2: open a pull request',
      'a: pull request 7 is open',
      'b, attempt 1: ask a person',
      'c cannot start',
      'The run ends',
    ]);
    expect(moments.map((moment) => moment.details.steps.map((step) => step.status).join(' '))).toEqual([
      'WAITING WAITING WAITING',
      'RETRYING WAITING WAITING',
      'WAITING WAITING WAITING',
      'READY WAITING WAITING',
      'READY ESCALATED WAITING',
      'READY ESCALATED BLOCKED',
      'READY ESCALATED BLOCKED',
    ]);
    expect(moments.at(-1)?.details).toEqual({ run: RUN, steps });
  });

  it('does not know yet what comes later', () => {
    const [, first] = momentsOf(recording);

    expect(first.details.run).toMatchObject({ status: 'RUNNING', finishedAt: null });
    expect(first.details.steps[0]).toMatchObject({ pullRequest: null, decisions: [{ outcome: 'RETRY' }] });
    expect(first.audit).toHaveLength(2);
    expect(first.step).toBe('a');
  });

  it('refuses a recording that does not fit', () => {
    expect(() => momentsOf(recorded([aStep('a')], ['RUN_STARTED', 'GATE_DECISION']))).toThrow(/more decisions/);
  });

  it('answers as core at that moment, and the evidence from the recording', () => {
    const [start] = momentsOf(recording);

    expect(answerAt(recording, start, '/api/v1/runs')).toEqual([start.details.run]);
    expect(answerAt(recording, start, PATH)).toBe(start.details);
    expect(answerAt(recording, start, `${PATH}/audit`)).toHaveLength(1);
    expect(answerAt(recording, start, '/api/v1/settings')).toEqual({ forgeUrl: null });
    expect(answerAt(recording, start, 'other')).toBe(1);
    expect(answerAt(recording, start, 'nothing')).toBeUndefined();
  });
});
