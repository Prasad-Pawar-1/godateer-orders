import { HttpErrorResponse } from '@angular/common/http';
import { inject } from '@angular/core';
import { CanActivateFn, RedirectCommand, Router } from '@angular/router';
import { catchError, map, Observable, of, switchMap } from 'rxjs';
import { AuthService } from '../auth/auth.service';

export const adminGuard: CanActivateFn = (route) => {
  const auth = inject(AuthService);
  const router = inject(Router);
  const recovery = (reason: 'denied' | 'unavailable') =>
    new RedirectCommand(router.parseUrl('/admin-access'), { state: { reason, ownerOnly: route.data['ownerOnly'] === true } });
  const session: Observable<unknown> = auth.accessToken() ? of(undefined) : auth.refresh();
  return session.pipe(
    switchMap(() => auth.getProfile()),
    map(({ role }) => role === 'SUPER_ADMIN' || (role === 'ADMIN' && !route.data['ownerOnly'])
      ? true : recovery('denied')),
    catchError((error: unknown) => {
      const status = error instanceof HttpErrorResponse ? error.status : 0;
      if (status === 401) return of(router.parseUrl('/login'));
      if (status === 409) {
        return of(new RedirectCommand(router.parseUrl('/login'), { state: { sessionRestoreFailure: 'changed' } }));
      }
      return of(recovery(status === 403 ? 'denied' : 'unavailable'));
    }),
  );
};
