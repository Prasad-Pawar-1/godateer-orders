import { HttpErrorResponse } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, DestroyRef, inject, OnInit, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Router, RouterLink } from '@angular/router';
import { AccountProfile, AuthService } from './auth.service';

type ProfileState =
  | { kind: 'loading' }
  | { kind: 'loaded'; profile: AccountProfile }
  | { kind: 'error'; message: string };

@Component({
  selector: 'app-account',
  imports: [RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './auth-form.scss',
  template: `
    <main>
      <a routerLink="/" fragment="catalogue">Browse catalogue</a>
      <h1>Your account</h1>
      @let current = state();
      @switch (current.kind) {
        @case ('loading') {
          <p role="status">Loading your account…</p>
        }
        @case ('loaded') {
          <dl>
            <dt>Name</dt>
            <dd>{{ current.profile.name }}</dd>
            <dt>Email</dt>
            <dd>{{ current.profile.email }}</dd>
            @if (current.profile.role === 'ADMIN' || current.profile.role === 'SUPER_ADMIN') {
              <dt>Staff role</dt>
              <dd>{{ current.profile.role === 'SUPER_ADMIN' ? 'Super admin' : 'Admin' }}</dd>
            }
          </dl>
          @if (current.profile.role === 'ADMIN' || current.profile.role === 'SUPER_ADMIN') {
            <a routerLink="/admin">Admin dashboard</a>
          }
        }
        @case ('error') {
          <p role="alert" class="error">{{ current.message }}</p>
          <button type="button" (click)="loadProfile()">Try again</button>
        }
      }
      <div>
        <button type="button" [disabled]="signOutPending()" (click)="signOut()">Sign out</button>
        <div role="status">
          @if (signOutPending()) { <p>Signing out…</p> }
        </div>
        <div role="alert">
          @if (signOutError(); as error) { <p class="error">{{ error }}</p> }
        </div>
      </div>
    </main>
  `,
})
export class Account implements OnInit {
  private readonly auth = inject(AuthService);
  private readonly destroy = inject(DestroyRef);
  private readonly router = inject(Router);
  protected readonly state = signal<ProfileState>({ kind: 'loading' });
  protected readonly signOutPending = signal(false);
  protected readonly signOutError = signal('');

  ngOnInit(): void {
    this.loadProfile();
  }

  protected loadProfile(): void {
    this.state.set({ kind: 'loading' });
    this.auth.getProfile().pipe(takeUntilDestroyed(this.destroy)).subscribe({
      next: (profile) => this.state.set({ kind: 'loaded', profile }),
      error: (error: unknown) => this.state.set({
        kind: 'error',
        message: error instanceof HttpErrorResponse && error.status === 403
          ? 'A security check prevented your account from loading.'
          : 'Your account could not be loaded.',
      }),
    });
  }

  protected signOut(): void {
    if (this.signOutPending()) {
      return;
    }
    this.signOutPending.set(true);
    this.signOutError.set('');
    this.auth.logout().pipe(takeUntilDestroyed(this.destroy)).subscribe({
      next: () => { void this.router.navigateByUrl('/login', { replaceUrl: true }); },
      error: (error: unknown) => {
        this.signOutPending.set(false);
        this.signOutError.set(error instanceof HttpErrorResponse && error.status === 403
          ? 'The security check for sign-out failed. Try signing out again.'
          : 'Sign-out could not be confirmed. Try again.');
      },
    });
  }
}
