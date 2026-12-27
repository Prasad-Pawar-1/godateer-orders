import { HttpErrorResponse } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, DestroyRef, inject, signal } from '@angular/core';
import { takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { BehaviorSubject, catchError, map, Observable, of, startWith, switchMap } from 'rxjs';
import { validEmail, validName } from '../auth/auth-validation';
import { AdminApi, Administrator, AdminPage, AdminQuery } from './admin-api';
import { Field } from '../ui/field';
import { problemDetail, setFieldError, validateForm } from '../ui/form-feedback';
import { Modal } from '../ui/modal';

type Results =
  | { kind: 'loading' | 'error' }
  | { kind: 'loaded'; page: AdminPage };

@Component({
  selector: 'app-admin-accounts',
  imports: [ReactiveFormsModule, RouterLink, Field, Modal],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './admin-accounts.html',
  styleUrl: './admin.scss',
})
export class AdminAccounts {
  private readonly api = inject(AdminApi);
  private readonly destroy = inject(DestroyRef);
  private readonly forms = inject(NonNullableFormBuilder);
  private readonly query = new BehaviorSubject<AdminQuery>({
    query: '', status: '', sort: 'name', direction: 'asc', page: 0, size: 20,
  });
  protected readonly filters = this.forms.group({
    query: ['', Validators.maxLength(254)],
    status: this.forms.control<AdminQuery['status']>(''),
    sort: this.forms.control<AdminQuery['sort']>('name'),
    direction: this.forms.control<AdminQuery['direction']>('asc'),
  });
  protected readonly invitation = this.forms.group({
    name: ['', [Validators.required, ({ value }: { value: string }) => validName(value) ? null : { name: true }]],
    email: ['', [Validators.required, ({ value }: { value: string }) => validEmail(value) ? null : { email: true }]],
  });
  protected readonly confirmation = signal<Administrator | null>(null);
  protected readonly pending = signal(false);
  protected readonly feedback = signal<{ message: string; error: boolean } | null>(null);
  protected readonly results = toSignal(this.query.pipe(switchMap(query => this.api.list(query).pipe(
    map((page): Results => ({ kind: 'loaded', page })),
    startWith({ kind: 'loading' } as const),
    catchError(() => of<Results>({ kind: 'error' })),
  ))), { requireSync: true });

  protected filter(event?: Event): void {
    if (event && !validateForm(this.filters, event.target)) return;
    this.query.next({ ...this.query.value, ...this.filters.getRawValue(), page: 0 });
  }

  protected goTo(page: number): void {
    this.query.next({ ...this.query.value, page });
  }

  protected invite(event: Event): void {
    if (this.pending()) return;
    if (!validateForm(this.invitation, event.target)) return;
    this.run(this.api.invite(this.invitation.getRawValue()), 'Invitation queued for delivery.', () => this.invitation.reset(),
      failure => {
        if (problemDetail(failure) !== 'An account already uses that email.') return false;
        setFieldError(this.invitation.controls.email, 'An account already uses this email.', event.target, 'invite-email');
        return true;
      });
  }

  protected resend(id: number): void {
    this.run(this.api.resend(id), 'New invitation queued for delivery.');
  }

  protected confirmStatus(): void {
    const account = this.confirmation();
    if (!account) return;
    const enable = account.status === 'DISABLED';
    this.run(this.api.setEnabled(account.id, enable), enable ? 'Administrator enabled.' : 'Administrator disabled.',
      () => this.confirmation.set(null));
  }

  private run(request: Observable<unknown>, message: string, success?: () => void,
      fieldFailure?: (failure: unknown) => boolean): void {
    if (this.pending()) return;
    this.pending.set(true);
    this.feedback.set(null);
    request.pipe(takeUntilDestroyed(this.destroy)).subscribe({
      next: () => {
        this.pending.set(false);
        success?.();
        this.feedback.set({ message, error: false });
        this.goTo(this.query.value.page);
      },
      error: (failure: unknown) => {
        this.pending.set(false);
        if (fieldFailure?.(failure)) return;
        const status = failure instanceof HttpErrorResponse ? failure.status : 0;
        const detail = status === 429 ? 'Wait five minutes before resending this invitation.'
          : status === 409 ? 'This conflicts with an existing account or its current status. Refresh the list and check the email.'
          : status === 401 ? 'Your session expired. Sign in again and retry.'
          : status === 403 ? 'The request failed an access or security check. Reload and try again.'
          : 'Could not complete the request. Try again.';
        this.feedback.set({ message: detail, error: true });
      },
    });
  }
}
