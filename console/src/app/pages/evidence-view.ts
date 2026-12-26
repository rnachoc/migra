/**
 * What is behind the numbers of an attempt.
 *
 * @author Ignacio Rodriguez Caro
 */
import { DatePipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

import { Evidence } from '../core/model';
import { describeEvent } from '../core/words';

/**
 * Shows the answers that changed side by side, the tests, the vulnerabilities, the recipes and the trace of the agent.
 * All of it is text of the application or of the agent, and Angular writes it as text.
 */
@Component({
  selector: 'app-evidence-view',
  imports: [DatePipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <h2>Answers that changed</h2>
    @for (answer of evidence().answers; track $index) {
      <section class="diff">
        <h3>
          <code>{{ answer.request }}</code>
        </h3>
        <div class="wide">
          <table>
            <thead>
              <tr>
                <th scope="col">Where</th>
                <th scope="col">Before</th>
                <th scope="col">After</th>
              </tr>
            </thead>
            <tbody>
              @for (difference of answer.differences; track $index) {
                <tr>
                  <th scope="row">
                    <code>{{ difference.where }}</code>
                  </th>
                  <td class="before">
                    <pre>{{ difference.before ?? '(nothing)' }}</pre>
                  </td>
                  <td class="after">
                    <pre>{{ difference.after ?? '(nothing)' }}</pre>
                  </td>
                </tr>
              }
            </tbody>
          </table>
        </div>
      </section>
    } @empty {
      <p>None that Migra knows of.</p>
    }

    @for (list of lists(); track list.title) {
      <h2>{{ list.title }}</h2>
      <ul>
        @for (item of list.items; track $index) {
          <li>
            <code>{{ item }}</code>
          </li>
        }
      </ul>
    }

    @if (evidence().files.length) {
      <h2>Files that the recipes changed</h2>
      <details>
        <summary>{{ evidence().files.length }} files</summary>
        <ul>
          @for (file of evidence().files; track $index) {
            <li>
              <code>{{ file }}</code>
            </li>
          }
        </ul>
      </details>
    }

    <h2>What the agent did</h2>
    @if (evidence().agent.length) {
      @if (evidence().diagnosis.length) {
        <figure>
          <figcaption>In its own words, which nobody checked:</figcaption>
          <pre class="diagnosis">{{ evidence().diagnosis.join('\\n') }}</pre>
        </figure>
      }
      <ol class="trace">
        @for (event of evidence().agent; track $index) {
          <li>
            <time>{{ event.time * 1000 | date: 'HH:mm:ss' }}</time> <strong>{{ event.event }}</strong>
            {{ describe(event) }}
          </li>
        }
      </ol>
    } @else {
      <p>No agent worked in this attempt.</p>
    }
  `,
})
export class EvidenceView {
  readonly evidence = input.required<Evidence>();
  protected readonly describe = describeEvent;
  /** The short lists that have something in them. */
  protected readonly lists = computed(() => {
    const it = this.evidence();
    return [
      { title: 'Characterization tests that failed', items: it.testsFailed },
      { title: 'Characterization tests that no longer compile', items: it.testsLost },
      { title: 'New known vulnerabilities', items: it.advisoriesAdded },
      { title: 'Known vulnerabilities that are gone', items: it.advisoriesFixed },
      { title: 'Recipes that ran', items: it.recipes },
    ].filter((list) => list.items.length);
  });
}
