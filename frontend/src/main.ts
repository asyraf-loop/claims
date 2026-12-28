import { CurrencyPipe, DatePipe, DecimalPipe, NgTemplateOutlet } from '@angular/common';
import { Component, computed, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { bootstrapApplication } from '@angular/platform-browser';

type Status = 'SUBMITTED' | 'IN_REVIEW' | 'AWAITING_INFORMATION' | 'SETTLED' | 'REJECTED';
type ClaimType = 'MOTOR' | 'PROPERTY';
type Outcome = 'SETTLE' | 'REJECT';
type User = { accountId: string; email: string; role: 'CLAIMANT' | 'OFFICER'; staffAdmin: boolean; csrfToken: string };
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
  assigneeLabel: string | null;
  updatedAt: string;
};
type Evidence = { id: string; fileName: string; sizeBytes: number };
type HistoryEntry = {
  occurredAt: string; eventType: string; actor: string; note: string | null; evidence: Evidence | null;
};
type Coverage = { policyNumber: string; currency: string; limit: number; deductible: number; maximumPayable: number; finding: string };
type Payout = {
  paidOn: string | null; externalReference: string | null; sandboxStatus: string | null;
  sandboxReference: string | null; sandboxAvailable: boolean;
};
type Detail = Claim & { history: HistoryEntry[]; reassignmentAvailable: boolean; coverage: Coverage | null; payout: Payout | null };
type Policy = { number: string; type: ClaimType; startsOn: string; endsOn: string; currency: string };
type Summary = {
  byStatus: Record<Status, number>;
  openWorkload: { officer: string | null; label: string | null; total: number }[];
  outstandingExposure: { currency: string; amount: number }[];
};
type Chart = {
  total: number;
  minimum: number | null;
  maximum: number | null;
  page: number;
  pageSize: number;
  claims: { id: string; type: ClaimType; incidentDate: string; status: Status; amount: number }[];
};
type ChartFilter = { currency: string; from: string; through: string };
type AuthMode = 'login' | 'register' | 'reset' | 'activate' | 'recovery';
type Assurance = {
  emailVerified: boolean; emailAvailable: boolean; emailRequired: boolean;
  mfaAvailable: boolean; mfaEnabled: boolean; mfaRequired: boolean;
};
type OfficerView = 'overview' | 'needs-action' | 'queue' | 'dashboard' | 'performance' | 'staff' | 'policies';
type ActionItem = Pick<Claim, 'id' | 'type' | 'incidentDate' | 'description'> & { waitingSince: string };
type Performance = {
  filed: number; assigned: number; decided: number; averageAssignmentHours: number | null;
  averageDecisionHours: number | null; underTwoDays: number; twoToSixDays: number; sevenDaysOrMore: number;
};
type StaffOfficer = {
  id: string; email: string; team: string | null; enabled: boolean; staffAdmin: boolean; activationPending: boolean;
};
type ClaimNotification = {
  id: string; claimId: string; eventType: 'INFORMATION_REQUESTED' | 'SETTLED' | 'REJECTED'; createdAt: string; read: boolean;
};
type ActionQueue = { replies: ActionItem[]; unassigned: ActionItem[] };

class ApiError extends Error {
  constructor(readonly status: number, message: string) { super(message); }
}

@Component({
  selector: 'claims-app',
  imports: [FormsModule, CurrencyPipe, DatePipe, DecimalPipe, NgTemplateOutlet],
  templateUrl: './app.html',
})
class ClaimsApp {
  readonly assurance = signal<Assurance | null>(null);
  readonly securityPage = signal(false);
  readonly authenticatorKey = signal('');
  readonly securityBlocked = computed(() => {
    const state = this.assurance();
    return !!(state?.emailRequired || state?.mfaRequired);
  });
  verifyEmailCode = '';
  authenticatorCode = '';
  enrollmentPassword = '';
  readonly user = signal<User | null>(null);
  readonly claims = signal<Claim[]>([]);
  readonly selected = signal<Detail | null>(null);
  readonly summary = signal<Summary | null>(null);
  readonly busy = signal(false);
  readonly error = signal('');
  readonly notice = signal('');
  readonly activationLink = new URL('/#activate-officer', window.location.origin);
  readonly authMode = signal<AuthMode>(window.location.hash === this.activationLink.hash ? 'activate' : 'login');
  readonly authTitles: Record<AuthMode, string> = {
    login: 'Sign in', register: 'Create a claimant account', reset: 'Reset password',
    activate: 'Activate officer account', recovery: 'Reset with a recovery code',
  };
  readonly resetStep = signal<'email' | 'pin' | 'password'>('email');
  readonly issuedRecovery = signal('');
  readonly officerView = signal<OfficerView>('overview');
  readonly officerTitles: Record<OfficerView, string> = {
    overview: 'Officer overview', 'needs-action': 'Needs my action', queue: 'Claims queue', dashboard: 'Claim amounts',
    performance: 'Team performance', staff: 'Staff administration', policies: 'Policy management',
  };
  readonly notifications = signal<ClaimNotification[]>([]);
  readonly showingNotifications = signal(false);
  readonly unreadCount = computed(() => this.notifications().filter(item => !item.read).length);
  private readonly notificationPoll = window.setInterval(() => {
    if (this.user()?.role === 'CLAIMANT' && !this.securityBlocked() && !this.busy() && !document.hidden) {
      void this.loadNotifications().catch(() => {});
    }
  }, 30000);
  readonly policies = signal<Policy[]>([]);
  policyDraft = this.emptyPolicy();
  readonly staff = signal<StaffOfficer[]>([]);
  readonly activation = signal<{ email: string; code: string } | null>(null);
  inviteEmail = '';
  inviteTeam = '';
  teamEdits: Record<string, string> = {};
  transferOfficer = '';
  payoutDate = '';
  payoutReference = '';
  payoutAmount: number | null = null;
  sandboxDestination = '';
  readonly performance = signal<Performance | null>(null);
  performanceFrom = '';
  performanceThrough = '';
  readonly actionQueue = signal<ActionQueue | null>(null);
  readonly actionGroups = computed(() => {
    const queue = this.actionQueue();
    if (!queue) return [];
    return [
      { id: 'replies', title: 'New replies on my claims', timeLabel: 'Reply received',
        emptyMessage: 'No claimant replies are waiting for your review.', items: queue.replies, focusReply: true },
      { id: 'unassigned', title: 'Unassigned claims', timeLabel: 'Submitted',
        emptyMessage: 'No claims are waiting to be picked up.', items: queue.unassigned, focusReply: false },
    ];
  });
  readonly chart = signal<Chart | null>(null);
  readonly chartCurrency = signal('MYR');
  readonly creating = signal(false);
  readonly action = signal<'request' | 'respond' | 'decision' | null>(null);
  readonly evidenceError = signal('');
  readonly isOfficer = computed(() => this.user()?.role === 'OFFICER');
  readonly statusFilter = signal<Status | 'ALL'>('ALL');
  readonly search = signal('');
  readonly visibleClaims = computed(() => {
    if (this.isOfficer() && this.officerView() === 'overview') return this.claims().slice(0, 6);
    const match = this.search().trim().toLowerCase();
    const status = this.statusFilter();
    return this.claims().filter(claim => (status === 'ALL' || claim.status === status)
      && (!match || [claim.id, claim.description, this.labels[claim.type]]
        .some(value => value.toLowerCase().includes(match))));
  });
  readonly openCount = computed(() => {
    const counts = this.summary()?.byStatus;
    return counts ? counts.SUBMITTED + counts.IN_REVIEW + counts.AWAITING_INFORMATION : 0;
  });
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
  evidenceFile: File | null = null;
  email = '';
  password = '';
  recoveryCode = '';
  resetPin = '';
  confirmPassword = '';
  chartFilter: ChartFilter = this.emptyFilter();
  outcome: Outcome = 'SETTLE';
  amount: number | null = null;
  private appliedFilter = this.emptyFilter();
  private notificationRequest = 0;

  ngOnDestroy() {
    window.clearInterval(this.notificationPoll);
  }

  async ngOnInit() {
    await this.run(async () => {
      try {
        this.user.set(await this.api<User>('/me'));
      } catch (error) {
        if (error instanceof ApiError && error.status === 401) return;
        throw error;
      }
      await this.initializeAccount();
    });
  }

  setAuthMode(mode: AuthMode) {
    if (mode !== 'activate' && window.location.hash === this.activationLink.hash) {
      const url = new URL(window.location.href);
      url.hash = '';
      window.history.replaceState(null, '', url);
    }
    this.authMode.set(mode);
    this.issuedRecovery.set('');
    this.resetStep.set('email');
    this.password = '';
    this.confirmPassword = '';
    this.resetPin = '';
    this.recoveryCode = '';
    this.error.set('');
    this.notice.set('');
  }

  signIn(email: string, password: string) {
    return this.run(async () => {
      const { csrfToken } = await this.api<{ csrfToken: string }>('/auth/csrf');
      try {
        await this.api<void>('/auth/login', new URLSearchParams({ email: email.trim(), password }), csrfToken);
      } catch (error) {
        if (error instanceof ApiError && error.status === 401) {
          throw new Error('Check your email and password.');
        }
        throw error;
      }
      this.password = '';
      this.user.set(await this.api<User>('/me'));
      await this.initializeAccount();
    });
  }

  submitAccount() {
    return this.run(async () => {
      const { csrfToken } = await this.api<{ csrfToken: string }>('/auth/csrf');
      const resetting = this.authMode() !== 'register';
      const email = this.email.trim();
      const body = resetting
        ? { email, password: this.password, recoveryCode: this.recoveryCode.trim() }
        : { email, password: this.password };
      const path = resetting ? '/auth/reset-password' : '/auth/register';
      const result = await this.api<{ recoveryCode: string }>(path, body, csrfToken);
      this.password = '';
      this.recoveryCode = '';
      this.issuedRecovery.set(result.recoveryCode);
    });
  }

  sendResetPin() {
    return this.run(async () => {
      const { csrfToken } = await this.api<{ csrfToken: string }>('/auth/csrf');
      await this.api<void>('/auth/password-reset/request', { email: this.email.trim() }, csrfToken);
      this.resetPin = '';
      this.resetStep.set('pin');
      this.notice.set('If this address is eligible, a six-digit PIN will arrive by email shortly.');
    });
  }

  verifyResetPin() {
    return this.run(async () => {
      const { csrfToken } = await this.api<{ csrfToken: string }>('/auth/csrf');
      await this.api<void>('/auth/password-reset/verify', { pin: this.resetPin.trim() }, csrfToken);
      this.resetPin = '';
      this.resetStep.set('password');
    });
  }

  completePasswordReset() {
    return this.run(async () => {
      const { csrfToken } = await this.api<{ csrfToken: string }>('/auth/csrf');
      const { recoveryCode } = await this.api<{ recoveryCode: string }>('/auth/password-reset/complete',
        { password: this.password, confirmPassword: this.confirmPassword }, csrfToken);
      this.password = '';
      this.confirmPassword = '';
      this.issuedRecovery.set(recoveryCode);
    });
  }

  signOut() {
    return this.run(async () => {
      await this.api<void>('/auth/logout', {});
      this.clearSession();
    });
  }

  private async initializeAccount() {
    await this.loadAssurance();
    if (this.securityBlocked()) this.securityPage.set(true);
    else await this.reload();
  }

  showSecurity() {
    return this.run(async () => {
      await this.loadAssurance();
      this.securityPage.set(true);
    });
  }

  sendEmailCode() {
    return this.run(async () => {
      await this.api<void>('/auth/email/send', {});
      this.notice.set('Verification code sent to your email.');
    });
  }

  confirmEmail() {
    return this.run(async () => {
      await this.api<void>('/auth/email/verify', { code: this.verifyEmailCode.trim() });
      this.verifyEmailCode = '';
      await this.updateAssurance('Email address verified.');
    });
  }

  beginAuthenticator() {
    return this.run(async () => {
      const setup = await this.api<{ secret: string }>('/auth/mfa/setup', { password: this.enrollmentPassword });
      this.enrollmentPassword = '';
      this.authenticatorKey.set(setup.secret);
    });
  }

  verifyAuthenticator(enrolling: boolean) {
    return this.run(async () => {
      await this.api<void>('/auth/mfa/' + (enrolling ? 'enroll' : 'challenge'),
        { code: this.authenticatorCode.trim() });
      this.authenticatorCode = '';
      this.authenticatorKey.set('');
      await this.updateAssurance(enrolling ? 'Authenticator enabled.' : 'Authenticator verified.');
    });
  }

  private async loadAssurance() {
    this.assurance.set(await this.api<Assurance>('/auth/security'));
  }

  private async updateAssurance(notice: string) {
    await this.loadAssurance();
    if (!this.securityBlocked()) await this.reload();
    this.notice.set(notice);
  }

  private clearSession() {
    this.assurance.set(null);
    this.securityPage.set(false);
    this.authenticatorKey.set('');
    this.verifyEmailCode = this.authenticatorCode = this.enrollmentPassword = '';
    this.user.set(null);
    this.claims.set([]);
    this.summary.set(null);
    this.selected.set(null);
    this.creating.set(false);
    this.cancelAction();
    this.chart.set(null);
    this.actionQueue.set(null);
    this.notifications.set([]);
    this.staff.set([]);
    this.policies.set([]);
    this.policyDraft = this.emptyPolicy();
    this.activation.set(null);
    this.inviteEmail = this.inviteTeam = this.transferOfficer = '';
    this.teamEdits = {};
    this.performance.set(null);
    this.performanceFrom = this.performanceThrough = '';
    this.showingNotifications.set(false);
    this.officerView.set('overview');
    this.statusFilter.set('ALL');
    this.search.set('');
    this.chartFilter = this.emptyFilter();
    this.appliedFilter = this.emptyFilter();
    this.chartCurrency.set('MYR');
    this.email = '';
    this.setAuthMode('login');
  }

  refresh() {
    return this.run(async () => {
      if (this.securityPage()) {
        await this.loadAssurance();
        return;
      }
      await this.reload();
      if (this.officerView() === 'dashboard') {
        await this.loadChart(this.appliedFilter, this.chart()?.page ?? 0);
      } else if (this.officerView() === 'needs-action') {
        await this.loadActionQueue();
      } else if (this.officerView() === 'performance') {
        await this.loadPerformance();
      }
      const previous = this.selected();
      if (previous) {
        this.selected.set(await this.api<Detail>('/claims/' + previous.id));
      }
    });
  }

  open(id: string, focusReply = false) {
    return this.run(async () => {
      this.transferOfficer = '';
      this.payoutDate = this.payoutReference = this.sandboxDestination = '';
      this.payoutAmount = null;
      const claim = await this.api<Detail>('/claims/' + id);
      this.showingNotifications.set(false);
      this.selected.set(claim);
      this.creating.set(false);
      this.cancelAction();
      if (this.isOfficer()) this.officerView.set('queue');
      const recentReply = focusReply ? claim.history.reduce(
        (latest, event, index) => event.eventType === 'INFORMATION_RECEIVED' ? index : latest, -1) : -1;
      const focusId = recentReply >= 0 ? 'claim-event-' + recentReply : 'claim-detail-title';
      requestAnimationFrame(() => document.getElementById(focusId)?.focus());
    });
  }

  showNotifications() {
    return this.run(async () => {
      this.securityPage.set(false);
      await this.loadNotifications();
      this.creating.set(false);
      this.cancelAction();
      this.showingNotifications.set(true);
    });
  }

  openNotification(item: ClaimNotification) {
    return this.run(async () => {
      this.selected.set(await this.api<Detail>('/claims/' + item.claimId));
      this.showingNotifications.set(false);
      requestAnimationFrame(() => document.getElementById('claim-detail-title')?.focus());
      if (!item.read) {
        await this.api<void>('/notifications/' + item.id + '/read', {});
        this.notificationRequest += 1;
        this.notifications.update(items => items.map(row => row.id === item.id ? { ...row, read: true } : row));
      }
    });
  }

  private async loadNotifications() {
    const request = ++this.notificationRequest;
    const accountId = this.user()?.accountId;
    const items = await this.api<ClaimNotification[]>('/notifications');
    if (this.user()?.accountId === accountId && request === this.notificationRequest) this.notifications.set(items);
  }

  recordPayout(claim: Detail) {
    return this.run(async () => {
      const payout = await this.api<Payout>('/admin/claims/' + claim.id + '/payout/external',
        { amount: this.payoutAmount, paidOn: this.payoutDate, reference: this.payoutReference });
      this.selected.set({ ...claim, payout });
      this.notice.set('External payment recorded.');
    });
  }

  runSandboxPayout(claim: Detail) {
    return this.run(async () => {
      const payout = await this.api<Payout>('/admin/claims/' + claim.id + '/payout/sandbox',
        { destination: this.sandboxDestination.trim() });
      this.selected.set({ ...claim, payout });
      this.notice.set('Stripe test transfer confirmed.');
    });
  }

  showClaimsQueue() {
    this.securityPage.set(false);
    this.officerView.set('queue');
  }

  showPolicies() {
    this.securityPage.set(false);
    this.officerView.set('policies');
  }

  createPolicy() {
    return this.run(async () => {
      const policy = await this.api<Policy>('/admin/policies', this.policyDraft);
      this.notice.set('Policy ' + policy.number + ' created.');
      this.policyDraft = this.emptyPolicy();
    });
  }

  private emptyPolicy() {
    return { number: '', claimantEmail: '', type: 'MOTOR', startsOn: '', endsOn: '', currency: 'MYR',
      limit: null as number | null, deductible: 0 };
  }

  showStaff() {
    return this.run(async () => {
      this.securityPage.set(false);
      await this.loadStaff();
      this.officerView.set('staff');
    });
  }

  inviteOfficer() {
    return this.run(async () => {
      this.activation.set(await this.api<{ email: string; code: string }>('/admin/officers',
        { email: this.inviteEmail.trim(), team: this.inviteTeam.trim() }));
      this.inviteEmail = this.inviteTeam = '';
      await this.loadStaff();
    });
  }

  saveTeam(officer: StaffOfficer) {
    return this.run(async () => {
      await this.api<void>('/admin/officers/' + officer.id + '/team', { team: this.teamEdits[officer.id] ?? '' });
      this.notice.set('Officer team saved.');
      await this.loadStaff();
    });
  }

  disableOfficer(officer: StaffOfficer) {
    if (!window.confirm('Deactivate ' + officer.email + '? Existing sessions will end.')) return;
    return this.run(async () => {
      await this.api<void>('/admin/officers/' + officer.id + '/disable', {});
      this.notice.set('Officer deactivated.');
      await this.loadStaff();
    });
  }

  reassignClaim(claim: Claim) {
    if (!this.transferOfficer) return;
    return this.update('/admin/claims/' + claim.id + '/assign', { officerId: this.transferOfficer }, 'Assignment updated.');
  }

  private async loadStaff() {
    const staff = await this.api<StaffOfficer[]>('/admin/officers');
    this.teamEdits = Object.fromEntries(staff.map(officer => [officer.id, officer.team ?? '']));
    this.staff.set(staff);
  }

  showPerformance() {
    return this.run(async () => {
      this.securityPage.set(false);
      await this.loadPerformance();
      this.officerView.set('performance');
    });
  }

  private async loadPerformance() {
    const filters = new URLSearchParams();
    if (this.performanceFrom) filters.set('from', this.performanceFrom);
    if (this.performanceThrough) filters.set('through', this.performanceThrough);
    this.performance.set(await this.api<Performance>('/staff/performance?' + filters));
  }

  showDashboard() {
    return this.run(async () => {
      this.securityPage.set(false);
      await this.loadChart(this.appliedFilter, this.chart()?.page ?? 0);
      this.officerView.set('dashboard');
    });
  }

  showActionQueue() {
    return this.run(async () => {
      this.securityPage.set(false);
      await this.loadActionQueue();
      this.selected.set(null);
      this.cancelAction();
      this.officerView.set('needs-action');
    });
  }

  private async loadActionQueue() {
    this.actionQueue.set(await this.api<ActionQueue>('/staff/needs-action'));
  }

  showOverview() {
    this.securityPage.set(false);
    this.selected.set(null);
    this.cancelAction();
    this.officerView.set('overview');
  }

  applyChartFilter() {
    return this.run(async () => {
      await this.loadChart(this.chartFilter, 0);
      this.appliedFilter = { ...this.chartFilter };
    });
  }

  chartPage(page: number) {
    return this.run(() => this.loadChart(this.appliedFilter, page));
  }

  private async loadChart(filter: ChartFilter, page: number) {
    const query = new URLSearchParams({ currency: filter.currency, page: String(page) });
    if (filter.from) query.set('from', filter.from);
    if (filter.through) query.set('through', filter.through);
    const result = await this.api<Chart>('/staff/claim-amounts?' + query);
    this.chart.set(result);
    this.chartCurrency.set(filter.currency);
  }

  private emptyFilter(): ChartFilter {
    return { currency: 'MYR', from: '', through: '' };
  }

  startClaim() {
    this.securityPage.set(false);
    this.showingNotifications.set(false);
    this.draft = this.emptyDraft();
    this.selected.set(null);
    this.creating.set(true);
    this.cancelAction();
    this.error.set('');
    this.notice.set('');
  }

  showMyClaims() {
    this.securityPage.set(false);
    this.showingNotifications.set(false);
    this.creating.set(false);
    this.cancelAction();
  }

  file() {
    if (this.evidenceError()) return;
    return this.run(async () => {
      let body: object = this.draft;
      if (this.evidenceFile) {
        const form = new FormData();
        form.set('claim', new Blob([JSON.stringify(this.draft)], { type: 'application/json' }));
        form.set('evidence', this.evidenceFile);
        body = form;
      }
      const claim = await this.api<Detail>('/claims', body);
      this.selected.set(claim);
      this.creating.set(false);
      this.cancelAction();
      this.notice.set('Your claim was submitted.');
      await this.reload();
    });
  }

  startAction(action: 'request' | 'respond' | 'decision') {
    this.note = '';
    this.evidenceFile = null;
    this.evidenceError.set('');
    this.amount = null;
    this.outcome = 'SETTLE';
    this.action.set(action);
    this.error.set('');
    this.notice.set('');
  }

  selectEvidence(input: HTMLInputElement) {
    const file = input.files?.[0] ?? null;
    this.evidenceFile = null;
    this.evidenceError.set('');
    if (!file) return;
    if (!/\.(pdf|png|jpe?g)$/i.test(file.name)) {
      this.evidenceError.set('Choose a PDF, PNG or JPEG file.');
    } else if (file.size === 0 || file.size > 5 * 1024 * 1024) {
      this.evidenceError.set('Choose a file between 1 byte and 5 MB.');
    } else {
      this.evidenceFile = file;
    }
  }

  clearEvidence(input: HTMLInputElement) {
    input.value = '';
    this.selectEvidence(input);
  }

  cancelAction() {
    this.evidenceFile = null;
    this.evidenceError.set('');
    this.action.set(null);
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
        if (this.evidenceError()) return;
        if (this.evidenceFile) {
          const form = new FormData();
          form.set('note', this.note);
          form.set('evidence', this.evidenceFile);
          return this.update('/claims/' + claim.id + '/respond', form, 'Your response and evidence were sent.');
        }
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
      this.cancelAction();
      this.notice.set(notice);
      await this.reload();
    });
  }

  private async reload() {
    this.claims.set(await this.api<Claim[]>('/claims'));
    if (this.isOfficer()) {
      this.summary.set(await this.api<Summary>('/staff/summary'));
      if (this.user()?.staffAdmin) await this.loadStaff();
    } else {
      await this.loadNotifications();
      this.policies.set(await this.api<Policy[]>('/policies'));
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
      if (error instanceof ApiError && error.status === 401 && this.user()) {
        this.clearSession();
      }
      this.error.set(error instanceof Error ? error.message : 'The request failed. Try again.');
    } finally {
      this.busy.set(false);
    }
  }

  private async api<T>(path: string, body?: object, csrf = this.user()?.csrfToken): Promise<T> {
    const headers: Record<string, string> = {};
    let payload: BodyInit | undefined;
    if (body !== undefined) {
      headers['X-CSRF-TOKEN'] = csrf ?? '';
      if (body instanceof URLSearchParams || body instanceof FormData) {
        payload = body;
      } else {
        headers['Content-Type'] = 'application/json';
        payload = JSON.stringify(body);
      }
    }
    let response: Response;
    try {
      response = await fetch('/api' + path, {
        method: body === undefined ? 'GET' : 'POST',
        headers,
        body: payload,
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
        413: 'Evidence must be 5 MB or smaller.',
        429: 'Too many attempts. Wait one minute and try again.',
        502: 'Could not reach the claims service.',
      };
      throw new ApiError(response.status, problem?.errors?.join('. ') || problem?.detail || messages[response.status]
        || 'The request failed. Try again.');
    }
    if (response.status === 202 || response.status === 204) return undefined as T;
    return response.json() as Promise<T>;
  }

  private emptyDraft(): {
    type: ClaimType; incidentDate: string; description: string; currency: string; estimatedLoss: number | null; policyNumber: string;
  } {
    return { type: 'MOTOR', incidentDate: '', description: '', currency: 'MYR', estimatedLoss: null, policyNumber: '' };
  }
}

bootstrapApplication(ClaimsApp).catch(error => console.error(error));
