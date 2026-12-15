import { Component, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, Router } from '@angular/router';
import { ApiService, errorMessage } from '../api.service';
import { AuthService } from '../auth.service';
import { Viewport } from '../mobile';

type Modo = 'login' | 'register';

/** Login e cadastro (design aprovado na issue #11). /login e /cadastro abrem a mesma tela. */
@Component({
  selector: 'app-login',
  imports: [FormsModule],
  styleUrl: './login.page.css',
  template: `
    <div class="entrada">
      <aside class="lado">
        <div class="marca-linha">
          <svg width="36" height="36" viewBox="0 0 64 64" aria-hidden="true">
            <rect width="64" height="64" rx="15" fill="#fff" />
            <path d="M42.6 23.4A13.5 13.5 0 1 0 42.6 40.6" fill="none" stroke="#0f6b4f" stroke-width="7" stroke-linecap="round" />
            <path d="M32 10.5V19M32 45V53.5" stroke="#7fb8a1" stroke-width="5" stroke-linecap="round" />
          </svg>
          <span>cashme</span>
        </div>
        <div class="meio">
          @if (modo() === 'login') {
            <h2>Saiba quanto você pode gastar hoje.</h2>
            <p>O CashMe projeta seu saldo dia a dia até o fim do mês, já contando fatura do cartão, contas fixas e a sua meta de sobra.</p>
          } @else {
            <h2>Comece pelo saldo de hoje. O resto a gente projeta.</h2>
            <p>Cadastre suas contas, cartões e lançamentos fixos e veja quanto sobra em cada dia do mês.</p>
          }
          <div class="previa" aria-hidden="true">
            <div class="rot">Diário disponível</div>
            <div class="valor mono">R$ 25,84<small>/dia</small></div>
            <div class="stats">
              <div><span>Saldo hoje</span><b class="mono">R$ 3.434,10</b></div>
              <div><span>Fim do mês</span><b class="mono">R$ 1.171,90</b></div>
              <div><span>Meta de sobra</span><b class="mono">R$ 500,00</b></div>
            </div>
          </div>
        </div>
        <div class="rodape">© {{ ano }} CashMe</div>
      </aside>

      <section class="area">
        <form class="form" (ngSubmit)="submit()">
          <div class="titulo">
            @if (vp.mobile()) { <img class="logo-m" src="logo.svg" alt="CashMe" width="52" height="52" /> }
            <h1>{{ modo() === 'login' ? 'Entrar' : 'Criar conta' }}</h1>
            <p>{{ modo() === 'login' ? 'Bem-vindo de volta. Use seu email e senha.' : 'Leva menos de um minuto.' }}</p>
          </div>

          <div class="segmento" role="tablist">
            <button type="button" role="tab" [class.ativo]="modo() === 'login'" [attr.aria-selected]="modo() === 'login'" (click)="trocar('login')">Entrar</button>
            <button type="button" role="tab" [class.ativo]="modo() === 'register'" [attr.aria-selected]="modo() === 'register'" (click)="trocar('register')">Criar conta</button>
          </div>

          @if (error()) {
            <div class="alerta" role="alert"><i>!</i>{{ error() }}</div>
          }

          <div class="campos">
            @if (modo() === 'register') {
              <label class="campo-e">Nome
                <span class="input"><input [(ngModel)]="name" name="name" required maxlength="120" autocomplete="name" /></span>
              </label>
            }
            <label class="campo-e">Email
              <span class="input" [class.erro]="error() && modo() === 'login'">
                <input type="email" [(ngModel)]="email" name="email" required autocomplete="email" />
              </span>
            </label>
            <label class="campo-e">Senha
              <span class="input" [class.erro]="error() && modo() === 'login'">
                <input [type]="mostrar() ? 'text' : 'password'" [(ngModel)]="password" name="password" required placeholder="••••••••"
                       minlength="8" maxlength="72"
                       [attr.autocomplete]="modo() === 'login' ? 'current-password' : 'new-password'" />
                <button type="button" class="acao" (click)="mostrar.set(!mostrar())">{{ mostrar() ? 'Ocultar' : 'Mostrar' }}</button>
              </span>
              @if (modo() === 'register') {
                <span class="dica" [class.feita]="password.length >= 8"><span class="ok">✓</span>Pelo menos 8 caracteres</span>
              }
            </label>
          </div>

          @if (modo() === 'register') {
            <div class="fuso">Fuso horário <b>{{ timezone }}</b> · detectado automaticamente</div>
          }

          <button class="botao" type="submit" [disabled]="busy() || !podeEnviar()">
            {{ busy() ? 'Aguarde…' : modo() === 'login' ? 'Entrar' : 'Criar conta' }}
          </button>

          <p class="troca">
            @if (modo() === 'login') {
              Não tem conta? <button type="button" (click)="trocar('register')">Criar conta</button>
            } @else {
              Já tem conta? <button type="button" (click)="trocar('login')">Entrar</button>
            }
          </p>
        </form>
      </section>
    </div>
  `,
})
export class LoginPage {
  protected readonly vp = inject(Viewport);
  private readonly api = inject(ApiService);
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);

  protected readonly modo = signal<Modo>(inject(ActivatedRoute).snapshot.data['modo'] === 'register' ? 'register' : 'login');
  protected readonly error = signal('');
  protected readonly busy = signal(false);
  protected readonly mostrar = signal(false);
  protected readonly ano = new Date().getFullYear();
  protected readonly timezone = Intl.DateTimeFormat().resolvedOptions().timeZone;
  name = '';
  email = '';
  password = '';

  protected trocar(modo: Modo) {
    if (modo === this.modo()) return;
    this.modo.set(modo);
    this.error.set('');
    history.replaceState(null, '', modo === 'login' ? '/login' : '/cadastro');
  }

  protected podeEnviar() {
    return !!this.email.trim() && this.password.length >= 8 && (this.modo() === 'login' || !!this.name.trim());
  }

  async submit() {
    if (!this.podeEnviar()) return;
    this.error.set('');
    this.busy.set(true);
    try {
      const res = this.modo() === 'login'
        ? await this.api.login({ email: this.email.trim(), password: this.password })
        : await this.api.register({
            name: this.name.trim(), email: this.email.trim(), password: this.password, timezone: this.timezone,
          });
      this.auth.save(res);
      this.router.navigateByUrl('/saldos');
    } catch (e) {
      this.error.set(errorMessage(e));
    } finally {
      this.busy.set(false);
    }
  }
}
