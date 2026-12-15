import { Component, computed, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { TagDialog } from '../dialogs/simple-dialogs';
import { dayMonthSpace, lastDay, money, monthName } from '../fmt';
import { Tag } from '../models';
import { Store } from '../store';
import { TagChip } from '../ui';
import { AvatarMenu, Viewport } from '../mobile';

interface TagRow { tag: Tag; count: number; month: number; total: number; last: string; }

@Component({
  selector: 'app-tags',
  imports: [FormsModule, TagChip, TagDialog, AvatarMenu],
  template: `
    <div class="pagina">
      <div class="cabecalho">
        <div>
          <h1>Tags</h1>
          <p class="sub">Quanto cada tag acumula somando todos os lançamentos com ela</p>
        </div>
        @if (vp.mobile()) { <app-avatar-menu /> }
        <span class="spacer"></span>
        <label class="campo-busca" style="width:240px">
          <span class="lupa">⌕</span>
          <input [ngModel]="search()" (ngModelChange)="search.set($event)" placeholder="Buscar tag" />
        </label>
        @if (vp.mobile()) {
          <button class="btn acao-mais" (click)="editing.set('new')" aria-label="Nova tag">+</button>
        } @else {
          <button class="btn primario" (click)="editing.set('new')">+ Nova tag</button>
        }
      </div>

      <div class="painel">
        <div class="linha cab">
          <span class="c-tag">Tag</span>
          <span class="c-n">Lançamentos</span>
          <span class="c-mes">Em {{ monthName(store.currentMonth()) }}</span>
          <span class="c-acc">Acumulado</span>
          <span class="c-uso">Último uso</span>
          <span class="c-mais"></span>
        </div>
        @for (r of rows(); track r.tag.id) {
          <div class="linha">
            <span class="c-tag"><app-tag [id]="r.tag.id" /></span>
            <span class="c-n mono suave">{{ r.count }}</span>
            <span class="c-mes mono" [class.vazio]="!r.month" [class.verde]="r.month > 0">{{ r.month ? money(r.month, 'always') : '—' }}</span>
            <span class="c-acc mono" [class.verde]="r.total > 0">{{ money(r.total, 'always') }}</span>
            <span class="c-uso suave">{{ r.last }}</span>
            <button class="c-mais" (click)="editing.set(r.tag)" [attr.aria-label]="'Editar #' + r.tag.name">⋯</button>
          </div>
        } @empty {
          <div class="vazio-lista">{{ search() ? 'Nenhuma tag encontrada' : 'Nenhuma tag ainda' }}</div>
        }
        <div class="rodape">
          <button class="link" (click)="editing.set('new')">+ Nova tag</button>
          <span class="spacer"></span>
          <span class="suave" style="font-size:12px">{{ resumo() }}</span>
        </div>
      </div>
    </div>
    @if (editing(); as e) {
      <app-tag-dialog [tag]="e === 'new' ? null : e" (close)="editing.set(null)" />
    }
  `,
  styles: `
    .linha { display: flex; align-items: center; padding: 12px 20px; border-bottom: 1px solid var(--borda); }
    .linha > span { display: flex; justify-content: flex-end; white-space: nowrap; }
    .cab { background: var(--superficie-sutil); padding-top: 10px; padding-bottom: 10px; }
    .cab > span { font-weight: 500; font-size: 12px; color: var(--texto-suave); }
    .c-tag { flex: 1 0 0; min-width: 1px; justify-content: flex-start !important; }
    .c-n { width: 150px; } .c-mes { width: 170px; } .c-acc { width: 190px; } .c-uso { width: 130px; font-size: 13px; }
    .c-mais { width: 40px; border: 0; background: none; padding: 0; text-align: right; font-weight: 500; font-size: 16px; color: var(--texto-apagado); }
    .mono { font-family: var(--num); font-size: 14px; }
    .c-mes.mono { font-weight: 500; } .c-acc.mono { font-weight: 600; } .c-n.mono { font-weight: 400; }
    .rodape { display: flex; align-items: center; gap: 10px; padding: 14px 20px; background: var(--superficie-sutil); }
    @media (max-width: 760px) {
      .cabecalho > .campo-busca { width: 100% !important; }
      .linha { padding: 12px 14px; gap: 8px; }
      .c-n, .c-mes { display: none !important; }
      .c-acc { width: auto; }
      .c-uso { width: auto; }
      .c-mais { width: 28px; }
      .rodape { padding: 12px 14px; flex-wrap: wrap; }
    }
  `,
})
export class TagsPage {
  protected readonly vp = inject(Viewport);
  protected readonly store = inject(Store);
  protected readonly money = money;
  protected readonly monthName = monthName;
  protected readonly search = signal('');
  protected readonly editing = signal<Tag | 'new' | null>(null);

  constructor() {
    this.store.reload();
  }

  private readonly all = computed<TagRow[]>(() => {
    const cur = this.store.currentMonth();
    const end = lastDay(cur);
    const today = this.store.todayIso();
    const entries = this.store.entries().filter((e) => e.movement && e.category !== 'neutro');
    return this.store.tags().map((tag) => {
      const mine = entries.filter((e) => e.tagIds.includes(tag.id));
      const upTo = mine.filter((e) => e.date <= end);
      const lastEntry = upTo[upTo.length - 1] ?? mine.find((e) => e.date > end);
      let last = '—';
      if (lastEntry) {
        last = lastEntry.date === today ? 'hoje' : dayMonthSpace(lastEntry.date) + (lastEntry.planned ? ' (previsto)' : '');
      }
      return {
        tag,
        count: upTo.length,
        month: upTo.filter((e) => e.date.startsWith(cur)).reduce((s, e) => s + e.signedCents, 0),
        total: upTo.reduce((s, e) => s + e.signedCents, 0),
        last,
      };
    }).sort((a, b) => Math.abs(b.total) - Math.abs(a.total) || a.tag.name.localeCompare(b.tag.name));
  });

  protected readonly rows = computed(() => {
    const q = this.search().trim().toLowerCase().replace(/^#/, '');
    return q ? this.all().filter((r) => r.tag.name.toLowerCase().includes(q)) : this.all();
  });

  protected readonly resumo = computed(() => {
    const cur = this.store.currentMonth();
    const n = this.store.tags().length;
    const semTag = this.store.entries().filter((e) => e.date.startsWith(cur) && !e.tagIds.length && e.signedCents < 0).length;
    return `${n} ${n === 1 ? 'tag' : 'tags'} · ${semTag} ${semTag === 1 ? 'lançamento' : 'lançamentos'} de ${monthName(cur)} sem tag`;
  });
}
