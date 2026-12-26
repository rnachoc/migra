/**
 * A state in words, with the color of its tone.
 *
 * @author Ignacio Rodriguez Caro
 */
import { ChangeDetectionStrategy, Component, input } from '@angular/core';

import { Label } from '../core/words';

/** Shows a label. The color repeats what the words say. */
@Component({
  selector: 'app-status-tag',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `<span class="tag" [attr.data-tone]="label().tone">{{ label().text }}</span>`,
})
export class StatusTag {
  readonly label = input.required<Label>();
}
