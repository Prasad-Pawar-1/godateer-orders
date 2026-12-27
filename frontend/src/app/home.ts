import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { BehaviorSubject, catchError, map, of, startWith, switchMap } from 'rxjs';

import { CatalogueService, Product } from './catalogue.service';
import { HealthService } from './health.service';
import { ProductCard } from './product-card';
import { AuthService } from './auth/auth.service';

type HealthState =
  | { kind: 'loading' }
  | { kind: 'success'; status: string }
  | { kind: 'error' };

type CatalogueState =
  | { kind: 'loading' }
  | { kind: 'loaded'; products: Product[] }
  | { kind: 'error' };

@Component({
  selector: 'app-home',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [ProductCard, RouterLink],
  templateUrl: './app.html',
  styleUrl: './app.scss'
})
export class Home {
  protected readonly signedIn = inject(AuthService).signedIn;
  private readonly catalogue = inject(CatalogueService);
  private readonly reloadCatalogue = new BehaviorSubject<void>(undefined);
  protected readonly products = toSignal(this.reloadCatalogue.pipe(
    switchMap(() => this.catalogue.getProducts().pipe(
      map((products): CatalogueState => ({ kind: 'loaded', products })),
      startWith({ kind: 'loading' } as const),
      catchError(() => of<CatalogueState>({ kind: 'error' })),
    )),
  ), { requireSync: true });

  protected retryCatalogue(): void {
    this.reloadCatalogue.next();
  }

  protected readonly health = toSignal(
    inject(HealthService).getHealth().pipe(
      map(({ status }): HealthState => ({ kind: 'success', status })),
      catchError(() => of<HealthState>({ kind: 'error' })),
    ),
    { initialValue: { kind: 'loading' } as const },
  );
}
