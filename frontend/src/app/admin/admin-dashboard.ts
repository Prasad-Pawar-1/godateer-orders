import { CurrencyPipe, DatePipe } from '@angular/common';
import { HttpClient } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';

interface Dashboard {
  metrics: {
    registeredCustomers: number; totalOrders: number; awaitingConfirmation: number; activeOrders: number;
    deliveredOrders: number; cancelledOrders: number; failedOrders: number; revenuePaise: number;
    lowStockSkus: number; outOfStockSkus: number; completedCustomers: number; repeatCustomers: number;
  };
  recentOrders: { id: number; orderNumber: string; status: string; totalPaise: number; createdAt: string }[];
  lowStockThreshold: number;
}

@Component({
  selector: 'app-admin-dashboard',
  imports: [RouterLink, CurrencyPipe, DatePipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <main class="workspace">
      <header class="page-heading"><h1>Staff overview</h1></header>
      @if (dashboard.isLoading()) {
        <p role="status">Loading business overview…</p>
      } @else if (dashboard.error()) {
        <p role="alert" class="feedback error">Could not load current business metrics.</p>
        <button type="button" (click)="dashboard.reload()">Retry dashboard</button>
      } @else if (dashboard.hasValue()) {
        @let view = dashboard.value();
        @let counts = view.metrics;
        <div class="record-grid overview-kpis">
          <section class="workspace-section kpi">
            <h2>Awaiting confirmation</h2>
            <strong>{{ counts.awaitingConfirmation }}</strong>
            <a class="secondary-link" routerLink="/admin/orders" [queryParams]="{ status: 'PLACED' }">Review pending orders</a>
          </section>
          <section class="workspace-section kpi">
            <h2>Collected COD</h2>
            <strong>{{ counts.revenuePaise / 100 | currency:'INR' }}</strong>
            <p class="kpi-note">From delivered orders with payment collected</p>
          </section>
          <section class="workspace-section kpi">
            <h2>Inventory alerts</h2>
            <dl class="stock-alerts">
              <div><dt>Low-stock SKUs</dt><dd>{{ counts.lowStockSkus }}</dd></div>
              <div><dt>Out-of-stock SKUs</dt><dd>{{ counts.outOfStockSkus }}</dd></div>
            </dl>
            <p class="field-hint">{{ view.lowStockThreshold > 0
              ? 'Low stock means 1 to ' + view.lowStockThreshold + ' packets.'
              : 'The low-stock threshold is disabled.' }}</p>
            <a class="secondary-link" routerLink="/admin/products">Review stock</a>
          </section>
        </div>
        <section class="workspace-section">
          <h2>Recent orders</h2>
          <ul class="recent-orders">
            @for (order of view.recentOrders; track order.id) {
              <li>
                <a [routerLink]="['/admin/orders', order.id]">{{ order.orderNumber }}</a>
                <time [attr.datetime]="order.createdAt">{{ order.createdAt | date:'mediumDate' }}</time>
                <span class="order-status" [attr.data-status]="order.status">{{ order.status.replaceAll('_', ' ').toLowerCase() }}</span>
                <strong>{{ order.totalPaise / 100 | currency:'INR' }}</strong>
              </li>
            } @empty { <li class="empty-state">No orders have been placed yet.</li> }
          </ul>
        </section>
        <div class="record-grid overview-details">
          <section class="workspace-section">
            <h2>Order totals</h2>
            <dl class="totals">
              <div><dt>Total orders</dt><dd>{{ counts.totalOrders }}</dd></div>
              <div><dt>Active</dt><dd>{{ counts.activeOrders }}</dd></div>
              <div><dt>Delivered</dt><dd>{{ counts.deliveredOrders }}</dd></div>
              <div><dt>Cancelled</dt><dd>{{ counts.cancelledOrders }}</dd></div>
              <div><dt><a routerLink="/admin/orders" [queryParams]="{ status: 'DELIVERY_FAILED' }">Failed deliveries</a></dt><dd>{{ counts.failedOrders }}</dd></div>
            </dl>
          </section>
          <section class="workspace-section">
            <h2>Customers</h2>
            <dl class="totals">
              <div><dt>Registered</dt><dd>{{ counts.registeredCustomers }}</dd></div>
              <div><dt>With delivered orders</dt><dd>{{ counts.completedCustomers }}</dd></div>
              <div><dt>Repeat (two or more deliveries)</dt><dd>{{ counts.repeatCustomers }}</dd></div>
            </dl>
          </section>
        </div>
      }
    </main>
  `,
  styles: `
    .overview-kpis { margin-block-end: .85rem; grid-template-columns: repeat(auto-fit, minmax(min(100%, 14rem), 1fr)); }
    .overview-kpis section, .overview-details section { margin: 0; }
    .overview-details { align-items: start; }
    .kpi { display: flex; flex-direction: column; gap: .3rem; }
    h2 { margin-block: 0 .5rem; font-size: clamp(1.15rem, 2vw, 1.45rem); }
    .kpi strong { font-size: clamp(1.5rem, 3vw, 2rem); overflow-wrap: anywhere; }
    .kpi > a { align-self: start; margin-block-start: auto; }
    .kpi > p { margin-block: .3rem 0; color: var(--gray-700); }
    .kpi > .kpi-note { margin-block-start: auto; }
    .totals, .recent-orders, .stock-alerts { margin: .3rem 0; padding: 0; list-style: none; }
    .stock-alerts div { display: flex; justify-content: space-between; gap: .5rem; }
    .totals div, .recent-orders li { display: flex; flex-wrap: wrap; align-items: baseline;
      justify-content: space-between; gap: .3rem .85rem; padding: .45rem 0; border-block-start: 1px solid var(--line); }
    dd { margin: 0; font-weight: 700; font-variant-numeric: tabular-nums; overflow-wrap: anywhere; }
    .recent-orders a, .totals a { display: inline-flex; align-items: center; min-block-size: var(--control-height); }
    @media (min-width: 36rem) {
      .recent-orders li { display: grid; grid-template-columns: minmax(0, 1fr) minmax(0, 1fr) minmax(0, 1.25fr) minmax(0, 1fr); }
      .recent-orders li > strong { text-align: end; font-variant-numeric: tabular-nums; overflow-wrap: anywhere; }
      .recent-orders .order-status { justify-self: start; }
    }
  `,
})
export class AdminDashboard {
  private readonly http = inject(HttpClient);
  protected readonly dashboard = rxResource({ stream: () => this.http.get<Dashboard>('/api/admin/dashboard') });
}
