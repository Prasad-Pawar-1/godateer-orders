import { Location } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, DestroyRef, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { NonNullableFormBuilder, ReactiveFormsModule } from '@angular/forms';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { validPassword } from '../auth/auth-validation';
import { AdminApi } from './admin-api';

@Component({
  selector: 'app-accept-invitation',
  imports: [ReactiveFormsModule, RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: '../auth/auth-form.scss',
  template: `
    <main>
      <h1>Accept your Godateer administrator invitation</h1>
      @if (accepted()) {
        <p role="status">Invitation accepted. <a routerLink="/login">Sign in</a>.</p>
      } @else if (!validLink) {
        <p role="alert">Open the invitation link from your email.</p>
      } @else {
        <form [formGroup]="form" (ngSubmit)="submit()" novalidate>
          <fieldset [disabled]="pending()">
            <label for="password">New password</label>
            <input id="password" formControlName="password" type="password" autocomplete="new-password"
              aria-describedby="password-help" required>
            <p id="password-help">Use 15–128 characters.</p>
            <label for="confirmation">Confirm password</label>
            <input id="confirmation" formControlName="confirmation" type="password" autocomplete="new-password" required>
            <button type="submit">Accept invitation</button>
          </fieldset>
        </form>
        @if (pending()) { <p role="status">Accepting invitation…</p> }
        @if (error()) { <p role="alert" class="error">{{ error() }}</p> }
      }
    </main>
  `,
})
export class AcceptInvitation {
  private readonly api = inject(AdminApi);
  private readonly destroy = inject(DestroyRef);
  private readonly token = inject(ActivatedRoute).snapshot.fragment ?? '';
  protected readonly validLink = /^[A-Za-z0-9_-]{43}$/.test(this.token);
  protected readonly accepted = signal(false);
  protected readonly pending = signal(false);
  protected readonly error = signal('');
  protected readonly form = inject(NonNullableFormBuilder).group({ password: '', confirmation: '' });

  constructor() {
    if (this.token) {
      inject(Location).replaceState('/accept-invitation');
    }
  }

  protected submit(): void {
    if (this.pending() || this.accepted() || !this.validLink) return;
    const { password, confirmation } = this.form.getRawValue();
    if (!validPassword(password, 15) || password !== confirmation) {
      this.error.set('Enter a password of 15–128 characters and confirm it exactly.');
      return;
    }
    this.error.set('');
    this.pending.set(true);
    this.api.accept(this.token, password).pipe(takeUntilDestroyed(this.destroy)).subscribe({
      next: () => { this.form.reset(); this.pending.set(false); this.accepted.set(true); },
      error: (error: unknown) => {
        this.pending.set(false);
        this.error.set(error instanceof HttpErrorResponse && error.status === 400
          ? 'This invitation is invalid, expired or already used. Ask the account owner for a new link.'
          : 'Could not accept the invitation. Try again.');
      },
    });
  }
}
