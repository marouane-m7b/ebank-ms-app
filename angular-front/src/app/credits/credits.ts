import { Component, inject, signal } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { FormsModule } from '@angular/forms';
import { firstValueFrom } from 'rxjs';
import Keycloak from 'keycloak-js';

interface Credit {
  reference: string;
  amount: number;
  months: number;
  channel: string;
  status: 'PENDING' | 'APPROVED' | 'REJECTED';
  reason: string | null;
}

interface Notification {
  id: string;
  reference: string;
  status: 'APPROVED' | 'REJECTED';
}

interface Dashboard {
  pending: number;
  approved: number;
  rejected: number;
  averageDecisionSeconds: number | null;
}

@Component({
  selector: 'app-credits',
  imports: [FormsModule],
  templateUrl: './credits.html',
})
export class Credits {
  private readonly http = inject(HttpClient);
  private readonly api = 'http://localhost:9999/credits';
  private readonly auth = new Keycloak({
    url: 'http://localhost:8080', realm: 'ebank', clientId: 'ebank-angular',
  });
  readonly signedIn = signal(false);
  readonly advisor = signal(false);
  readonly requests = signal<Credit[]>([]);
  readonly notifications = signal<Notification[]>([]);
  readonly notificationsUnavailable = signal(false);
  readonly linkCode = signal('');
  readonly dashboard = signal<Dashboard | null>(null);
  readonly message = signal('');
  readonly busy = signal(false);
  readonly statusLabels = { PENDING: 'En attente', APPROVED: 'Acceptée', REJECTED: 'Refusée' };
  amount = 1000;
  months = 12;
  confirmed = false;
  from = '';
  to = '';
  reasons: Record<string, string> = {};

  constructor() {
    void this.perform(async () => {
      const signedIn = await this.auth.init({ checkLoginIframe: false, pkceMethod: 'S256' });
      this.signedIn.set(signedIn);
      this.advisor.set(this.auth.hasRealmRole('conseiller'));
      if (signedIn) await this.load();
    });
  }

  login() {
    return this.perform(() => this.auth.login());
  }

  logout() {
    return this.perform(() => this.auth.logout({ redirectUri: location.origin + '/credits' }));
  }

  refresh() {
    return this.perform(() => this.load());
  }

  linkTelegram() {
    return this.perform(async () => {
      const link = await firstValueFrom(this.http.post<{code: string}>(
        this.api + '/telegram-link', {}, await this.options()));
      this.linkCode.set(link.code);
    });
  }

  submit() {
    if (!this.confirmed) return;
    return this.perform(async () => {
      const created = await firstValueFrom(this.http.post<Credit>(this.api, {
        amount: this.amount, months: this.months,
      }, await this.options()));
      this.confirmed = false;
      this.message.set('Demande déposée. Référence ' + created.reference);
      await this.load();
    });
  }

  decide(reference: string, status: 'APPROVED' | 'REJECTED') {
    const reason = this.reasons[reference]?.trim();
    if (!reason) return;
    return this.perform(async () => {
      await firstValueFrom(this.http.post(this.api + '/' + reference + '/decision',
        { status, reason }, await this.options()));
      delete this.reasons[reference];
      await this.load();
    });
  }

  private async load() {
    const options = await this.options();
    if (!this.advisor()) {
      const [requests, notifications] = await Promise.allSettled([
        firstValueFrom(this.http.get<Credit[]>(this.api + '/mine', options)),
        firstValueFrom(this.http.get<Notification[]>('http://localhost:9999/notifications', options)),
      ]);
      if (requests.status === 'rejected') throw requests.reason;
      this.requests.set(requests.value);
      this.notificationsUnavailable.set(notifications.status === 'rejected');
      if (notifications.status === 'fulfilled') this.notifications.set(notifications.value);
      return;
    }
    const params: Record<string, string> = {};
    if (this.from) params['from'] = this.from;
    if (this.to) params['to'] = this.to;
    const [requests, dashboard] = await Promise.all([
      firstValueFrom(this.http.get<Credit[]>(this.api, { ...options, params })),
      firstValueFrom(this.http.get<Dashboard>(this.api + '/dashboard', { ...options, params })),
    ]);
    this.requests.set(requests);
    this.dashboard.set(dashboard);
  }

  private async options() {
    await this.auth.updateToken(30);
    return { headers: { Authorization: 'Bearer ' + this.auth.token } };
  }

  private async perform(action: () => Promise<unknown>) {
    if (this.busy()) return;
    this.busy.set(true);
    this.message.set('');
    try {
      await action();
    } catch {
      this.message.set('Opération impossible. Vérifiez votre session et réessayez.');
    } finally {
      this.busy.set(false);
    }
  }
}
