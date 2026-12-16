import { Component, Injectable, computed, inject, input, signal } from '@angular/core';
import { Movement, MovementKind } from './models';
import { Category, Store, tagStyle } from './store';

/** Etiqueta "# nome" com a cor da tag. */
@Component({
  selector: 'app-tag',
  template: `<span class="tag" [style.color]="s().color" [style.background]="s().background"><span class="h">#</span><span class="n">{{ name() }}</span></span>`,
  styles: `:host { display: inline-flex; }`,
})
export class TagChip {
  private readonly store = inject(Store);
  readonly id = input<string | null>(null);
  readonly nameInput = input<string | null>(null, { alias: 'name' });
  readonly color = input<string | null>(null);
  protected readonly tag = computed(() => (this.id() ? this.store.tagById().get(this.id()!) : undefined));
  protected readonly name = computed(() => this.nameInput() ?? this.tag()?.name ?? '');
  protected readonly s = computed(() => tagStyle(this.color() ?? this.tag()?.color));
}

export interface MovementPreset {
  kind?: MovementKind;
  accountId?: string;
  cardId?: string;
  destinationAccountId?: string;
  repeat?: boolean;
  /** Categoria já escolhida (toque numa categoria vazia em Saldos, no celular). */
  category?: Category;
  /** Dia do lançamento (padrão: hoje). */
  date?: string;
}

/** Diálogos abertos a partir de qualquer tela. */
@Injectable({ providedIn: 'root' })
export class Dialogs {
  readonly movement = signal<{ preset?: MovementPreset; editing?: Movement } | null>(null);
  /** Fatura aberta no diálogo do cartão; invoiceId escolhe a fatura (sem ele, abre a do mês atual). */
  readonly invoice = signal<{ cardId: string; invoiceId?: string } | null>(null);

  /** Aviso rápido no rodapé, visível em qualquer tela (ex.: uma gravação em segundo plano que falhou). */
  readonly notice = signal<{ text: string; error: boolean } | null>(null);
  private noticeTimer: ReturnType<typeof setTimeout> | undefined;

  notify(text: string, error = false) {
    this.notice.set({ text, error });
    clearTimeout(this.noticeTimer);
    this.noticeTimer = setTimeout(() => this.notice.set(null), error ? 5000 : 3000);
  }

  newMovement(preset?: MovementPreset) { this.movement.set({ preset }); }
  editMovement(m: Movement) { this.movement.set({ editing: m }); }
  openInvoice(cardId: string, invoiceId?: string) { this.invoice.set({ cardId, invoiceId }); }
}
