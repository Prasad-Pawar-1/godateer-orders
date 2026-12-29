import { HttpErrorResponse } from '@angular/common/http';
import { inject } from '@angular/core';
import { CanActivateFn, RedirectCommand, Router } from '@angular/router';
import { catchError, map, Observable, of, switchMap } from 'rxjs';
import { AuthService } from '../auth/auth.service';

export const customerCartGuard: CanActivateFn = () => {
  const auth = inject(AuthService);
  const router = inject(Router);
  if (auth.customerSignedIn() && auth.accessToken()) return true;
  const session: Observable<unknown> = auth.accessToken() ? of(null) : auth.restoreAccess();
  return session.pipe(
    switchMap(() => auth.getProfile()),
    map(profile => profile.role === 'CUSTOMER' ? true : router.parseUrl('/account')),
    catchError((error: unknown) => {
      const login = router.createUrlTree(['/login'], { queryParams: { cart: 'sign-in' } });
      const status = error instanceof HttpErrorResponse ? error.status : 0;
      if (status === 401) return of(login);
      const sessionRestoreFailure = status === 409 ? 'changed' : status === 403 ? 'csrf' : 'unavailable';
      return of(new RedirectCommand(login, { state: { sessionRestoreFailure } }));
    }),
  );
};
