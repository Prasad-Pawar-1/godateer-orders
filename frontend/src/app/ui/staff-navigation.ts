import { NgOptimizedImage } from '@angular/common';
import { ChangeDetectionStrategy, Component, ElementRef, inject, signal, viewChild } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { NavigationEnd, Router, RouterLink, RouterLinkActive } from '@angular/router';
import { filter } from 'rxjs';
import { AuthService } from '../auth/auth.service';
import { BrandImage } from './brand-image';

@Component({
  selector: 'app-staff-navigation',
  imports: [NgOptimizedImage, RouterLink, RouterLinkActive, BrandImage],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <button #toggle class="staff-menu-toggle secondary" type="button" aria-controls="staff-navigation"
      [attr.aria-expanded]="expanded()" (click)="expanded.update(open => !open)">Staff menu</button>
    <nav id="staff-navigation" aria-label="Staff navigation" [class.menu-open]="expanded()" (keydown.escape)="close()"
      (click)="closeOnLink($event)">
      <div class="staff-brand">
        <img appBrandImage ngSrc="brand/godateer-emblem.webp" width="128" height="104" alt="">
        <span>Staff workspace</span>
      </div>
      <a routerLink="/admin" routerLinkActive="nav-active" ariaCurrentWhenActive="page"
         [routerLinkActiveOptions]="{ exact: true }">Dashboard</a>
      <a routerLink="/admin/orders" routerLinkActive="nav-active" ariaCurrentWhenActive="page">Orders</a>
      <a routerLink="/admin/products" routerLinkActive="nav-active" ariaCurrentWhenActive="page">Products and inventory</a>
      <a routerLink="/admin/customers" routerLinkActive="nav-active" ariaCurrentWhenActive="page">Customers</a>
      <a routerLink="/admin/serviceable-pins" routerLinkActive="nav-active" ariaCurrentWhenActive="page">Delivery PIN codes</a>
      @if (role() === 'SUPER_ADMIN') {
        <a routerLink="/admin/accounts" routerLinkActive="nav-active" ariaCurrentWhenActive="page">Administrators</a>
      }
    </nav>
  `,
})
export class StaffNavigation {
  protected readonly role = inject(AuthService).accountRole;
  protected readonly expanded = signal(false);
  private readonly toggle = viewChild.required<ElementRef<HTMLButtonElement>>('toggle');

  constructor() {
    inject(Router).events.pipe(filter(event => event instanceof NavigationEnd), takeUntilDestroyed())
      .subscribe(() => this.expanded.set(false));
  }

  protected close(): void {
    if (!this.expanded()) return;
    this.expanded.set(false);
    this.toggle().nativeElement.focus();
  }

  protected closeOnLink(event: MouseEvent): void {
    if (event.target instanceof Element && event.target.closest('a')) this.expanded.set(false);
  }
}
