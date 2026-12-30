import { NgOptimizedImage } from '@angular/common';
import { ChangeDetectionStrategy, Component, inject, OnInit } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { NavigationEnd, Router, RouterOutlet } from '@angular/router';
import { filter, map } from 'rxjs';
import { AuthService } from './auth/auth.service';
import { SiteNavigation } from './ui/site-navigation';
import { StaffNavigation } from './ui/staff-navigation';
import { BrandImage } from './ui/brand-image';

@Component({
  selector: 'app-root',
  imports: [NgOptimizedImage, RouterOutlet, SiteNavigation, StaffNavigation, BrandImage],
  template: `
    <a class="skip-link" href="#route-content">Skip to content</a>
    <app-site-navigation [checkout]="checkout()" [staffWorkspace]="staff()" />
    <div class="route-content" id="route-content" tabindex="-1" [class.staff-layout]="staff()">
      @if (staff()) { <app-staff-navigation /> }
      <div class="route-view"><router-outlet /></div>
    </div>
    <footer class="app-footer">
      <div class="footer-brand">
        <img appBrandImage ngSrc="brand/godateer-emblem.webp" width="128" height="104" alt="">
        <div><strong>Godateer Orders</strong><span lang="mr">गोदातीर</span></div>
      </div>
    </footer>
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class App implements OnInit {
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  private readonly url = toSignal(this.router.events.pipe(
    filter(event => event instanceof NavigationEnd), map(event => event.urlAfterRedirects),
  ), { initialValue: this.router.url });
  protected readonly checkout = () => this.url().split(/[?#]/)[0] === '/checkout';
  protected readonly staff = () => /^\/admin(?:[/?#]|$)/.test(this.url()) &&
    (this.auth.accountRole() === 'ADMIN' || this.auth.accountRole() === 'SUPER_ADMIN');

  ngOnInit(): void {
    this.auth.initializeSession();
  }
}
