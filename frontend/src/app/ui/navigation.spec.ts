import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { routes } from '../app.routes';
import { AuthService } from '../auth/auth.service';
import { SiteNavigation } from './site-navigation';
import { StaffNavigation } from './staff-navigation';

@Component({ template: '' })
class NavigationDestination {}

describe('Responsive navigation', () => {
  beforeEach(() => {
    localStorage.removeItem('godateer:browser-session-change');
    sessionStorage.removeItem('godateer:tab-session-change');
    sessionStorage.removeItem('godateer:tab-account-hint');
    TestBed.configureTestingModule({
      providers: [provideRouter(routes), provideHttpClient(), provideHttpClientTesting()],
    });
  });

  afterEach(() => {
    TestBed.inject(HttpTestingController).verify();
    document.cookie = 'XSRF-TOKEN=; Max-Age=0; Path=/';
  });

  it('tracks the mobile menu state and closes on Escape and navigation', async () => {
    const fixture = TestBed.createComponent(SiteNavigation);
    fixture.detectChanges();
    const page: HTMLElement = fixture.nativeElement;
    const home = page.querySelector('a[aria-label="Godateer home"]');
    expect(home?.querySelector('img')?.getAttribute('src')).toBe('brand/godateer-emblem.webp');
    expect(home?.querySelector('[lang="mr"]')?.textContent).toBe('गोदातीर');
    const toggle = page.querySelector<HTMLButtonElement>('.menu-toggle')!;
    const open = () => {
      toggle.click();
      fixture.detectChanges();
      expect(toggle.getAttribute('aria-expanded')).toBe('true');
    };
    open();
    page.querySelector('nav a')!.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    fixture.detectChanges();
    expect(toggle.getAttribute('aria-expanded')).toBe('false');
    expect(document.activeElement).toBe(toggle);
    open();
    await TestBed.inject(Router).navigateByUrl('/login');
    fixture.detectChanges();
    expect(toggle.getAttribute('aria-expanded')).toBe('false');
    expect(page.querySelector('a[href="/login"]')?.getAttribute('aria-current')).toBe('page');
  });

  it.each(['ADMIN', 'SUPER_ADMIN'] as const)('shows staff navigation for %s with the correct account links', role => {
    const auth = TestBed.inject(AuthService);
    const http = TestBed.inject(HttpTestingController);
    auth.login({ email: 'staff@example.test', password: 'fixture' }).subscribe();
    document.cookie = 'XSRF-TOKEN=proof; Path=/';
    http.expectOne('/api/auth/csrf').flush(null);
    http.expectOne('/api/auth/login').flush({ accessToken: 'fixture-token', accountId: '1' });
    auth.getProfile().subscribe();
    http.expectOne('/api/auth/me').flush({ id: 1, name: 'Staff', role });
    const fixture = TestBed.createComponent(StaffNavigation);
    fixture.detectChanges();
    const page: HTMLElement = fixture.nativeElement;
    expect(page.querySelector('a[href="/admin/orders"]')).not.toBeNull();
    expect(!!page.querySelector('a[href="/admin/accounts"]')).toBe(role === 'SUPER_ADMIN');
    http.expectNone('/api/customer/cart');
  });

  it('keeps Staff dashboard visible and active on staff routes and closes the menu on selection', async () => {
    const auth = TestBed.inject(AuthService);
    const http = TestBed.inject(HttpTestingController);
    auth.login({ email: 'staff@example.test', password: 'fixture' }).subscribe();
    http.expectOne('/api/auth/csrf').flush(null);
    http.expectOne('/api/auth/login').flush({ accessToken: 'fixture-token', accountId: '1' });
    auth.getProfile().subscribe();
    http.expectOne('/api/auth/me').flush({ id: 1, name: 'Staff', role: 'ADMIN' });
    const router = TestBed.inject(Router);
    router.resetConfig([
      { path: 'admin', component: NavigationDestination },
      { path: 'admin/orders/12', component: NavigationDestination },
    ]);
    const fixture = TestBed.createComponent(SiteNavigation);
    fixture.detectChanges();
    await router.navigateByUrl('/admin/orders/12');
    fixture.detectChanges();
    const page: HTMLElement = fixture.nativeElement;
    const link = page.querySelector<HTMLAnchorElement>('a[href="/admin"]')!;
    expect(link.getAttribute('aria-current')).toBe('location');
    const toggle = page.querySelector<HTMLButtonElement>('.menu-toggle')!;
    toggle.click();
    fixture.detectChanges();
    expect(toggle.getAttribute('aria-expanded')).toBe('true');
    link.click();
    fixture.detectChanges();
    expect(toggle.getAttribute('aria-expanded')).toBe('false');
  });
});
