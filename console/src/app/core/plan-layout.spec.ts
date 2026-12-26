/** Tests of the drawing of a plan. Author: Ignacio Rodriguez Caro */
import { layoutPlan } from './plan-layout';
import { aStep } from './testing';

describe('layoutPlan', () => {
  it('puts a step to the right of everything that it depends on', () => {
    const { nodes, edges } = layoutPlan([aStep('a'), aStep('b'), aStep('c', ['a']), aStep('d', ['b', 'c'])]);
    const x = (id: string) => nodes.find((node) => node.step.plan.id === id)?.x ?? -1;

    expect(x('a')).toBe(x('b'));
    expect(x('c')).toBeGreaterThan(x('a'));
    expect(x('d')).toBeGreaterThan(x('c'));
    expect(edges.map((edge) => edge.id)).toEqual(['a>c', 'b>d', 'c>d']);
  });

  it('never puts two steps in the same place', () => {
    const { nodes } = layoutPlan([aStep('a'), aStep('b'), aStep('c', ['a']), aStep('d', ['a'])]);

    expect(new Set(nodes.map((node) => `${node.x},${node.y}`)).size).toBe(4);
  });

  it('ignores a dependency that is not in the plan', () => {
    const { nodes, edges } = layoutPlan([aStep('a', ['gone'])]);

    expect(nodes[0].x).toBe(0);
    expect(edges).toEqual([]);
  });

  it('is empty without steps', () => {
    expect(layoutPlan([])).toEqual({ nodes: [], edges: [], width: 0, height: 0 });
  });
});
