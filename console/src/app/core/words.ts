/**
 * The words that the console uses for the states and the numbers of core.
 *
 * @author Ignacio Rodriguez Caro
 */
import { AgentEvent, Outcome, RunStep, StepStatus } from './model';

/** How good a state is. It decides the color, and the words always say the same. */
export type Tone = 'good' | 'warn' | 'bad' | 'idle';

/** The words and the tone of a state. */
export interface Label {
  readonly text: string;
  readonly tone: Tone;
}

const STATUS: Readonly<Record<StepStatus, Label>> = {
  WAITING: { text: 'Waiting', tone: 'idle' },
  RETRYING: { text: 'Trying again', tone: 'warn' },
  READY: { text: 'Pull request open', tone: 'good' },
  READY_FLAGGED: { text: 'Pull request with a warning', tone: 'warn' },
  ESCALATED: { text: 'Needs a person', tone: 'bad' },
  ABORTED: { text: 'Stopped by a hard rule', tone: 'bad' },
  BLOCKED: { text: 'Blocked by another step', tone: 'idle' },
};

const OUTCOME: Readonly<Record<Outcome, Label>> = {
  OPEN_PR: { text: 'Open a pull request', tone: 'good' },
  OPEN_PR_FLAGGED: { text: 'Open it with a warning', tone: 'warn' },
  RETRY: { text: 'Try again', tone: 'warn' },
  ESCALATE: { text: 'Ask a person', tone: 'bad' },
  ABORT_STEP: { text: 'Stop the step', tone: 'bad' },
};

/** The facts that a reviewer looks at first. The others follow with their own names. */
const FACTS: Readonly<Record<string, string>> = {
  'build.exit_status': 'Exit status of the build',
  'tests.before': 'Tests that ran before',
  'tests.run': 'Tests that ran after',
  'tests.failed': 'Tests that failed',
  'goal.missing': 'The analyzer still asks for this step (1 is yes)',
  'replay.compared': 'Recorded requests compared',
  'replay.different': 'Requests with another answer',
  'net.tests': 'Characterization tests',
  'net.tests_failed': 'Characterization tests that failed',
  'net.tests_lost': 'Characterization tests that no longer compile',
  'net.mutation_score': 'Mutation score of the net, in percent',
  'cves.before': 'Known vulnerabilities before',
  'cves.after': 'Known vulnerabilities after',
  'cves.added': 'New known vulnerabilities',
  'latency.p95_increase': 'Slower reads at the 95th percentile, in percent',
  'cheats.blocked': 'Patches refused as cheats',
};

/** Returns the words for the status of a step. */
export function statusLabel(status: StepStatus): Label {
  return STATUS[status];
}

/** Returns the words for a decision of the gate. */
export function outcomeLabel(outcome: Outcome): Label {
  return OUTCOME[outcome];
}

/** Returns the facts with their words, the known ones first. */
export function describeFacts(
  facts: Readonly<Record<string, number>>,
): { name: string; text: string; value: number }[] {
  const known = Object.keys(FACTS).filter((name) => name in facts);
  const others = Object.keys(facts)
    .filter((name) => !(name in FACTS))
    .sort();
  return [...known, ...others].map((name) => ({ name, text: FACTS[name] ?? name, value: facts[name] }));
}

/** Describes an event of the agent without its time, its step and its attempt. */
export function describeEvent(event: AgentEvent): string {
  return Object.entries(event)
    .filter(([name]) => !['time', 'event', 'step', 'attempt'].includes(name))
    .map(([name, value]) => `${name.replaceAll('_', ' ')} ${value}`)
    .join(', ');
}

/** Tells if a person has to do something about a step: merge its pull request, or solve it. */
export function waitsForPerson(step: RunStep): boolean {
  return ['READY', 'READY_FLAGGED', 'ESCALATED', 'ABORTED'].includes(step.status);
}

/** Returns the address of a pull request, or null if this installation does not say where the git host is. */
export function pullRequestUrl(forgeUrl: string | null, target: string, number: number | null): string | null {
  // Core could be configured with anything. Only an address of the web becomes a link.
  if (number === null || forgeUrl === null || !/^https?:\/\//.test(forgeUrl)) {
    return null;
  }
  return `${forgeUrl.replace(/\/$/, '')}/${encodeURIComponent(target)}/pulls/${number}`;
}
