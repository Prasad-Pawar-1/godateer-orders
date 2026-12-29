import { HttpErrorResponse } from '@angular/common/http';
import { inject } from '@angular/core';
import { CanActivateFn, RedirectCommand, Router } from '@angular/router';
import { catchError, map, of } from 'rxjs';
import { AuthService } from './auth.service';

export const accountGuard: CanActivateFn = () => {
  const auth = inject(AuthService);
  const router = inject(Router);
  if (auth.accessToken()) {
    return true;
  }

  const login = router.createUrlTree(['/login']);
  return auth.restoreAccess().pipe(
    map(() => true),
    catchError((error: unknown) => {
      if (error instanceof HttpErrorResponse && error.status === 401) {
        return of(login);
      }
      const status = error instanceof HttpErrorResponse ? error.status : 0;
      const sessionRestoreFailure = status === 409 ? 'changed' : status === 403 ? 'csrf' : 'unavailable';
      return of(new RedirectCommand(login, { state: { sessionRestoreFailure } }));
    }),
  );
};
