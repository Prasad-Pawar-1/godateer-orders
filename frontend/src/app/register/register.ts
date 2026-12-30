import { BrandLockup } from '../ui/brand-lockup';
import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, DestroyRef, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { NonNullableFormBuilder, ReactiveFormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { Field } from '../ui/field';
import { validateForm } from '../ui/form-feedback';
import { validEmail, validName, validPassword } from '../auth/auth-validation';

type Submission =
  | { kind: 'idle' | 'pending' | 'accepted' }
  | { kind: 'error'; message: string };

const VALIDATION_FALLBACK = 'Check your name, email and password and try again.';
const RETRY_MESSAGE = 'Registration could not be submitted. Try again.';
const SAFE_VALIDATION_DETAILS = new Set([
  'Enter a valid name, email and password (15–128 characters).',
  'The request body must be valid JSON.',
]);

function submissionError(error: unknown): string {
  if (!(error instanceof HttpErrorResponse) || error.status !== 400) {
    return RETRY_MESSAGE;
  }
  if (typeof error.error === 'string') {
    try {
      const problem: unknown = JSON.parse(error.error);
      if (problem && typeof problem === 'object' && 'detail' in problem &&
          typeof problem.detail === 'string' && SAFE_VALIDATION_DETAILS.has(problem.detail)) {
        return problem.detail;
      }
    } catch {
      return VALIDATION_FALLBACK;
    }
  }
  return VALIDATION_FALLBACK;
}

@Component({
  selector: 'app-register',
  imports: [BrandLockup, ReactiveFormsModule, RouterLink, Field],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './register.html',
  styleUrl: '../auth/auth-form.scss',
})
export class Register {
  private readonly http = inject(HttpClient);
  private readonly destroy = inject(DestroyRef);
  protected readonly state = signal<Submission>({ kind: 'idle' });
  protected readonly form = inject(NonNullableFormBuilder).group({
    name: ['', ({ value }: { value: string }) =>
      validName(value) ? null : { name: true }],
    email: ['', ({ value }: { value: string }) => validEmail(value) ? null : { email: true }],
    password: ['', ({ value }: { value: string }) =>
      validPassword(value, 15) ? null : { password: true }],
  });

  protected submit(event: Event): void {
    const current = this.state().kind;
    if (current === 'pending' || current === 'accepted') {
      return;
    }
    if (!validateForm(this.form, event.target)) {
      this.state.set({ kind: 'error', message: VALIDATION_FALLBACK });
      return;
    }

    this.state.set({ kind: 'pending' });
    this.http.post('/api/auth/register', this.form.getRawValue(), {
      observe: 'response',
      responseType: 'text',
    }).pipe(takeUntilDestroyed(this.destroy)).subscribe({
      next: ({ status }) => {
        if (status === 202) {
          this.form.reset();
          this.state.set({ kind: 'accepted' });
        } else {
          this.state.set({ kind: 'error', message: RETRY_MESSAGE });
        }
      },
      error: (error: unknown) => this.state.set({ kind: 'error', message: submissionError(error) }),
    });
  }
}
