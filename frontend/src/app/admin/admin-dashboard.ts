import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { catchError, of } from 'rxjs';
import { AuthService } from '../auth/auth.service';

@Component({
  selector: 'app-admin-dashboard',
  imports: [RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './admin.scss',
  template: `
    <main class="admin">
      <header class="masthead">
        <a routerLink="/" class="brand">Godateer <span lang="mr">गोदातीर</span></a>
        <nav class="actions" aria-label="Administrator navigation">
          <a routerLink="/" fragment="catalogue">Browse catalogue</a><a routerLink="/account">My account</a>
        </nav>
      </header>
      <h1>Admin dashboard</h1>
      @if (profile(); as staff) {
        @if (staff === 'error') {
          <p role="alert">Could not load your staff profile. <a routerLink="/account">Return to your account</a>.</p>
        } @else {
          <p>Signed in as {{ staff.name }} · {{ staff.role === 'SUPER_ADMIN' ? 'Super administrator' : 'Administrator' }}</p>
          <section class="panel">
            <h2>Catalogue and inventory</h2>
            <a routerLink="/admin/products">Manage products and stock</a>
          </section>
          <section class="panel">
            <h2>Customers</h2>
            <a routerLink="/admin/customers">View and manage customers</a>
          </section>
          <section class="panel">
            <h2>Delivery</h2>
            <a routerLink="/admin/serviceable-pins">Manage serviceable PIN codes</a>
          </section>
          <section class="panel">
            <h2>Orders</h2>
            <a routerLink="/admin/orders">Manage orders</a>
          </section>
          @if (staff.role === 'SUPER_ADMIN') {
            <section class="panel">
              <h2>Administrators</h2>
              <a routerLink="/admin/accounts">Manage administrator accounts</a>
            </section>
          }
        }
      } @else {
        <p role="status">Loading your staff profile…</p>
      }
    </main>
  `,
})
export class AdminDashboard {
  protected readonly profile = toSignal(inject(AuthService).getProfile().pipe(catchError(() => of('error' as const))));
}
