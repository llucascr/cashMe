import { Component, inject, OnInit, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { ApiService, errorMessage } from '../api.service';
import { Tag } from '../models';

@Component({
  selector: 'app-tags',
  imports: [FormsModule],
  template: `
    <h1>Tags</h1>
    @if (error()) { <div class="error">{{ error() }}</div> }
    <div class="card">
      <form class="inline" (ngSubmit)="save()">
        <label>Nome<input [(ngModel)]="name" name="name" required /></label>
        <label>Cor<input type="color" [(ngModel)]="color" name="color" style="width:60px;padding:2px" /></label>
        <button class="primary" type="submit">{{ editingId ? 'Salvar' : 'Criar' }}</button>
        @if (editingId) { <button type="button" (click)="reset()">Cancelar</button> }
      </form>
    </div>
    <div class="card">
      <table>
        @for (t of list(); track t.id) {
          <tr>
            <td><span class="tag" [style.background]="t.color">{{ t.name }}</span></td>
            <td class="actions">
              <button class="link" (click)="edit(t)">Editar</button>
              <button class="link danger" (click)="remove(t)">Apagar</button>
            </td>
          </tr>
        } @empty { <tr><td class="muted">Nenhuma tag ainda.</td></tr> }
      </table>
    </div>
  `,
})
export class TagsPage implements OnInit {
  private readonly api = inject(ApiService);
  protected readonly list = signal<Tag[]>([]);
  protected readonly error = signal('');
  editingId = '';
  name = '';
  color = '#0f766e';

  ngOnInit() { this.load(); }

  async load() {
    try { this.list.set(await this.api.tags()); } catch (e) { this.error.set(errorMessage(e)); }
  }

  edit(t: Tag) { this.editingId = t.id; this.name = t.name; this.color = t.color; }
  reset() { this.editingId = ''; this.name = ''; }

  async save() {
    try {
      await this.api.saveTag({ name: this.name, color: this.color }, this.editingId || undefined);
      this.reset();
      this.error.set('');
      await this.load();
    } catch (e) { this.error.set(errorMessage(e)); }
  }

  async remove(t: Tag) {
    if (!confirm(`Apagar a tag ${t.name}? Ela sai de todos os lançamentos.`)) return;
    try { await this.api.deleteTag(t.id); await this.load(); } catch (e) { this.error.set(errorMessage(e)); }
  }
}
