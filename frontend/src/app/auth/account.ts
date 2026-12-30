import { HttpErrorResponse } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, DestroyRef, inject, OnInit, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { AccountProfile, AuthService } from './auth.service';
import { CustomerSettings } from '../customer/customer-settings';

type ProfileState =
  | { kind: 'loading' }
  | { kind: 'loaded'; profile: AccountProfile }
  | { kind: 'error'; message: string };

@Component({
  selector: 'app-account',
  imports: [RouterLink, CustomerSettings],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <main class="workspace workspace-narrow">
      <header class="page-heading">
        <h1>My account</h1>
        @if (fromCheckout) { <a class="secondary-link" routerLink="/checkout">Return to checkout</a> }
      </header>
      @let current = state();
      @switch (current.kind) {
        @case ('loading') {
          <p role="status">Loading your account…</p>
        }
        @case ('loaded') {
          @if (current.profile.role === 'CUSTOMER') {
            <app-customer-settings [account]="current.profile" [showAddressesInitially]="fromCheckout"
              (profileChanged)="rename($event)" />
            <section class="workspace-section" aria-labelledby="order-history-title">
              <div class="section-heading">
                <h2 id="order-history-title">Order history</h2>
                <a class="secondary-link" routerLink="/orders">View and track orders</a>
              </div>
            </section>
          } @else {
            <section class="workspace-section" aria-labelledby="personal-title">
              <h2 id="personal-title">Personal information</h2>
              <dl class="account-facts">
                <div><dt>Name</dt><dd>{{ current.profile.name }}</dd></div>
                <div><dt>Email</dt><dd>{{ current.profile.email }}</dd></div>
                @if (current.profile.role === 'ADMIN' || current.profile.role === 'SUPER_ADMIN') {
                  <div>
                    <dt>Staff role</dt>
                    <dd>{{ current.profile.role === 'SUPER_ADMIN' ? 'Super admin' : 'Admin' }}</dd>
                  </div>
                }
              </dl>
            </section>
          }
        }
        @case ('error') {
          <p role="alert" class="error">{{ current.message }}</p>
          <button type="button" (click)="loadProfile()">Try again</button>
        }
      }
    </main>
  `,
})
export class Account implements OnInit {
  private readonly auth = inject(AuthService);
  private readonly destroy = inject(DestroyRef);
  protected readonly state = signal<ProfileState>({ kind: 'loading' });
  protected readonly fromCheckout = inject(ActivatedRoute).snapshot.queryParamMap.get('fromCheckout') === 'true';

  protected rename(name: string): void {
    this.state.update(current => current.kind === 'loaded' ? { ...current, profile: { ...current.profile, name } } : current);
  }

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

}
