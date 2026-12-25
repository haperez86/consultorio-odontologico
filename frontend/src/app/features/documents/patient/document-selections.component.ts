import { ChangeDetectionStrategy, Component, computed, effect, input, output, signal } from '@angular/core';
import { SelectionConfirm, SelectionOptionView, SelectionView } from '../document.models';
import { StatusBadgeComponent } from '../../../shared/ui/status-badge.component';

interface Draft {
  codes: string[];
  other: string;
}

const OTHER_MAX = 80;

/**
 * Clinical selections of a format (e.g. arch, technique). Nothing is ever pre-selected: a suggestion only offers a
 * button that marks the option locally, and the dentist saves each group explicitly with «Confirmar selección».
 */
@Component({
  selector: 'app-document-selections',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [StatusBadgeComponent],
  templateUrl: './document-selections.component.html',
  styleUrl: './document-selections.component.scss',
})
export class DocumentSelectionsComponent {
  readonly selections = input.required<SelectionView[]>();
  /** Only a draft the user can issue is editable; otherwise the confirmed values are shown read-only. */
  readonly editable = input(false);
  readonly busy = input(false);
  readonly confirmed = output<SelectionConfirm>();

  protected readonly otherMax = OTHER_MAX;
  protected readonly drafts = signal<Record<string, Draft>>({});
  private readonly seen = new Map<string, string>();

  constructor() {
    // A group's draft starts from what is confirmed (never from a suggestion) and resets only when its confirmed value changes.
    effect(() => {
      const list = this.selections();
      const next = { ...this.drafts() };
      let changed = false;
      for (const g of list) {
        const signature = JSON.stringify([[...g.confirmed].sort(), g.otherText ?? '']);
        if (this.seen.get(g.key) !== signature) {
          this.seen.set(g.key, signature);
          next[g.key] = { codes: [...g.confirmed], other: g.otherText ?? '' };
          changed = true;
        }
      }
      if (changed) {
        this.drafts.set(next);
      }
    });
  }

  protected readonly pendingRequired = computed(() => this.selections().filter((g) => g.required && g.confirmed.length === 0));

  /** There are marks the dentist has not confirmed yet: leaving the page would lose them. */
  readonly unconfirmed = computed(() => this.editable() && this.selections().some((g) => !!this.drafts()[g.key] && this.isDirty(g)));

  protected draft(g: SelectionView): Draft {
    return this.drafts()[g.key] ?? { codes: [], other: '' };
  }

  protected isChecked(g: SelectionView, o: SelectionOptionView): boolean {
    return this.draft(g).codes.includes(o.code);
  }

  protected needsOther(g: SelectionView): boolean {
    const d = this.draft(g);
    return g.options.some((o) => o.otherText && d.codes.includes(o.code));
  }

  protected isDirty(g: SelectionView): boolean {
    const d = this.draft(g);
    const same = [...d.codes].sort().join('|') === [...g.confirmed].sort().join('|');
    const otherSame = (this.needsOther(g) ? d.other.trim() : '') === (g.otherText ?? '');
    return !(same && otherSame);
  }

  protected canConfirm(g: SelectionView): boolean {
    const d = this.draft(g);
    if (g.required && d.codes.length === 0) {
      return false;
    }
    if (this.needsOther(g) && d.other.trim() === '') {
      return false;
    }
    return this.isDirty(g) && !this.busy();
  }

  protected suggestionLabels(g: SelectionView): string {
    return g.suggested
      .map((c) => g.options.find((o) => o.code === c)?.label ?? c)
      .join(', ');
  }

  protected showSuggestion(g: SelectionView): boolean {
    const codes = this.draft(g).codes;
    return g.suggested.length > 0 && !g.suggested.every((c) => codes.includes(c));
  }

  protected confirmedLabels(g: SelectionView): string[] {
    return g.confirmed.map((c) => {
      const o = g.options.find((x) => x.code === c);
      const label = o?.label ?? c;
      return o?.otherText && g.otherText ? `${label.replace(/:\s*$/, '')}: ${g.otherText}` : label;
    });
  }

  protected toggle(g: SelectionView, o: SelectionOptionView): void {
    if (this.isChecked(g, o)) {
      this.apply(g, this.draft(g).codes.filter((c) => c !== o.code));
    } else {
      this.select(g, o);
    }
  }

  protected useSuggestion(g: SelectionView): void {
    for (const code of g.suggested) {
      const o = g.options.find((x) => x.code === code);
      if (o && !this.isChecked(g, o)) {
        this.select(g, o);
      }
    }
  }

  protected setOther(g: SelectionView, text: string): void {
    this.patch(g, { ...this.draft(g), other: text });
  }

  protected confirm(g: SelectionView): void {
    if (!this.canConfirm(g)) {
      return;
    }
    const d = this.draft(g);
    this.confirmed.emit({ key: g.key, codes: d.codes, other: this.needsOther(g) ? d.other.trim() : null });
  }

  private select(g: SelectionView, o: SelectionOptionView): void {
    const current = this.draft(g).codes;
    if (!g.multiple || o.exclusive) {
      this.apply(g, [o.code]);
      return;
    }
    const exclusive = new Set(g.options.filter((x) => x.exclusive).map((x) => x.code));
    this.apply(g, [...current.filter((c) => !exclusive.has(c)), o.code]);
  }

  private apply(g: SelectionView, codes: string[]): void {
    const d = this.draft(g);
    const stillOther = g.options.some((o) => o.otherText && codes.includes(o.code));
    this.patch(g, { codes, other: stillOther ? d.other : '' });
  }

  private patch(g: SelectionView, d: Draft): void {
    this.drafts.update((all) => ({ ...all, [g.key]: d }));
  }
}
