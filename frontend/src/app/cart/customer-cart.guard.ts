import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';
import { catchError, map, Observable, of, switchMap } from 'rxjs';
import { AuthService } from '../auth/auth.service';

export const customerCartGuard: CanActivateFn = () => {
  const auth = inject(AuthService);
  const router = inject(Router);
  if (auth.customerSignedIn() && auth.accessToken()) return true;
  const session: Observable<unknown> = auth.accessToken() ? of(null) : auth.refresh();
  return session.pipe(
    switchMap(() => auth.getProfile()),
    map(profile => profile.role === 'CUSTOMER' ? true : router.parseUrl('/account')),
    catchError(() => of(router.createUrlTree(['/login'], { queryParams: { cart: 'sign-in' } }))),
  );
};
