import { BrandLockup } from '../ui/brand-lockup';
import { HttpErrorResponse } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, DestroyRef, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { NonNullableFormBuilder, ReactiveFormsModule } from '@angular/forms';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { Field } from '../ui/field';
import { validateForm } from '../ui/form-feedback';
import { validEmail, validPassword } from './auth-validation';
import { AuthService } from './auth.service';

@Component({
  selector: 'app-login',
  imports: [BrandLockup, ReactiveFormsModule, RouterLink, Field],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './login.html',
  styleUrl: './auth-form.scss',
})
export class Login {
  private readonly auth = inject(AuthService);
  private readonly destroy = inject(DestroyRef);
  private readonly router = inject(Router);
  private readonly sessionRestoreFailure: unknown =
    this.router.currentNavigation()?.extras.state?.['sessionRestoreFailure'];
  protected readonly pending = signal(false);
  protected readonly cartSignIn = inject(ActivatedRoute).snapshot.queryParamMap.get('cart') === 'sign-in';
  protected readonly passwordChanged = this.router.currentNavigation()?.extras.state?.['passwordChanged'] === true;
  protected readonly errorMessage = signal(this.sessionRestoreFailure === 'changed'
    ? 'The browser session changed in another tab. Sign in to continue.'
    : this.sessionRestoreFailure === 'csrf'
    ? 'Your session could not be restored because the security check failed. Try signing in.'
    : this.sessionRestoreFailure === 'unavailable'
      ? 'Your session could not be restored. Try signing in.'
      : '');
  protected readonly form = inject(NonNullableFormBuilder).group({
    email: ['', ({ value }: { value: string }) => validEmail(value) ? null : { email: true }],
    password: ['', ({ value }: { value: string }) =>
      validPassword(value, 1) ? null : { password: true }],
  });

  protected submit(event: Event): void {
    if (this.pending()) {
      return;
    }
    if (!validateForm(this.form, event.target)) {
      this.errorMessage.set('Check your email and password.');
      return;
    }
    this.errorMessage.set('');
    this.pending.set(true);
    this.auth.login(this.form.getRawValue()).pipe(takeUntilDestroyed(this.destroy)).subscribe({
      next: () => {
        this.form.controls.password.reset();
        void this.router.navigateByUrl('/account');
      },
      error: (error: unknown) => {
        this.pending.set(false);
        if (error instanceof HttpErrorResponse && error.status === 409) {
          this.errorMessage.set('The browser session changed in another tab. Sign in to continue.');
        } else if (error instanceof HttpErrorResponse && error.status === 401) {
          this.errorMessage.set('Sign-in failed. Check your email and password.');
        } else if (error instanceof HttpErrorResponse && error.status === 400) {
          this.errorMessage.set('Check your email and password.');
        } else if (error instanceof HttpErrorResponse && error.status === 403) {
          this.errorMessage.set('The security check for sign-in failed. Try again.');
        } else {
          this.errorMessage.set('Sign-in is temporarily unavailable. Try again.');
        }
      },
    });
  }
}
