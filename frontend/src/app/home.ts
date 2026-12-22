import { NgOptimizedImage } from '@angular/common';
import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { catchError, map, of } from 'rxjs';

import { HealthService } from './health.service';

type HealthState =
  | { kind: 'loading' }
  | { kind: 'success'; status: string }
  | { kind: 'error' };

@Component({
  selector: 'app-home',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [NgOptimizedImage, RouterLink],
  templateUrl: './app.html',
  styleUrl: './app.scss'
})
export class Home {
  protected readonly health = toSignal(
    inject(HealthService).getHealth().pipe(
      map(({ status }): HealthState => ({ kind: 'success', status })),
      catchError(() => of<HealthState>({ kind: 'error' })),
    ),
    { initialValue: { kind: 'loading' } as const },
  );
}
