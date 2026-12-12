import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';
import { OdontogramPatternsComponent } from './odontogram-patterns.component';
import {
  SLOTS,
  Surface,
  SURFACE_NAMES,
  ToothState,
  conditionVisual,
  patternId,
  slotCenter,
  slotPoints,
  surfaceOfSlot,
} from './odontogram.models';

const SIZE = 200;
let nextUid = 0;

/** Large single-tooth figure with comfortable touch targets for the five surfaces. */
@Component({
  selector: 'sn-tooth-detail',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [OdontogramPatternsComponent],
  template: `
    <svg class="detail" viewBox="0 0 200 200" role="group" [attr.aria-label]="'Superficies de la pieza ' + code()">
      <defs snOdoPatterns [uid]="uid" />
      @for (s of slots(); track s.slot) {
        <polygon
          class="surf"
          [class]="s.tone ? 'surf ' + s.tone : 'surf'"
          [class.surf--sel]="s.selected"
          [attr.points]="s.points"
          [style.fill]="s.fill"
          role="button"
          tabindex="0"
          [attr.aria-label]="s.aria"
          [attr.aria-pressed]="s.selected"
          (click)="surfaceSelect.emit(s.surface)"
          (keydown.enter)="surfaceSelect.emit(s.surface)"
          (keydown.space)="$event.preventDefault(); surfaceSelect.emit(s.surface)"
        />
        <text [class]="'letter ' + (s.tone ?? '')" text-anchor="middle" [attr.x]="s.cx" [attr.y]="s.cy - (s.label ? 2 : -6)">{{ s.surface }}</text>
        @if (s.label) {
          <text [class]="'code ' + s.tone" text-anchor="middle" [attr.x]="s.cx" [attr.y]="s.cy + 16">{{ s.label }}</text>
        }
      }
    </svg>
  `,
  styleUrl: './tooth-detail.component.scss',
})
export class ToothDetailComponent {
  protected readonly uid = `tooth${nextUid++}`;
  readonly code = input.required<number>();
  readonly state = input<ToothState | undefined>(undefined);
  readonly selectedSurface = input<Surface | null>(null);
  readonly surfaceSelect = output<Surface>();

  protected readonly slots = computed(() =>
    SLOTS.map((slot) => {
      const surface = surfaceOfSlot(this.code(), slot);
      const finding = this.state()?.surfaces[surface];
      const v = finding ? conditionVisual(finding.conditionCode) : null;
      const [cx, cy] = slotCenter(slot, SIZE);
      return {
        slot,
        surface,
        points: slotPoints(slot, SIZE),
        cx,
        cy,
        fill: v ? `url(#${patternId(this.uid, v)})` : null,
        tone: v ? `tone-${v.tone}` : null,
        label: v?.label ?? null,
        selected: this.selectedSurface() === surface,
        aria: `Superficie ${SURFACE_NAMES[surface].toLowerCase()} (${surface}): ${
          finding ? finding.conditionName : 'sin hallazgos'
        }`,
      };
    }),
  );
}
