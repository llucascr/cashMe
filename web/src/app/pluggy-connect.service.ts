import { Injectable, inject } from '@angular/core';
import { ApiService } from './api.service';

/** Resultado da janela da Pluggy: o id do item conectado, ou null se o usuário fechou ou deu erro. */
export type ConnectResult = { itemId: string } | { error: string } | null;

/**
 * Abre o Pluggy Connect (o mesmo SDK que o react-pluggy-connect embrulha). O connect token vem da API, que guarda as
 * credenciais da Pluggy; o navegador nunca vê CLIENT_ID nem CLIENT_SECRET.
 */
@Injectable({ providedIn: 'root' })
export class PluggyConnectService {
  private readonly api = inject(ApiService);

  /** Abre a janela; com connectionId, reconecta aquela conexão em vez de criar outra. */
  async open(connectionId?: string): Promise<ConnectResult> {
    const { accessToken, includeSandbox, updateItem } = await this.api.connectToken(connectionId);
    // carregado só quando o usuário pede para conectar, para não pesar nas outras telas
    const { PluggyConnect } = await import('pluggy-connect-sdk');
    return new Promise<ConnectResult>((resolve) => {
      let done = false;
      const finish = (r: ConnectResult) => {
        if (!done) {
          done = true;
          resolve(r);
        }
      };
      const connect = new PluggyConnect({
        connectToken: accessToken,
        includeSandbox,
        updateItem: updateItem ?? undefined,
        onSuccess: ({ item }) => finish({ itemId: item.id }),
        onError: (e) => finish({ error: e.message }),
        onClose: () => finish(null),
      });
      connect.init().catch((e: unknown) => finish({ error: String(e) }));
    });
  }
}
