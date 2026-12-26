/**
 * Places the steps of a plan on a grid.
 *
 * @author Ignacio Rodriguez Caro
 */
import { RunStep } from './model';

export const NODE_WIDTH = 190;
export const NODE_HEIGHT = 58;
const GAP_X = 46;
const GAP_Y = 18;

/** A step with its place. */
export interface Node {
  readonly step: RunStep;
  readonly x: number;
  readonly y: number;
}

/** A line from a step to one that waits for it. */
export interface Edge {
  readonly id: string;
  readonly path: string;
}

/** Everything that the drawing needs. */
export interface Layout {
  readonly nodes: readonly Node[];
  readonly edges: readonly Edge[];
  readonly width: number;
  readonly height: number;
}

/**
 * Puts each step one column after the last step that it depends on. The plan is in order, so a step always comes after
 * the ones that it depends on. A name that is not in the plan is ignored.
 */
export function layoutPlan(steps: readonly RunStep[]): Layout {
  const columns = new Map<string, number>();
  const used: number[] = [];
  const nodes = new Map<string, Node>();
  for (const step of steps) {
    const before = step.plan.dependsOn.map((id) => columns.get(id) ?? -1);
    const column = Math.max(-1, ...before) + 1;
    const row = used[column] ?? 0;
    used[column] = row + 1;
    columns.set(step.plan.id, column);
    nodes.set(step.plan.id, { step, x: column * (NODE_WIDTH + GAP_X), y: row * (NODE_HEIGHT + GAP_Y) });
  }
  const edges = steps.flatMap((step) =>
    step.plan.dependsOn.flatMap((id) => {
      const from = nodes.get(id);
      const to = nodes.get(step.plan.id);
      return from && to ? [{ id: `${id}>${step.plan.id}`, path: curve(from, to) }] : [];
    }),
  );
  return {
    nodes: [...nodes.values()],
    edges,
    width: Math.max(0, used.length * (NODE_WIDTH + GAP_X) - GAP_X),
    height: Math.max(0, Math.max(0, ...used) * (NODE_HEIGHT + GAP_Y) - GAP_Y),
  };
}

/** Draws a line from the right side of a step to the left side of another one. */
function curve(from: Node, to: Node): string {
  const [x1, y1] = [from.x + NODE_WIDTH, from.y + NODE_HEIGHT / 2];
  const [x2, y2] = [to.x, to.y + NODE_HEIGHT / 2];
  const middle = x2 - GAP_X / 2;
  return `M${x1} ${y1} H${middle - GAP_X / 4} C${middle} ${y1} ${middle} ${y2} ${x2} ${y2}`;
}
