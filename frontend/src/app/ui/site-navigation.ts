import { NgOptimizedImage } from '@angular/common';
import { ChangeDetectionStrategy, Component, DestroyRef, ElementRef, inject, input, signal, viewChild } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { NavigationEnd, Router, RouterLink, RouterLinkActive } from '@angular/router';
import { filter, finalize } from 'rxjs';
import { AuthService } from '../auth/auth.service';
import { CartLink } from '../cart/cart-link';
import { BrandImage } from './brand-image';

@Component({
  selector: 'app-site-navigation',
  imports: [NgOptimizedImage, RouterLink, RouterLinkActive, CartLink, BrandImage],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <header class="site-navigation">
      <div class="site-navigation-inner">
        <a class="site-brand" routerLink="/" aria-label="Godateer home" (click)="menuOpen.set(false)">
          <img appBrandImage ngSrc="brand/godateer-emblem.webp" width="128" height="104" alt="" priority>
          <span>Godateer <small lang="mr">गोदातीर</small></span>
        </a>
        @if (auth.sessionState() === 'initializing') {
          <span class="session-progress" role="status">Restoring your session…</span>
        } @else if (auth.customerSignedIn()) {
          <app-cart-link class="navigation-cart" [checkout]="checkout()" (click)="closeOnLink($event)" />
        }
        <button #menuButton class="menu-toggle secondary" type="button" aria-controls="main-navigation"
          [attr.aria-expanded]="menuOpen()" (click)="menuOpen.update(open => !open)">{{ menuOpen() ? 'Close menu' : 'Menu' }}</button>
        <nav id="main-navigation" aria-label="Main navigation" [class.menu-open]="menuOpen()"
          (keydown.escape)="closeMenu()" (click)="closeOnLink($event)">
          <a routerLink="/" fragment="catalogue" routerLinkActive="nav-active"
            [routerLinkActiveOptions]="{ exact: true }" ariaCurrentWhenActive="page">Catalogue</a>
          @if (auth.sessionState() !== 'initializing') {
            @if (auth.signedIn()) {
              <a routerLink="/account" routerLinkActive="nav-active" ariaCurrentWhenActive="page">My account</a>
              @if (auth.customerSignedIn()) {
                <a routerLink="/orders" routerLinkActive="nav-active" ariaCurrentWhenActive="page">My orders</a>
              } @else if (auth.accountRole()) {
                <a routerLink="/admin" routerLinkActive="nav-active" ariaCurrentWhenActive="location">Staff dashboard</a>
              }
              <button type="button" class="secondary" [disabled]="pending()" (click)="signOut()">
                {{ pending() ? 'Signing out…' : 'Sign out' }}
              </button>
            } @else {
              <a routerLink="/login" routerLinkActive="nav-active" ariaCurrentWhenActive="page">Sign in</a>
              <a class="action-link" routerLink="/register" routerLinkActive="nav-active" ariaCurrentWhenActive="page">Create account</a>
            }
          }
        </nav>
      </div>
      @if (error()) { <p class="feedback error navigation-feedback" role="alert">{{ error() }}</p> }
    </header>
  `,
  styleUrl: './site-navigation.scss',
})
export class SiteNavigation {
  readonly checkout = input(false);
  protected readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  private readonly destroy = inject(DestroyRef);
  private readonly menuButton = viewChild.required<ElementRef<HTMLButtonElement>>('menuButton');
  protected readonly menuOpen = signal(false);
  protected readonly pending = signal(false);
  protected readonly error = signal('');

  constructor() {
    this.router.events.pipe(filter(event => event instanceof NavigationEnd), takeUntilDestroyed()).subscribe(() => {
      this.menuOpen.set(false);
      this.error.set('');
    });
  }

  protected closeMenu(): void {
    if (!this.menuOpen()) return;
    this.menuOpen.set(false);
    this.menuButton().nativeElement.focus();
  }

  protected closeOnLink(event: MouseEvent): void {
    if (event.target instanceof Element && event.target.closest('a')) this.menuOpen.set(false);
  }

  protected signOut(): void {
    if (this.pending()) return;
    this.pending.set(true);
    this.error.set('');
    this.auth.logout().pipe(
      takeUntilDestroyed(this.destroy), finalize(() => this.pending.set(false)),
    ).subscribe({
      next: () => { void this.router.navigateByUrl('/login', { replaceUrl: true }); },
      error: () => this.error.set('Sign-out could not be confirmed. Try again.'),
    });
  }
}
