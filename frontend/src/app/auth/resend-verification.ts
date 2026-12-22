import { HttpClient } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, DestroyRef, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { NonNullableFormBuilder, ReactiveFormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { validEmail } from './auth-validation';

@Component({
  selector: 'app-resend-verification',
  imports: [ReactiveFormsModule, RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './auth-form.scss',
  template: `
    <main>
      <a routerLink="/login">Back to sign in</a>
      <h1>Resend verification email</h1>
      @if (state() !== 'accepted') {
        <form [formGroup]="form" (ngSubmit)="submit()" novalidate>
          <fieldset [disabled]="state() === 'pending'">
            <label for="email">Signup email</label>
            <input id="email" type="text" inputmode="email" autocomplete="email" autocapitalize="none"
              spellcheck="false" formControlName="email" required
              [attr.aria-invalid]="form.controls.email.touched && form.controls.email.invalid"
              [attr.aria-describedby]="form.controls.email.touched && form.controls.email.invalid ? 'email-error' : null">
            @if (form.controls.email.touched && form.controls.email.invalid) {
              <p id="email-error" class="error">Enter a valid email address.</p>
            }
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

  protected submit(): void {
    if (this.state() === 'pending' || this.state() === 'accepted') {
      return;
    }
    if (this.form.invalid) {
      this.form.markAllAsTouched();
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
