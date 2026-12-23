import { CurrencyPipe, DatePipe } from '@angular/common';
import { Component, computed, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { bootstrapApplication } from '@angular/platform-browser';

type Status = 'SUBMITTED' | 'IN_REVIEW' | 'AWAITING_INFORMATION' | 'SETTLED' | 'REJECTED';
type ClaimType = 'MOTOR' | 'PROPERTY';
type Outcome = 'SETTLE' | 'REJECT';
type User = { username: string; role: 'CLAIMANT' | 'OFFICER'; csrfToken: string };
type Claim = {
  id: string;
  type: ClaimType;
  incidentDate: string;
  description: string;
  status: Status;
  currency: string;
  estimatedLoss: number;
  approvedAmount: number | null;
  officer: string | null;
  updatedAt: string;
};
type HistoryEntry = { occurredAt: string; eventType: string; actor: string; note: string | null };
type Detail = Claim & { history: HistoryEntry[] };
type Summary = {
  byStatus: Record<Status, number>;
  openWorkload: { officer: string | null; total: number }[];
  outstandingExposure: { currency: string; amount: number }[];
};

@Component({
  selector: 'claims-app',
  imports: [FormsModule, CurrencyPipe, DatePipe],
  templateUrl: './app.html',
})
class ClaimsApp {
  readonly user = signal<User | null>(null);
  readonly claims = signal<Claim[]>([]);
  readonly selected = signal<Detail | null>(null);
  readonly summary = signal<Summary | null>(null);
  readonly busy = signal(false);
  readonly error = signal('');
  readonly notice = signal('');
  readonly creating = signal(false);
  readonly action = signal<'request' | 'respond' | 'decision' | null>(null);
  readonly isOfficer = computed(() => this.user()?.role === 'OFFICER');
  readonly statuses: Status[] = ['SUBMITTED', 'IN_REVIEW', 'AWAITING_INFORMATION', 'SETTLED', 'REJECTED'];
  readonly currencies = ['MYR', 'SGD', 'HKD', 'AUD', 'THB', 'IDR'];
  readonly labels: Record<string, string> = {
    MOTOR: 'Motor', PROPERTY: 'Property',
    SUBMITTED: 'Submitted', IN_REVIEW: 'In review', AWAITING_INFORMATION: 'Awaiting information',
    SETTLED: 'Settled', REJECTED: 'Rejected', ASSIGNED: 'Assigned',
    INFORMATION_REQUESTED: 'Information requested', INFORMATION_RECEIVED: 'Information received',
  };
  draft = this.emptyDraft();
  note = '';
  outcome: Outcome = 'SETTLE';
  amount: number | null = null;
  private authorization = '';

  async signIn(username: string) {
    await this.run(async () => {
      this.authorization = 'Basic ' + btoa(username + ':claims-demo');
      const user = await this.api<User>('/me');
      this.user.set(user);
      await this.reload();
    });
  }

  signOut() {
    this.authorization = '';
    this.user.set(null);
    this.claims.set([]);
    this.summary.set(null);
    this.selected.set(null);
    this.creating.set(false);
    this.action.set(null);
    this.error.set('');
    this.notice.set('');
  }

  refresh() {
    return this.run(async () => {
      await this.reload();
      const previous = this.selected();
      if (previous) {
        this.selected.set(await this.api<Detail>('/claims/' + previous.id));
      }
    });
  }

  open(id: string) {
    return this.run(async () => {
      this.selected.set(await this.api<Detail>('/claims/' + id));
      this.creating.set(false);
      this.action.set(null);
    });
  }

  startClaim() {
    this.draft = this.emptyDraft();
    this.selected.set(null);
    this.creating.set(true);
    this.action.set(null);
    this.error.set('');
    this.notice.set('');
  }

  file() {
    return this.run(async () => {
      const claim = await this.api<Detail>('/claims', this.draft);
      this.selected.set(claim);
      this.creating.set(false);
      this.notice.set('Your claim was submitted.');
      await this.reload();
    });
  }

  startAction(action: 'request' | 'respond' | 'decision') {
    this.note = '';
    this.amount = null;
    this.outcome = 'SETTLE';
    this.action.set(action);
    this.error.set('');
    this.notice.set('');
  }

  assign(claim: Claim) {
    return this.update('/staff/claims/' + claim.id + '/assign', {}, 'Claim assigned to you.');
  }

  submitAction(claim: Claim) {
    const staffClaim = '/staff/claims/' + claim.id;
    switch (this.action()) {
      case 'request':
        return this.update(staffClaim + '/request-information', { note: this.note }, 'Information requested.');
      case 'respond':
        return this.update('/claims/' + claim.id + '/respond', { note: this.note }, 'Your response was sent.');
      case 'decision':
        return this.update(staffClaim + '/decision', {
          outcome: this.outcome,
          approvedAmount: this.outcome === 'SETTLE' ? this.amount : null,
          note: this.note,
        }, 'Decision recorded.');
      default:
        return;
    }
  }

  private update(path: string, body: object, notice: string) {
    return this.run(async () => {
      this.selected.set(await this.api<Detail>(path, body));
      this.action.set(null);
      this.notice.set(notice);
      await this.reload();
    });
  }

  private async reload() {
    this.claims.set(await this.api<Claim[]>('/claims'));
    if (this.isOfficer()) {
      this.summary.set(await this.api<Summary>('/staff/summary'));
    }
  }

  private async run(operation: () => Promise<void>) {
    if (this.busy()) return;
    this.busy.set(true);
    this.error.set('');
    this.notice.set('');
    try {
      await operation();
    } catch (error) {
      this.error.set(error instanceof Error ? error.message : 'The request failed. Try again.');
    } finally {
      this.busy.set(false);
    }
  }

  private async api<T>(path: string, body?: object): Promise<T> {
    const headers: Record<string, string> = { Authorization: this.authorization };
    if (body !== undefined) {
      headers['Content-Type'] = 'application/json';
      headers['X-CSRF-TOKEN'] = this.user()?.csrfToken ?? '';
    }
    let response: Response;
    try {
      response = await fetch('/api' + path, {
        method: body === undefined ? 'GET' : 'POST',
        headers,
        body: body === undefined ? undefined : JSON.stringify(body),
        cache: 'no-store',
      });
    } catch {
      throw new Error('Could not reach the claims service.');
    }
    if (!response.ok) {
      const problem = await response.json().catch(() => null);
      const messages: Record<number, string> = {
        401: 'Sign in again to continue.',
        403: 'This account cannot perform that action.',
        404: 'The claim could not be found.',
        502: 'Could not reach the claims service.',
      };
      throw new Error(problem?.errors?.join('. ') || problem?.detail || messages[response.status]
        || 'The request failed. Try again.');
    }
    return response.json() as Promise<T>;
  }

  private emptyDraft(): {
    type: ClaimType; incidentDate: string; description: string; currency: string; estimatedLoss: number | null;
  } {
    return { type: 'MOTOR', incidentDate: '', description: '', currency: 'MYR', estimatedLoss: null };
  }
}

bootstrapApplication(ClaimsApp).catch(error => console.error(error));
