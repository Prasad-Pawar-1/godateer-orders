import { BrandLockup } from '../ui/brand-lockup';
import { Location } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, DestroyRef, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { AbstractControl, NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { validPassword } from '../auth/auth-validation';
import { AdminApi } from './admin-api';
import { Field } from '../ui/field';
import { validateForm } from '../ui/form-feedback';

@Component({
  selector: 'app-accept-invitation',
  imports: [BrandLockup, ReactiveFormsModule, RouterLink, Field],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: '../auth/auth-form.scss',
  template: `
    <main>
      <app-brand-lockup />
      <h1>Accept your Godateer administrator invitation</h1>
      @if (accepted()) {
        <p role="status">Invitation accepted. <a routerLink="/login">Sign in</a>.</p>
      } @else if (!validLink) {
        <p role="alert">Open the invitation link from your email.</p>
      } @else {
        <form [formGroup]="form" (ngSubmit)="submit($event)" novalidate>
          <fieldset [disabled]="pending()">
            <app-field [password]="true" fieldId="password" label="New password" [control]="form.controls.password" [required]="true"
              [messages]="{ password: 'Use 15–128 characters.' }" hint="Use 15–128 characters.">
              <input formControlName="password" type="password" autocomplete="new-password" required
                (input)="form.controls.confirmation.updateValueAndValidity()">
            </app-field>
            <app-field [password]="true" fieldId="confirmation" label="Confirm password" [control]="form.controls.confirmation" [required]="true"
              [messages]="{ mismatch: 'Enter the same password again.' }">
              <input formControlName="confirmation" type="password" autocomplete="new-password" required>
            </app-field>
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
  protected readonly form = inject(NonNullableFormBuilder).group({
    password: ['', [Validators.required, ({ value }: { value: string }) =>
      validPassword(value, 15) ? null : { password: true }]],
    confirmation: ['', [Validators.required, (control: AbstractControl) => control.parent &&
      control.value !== control.parent.get('password')?.value ? { mismatch: true } : null]],
  });

  constructor() {
    if (this.token) {
      inject(Location).replaceState('/accept-invitation');
    }
  }

  protected submit(event: Event): void {
    if (this.pending() || this.accepted() || !this.validLink) return;
    this.form.controls.confirmation.updateValueAndValidity();
    if (!validateForm(this.form, event.target)) return;
    const { password } = this.form.getRawValue();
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
