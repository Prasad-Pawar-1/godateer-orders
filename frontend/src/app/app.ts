import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { RouterOutlet } from '@angular/router';
import { catchError, map, of } from 'rxjs';

import { HealthService } from './health.service';

type HealthState =
  | { kind: 'loading' }
  | { kind: 'success'; status: string }
  | { kind: 'error' };

@Component({
  selector: 'app-root',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterOutlet],
  templateUrl: './app.html',
  styleUrl: './app.scss'
})
export class App {
  protected readonly title = signal('frontend');
  protected readonly health = toSignal(
    inject(HealthService).getHealth().pipe(
      map(({ status }): HealthState => ({ kind: 'success', status })),
      catchError(() => of<HealthState>({ kind: 'error' })),
    ),
    { initialValue: { kind: 'loading' } as const },
  );
}
