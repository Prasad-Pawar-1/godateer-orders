import { Routes } from '@angular/router';
import { accountGuard } from './auth/account.guard';
import { Home } from './home';

export const routes: Routes = [
  { path: '', pathMatch: 'full', title: 'Home | Godateer Orders', component: Home },
  {
    path: 'login',
    title: 'Sign In | Godateer Orders',
    loadComponent: () => import('./auth/login').then((module) => module.Login),
  },
  {
    path: 'account',
    title: 'My Account | Godateer Orders',
    canActivate: [accountGuard],
    loadComponent: () => import('./auth/account').then((module) => module.Account),
  },
  {
    path: 'resend-verification',
    title: 'Resend Verification Email | Godateer Orders',
    loadComponent: () => import('./auth/resend-verification').then((module) => module.ResendVerification),
  },
  {
    path: 'register',
    title: 'Create Account | Godateer Orders',
    loadComponent: () => import('./register/register').then((module) => module.Register),
  },
];
