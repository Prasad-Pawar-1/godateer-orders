import { BrandLockup } from '../ui/brand-lockup';
import { HttpClient } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, DestroyRef, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { NonNullableFormBuilder, ReactiveFormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { Field } from '../ui/field';
import { validateForm } from '../ui/form-feedback';
import { validEmail } from './auth-validation';

@Component({
  selector: 'app-resend-verification',
  imports: [BrandLockup, ReactiveFormsModule, RouterLink, Field],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './auth-form.scss',
  template: `
    <main>
      <app-brand-lockup />
      <h1>Resend verification email</h1>
      @if (state() !== 'accepted') {
        <form [formGroup]="form" (ngSubmit)="submit($event)" novalidate>
          <fieldset [disabled]="state() === 'pending'">
            <app-field fieldId="email" label="Signup email" [control]="form.controls.email" [required]="true"
              [messages]="{ email: 'Enter a valid email address.' }">
              <input type="text" inputmode="email" autocomplete="email" formControlName="email" autocapitalize="none" spellcheck="false" required>
            </app-field>
            <button type="submit">Resend verification email</button>
          </fieldset>
        </form>
      }
      <div role="status">
        @switch (state()) {
          @case ('pending') { <p>Submitting request...</p> }
          @case ('accepted') {
            <p>If email verification can proceed, you will receive a verification email.</p>
          }
        }
      </div>
      <div role="alert">
        @if (state() === 'error') {
          <p class="error">Your request could not be submitted. Try again.</p>
        }
      </div>
      <a class="secondary-link" routerLink="/login">Back to sign in</a>
    </main>
  `,
})
export class ResendVerification {
  private readonly http = inject(HttpClient);
  private readonly destroy = inject(DestroyRef);
  protected readonly state = signal<'idle' | 'pending' | 'accepted' | 'error'>('idle');
  protected readonly form = inject(NonNullableFormBuilder).group({
    email: ['', ({ value }: { value: string }) => validEmail(value) ? null : { email: true }],
  });

  protected submit(event: Event): void {
    if (this.state() === 'pending' || this.state() === 'accepted') {
      return;
    }
    if (!validateForm(this.form, event.target)) {
      return;
    }

    this.state.set('pending');
    this.http.post('/api/auth/resend-verification', this.form.getRawValue(), {
      observe: 'response',
    }).pipe(takeUntilDestroyed(this.destroy)).subscribe({
      next: ({ status }) => this.state.set(status === 202 ? 'accepted' : 'error'),
      error: () => this.state.set('error'),
    });
  }
}
