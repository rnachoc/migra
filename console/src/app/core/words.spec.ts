/** Tests of the words for the states and the numbers. Author: Ignacio Rodriguez Caro */
import { aStep } from './testing';
import { describeEvent, describeFacts, pullRequestUrl, waitsForPerson } from './words';

describe('words', () => {
  it('puts the facts that matter first and keeps the ones without words', () => {
    const facts = describeFacts({ 'z.new': 3, 'tests.failed': 0, 'build.exit_status': 0 });

    expect(facts.map((fact) => fact.name)).toEqual(['build.exit_status', 'tests.failed', 'z.new']);
    expect(facts[2].text).toBe('z.new');
  });

  it('describes an event with its own fields only', () => {
    const event = { time: 1, event: 'TOOL_CALL', step: 'a', attempt: 2, tool: 'run_build', answer_characters: 22 };

    expect(describeEvent(event)).toBe('tool run_build, answer characters 22');
  });

  it.each([
    ['READY', true],
    ['READY_FLAGGED', true],
    ['ESCALATED', true],
    ['ABORTED', true],
    ['BLOCKED', false],
    ['RETRYING', false],
    ['WAITING', false],
  ] as const)('knows if a person has to look at %s', (status, waits) => {
    expect(waitsForPerson(aStep('a', [], status))).toBe(waits);
  });

  it('only links to an address of the web', () => {
    expect(pullRequestUrl('http://127.0.0.1:3002/maintainer/', 'dev-0', 7)).toBe(
      'http://127.0.0.1:3002/maintainer/dev-0/pulls/7',
    );
    expect(pullRequestUrl('javascript:alert(1)', 'dev-0', 7)).toBeNull();
    expect(pullRequestUrl(null, 'dev-0', 7)).toBeNull();
    expect(pullRequestUrl('http://127.0.0.1', 'dev-0', null)).toBeNull();
  });
});
