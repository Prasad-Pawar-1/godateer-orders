import { BrandLockup } from '../ui/brand-lockup';
import { Location } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, DestroyRef, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { finalize } from 'rxjs';
import { CustomerApi } from '../customer/customer-api';
import { confirmPassword, emailValidators, passwordValidators } from '../customer/customer-validation';
import { Field } from '../ui/field';
import { validateForm } from '../ui/form-feedback';

@Component({
  selector: 'app-password-recovery',
  imports: [BrandLockup, ReactiveFormsModule, RouterLink, Field],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './auth-form.scss',
  template: `
    <main>
      <app-brand-lockup />
      <h1>{{ resetting ? 'Choose a new password' : 'Forgot your password?' }}</h1>
      @if (complete()) {
        <p role="status" class="feedback">{{ resetting ? 'Password changed. Sign in with your new password.'
          : 'If password reset can proceed, check your email for a reset link.' }}</p>
      } @else if (resetting && !validLink) {
        <p role="alert">This reset link is invalid. <a routerLink="/forgot-password">Request a new link</a>.</p>
      } @else if (resetting) {
        <form [formGroup]="passwords" (ngSubmit)="submit($event)" novalidate>
          <fieldset [disabled]="pending()">
            <app-field [password]="true" fieldId="reset-password" label="New password" [control]="passwords.controls.password" [required]="true"
              hint="Use 15–128 characters." [messages]="{ password: 'Use 15–128 characters.' }">
              <input type="password" autocomplete="new-password" formControlName="password" required
                (input)="passwords.controls.confirmation.updateValueAndValidity()">
            </app-field>
            <app-field [password]="true" fieldId="reset-confirm" label="Confirm password" [control]="passwords.controls.confirmation" [required]="true"
              [messages]="{ mismatch: 'Enter the same password again.' }">
              <input type="password" autocomplete="new-password" formControlName="confirmation" required>
            </app-field>
            <button type="submit">{{ pending() ? 'Saving…' : 'Reset password' }}</button>
          </fieldset>
        </form>
      } @else {
        <form [formGroup]="email" (ngSubmit)="submit($event)" novalidate>
          <fieldset [disabled]="pending()">
            <app-field fieldId="recovery-email" label="Email" [control]="email.controls.email" [required]="true"
              [messages]="{ email: 'Enter a valid email address.' }">
              <input type="text" inputmode="email" autocomplete="email" autocapitalize="none" spellcheck="false" formControlName="email" required>
            </app-field>
            <button type="submit">{{ pending() ? 'Sending…' : 'Send reset link' }}</button>
          </fieldset>
        </form>
      }
      @if (error()) { <p role="alert" class="error feedback">{{ error() }}
        @if (resetting) { <a routerLink="/forgot-password">Request a new link</a> }
      </p> }
      <a class="secondary-link" routerLink="/login">Back to sign in</a>
    </main>
  `,
})
export class PasswordRecovery {
  private readonly api = inject(CustomerApi);
  private readonly destroy = inject(DestroyRef);
  private readonly route = inject(ActivatedRoute).snapshot;
  private readonly token = this.route.fragment ?? '';
  protected readonly resetting = this.route.data['resetPassword'] === true;
  protected readonly validLink = /^[A-Za-z0-9_-]{43}$/.test(this.token);
  protected readonly pending = signal(false);
  protected readonly complete = signal(false);
  protected readonly error = signal('');
  private readonly fb = inject(NonNullableFormBuilder);
  protected readonly email = this.fb.group({ email: ['', emailValidators] });
  protected readonly passwords = this.fb.group({
    password: ['', passwordValidators(15)], confirmation: ['', [Validators.required, confirmPassword('password')]],
  });

  constructor() {
    if (this.resetting && this.token) inject(Location).replaceState('/reset-password');
  }

  protected submit(event: Event): void {
    if (this.pending() || this.complete() || (this.resetting && !this.validLink)) return;
    if (this.resetting) this.passwords.controls.confirmation.updateValueAndValidity();
    if (!validateForm(this.resetting ? this.passwords : this.email, event.target)) return;
    this.error.set('');
    this.pending.set(true);
    const request = this.resetting ? this.api.reset(this.token, this.passwords.controls.password.value)
      : this.api.forgot(this.email.controls.email.value);
    request.pipe(takeUntilDestroyed(this.destroy), finalize(() => this.pending.set(false))).subscribe({
      next: () => { this.passwords.reset(); this.email.reset(); this.complete.set(true); },
      error: (failure: unknown) => this.error.set(this.resetting && failure instanceof HttpErrorResponse && failure.status === 400
        ? 'This reset link is invalid or expired.' : 'The request could not be completed. Try again.'),
    });
  }
}
