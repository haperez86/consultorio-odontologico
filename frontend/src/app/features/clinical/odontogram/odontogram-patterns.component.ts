import { ChangeDetectionStrategy, Component, input } from '@angular/core';
import { PATTERN_COMBOS, PatternKind, Tone } from './odontogram.models';

const INK: Record<PatternKind, string> = {
  none: '',
  hatch: 'M0,5 L5,0 M-1,1 L1,-1 M4,6 L6,4',
  backhatch: 'M0,0 L5,5 M-1,4 L1,6 M4,-1 L6,1',
  dots: '',
  cross: 'M0,5 L5,0 M-1,1 L1,-1 M4,6 L6,4 M0,0 L5,5 M-1,4 L1,6 M4,-1 L6,1',
  horiz: 'M0,2.5 L5,2.5',
  vert: 'M2.5,0 L2.5,5',
};

/** SVG `<defs>` content: one fill pattern per tone/pattern pair. Use as `<defs snOdoPatterns [uid]="id" />`. */
@Component({
  selector: '[snOdoPatterns]',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @for (c of combos; track c.tone + c.pattern) {
      <svg:pattern
        [attr.id]="uid() + '-' + c.tone + '-' + c.pattern"
        [class]="'tone-' + c.tone"
        width="5"
        height="5"
        patternUnits="userSpaceOnUse"
      >
        <svg:rect width="5" height="5" class="bg" />
        @if (c.pattern === 'dots') {
          <svg:circle cx="2.5" cy="2.5" r="0.9" class="dot" />
        } @else if (ink(c.pattern)) {
          <svg:path [attr.d]="ink(c.pattern)" class="ink" />
        }
      </svg:pattern>
    }
  `,
  styleUrl: './odontogram-patterns.component.scss',
})
export class OdontogramPatternsComponent {
  readonly uid = input.required<string>();
  protected readonly combos: readonly { tone: Tone; pattern: PatternKind }[] = PATTERN_COMBOS;
  protected ink(p: PatternKind): string {
    return INK[p];
  }
}
